package com.traveler.core.update

import com.traveler.core.diagnostics.SessionMetrics
import com.traveler.core.diagnostics.Operation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Only public release metadata is fetched. APK download and installation require a user action. */
class AppUpdater(private val context: Context,
                 private val openConnection: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection }) {
    private val appId = context.packageName
    private val repository = UpdatePolicy.repository(appId)
    private val dir get() = File(context.cacheDir, "app_updates").apply { mkdirs() }
    private val apk get() = File(dir, "pending.apk")
    private val metadata get() = File(dir, "pending.json")
    val installedVersion: Long get() = version(context.packageManager.getPackageInfo(appId, 0))

    data class Check(val available: UpdateRelease?, val hasMetadata: Boolean, val needsNewerAndroid: Boolean)

    suspend fun check(includePrereleases: Boolean): Check = withContext(Dispatchers.IO) {
        val window = UpdateWindow()
        val prefs = context.getSharedPreferences("release_cache", Context.MODE_PRIVATE)
        val prefix = if (includePrereleases) "preview" else "stable"
        val items = UpdateWindow.firstAppPage { page ->
            val suffix = if (page == 1) "" else "&page=$page"
            val url = "https://api.github.com/repos/$repository/releases?per_page=30$suffix"
            val releases = UpdatePolicy.json.parseToJsonElement(text(url, 2 * 1024 * 1024, window)).jsonArray
            releases.size to releases.mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                if (row["draft"]?.jsonPrimitive?.booleanOrNull == true ||
                    (!includePrereleases && row["prerelease"]?.jsonPrimitive?.booleanOrNull == true)) return@mapNotNull null
                (row["assets"] as? JsonArray)?.filterIsInstance<JsonObject>()?.firstOrNull {
                    it["name"]?.jsonPrimitive?.content == UpdatePolicy.MANIFEST_ASSET
                }
            }
        }
        var incompatible = false
        var failure: Exception? = null
        val installed = installedVersion
        // GitHub returns the newest releases first. Only trust a cached asset with the same identity and revision.
        for (asset in items) {
            currentCoroutineContext().ensureActive()
            try {
                val url = asset.getValue("browser_download_url").jsonPrimitive.content
                require(UpdatePolicy.assetUrl(url, repository))
                val id = asset["id"]?.jsonPrimitive?.longOrNull
                val stamp = asset["updated_at"]?.jsonPrimitive?.contentOrNull
                val key = if (id != null && stamp != null) "$id:$stamp:$url" else null
                val cached = if (key != null && prefs.getString(prefix, null) == key) prefs.getString("$prefix.data", null) else null
                val raw = cached ?: text(url, 64 * 1024, window)
                val candidate = UpdatePolicy.json.decodeFromString<UpdateRelease>(raw)
                UpdatePolicy.validate(candidate, appId)
                if (key != null && cached == null && asset === items.first())
                    prefs.edit().putString(prefix, key).putString("$prefix.data", raw).apply()
                if (candidate.minSdk > Build.VERSION.SDK_INT) {
                    incompatible = incompatible || candidate.versionCode > installed
                    continue
                }
                if (candidate.versionCode > installed) return@withContext Check(UpdatePolicy.select(candidate,Build.SUPPORTED_ABIS.firstOrNull()), true, incompatible)
                if (failure != null) break
                return@withContext Check(null, true, incompatible)
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) {
                if (failure == null) failure = e
                if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException) break
              }
        }
        failure?.let { throw it }
        Check(null, items.isNotEmpty(), incompatible)
    }

    private suspend fun connection(url: String, offset: Long = 0L, window: UpdateWindow? = null): HttpURLConnection {
        var next = url
        repeat(6) {
            currentCoroutineContext().ensureActive()
            val uri = URI(next)
            require(uri.scheme == "https" && uri.userInfo == null && uri.port == -1 && uri.host in setOf(
                "api.github.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")) {
                "허용되지 않은 다운로드 주소입니다."
            }
            val connection = openConnection(uri)
            if (offset > 0) connection.setRequestProperty("Range","bytes=$offset-")
            connection.setRequestProperty("Accept-Encoding","identity")
            connection.instanceFollowRedirects = false
            connection.connectTimeout = window?.timeout() ?: 15_000
            connection.readTimeout = connection.connectTimeout
            connection.setRequestProperty("User-Agent", "MyTravelDiary-Android-Updater")
            connection.setRequestProperty("Accept", if (uri.host == "api.github.com") "application/vnd.github+json" else "application/octet-stream")
            try {
                val status = connection.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    next = uri.resolve(connection.getHeaderField("Location") ?: error("다운로드 주소가 없습니다.")).toString()
                    connection.disconnect()
                } else {
                    check(status == 200 || offset>0 && (status==206 || status==416)) { if (status == 403 || status == 429) "업데이트 서버의 요청 한도에 도달했습니다. 나중에 다시 확인하세요." else "업데이트 서버에 연결하지 못했습니다. (HTTP $status)" }
                    return connection
                }
            } catch (e: Exception) { connection.disconnect(); throw e }
        }
        error("다운로드 주소 이동이 너무 많습니다.")
    }

    private suspend fun text(url: String, max: Int, window: UpdateWindow): String =
        SessionMetrics.measure(Operation.UPDATE) { readText(url, max, window) }

    private suspend fun readText(url: String, max: Int, window: UpdateWindow): String {
        val connection = connection(url, window = window)
        try {
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    window.timeout()
                    val n = input.read(buffer)
                    window.timeout()
                    if (n < 0) break
                    require(output.size() + n <= max) { "업데이트 정보가 너무 큽니다." }
                    output.write(buffer, 0, n)
                }
                output.toString("UTF-8")
            }
        } finally { connection.disconnect() }
    }

    suspend fun download(release: UpdateRelease, progress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        UpdatePolicy.validate(release, appId)
        val part = File(dir,release.sha256.lowercase()+".part")
        dir.listFiles()?.filter { it.name.endsWith(".part") && it != part }?.forEach { it.delete() }
        if (part.length() >= release.apkBytes) part.delete()
        var offset = part.length()
        check(dir.usableSpace > release.apkBytes-offset + 32L*1024*1024) { "업데이트를 받을 저장 공간이 부족합니다." }
        var server = connection(release.apkUrl,offset)
        try {
            if (server.responseCode == 416 || server.responseCode==206 &&
                !UpdatePolicy.validRange(offset,release.apkBytes,server.getHeaderField("Content-Range"))) {
                server.disconnect()
                server = connection(release.apkUrl)
            }
            if (server.responseCode != 206) offset=0
            val hash = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            if (offset>0) part.inputStream().use { previous ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n=previous.read(buffer)
                    if (n<0) break
                    hash.update(buffer,0,n)
                }
                progress(offset,release.apkBytes)
            }
            var bytes = offset
            server.inputStream.use { input -> java.io.FileOutputStream(part,offset>0).use { output ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    bytes += n
                    require(bytes <= release.apkBytes) { "업데이트 파일 크기가 일치하지 않습니다." }
                    output.write(buffer,0,n)
                    hash.update(buffer,0,n)
                    progress(bytes,release.apkBytes)
                }
            } }
            currentCoroutineContext().ensureActive()
            if (bytes<release.apkBytes) throw java.io.EOFException("다운로드가 중단되었습니다. 다시 누르면 이어받습니다.")
            require(hex(hash.digest()).equals(release.sha256,true)) { "업데이트 파일이 손상되었습니다. 다시 다운로드하세요." }
            verifyApk(part,release)
            currentCoroutineContext().ensureActive()
            synchronized(publication) {
                metadata.delete()
                java.nio.file.Files.move(part.toPath(),apk.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                metadata.writeText(UpdatePolicy.json.encodeToString(release))
            }
            apk
        } catch (e: java.io.IOException) {
            if (!currentCoroutineContext().isActive || part.length() >= release.apkBytes) part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally { server.disconnect() }
    }

    suspend fun recover(): UpdateRelease? = withContext(Dispatchers.IO) {
        synchronized(publication) {
            if (!metadata.isFile || !apk.isFile) {
                // An interrupted publication has no verifiable installer. Keep resumable .part files.
                metadata.delete()
                apk.delete()
                return@withContext null
            }
        }
        try {
            require(metadata.length() <= 64 * 1024)
            val release = UpdatePolicy.json.decodeFromString<UpdateRelease>(metadata.readText())
            verifyReady(release)
            release
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { metadata.delete(); apk.delete(); null }
    }

    suspend fun verifyReady(release: UpdateRelease): File = withContext(Dispatchers.IO) {
        UpdatePolicy.validate(release, appId)
        require(apk.length() == release.apkBytes) { "다운로드 파일이 없습니다. 다시 다운로드하세요." }
        val hash = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer); if (n < 0) break
                hash.update(buffer, 0, n)
            }
        }
        require(hex(hash.digest()).equals(release.sha256, true)) { "다운로드 파일이 손상되었습니다. 다시 다운로드하세요." }
        verifyApk(apk, release)
        apk
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(file: File, release: UpdateRelease) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pm = context.packageManager
        val current = pm.getPackageInfo(appId, flags)
        val candidate = pm.getPackageArchiveInfo(file.path, flags) ?: error("설치할 수 없는 APK입니다.")
        fun signers(info: PackageInfo): Set<String> = (if (Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners else info.signatures).orEmpty()
            .map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()
        UpdatePolicy.verifyIdentity(release, candidate.packageName, version(candidate), version(current), signers(current), signers(candidate))
        require(candidate.versionName == release.versionName && candidate.applicationInfo!!.minSdkVersion == release.minSdk && release.minSdk <= Build.VERSION.SDK_INT) { "업데이트의 Android 버전 정보가 일치하지 않습니다." }
        ZipFile(file).use { zip ->
            val abis = zip.entries().asSequence().filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
                .map { it.name.split('/')[1] }.toSet()
            require(abis.isEmpty() || Build.SUPPORTED_ABIS.any { it in abis }) { "이 휴대폰에서 사용할 수 없는 APK입니다." }
        }
    }

    fun installerIntent(file: File): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(FileProvider.getUriForFile(context, "$appId.fileprovider", file), "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    companion object {
        private val publication = Any()
        @Suppress("DEPRECATION")
        private fun version(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    }
}
