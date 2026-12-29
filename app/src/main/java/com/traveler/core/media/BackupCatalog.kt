package com.traveler.core.media

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.traveler.core.model.Trip
import com.traveler.core.terrain.TripArchive
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import com.traveler.feature.video.FilmDrafts
import com.traveler.feature.video.FilmEdit
import java.io.*
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class BackupPreview(val uri: String, val title: String, val start: String, val end: String,
    val photos: Int, val containsMedia: Boolean, val digest: String, val similar: Boolean, val movieDrafts: Int = 0, val mediaBytes: Long = 0)

/** Preview never writes a journey. Actual restore still validates every media hash before committing. */
object BackupCatalog {
    private val json = Json { ignoreUnknownKeys = true }
    internal const val MAX_ARCHIVE = 2L * 1024 * 1024 * 1024 + 64L * 1024 * 1024
    private const val MAX_JSON = 32L * 1024 * 1024
    private fun prefs(c: Context) = c.getSharedPreferences("backup_catalog", 0)
    fun lastBackup(c: Context, id: String) = prefs(c).getLong("last:$id", 0)
    fun recordedImport(c: Context, digest: String): String? = prefs(c).getString("import:$digest", null)
    fun recordImport(c: Context, digest: String, id: String) {
        check(prefs(c).edit().putString("import:$digest", id)
            .putLong("copy:$id", System.currentTimeMillis()).commit())
    }

    fun copyLabel(c: Context, id: String): String? {
        val store = prefs(c)
        val stamp = store.getLong("copy:$id", 0)
        if (stamp == 0L) return if (store.all.any { it.key.startsWith("import:") && it.value == id }) "복원 사본" else null
        return "복원 사본 " + java.text.SimpleDateFormat("MM.dd HH:mm", java.util.Locale.KOREA).format(java.util.Date(stamp))
    }

    fun markCopy(c: Context, id: String) {
        prefs(c).edit().putLong("copy:$id", System.currentTimeMillis()).apply()
    }
    fun recordBackup(c: Context, id: String) { check(prefs(c).edit().putLong("last:$id", System.currentTimeMillis()).commit()) }
    internal fun fingerprint(trip: Trip, drafts: Map<String,FilmEdit>): String {
        val stable = trip.mapMedia { it.copy(visualFeatures = null, contentUriString = "") }
        return TripMediaFiles.hash(json.encodeToString(stable) + json.encodeToString<Map<String, FilmEdit>>(drafts.toSortedMap()))
    }
    internal fun history(c: Context, id: String): List<BackupReceipt> {
        val raw = prefs(c).getString("locations:$id", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<BackupReceipt>>(raw) }.getOrDefault(emptyList())
    }

    internal fun recordZip(c: Context, trip: Trip, drafts: Map<String,FilmEdit>, receipt: BackupReceipt?, media: List<PackedMedia>) {
        val id = trip.id
        val earlier = history(c, id)
        // Overwriting a provider URI replaces that copy. A split tree can contain many different manifests.
        val versions = if (receipt == null) earlier else listOf(receipt) + earlier.filterNot {
            it.uri == receipt.uri && it.manifest == receipt.manifest
        }.take(4)
        check(prefs(c).edit().putLong("last:$id", receipt?.writtenAt ?: System.currentTimeMillis())
            .putString("locations:$id", json.encodeToString(versions))
            .putString("fingerprint:$id", fingerprint(trip, drafts))
            .putString("contents:$id", contentKey(media))
            .putBoolean("verified:$id", receipt != null).putString("kind:$id", receipt?.kind ?: "ZIP")
            .putStringSet("photos:$id", trip.allMedia().mapTo(mutableSetOf()) { it.id }).commit())
    }
    internal fun verifiedWhenSaved(c: Context, id: String, uri: Uri): Boolean {
        val record = history(c,id).firstOrNull() ?: return false
        return prefs(c).getBoolean("verified:$id",false) &&
            record.writtenAt == lastBackup(c,id) && record.uri == uri.toString()
    }

    internal fun matching(c: Context, trip: Trip, root: Uri): BackupReceipt? {
        val id = trip.id
        val receipt = history(c,id).firstOrNull() ?: return null
        val p = prefs(c)
        return receipt.takeIf {
            it.manifest != null && it.uri == root.toString() && it.writtenAt == lastBackup(c,id) &&
                p.getBoolean("verified:$id",false) &&
                p.getString("fingerprint:$id",null) == fingerprint(trip,FilmDrafts(c,id).snapshot())
        }
    }

