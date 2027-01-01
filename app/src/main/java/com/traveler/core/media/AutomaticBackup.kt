package com.traveler.core.media

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.provider.DocumentsContract as Docs
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.diagnostics.Operation
import com.traveler.core.diagnostics.SessionMetrics
import com.traveler.core.model.Trip
import com.traveler.core.tasks.TravelTasks
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** The tree grant must stay rooted at the directory chosen in the picker. */
internal object AutomaticBackup {
    const val DAY = 86_400_000L
    private const val DAILY = 131310
    private const val NOW = 131311
    private const val GENERATION = "generation"
    private val serial = Mutex()
    val progress = MutableStateFlow<String?>(null)
    fun settings(c: Context) = c.getSharedPreferences("automatic_backup", Context.MODE_PRIVATE)
    fun name(c: Context) = if (c.packageName.contains(".threed.")) "MyTravelDiary-3D" else "MyTravelDiary-2D"
    fun forget(c: Context, id: String) {
        settings(c).edit().remove("audit-" + TripMediaFiles.hash(id)).apply()
    }
    private fun scheduler(c: Context) = checkNotNull(c.getSystemService(JobScheduler::class.java))

    // A child URI retains the original tree grant. Two editions never write to the same folder.
    internal fun folder(c: Context, tree: Uri, fresh: Boolean = false): Uri {
        val root = Docs.getTreeDocumentId(tree)
        val display = if (fresh) name(c) + "-" + UUID.randomUUID() else name(c)
        val cr = c.contentResolver
        fun find(): Uri? {
            val children = Docs.buildChildDocumentsUriUsingTree(tree, root)
            val columns = arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME, Docs.Document.COLUMN_MIME_TYPE)
            var found: Uri? = null
            checkNotNull(cr.query(children, columns, null, null, null)).use { cursor ->
                while (cursor.moveToNext()) {
                    if (cursor.getString(1) != display) continue
                    check(found == null && cursor.getString(2) == Docs.Document.MIME_TYPE_DIR)
                    found = Docs.buildDocumentUriUsingTree(tree, cursor.getString(0))
                }
            }
            return found
        }
        find()?.let { return it }
        val created = checkNotNull(Docs.createDocument(cr, Docs.buildDocumentUriUsingTree(tree,root),
            Docs.Document.MIME_TYPE_DIR, display))
        return checkNotNull(find()).also { check(Docs.getDocumentId(it) == Docs.getDocumentId(created)) }
    }

    internal fun persistentGrant(c: Context, tree: Uri) = c.contentResolver.persistedUriPermissions.any {
        it.uri == tree && it.isReadPermission && it.isWritePermission
    }

    internal fun request(c: Context, immediate: Boolean, unmetered: Boolean, generation: String): JobInfo {
        val spec = JobInfo.Builder(if (immediate) NOW else DAILY, ComponentName(c, AutomaticBackupService::class.java))
            .setRequiresStorageNotLow(true)
            .setExtras(PersistableBundle().apply { putString(GENERATION, generation) })
        if (unmetered) spec.setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
        if (immediate) spec.setMinimumLatency(0L)
        else spec.setRequiresCharging(true).setPeriodic(DAY).setPersisted(true)
        return spec.build()
    }

    suspend fun enable(c: Context, tree: Uri, unmetered: Boolean) = withContext(Dispatchers.IO) {
        require(tree.scheme == "content" && Docs.isTreeUri(tree))
        c.contentResolver.takePersistableUriPermission(tree,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        check(persistentGrant(c,tree))
        val destination = folder(c,tree)
        ensureActive()
        val token = UUID.randomUUID().toString()
        val schedule = request(c,false,unmetered,token)
        val jobs = scheduler(c)
        check(jobs.schedule(schedule) == JobScheduler.RESULT_SUCCESS)
        jobs.cancel(NOW)
        check(settings(c).edit().putString(GENERATION,token).putString("folder", destination.toString())
            .putString("tree",tree.toString()).putBoolean("unmetered",unmetered)
            .putString("status","충전 중 자동 백업을 기다립니다.").remove("last").remove("rotated").commit())
    }

    fun disable(c: Context) {
        settings(c).edit().remove(GENERATION).remove("tree").remove("folder").remove("status").remove("last").apply()
        scheduler(c).apply { cancel(DAILY); cancel(NOW) }
        // Never revoke a grant used by previous backup receipts or erase their external files.
    }

    fun now(c: Context) {
        val prefs = settings(c)
        val token = checkNotNull(prefs.getString(GENERATION,null))
        check(scheduler(c).schedule(request(c,true,prefs.getBoolean("unmetered",false),token)) == JobScheduler.RESULT_SUCCESS)
        prefs.edit().putString("status","백업을 요청했습니다. 기기 상태에 따라 시작이 늦어질 수 있습니다.").apply()
    }

    enum class Outcome { COPIED, VERIFIED, UNCHANGED }

    /** A daily scan reads metadata. Once a week re-read the receipt, all parts and originals. */
    internal suspend fun copy(c: Context, root: Uri, existing: Set<String>, trip: Trip, now: Long,
        latest: suspend () -> Trip?, onProgress: (Int,Int) -> Unit): Outcome = SessionMetrics.measure(Operation.BACKUP) {
        val id = trip.id
        val receipt = BackupCatalog.matching(c,trip,root)
        val prefs = settings(c)
        val key = "audit-" + TripMediaFiles.hash(id)
        if (receipt?.manifest != null && receipt.manifest in existing) {
            val last = maxOf(receipt.writtenAt, prefs.getLong(key,0))
            if (now - last in 0L until 7 * DAY) return@measure Outcome.UNCHANGED
            if (BackupCatalog.inspect(c,trip) == BackupCheck.CURRENT) {
                check(BackupCatalog.matching(c,checkNotNull(latest()),root) == receipt)
                check(prefs.edit().putLong(key,now).commit())
                return@measure Outcome.VERIFIED
            }
        }
        check(c.cacheDir.usableSpace > 64L * 1024 * 1024)
        val manifest = FolderArchive(c,root,latest).write(trip,onProgress)
        currentCoroutineContext().ensureActive()
        check(BackupCatalog.matching(c,checkNotNull(latest()),root)?.manifest == manifest)
        check(prefs.edit().putLong(key,now).commit())
        Outcome.COPIED
    }

    suspend fun run(c: Context, extras: PersistableBundle): Boolean = serial.withLock {
        val prefs = settings(c)
        val token = extras.getString(GENERATION) ?: return@withLock false
        fun enabled() = token == prefs.getString(GENERATION,null)
        if (!enabled()) return@withLock false
        if (TravelTasks.state.value.any { it.active }) return@withLock true
        try {
            progress.value = "백업 폴더 확인 중"
            val tree = Uri.parse(checkNotNull(prefs.getString("tree",null)))
            if (!persistentGrant(c,tree)) throw SecurityException()
            val root = Uri.parse(checkNotNull(prefs.getString("folder",null)))
            suspend fun scan(folder: Uri): Boolean {
                val existing = FolderArchive(c,folder).manifestNames()
                val db = TravelerDatabase.getDatabase(c)
                val repo = TripRepositoryImpl(db)
                val excluded = TripTrash.ids(c)
                val ids = db.tripDao().getAllTripsFlow().first().map { it.id }.filterNot { it in excluded }
                var copied = 0
                var verified = 0
                var failed = 0
                for ((i,id) in ids.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    if (!enabled()) return false
                    if (TravelTasks.state.value.any { it.active }) return true
                    if (id in TripTrash.ids(c)) continue
                    val label = "자동 백업 · ${i+1}/${ids.size}"
                    progress.value = label
                    try {
                        val trip = repo.getTripById(id) ?: continue
                        when (copy(c,folder,existing,trip,System.currentTimeMillis(),
                            { if (enabled() && id !in TripTrash.ids(c)) repo.getTripById(id) else null },
                            { n,total -> progress.value = "$label · 사진·영상 $n/$total" })) {
                            Outcome.COPIED -> copied++
                            Outcome.VERIFIED -> verified++
                            Outcome.UNCHANGED -> Unit
                        }
                    } catch (e: CancellationException) { throw e }
                      catch (e: DamagedStoredPart) { throw e }
                      catch (_: Exception) { failed++ }
                }
                if (enabled()) {
                    val editor = prefs.edit()
                    val moved = if (prefs.contains("rotated")) "이전 파일 유지 · 새 복구 폴더 사용 중\n" else ""
                    val summary = moved + "저장 ${copied}개 · 정기 검사 ${verified}개"
                    if (failed == 0) editor.putLong("last",System.currentTimeMillis())
                    editor.putString("status", if (failed == 0) summary else
                        "$summary · 실패 ${failed}개\n원본 접근과 저장 공간을 확인하고 다시 요청하세요. 손상된 백업은 새 폴더를 선택하세요.").commit()
                }
                return false
            }
            try {
                return@withLock scan(root)
            } catch (_: DamagedStoredPart) {
                // Never overwrite or delete an older part. Limit automatic rotation to one
                // attempt per week in case a provider repeatedly serves truncated content.
                val now = System.currentTimeMillis()
                if (!enabled()) return@withLock false
                if (now - prefs.getLong("rotated",0) in 0L until 7 * DAY) {
                    prefs.edit().putString("status","백업 손상이 반복됩니다. 다른 저장 위치를 선택하세요.").apply()
                    return@withLock false
                }
                val recovery = folder(c,tree,fresh=true)
                currentCoroutineContext().ensureActive()
                if (!enabled()) return@withLock false
                check(prefs.edit().putString("folder",recovery.toString()).putLong("rotated",now)
                    .remove("last").putString("status","이전 파일을 유지하고 새 폴더에서 다시 백업합니다.").commit())
                return@withLock scan(recovery)
            }
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) {
            if (enabled()) prefs.edit().putString("status","백업 폴더를 열 수 없습니다. 연결과 권한을 확인한 뒤 폴더를 다시 선택하세요.").apply()
        } finally { progress.value = null }
        false
    }
}

/** JobScheduler delivers callbacks on the main thread. Never read media or the DB there. */
class AutomaticBackupService : JobService() {
    private val service = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<Int,Job>()
    override fun onStartJob(params: JobParameters): Boolean {
        val work = service.launch(start = CoroutineStart.LAZY) {
            val retry = withContext(Dispatchers.IO) { AutomaticBackup.run(applicationContext,params.extras) }
            jobs.remove(params.jobId)
            jobFinished(params,retry)
        }
        jobs[params.jobId] = work
        work.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        service.cancel()
        super.onDestroy()
    }
}
