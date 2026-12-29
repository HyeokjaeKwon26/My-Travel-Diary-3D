package com.traveler.core.tasks

import com.traveler.core.diagnostics.SessionMetrics
import com.traveler.core.diagnostics.Operation
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.traveler.MainActivity
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.media.*
import com.traveler.core.terrain.TripArchive
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.video.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

class TravelTaskService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var runner: Job? = null
    private var operation: Job? = null
    @Volatile private var activeId: String? = null
    private var lastProgress = 0L
    private var latestStartId = 0
    private var wakeLock: android.os.PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate(); TravelTasks.initialize(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("travel_work", "여행 작업", NotificationManager.IMPORTANCE_LOW))
    }
    private fun notification(message: String, progress: Float = 0f, ongoing: Boolean = true): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("showTasks", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, "travel_work").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("My Travel Diary").setContentText(message).setContentIntent(open).setOngoing(ongoing)
            .setOnlyAlertOnce(true).setAutoCancel(!ongoing).apply {
                if (ongoing) setProgress(100, (progress * 100).toInt(), progress <= 0f)
                activeId?.takeIf { ongoing }?.let { id -> addAction(android.R.drawable.ic_delete, "취소",
                    PendingIntent.getService(this@TravelTaskService, id.hashCode(), Intent(this@TravelTaskService, TravelTaskService::class.java)
                        .setAction("CANCEL").putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
            }.build()
    }
    private fun foreground(video: Boolean, text: String) {
        val type = if (video && Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (Build.VERSION.SDK_INT >= 29) startForeground(7101, notification(text), type) else startForeground(7101, notification(text))
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        if (intent?.action == "CANCEL") { if (activeId == intent.getStringExtra("id")) operation?.cancel(); if (runner?.isActive != true) stopSelfResult(startId); return START_NOT_STICKY }
        if (runner?.isActive == true) return START_NOT_STICKY
        foreground(false, "여행 작업 준비 중")
        wakeLock = getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "$packageName:travel-work").apply { acquire(6 * 60 * 60 * 1000L) }
        if (runner?.isActive != true) runner = scope.launch {
            var announce: TravelTask? = null
            while (true) {
                val task = TravelTasks.state.value.lastOrNull { it.status == "QUEUED" } ?: break
                activeId = task.id
                operation = launch {
                    try {
                        foreground(task.kind == "VIDEO", task.label)
                        TravelTasks.update(this@TravelTaskService, task.id) { it.copy(status = "RUNNING", message = task.label) }
                        lastProgress = 0L
                        val summary = withContext(Dispatchers.IO) {
                            val metric = when {
                                task.photoAnalysis -> Operation.ANALYSIS
                                task.kind == "VIDEO" -> Operation.VIDEO
                                else -> Operation.TASK
                            }
                            SessionMetrics.measure(metric) {
                                if (task.photoAnalysis) reanalyze(task)
                                else { execute(task); "완료했습니다." }
                            }
                        }
                        TravelTasks.update(this@TravelTaskService, task.id) { it.copy(status = "DONE", progress = 1f, message = summary) }
                    } catch (e: CancellationException) {
                        TravelTasks.update(this@TravelTaskService, task.id) { it.copy(status = "CANCELLED", message = if (task.photoAnalysis) "중단됨 · 여행 ${it.completed.size}/${it.trips.size}개 처리. 이어서 진행하면 저장된 사진 분석 결과를 재사용합니다."
                            else "중단했습니다. 완료된 항목은 유지됩니다. 영상은 재시작하면 처음부터 제작합니다.") }
                    } catch (e: Exception) {
                        TravelTasks.update(this@TravelTaskService, task.id) { it.copy(status = "FAILED", message = e.message ?: "작업에 실패했습니다.") }
                    }
                }
                operation?.join(); operation = null
                TravelTasks.state.value.firstOrNull { it.id == task.id && !(it.photoAnalysis && it.status=="DONE") }?.let { announce = it }
            }
            activeId = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            announce?.let { last ->
                getSystemService(NotificationManager::class.java).notify(7102,
                    notification("${last.label}: ${last.message}", ongoing = false))
            }
            wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
            stopSelfResult(latestStartId)
        }
        return START_NOT_STICKY
    }
    private fun progress(id: String, value: Float, message: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastProgress < 500 && value < 1f) return
        lastProgress = now
        TravelTasks.update(this, id) { it.copy(progress = value.coerceIn(0f, 1f), message = message) }
        getSystemService(NotificationManager::class.java).notify(7101, notification(message, value))
    }
    private fun done(task: TravelTask, key: String, output: String) {
        TravelTasks.update(this, task.id) { it.copy(completed = (it.completed + key).distinct(), outputs = (it.outputs + output).distinct()) }
    }
    private suspend fun reanalyze(task: TravelTask): String {
        val repo = TripRepositoryImpl(TravelerDatabase.getDatabase(this))
        if (task.options["ranking"]=="true") {
            val id=task.trips.single()
            check(id !in TripTrash.ids(this))
            val trip=checkNotNull(repo.getTripById(id))
            val store=tripMemoryStore(this,id)
            val before=store.snapshot(id)
            val after=store.preparePass(trip,true,null,rankingOnly=true).memorySnapshot
            val changed=after?.selections.orEmpty().count { (name,picks) ->
                before?.selections?.get(name)?.map { it.mediaId } != picks.map { it.mediaId }
            }
            TravelTasks.update(this,task.id) { it.copy(completed=listOf(id)) }
            return if(changed==0) "추천 사진과 순서가 같습니다." else "영상 길이 ${changed}종의 추천을 바꿨습니다. 직전 구성으로 되돌릴 수 있습니다."
        }
        return libraryReanalysis(this, installedOnly = task.kind == INITIAL_CURATE || task.options["local"]=="true",
            precision = task.options["precision"] == "true", weights=task.workSizes, sightsOnly=task.options["sights"]=="true") { repo.getTripById(it) }.run(
            task.trips, task.completed, task.analysis ?: AnalysisTotals(),
            progress = { ratio, text -> progress(task.id, ratio, text) },
            checkpoint = { id, totals ->
                TravelTasks.update(this, task.id) { it.copy(completed = it.completed + id, analysis = totals) }
            }
        )
    }
    private suspend fun execute(task: TravelTask) {
        val repo = TripRepositoryImpl(TravelerDatabase.getDatabase(this))
        when (task.kind) {
            "PARTS_RESTORE" -> {
                val name=task.options.getValue("book")
                val restored=FolderArchive(this,Uri.parse(task.destination)).restore(name,task.operationId) { n,total ->
                    progress(task.id,n.toFloat()/maxOf(1,total),"분할 복원 · $n/$total")
                }
                withContext(NonCancellable) { BackupCatalog.markCopy(this@TravelTaskService, restored); done(task,name,"trip:$restored") }
            }
            "OFFLINE" -> {
                val id=task.trips.single()
                val trip=repo.getTripById(id) ?: error("여행을 찾을 수 없습니다.")
                com.traveler.feature.trip.OfflineKit.prepare(this,trip) { n,msg -> progress(task.id,n,msg) }
                done(task,id,"trip:"+id)
            }
            "KEEP", "BACKUP", "PARTS", "VERIFY" -> task.trips.forEachIndexed { index, id ->
                if (id !in task.completed) {
                    val trip = repo.getTripById(id) ?: error("여행을 찾을 수 없습니다.")
                    val report: (Int, Int) -> Unit = { n, total -> progress(task.id, (index + n.toFloat() / total.coerceAtLeast(1)) / task.trips.size, "${trip.title} · $n / $total") }
                    val output = when (task.kind) {
                        "PARTS" -> {
                            FolderArchive(this,Uri.parse(task.destination)).write(trip,report)
                            "trip:$id"
                        }
                        "KEEP" -> { TripMediaFiles.keep(this, trip, report); "trip:$id" }
                        "VERIFY" -> { val result = MediaMigration.inspect(this, trip, report); check(result.missing.isEmpty()) { "${trip.title}: 읽을 수 없는 파일 ${result.missing.size}개" }; "trip:$id" }
                        else -> BackupCatalog.exportToFolder(this, trip, Uri.parse(task.destination), report).toString()
                    }
                    done(task, id, output)
                }
            }
            "RESTORE" -> task.uris.forEachIndexed { index, value ->
                if (value !in task.completed) {
                    progress(task.id, index.toFloat() / task.uris.size, "백업 확인 · ${index + 1} / ${task.uris.size}")
                    val preview = BackupCatalog.preview(this, Uri.parse(value), repo.getAllTrips().first())
                    val expected = task.options[value]
                    check(expected == null || expected == preview.digest) { "선택 후 백업 파일이 바뀌었습니다. 다시 선택하세요." }
                    val recorded = BackupCatalog.recordedImport(this, preview.digest)?.takeIf { repo.getTripById(it) != null }
                    val id = if (recorded != null && task.options["allowDuplicate"] != "true") recorded else TripArchive.restoreChecked(
                        this, Uri.parse(value), java.util.UUID.nameUUIDFromBytes("${task.operationId}:$value".toByteArray()).toString(),
                        preview.digest
                    ) {
                        progress(task.id, index.toFloat() / task.uris.size, "${preview.title} · 미디어 $it 개 복원")
                    }
                    withContext(NonCancellable) { BackupCatalog.recordImport(this@TravelTaskService, preview.digest, id); done(task, value, "trip:$id") }
                    getSharedPreferences("migration", 0).edit().putString("pendingTrip", id).apply()
                }
            }
            "ADD_MEDIA" -> {
                MediaLibraryEditor.add(this, task.trips.single(), task.uris.map(Uri::parse), task.options["day"], task.options["visit"]) { n, count ->
                    progress(task.id, n.toFloat() / count.coerceAtLeast(1), "사진 추가 · $n / $count")
                }
                done(task, task.trips.single(), "trip:${task.trips.single()}")
            }
            "EXHIBITION" -> {
                val id = task.trips.first()
                if (id in task.completed) return
                val cacheId = java.util.UUID.fromString(task.options.getValue("preview"))
                val preview = File(cacheDir, "exports/exhibitions/$cacheId/여행-사진전.html")
                check(preview.isFile) { "미리보기 보관 기간이 끝났습니다. 사진전을 다시 열어 저장하세요." }
                currentCoroutineContext().ensureActive()
                contentResolver.openOutputStream(Uri.parse(task.destination), "wt")?.use { output ->
                    preview.inputStream().use { input ->
                        val buffer = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            total += count
                            progress(task.id, total.toFloat() / preview.length().coerceAtLeast(1L), "사진전 저장 중")
                        }
                    }
                } ?: error("선택한 위치에 사진전을 쓸 수 없습니다.")
                withContext(NonCancellable) { done(task, id, task.destination) }
            }
            "PHOTO_BOOK" -> {
                val id = task.trips.single()
                if (id in task.completed) return
                val trip = repo.getTripById(id) ?: error("여행을 찾을 수 없습니다.")
                val prepared = tripMemoryStore(this, id).prepare(trip)
                val book = com.traveler.feature.trip.PhotoBook.from(TripMediaFiles.resolve(this, prepared).displayRoute())
                val byKey = book.chapters.associateBy { it.key }
                val chapters = task.options.getValue("chapters").split(',').map {
                    byKey[it] ?: error("일지가 변경되었습니다. 저장할 장을 다시 선택하세요.")
                }
                com.traveler.feature.trip.PhotoBookPdf.write(this, book, chapters, task.options["places"] == "true",
                    Uri.parse(task.destination), writing = task.options["writing"] != "false", route = task.options["route"] == "true") { n, count ->
                    progress(task.id, n.toFloat() / count, "사진책 제작 · $n / $count")
                }
                withContext(NonCancellable) { done(task, id, task.destination) }
            }
            "VIDEO" -> {
                val trip = repo.getTripById(task.trips.single()) ?: error("여행을 찾을 수 없습니다.")
                val prepared = tripMemoryStore(this, trip.id).prepare(trip)
                val resolved = TripMediaFiles.resolve(this, prepared).displayRoute()
                val profile = StoryDurationProfile.valueOf(task.options.getValue("profile"))
                val source = movieModel(resolved)
                val edit = task.options["filmEdit"]?.let { FilmEdit.decode(it) }
                val model = if (edit == null) source else source.applyEdit(profile, edit)
                task.options["planSeal"]?.let { expected ->
                    val plan = planFilm(resolved, source, profile, task.options["privacy"] != "false", edit,
                        followMusic = task.options["music"] != "false" && task.options["followMusic"] == "true")
                    check(plan.signature() == expected) { "예약 후 여행이나 사진이 변경됐습니다. 미리보기를 확인하고 다시 제작하세요." }
                }
                val commit = FilmCommit(filesDir, task.operationId, trip.id, task.options) { video ->
                    val reader = android.media.MediaMetadataRetriever()
                    try {
                        reader.setDataSource(video.absolutePath)
                        reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes" &&
                            (reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) > 0
                    } finally { reader.release() }
                }
                val destination = commit.recover() ?: run {
                    val file = TravelVideoExporter.exportVideo(this, resolved, model,
                    profile, task.options["music"] != "false",
                    VideoResolution.valueOf(task.options.getValue("resolution")), task.options["privacy"] != "false",
                    mapTheme = com.traveler.feature.map.JourneyTheme.from(task.options["mapTheme"]),
                    cinematic = task.options["cinematic"] == "true",
                    aerial = task.options["aerial"] == "true",
                    followMusic = task.options["followMusic"] == "true",
                    fps = if (task.options["fps"] == "60") 60 else 30,
                    onProgress = { progress(task.id, it, "영상 제작 · ${(it * 100).toInt()}%") }) ?: error("영상을 만들지 못했습니다.")
                    currentCoroutineContext().ensureActive()
                    commit.publish(file)
                }
                com.traveler.feature.home.FinishedFilms.prefs(this).edit().putString(destination.name,trip.title).apply()
                done(task, trip.id, destination.absolutePath)
            }
            else -> error("지원하지 않는 작업입니다.")
        }
    }
    override fun onTimeout(startId: Int, fgsType: Int) { operation?.cancel(); stopSelf() }
    override fun onDestroy() { scope.cancel(); wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null; super.onDestroy() }
}