    /** Forget private receipts only. Never delete the user's external files or shared folder grants. */
    internal fun forget(c: Context, id: String) {
        AutomaticBackup.forget(c,id)
        val entries = prefs(c)
        val change = entries.edit()
        for (field in listOf("last","json","locations","contents","fingerprint","verified","kind","photos")) {
            change.remove("$field:$id")
        }
        entries.all.forEach { (key, value) ->
            if (key.startsWith("import:") && value == id) change.remove(key)
        }
        check(change.commit()) { "정리 상태를 저장할 수 없습니다." }
    }

    fun recordJson(c: Context, id: String) {
        prefs(c).edit().putLong("json:$id", System.currentTimeMillis()).apply()
    }
    internal fun status(c: Context, id: String, trip: Trip?): String {
        val p = prefs(c)
        fun date(t: Long) = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(t))
        val last = lastBackup(c,id)
        val plain = p.getLong("json:$id",0)
        val note = if (plain > 0) "\n기록만 저장한 JSON · " + date(plain) else ""
        if (last == 0L) return "아직 사진 포함 백업 없음" + note
        val key = p.getString("fingerprint:$id",null)
        val label = when {
            trip == null || key == null -> "최근 백업"
            key != fingerprint(trip, FilmDrafts(c,id).snapshot()) -> {
                val existing = p.getStringSet("photos:$id", emptySet()).orEmpty()
                val added = trip.allMedia().count { it.id !in existing }
                "백업 후 변경됨" + if (added > 0) " · 미디어 ${added}개 추가" else ""
            }
            p.getBoolean("verified:$id",false) && history(c,id).isEmpty() -> "이전 백업 · 위치 재확인 필요"
            p.getBoolean("verified:$id",false) -> p.getString("kind:$id","ZIP")+" 저장 시 검증 완료"
            else -> "ZIP 저장 · 읽기 검증 불가"
        }
        return "$label · " + date(last) + note
    }
    // Archive paths and provider URIs may change without changing file contents.
    private fun contentKey(media: List<PackedMedia>) = TripMediaFiles.hash(
        json.encodeToString(media.sortedBy { it.id }.map { it.copy(path = "") })
    )

    /** Read originals during manual checks and periodic full audits. Old or unverifiable receipts fail closed. */
    internal suspend fun needsCopy(c:Context,trip:Trip):Boolean {
        return inspect(c,trip) != BackupCheck.CURRENT
    }

    internal suspend fun inspect(c: Context, trip: Trip): BackupCheck = withContext(Dispatchers.IO) {
        val p = prefs(c)
        val id = trip.id
        if (lastBackup(c,id) == 0L) return@withContext BackupCheck.FIRST
        if (!p.getBoolean("verified:$id",false)) return@withContext BackupCheck.UNKNOWN
        val expected = p.getString("contents:$id",null) ?: return@withContext BackupCheck.UNKNOWN
        val latest = history(c,id).firstOrNull() ?: return@withContext BackupCheck.UNKNOWN
        if (latest.writtenAt != lastBackup(c,id)) return@withContext BackupCheck.UNKNOWN
        if (p.getString("fingerprint:$id",null) != fingerprint(trip, FilmDrafts(c,id).snapshot()))
            return@withContext BackupCheck.CHANGED
        try {
            latest.verify(c)
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { return@withContext BackupCheck.DESTINATION }
        try {
            val buffer = ByteArray(128 * 1024)
            val items = trip.allMedia().map { photo ->
                ensureActive()
                val source = TripMediaFiles.resolveMedia(c, trip.id, photo)
                MediaMigration.requireIdentity(c,source)
                val hash = MessageDigest.getInstance("SHA-256")
                var bytes = 0L
                TripMediaFiles.openSource(c,source)?.use { input ->
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        hash.update(buffer,0,count)
                        bytes += count
                    }
                } ?: return@withContext BackupCheck.ORIGINAL
                PackedMedia(photo.id, "", bytes, hash.digest().fastDigestHex())
            }
            if (expected != contentKey(items) || latest != history(c,id).firstOrNull()) BackupCheck.CHANGED
            else BackupCheck.CURRENT
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { BackupCheck.ORIGINAL }
    }
    fun retain(c: Context, uri: Uri, write: Boolean = false) {
        runCatching { c.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (write) android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0) }
    }
    suspend fun preview(c: Context, uri: Uri, existing: List<Trip>): BackupPreview = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        val raw = c.contentResolver.openInputStream(uri) ?: error("백업 파일을 열 수 없습니다.")
        val bounded = object : FilterInputStream(raw) {
            override fun read(): Int { val n = super.read(); if (n >= 0) checkLimit(1); return n }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = `in`.read(b, off, len); if (n > 0) checkLimit(n); return n
            }
            fun checkLimit(n: Int) { count += n; require(count <= MAX_ARCHIVE) { "백업 파일이 허용 크기를 초과했습니다." } }
        }
        DigestInputStream(bounded, digest).use { hashed ->
            val input = BufferedInputStream(hashed)
            input.mark(4); val zipped = input.read() == 0x50 && input.read() == 0x4b; input.reset()
            var document: JsonObject? = null
            val actual = linkedMapOf<String,Pair<Long,String>>()
            if (zipped) {
                val zip = ZipInputStream(input)
                var inflated = 0L
                val names = hashSetOf<String>()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = zip.nextEntry ?: break
                    require(names.add(entry.name) && names.size <= TripMediaFiles.MAX_MEDIA + 1 && !entry.isDirectory)
                    require(entry.name == "manifest.json" || PortableTripArchive.safeEntry(entry.name)) { "지원하지 않는 백업 항목입니다." }
                    val sink = if (entry.name == "manifest.json") ByteArrayOutputStream() else null
                    val entryHash = MessageDigest.getInstance("SHA-256")
                    val bytes = TripMediaFiles.copy(if (sink==null) DigestInputStream(zip,entryHash) else zip, sink ?: object : OutputStream() {
                        override fun write(b: Int) {}
                        override fun write(b: ByteArray, off: Int, len: Int) {}
                    }, if (sink != null) MAX_JSON else minOf(TripMediaFiles.MAX_FILE_BYTES, MAX_ARCHIVE - inflated))
                    inflated += bytes; require(inflated <= MAX_ARCHIVE)
                    if (sink != null) document = json.parseToJsonElement(sink.toString("UTF-8")).jsonObject
                    else actual[entry.name] = bytes to entryHash.digest().joinToString("") { "%02x".format(it) }
                    zip.closeEntry()
                }
                // Include central-directory/trailing bytes in the fingerprint without buffering the archive.
                val buffer = ByteArray(8192)
                while (input.read(buffer) >= 0) currentCoroutineContext().ensureActive()
            } else {
                val bytes = ByteArrayOutputStream(); TripMediaFiles.copy(input, bytes, MAX_JSON)
                document = json.parseToJsonElement(bytes.toString("UTF-8")).jsonObject
            }
            val doc = document ?: error("백업 설명이 없습니다.")
            val format = doc["format"]?.jsonPrimitive?.content
            require(if (zipped) format == "MyTravelDiaryMedia" && doc["version"]?.jsonPrimitive?.int == 2
                else (format ?: "MyTravelDiary") in setOf("MyTravelDiary", "MyTravelDiary3D") &&
                    (doc["version"]?.jsonPrimitive?.int ?: 1) == 1)
            val trip = if (zipped) {
                val manifest = json.decodeFromJsonElement<PortableManifest>(doc)
                PortableTripArchive.checkContents(manifest,actual)
                manifest.trip
            } else json.decodeFromJsonElement<Trip>(doc.getValue("trip"))
            TripArchive.validate(trip)
            BackupPreview(uri.toString(), trip.title, trip.startDateIso, trip.endDateIso, trip.allMedia().size, zipped,
                digest.digest().joinToString("") { "%02x".format(it) }, existing.any {
                    it.title == trip.title && it.startDateIso == trip.startDateIso && it.endDateIso == trip.endDateIso
                }, doc["movieDrafts"]?.jsonObject?.size ?: 0, actual.values.sumOf { it.first })
        }
    }
    suspend fun exportToFolder(c: Context, trip: Trip, folder: Uri, progress: (Int, Int) -> Unit): Uri = withContext(Dispatchers.IO) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val title = trip.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
        val target = DocumentsContract.createDocument(c.contentResolver, parent, "application/zip",
            "$title-${trip.startDateIso}-${System.currentTimeMillis()}.travel.zip") ?: error("백업 파일을 만들 수 없습니다.")
        try {
            PortableTripArchive.export(c, trip, target, progress)
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(c.contentResolver, target) }; throw e
        }
        // A write-only destination may contain a complete archive. Retain it, but don't mark
        // this travel task as completed, so a retry still includes the unverified journey.
        check(verifiedWhenSaved(c, trip.id, target)) {
            "ZIP 저장 후 읽기 권한을 확인할 수 없습니다. 파일은 유지했습니다. 읽을 수 있는 폴더를 선택해 다시 백업하세요."
        }
        target
    }
}
