package com.traveler.feature.video

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.traveler.core.model.Trip
import com.traveler.core.model.resolvedSubtitle
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.core.media.StoryDurationProfile
import com.traveler.feature.map.story.StoryEndCard
import com.traveler.feature.map.story.StoryTitleCard
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDate

/**
 * High-level Video Export Coordinator (P1).
 *
 * Coordinates timeline compilation, offscreen frame rendering, native MP4 encoding,
 * saving to Android MediaStore, and sharing via the standard Android Sharesheet.
 *
 * Invariants:
 * 1. 100% Offline: Operates entirely locally in Airplane mode with ZERO network access.
 * 2. Privacy-Safe: Generalizes private home/street address labels in exported videos.
 * 3. Atomic Export: Partial or failed exports are immediately deleted.
 */
object TravelVideoExporter {

    private const val EXPORT_DIR_NAME = "exports"

    internal fun titleForExport(trip: Trip, generalizeHomeAddress: Boolean): Trip = if (generalizeHomeAddress) trip.copy(
            title = ExportPrivacy.title(trip.title),
            bookEdits = trip.bookEdits.copy(tripSubtitle = trip.bookEdits.tripSubtitle?.let {
                it.takeIf { text -> ExportPrivacy.title(text) == text }.orEmpty()
            })
        ) else trip

