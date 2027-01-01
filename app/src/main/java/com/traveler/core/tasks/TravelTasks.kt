package com.traveler.core.tasks

import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

internal const val REANALYZE = "REANALYZE"
internal const val SINGLE_ANALYSIS = "SINGLE_ANALYSIS"
internal const val INITIAL_CURATE = "INITIAL_CURATE"
internal val TravelTask.photoAnalysis get() = kind == REANALYZE || kind == SINGLE_ANALYSIS || kind == INITIAL_CURATE
internal fun TravelTask.blocksAnalysis(next: TravelTask) = active && photoAnalysis &&
    (kind != INITIAL_CURATE && next.kind != INITIAL_CURATE || trips.any { it in next.trips })

@Serializable
data class TravelTask(val id: String = UUID.randomUUID().toString(), val kind: String, val label: String,
    val trips: List<String> = emptyList(), val uris: List<String> = emptyList(), val destination: String = "",
    val options: Map<String, String> = emptyMap(), val status: String = "QUEUED", val progress: Float = 0f,
    val message: String = "대기 중", val completed: List<String> = emptyList(), val outputs: List<String> = emptyList(),
    val created: Long = System.currentTimeMillis(), val operationId: String = id,
    val analysis: com.traveler.core.media.AnalysisTotals? = null, val workSizes: Map<String,Int> = emptyMap()) {
    val active get() = status in setOf("QUEUED", "RUNNING")
}

// A retry must not silently publish a full route requested as a redacted movie on an older build.
internal val TravelTask.legacyProtectedMovie get() = kind == "VIDEO" && options["privacy"] == "true"

internal val TravelTask.finishedAnalysis get() = kind == REANALYZE && status == "DONE"
internal fun showAnalysisPrompt(last: TravelTask?, completed: Boolean) =
    if (last == null) !completed else !last.finishedAnalysis

/** Durable user-started work. Process death requires an explicit retry, never a silent duplicate import. */
object TravelTasks {
    // The home prompt is for the initial backfill only. History is capped at 30 jobs.
    private fun flags(c: Context) = c.getSharedPreferences("library_analysis", Context.MODE_PRIVATE)
    internal fun alreadyAnalyzed(c: Context) = flags(c).getBoolean("completed", false)
    private fun markComplete(c: Context) {
        if (!alreadyAnalyzed(c)) flags(c).edit().putBoolean("completed", true).apply()
    }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutable = MutableStateFlow<List<TravelTask>>(emptyList())
    val state = mutable.asStateFlow()
    private var initialized = false
    private fun file(c: Context) = AtomicFile(File(c.filesDir, "travel-tasks.json"))
    @Synchronized fun initialize(c: Context) {
        if (initialized) return
        val f = file(c)
        val loaded = try { if (f.baseFile.exists()) json.decodeFromString<List<TravelTask>>(f.readFully().toString(Charsets.UTF_8)) else emptyList() }
        catch (e: Exception) {
            // Preserve unreadable history for diagnosis; never infer completion of interrupted work.
            if (f.baseFile.isFile) f.baseFile.copyTo(File(c.filesDir, "travel-tasks-damaged-${System.currentTimeMillis()}.json"))
            listOf(TravelTask(kind = "NOTICE", label = "작업 기록 복구", status = "FAILED", message = "작업 기록을 읽지 못했습니다. 여행 데이터는 유지됩니다. 백업·복원 결과를 확인한 후 새 작업을 시작하세요."))
        }
        mutable.value = loaded.map { if (it.active) it.copy(status = "INTERRUPTED",
            message = if (it.photoAnalysis) "분석이 중단됐습니다. 이어서 진행하면 저장된 사진 분석 결과를 재사용합니다."
                else "앱 종료로 중단됐습니다. 다시 시작할 수 있습니다.") else it }
        if (loaded.any { it.finishedAnalysis }) markComplete(c) // Migrate 4.5.1.
        initialized = true
        save(c, mutable.value)
    }
    private fun save(c: Context, value: List<TravelTask>) {
        val f = file(c); val stream = f.startWrite()
        try { stream.write(json.encodeToString(value).toByteArray()); f.finishWrite(stream) }
        catch (e: Exception) { f.failWrite(stream); throw e }
    }
    @Synchronized fun update(c: Context, id: String, transform: (TravelTask) -> TravelTask) {
        val next = mutable.value.map { if (it.id == id) transform(it) else it }
        save(c, next)
        if (next.any { it.id == id && it.finishedAnalysis }) markComplete(c)
        mutable.value = next
    }
    @Synchronized fun enqueue(c: Context, task: TravelTask): String {
        initialize(c)
        require(!task.legacyProtectedMovie) {
            "이전 버전의 위치 가리기 작업입니다. 여행 일기에서 전체 경로를 확인하고 새 영상을 만들어 주세요."
        }
        if (task.photoAnalysis) {
            require(task.trips.isNotEmpty()) { "분석할 여행이 없습니다." }
            require(mutable.value.none { it.blocksAnalysis(task) }) { "이미 여행 사진을 분석 중입니다." }
        }
        if (task.kind=="OFFLINE") require(mutable.value.none { it.active && it.kind==task.kind && it.trips==task.trips }) {
            "이미 이 여행을 준비하고 있습니다."
        }
        require(mutable.value.none { it.active && it.operationId == task.operationId }) { "이미 재시작 중인 작업입니다." }
        require(mutable.value.count { it.active } < 10) { "진행 중인 작업을 마친 뒤 다시 시도하세요." }
        val next = (listOf(task) + mutable.value).let { list -> list.filter { it.active } + list.filterNot { it.active }.take(30) }.sortedByDescending { it.created }
        save(c, next); mutable.value = next
        try { ContextCompat.startForegroundService(c, Intent(c, TravelTaskService::class.java)) }
        catch (e: Exception) { update(c, task.id) { it.copy(status = "FAILED", message = "작업을 시작하지 못했습니다. 앱을 연 상태에서 다시 시도하세요.") }; throw e }
        return task.id
    }
    fun retry(c: Context, task: TravelTask) = enqueue(c, task.copy(id = UUID.randomUUID().toString(), status = "QUEUED", progress = 0f,
        message = "재시작 대기 중", created = System.currentTimeMillis()))
    @Synchronized fun cancel(c: Context, task: TravelTask) {
        val current = mutable.value.firstOrNull { it.id == task.id && it.active } ?: return
        if (current.status == "QUEUED") update(c, task.id) { it.copy(status = "CANCELLED", message = "취소했습니다.") }
        else c.startService(Intent(c, TravelTaskService::class.java).setAction("CANCEL").putExtra("id", task.id))
    }
}