    fun getExportTempDir(context: Context): File {
        val dir = File(context.cacheDir, EXPORT_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Builds the deterministic [TravelStoryTimeline] for video export with title and end cards.
     */
    fun buildExportTimeline(
        trip: Trip,
        renderModel: TravelMapRenderModel,
        profile: StoryDurationProfile,
        followMusic: Boolean = false
    ): TravelStoryTimeline {
        val totalDays = runCatching { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(trip.startDateIso), LocalDate.parse(trip.endDateIso)).toInt() + 1 }.getOrDefault(trip.days.size).coerceAtLeast(1)
        val publicDistance=if(renderModel.omittedPlaces) renderModel.segments.sumOf{it.distanceMeters} else trip.totalDistanceMeters
        val totalDistanceKm = String.format(java.util.Locale.US, "%.1f km", publicDistance / 1000.0)
        val publicCount=if(renderModel.omittedPlaces) renderModel.photos.size else trip.totalMediaCount
        val memoriesCount = if (publicCount == 1) "1 Memory" else "$publicCount Memories"

        val titleCard = StoryTitleCard(
            title = if(renderModel.omittedPlaces) "My Travel Story" else trip.title,
            dateRangeStr = if (trip.startDateIso == trip.endDateIso) trip.startDateIso
                else "${trip.startDateIso} — ${trip.endDateIso}",
            subtitle = trip.resolvedSubtitle(includePlaces = !renderModel.omittedPlaces),
            durationSeconds = 2.0f
        )

        val endCard = StoryEndCard(
            title = if(renderModel.omittedPlaces) "My Travel Story" else trip.title,
            totalDaysStr = "$totalDays ${if (totalDays == 1) "Day" else "Days"}",
            totalDistanceStr = totalDistanceKm,
            memoriesCountStr = memoriesCount,
            durationSeconds = 2.5f
        )

        return TravelStoryTimeline.build(
            renderModel = renderModel,
            profile = profile,
            titleCard = titleCard,
            endCard = endCard,
            followMusic = followMusic
        )
    }

    /**
     * Executes video export to a temporary MP4 file in the app cache.
     */
    suspend fun exportVideo(
        context: Context,
        trip: Trip,
        renderModel: TravelMapRenderModel,
        profile: StoryDurationProfile,
        includeMusic: Boolean = true,
        resolution: VideoResolution = VideoResolution.FULL_HD,
        generalizeHomeAddress: Boolean = true,
        fps: Int = 30,
        mapTheme: com.traveler.feature.map.JourneyTheme = com.traveler.feature.map.JourneyTheme.ORIGINAL,
        cinematic: Boolean = false,
        aerial: Boolean = false,
        followMusic: Boolean = false,
        encoderRef: ((TravelVideoEncoder) -> Unit)? = null,
        onProgress: ((Float) -> Unit)? = null
    ): File? = withContext(Dispatchers.IO) {
        val safeModel = if (generalizeHomeAddress) com.traveler.feature.video.ExportPrivacy.shared(renderModel) else renderModel
        val safeTrip = titleForExport(trip, generalizeHomeAddress)
        val timeline = buildExportTimeline(safeTrip, safeModel, profile, includeMusic && followMusic)
        filmLengthWarning(timeline.totalStoryDurationSeconds)?.let { error(it) }
        if (renderModel.hasExplicitCut) {
            val expected = requireNotNull(renderModel.photoSelections).getValue(profile.name).map { it.mediaId }.toSet()
            check(timeline.photoMoments.map { it.mediaId }.toSet() == expected) {
                "선택한 사진을 모두 배치할 수 없습니다. 장면 편집에서 확인해 주세요."
            }
        }
        val terrain = com.traveler.core.terrain.JourneyTerrain.load(context,renderModel)
        val sources = timeline.photoMoments.map { it.photo }.distinctBy { it.id }
        val missing = FilmBudget.unavailable(context,sources)
        check(missing == 0) { "원본 ${missing}개를 열 수 없습니다. 사진 접근과 장면 편집을 확인해 주세요." }
        val spec = resolution.select(fps)
        val environment = if (mapTheme.styled)
            com.traveler.feature.map.environment.exportEnvironment(context,safeModel) { onProgress?.invoke(it*.02f) }
            else null
        val frozenMaps=ExportMapSnapshot.create(context, safeModel) { onProgress?.invoke(.02f+it*.01f) }
        try {
        val basemapStream = context.assets.open("basemap_world.json")
        val renderer = TravelVideoRenderer(
            context = context,
            basemapStream = basemapStream,
            renderModel = safeModel,
            timeline = timeline,
            generalizeHomeAddress = generalizeHomeAddress,
            sceneGeometry = com.traveler.feature.map.threed.SceneGeometry(safeModel, timeline, terrain),
            streetCacheDirectory = frozenMaps,
            tripStartDateIso = trip.startDateIso, mapTheme = mapTheme
        ).also { it.environment=environment; it.cinematic = cinematic; it.aerial = aerial }
        val verification = FilmVerification.from(timeline,spec.fps)
        renderer.verification = verification
        val tempDir = getExportTempDir(context)
        val sanitizedTitle = (if(safeModel.omittedPlaces) "Journey" else safeTrip.title).replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val tempFile = File(tempDir, "temp_export_${sanitizedTitle}_${System.currentTimeMillis()}.mp4")

        val encoder = TravelVideoEncoder(
            context = context,
            timeline = timeline,
            renderer = renderer
        )
        encoderRef?.invoke(encoder)

        val actualResolution = spec.resolution
        val encodeStart = android.os.SystemClock.elapsedRealtime()
        val success = encoder.encodeToMp4(
            outputFile = tempFile,
            width = actualResolution.width,
            height = actualResolution.height,
            fps = spec.fps,
            includeMusic = includeMusic,
            onProgress = { onProgress?.invoke(.03f+it*.96f) }
        )

        if (success && tempFile.exists() && tempFile.length() > 1024) {
            val actualDurationSeconds = try {
                verification.verify()
                val needsSound = includeMusic || timeline.photoMoments.any {
                    it.photo.videoClip?.let { clip -> clip.enabled && clip.originalVolume > 0f } == true
                }
                FinishedFilmAudit.verify(tempFile, actualResolution.width, actualResolution.height,
                    spec.fps, timeline.totalStoryDurationSeconds, needsSound)
            } catch (e: Exception) {
                tempFile.delete()
                throw e
            }
            FilmBudget.record(context,actualResolution,spec.fps,actualDurationSeconds,encodeStart)
            onProgress?.invoke(1f)
            tempFile
        } else {
            if (tempFile.exists()) tempFile.delete()
            null
        }
        } finally { ExportMapSnapshot.clear(frozenMaps) }
    }

    /**
     * Saves the exported MP4 video to Android MediaStore Movies folder (P1).
     */
    suspend fun saveVideoToMediaStore(
        context: Context,
        videoFile: File,
        tripTitle: String,
        startDateIso: String,
        endDateIso: String
    ): Uri? = withContext(Dispatchers.IO) {
        val sanitizedTitle = tripTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val displayName = "MyTravelDiary_${sanitizedTitle}_${startDateIso}_${endDateIso}.mp4"

        val resolver = context.contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/My Travel Diary 3D")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        var uri: Uri? = null
        try {
            uri = resolver.insert(collection, contentValues) ?: return@withContext null
            (resolver.openOutputStream(uri) ?: error("Cannot open gallery output")).use { out ->
                FileInputStream(videoFile).use { input ->
                    input.copyTo(out)
                }
                out.flush()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }

            com.traveler.feature.home.FinishedFilms.markSaved(context, videoFile)
            uri
        } catch (e: Exception) {
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    /**
     * Creates an Android Sharesheet Intent sharing the video via content:// URI (P1).
     */
    fun createShareIntent(context: Context, videoFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            videoFile
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return Intent.createChooser(shareIntent, "Share Travel Video")
    }

    /**
     * Cleans temporary export files older than 24 hours without touching MediaStore.
     */
    fun cleanOldTempVideos(context: Context) {
        try {
            val dir = getExportTempDir(context)
            val now = System.currentTimeMillis()
            dir.listFiles()?.forEach { file ->
                if (now - file.lastModified() > 86_400_000L) {
                    file.delete()
                }
            }
        } catch (_: Exception) {}
    }
}
