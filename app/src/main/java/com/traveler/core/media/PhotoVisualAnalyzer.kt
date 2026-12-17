package com.traveler.core.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.traveler.core.model.MediaItem
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/** One thumbnail at a time. Results survive restarts; originals are never uploaded. */
class PhotoVisualAnalyzer(private val context: Context, private val useCache: Boolean = true) {
    private val directory=File(context.cacheDir,"photo_features_v2").apply { mkdirs() }
    private val json=Json { ignoreUnknownKeys=true }
    suspend fun analyze(items: List<MediaItem>, progress: (Int,Int)->Unit = {_,_->}): List<MediaItem> =
        analyzePlanned(items, null, progress)

    internal suspend fun analyzePlanned(items: List<MediaItem>, plan: Map<String, RegionModel>?,
                                        progress: (Int,Int)->Unit): List<MediaItem> = withContext(Dispatchers.IO) {
        val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }
        val detector = lazy {
            FaceDetection.getClient(FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())
        }
        val vision=LandmarkVision(context)
        val available=RegionModel.entries.filter { it.installed(context) }
        var labelerUsed=false
        try {
            items.mapIndexed { index, item ->
                currentCoroutineContext().ensureActive()
                progress(index,items.size)
                if(item.isVideo) return@mapIndexed item
                val feature = try {
                    val uri=Uri.parse(item.contentUriString)
                    val region=if (plan != null) plan[item.id]
                        else if (item.location==null) available.singleOrNull()
                        else RegionModel.suggested(item.location).takeIf { it in available }
                    val key=fingerprint(uri,item) + (region?.sha?.take(10) ?: "")
                    val cached=File(directory,"$key.json")
                    if(useCache && cached.isFile) runCatching { json.decodeFromString<PhotoVisualFeatures>(cached.readText()) }.getOrNull()
                        ?.takeIf { it.labelsComputed && it.facesComputed }?.let { return@mapIndexed item.copy(visualFeatures=it) }
                    val bitmap=MediaBitmapDecoder.decode(context,item,512,512) ?: return@mapIndexed item
                    try {
                        val small=Bitmap.createScaledBitmap(bitmap,64,64,true)
                        val pixels=IntArray(64*64);small.getPixels(pixels,0,64,0,0,64,64)
                        if(small!==bitmap) small.recycle()
                        var features=PhotoVisualMath.extract(pixels,64,64)
                        var labelsComputed=false
                        val labels=try {
                            labelerUsed=true
                            // Wait for this one inference before recycling its input, also on cancellation.
                            Tasks.await(labeler.process(InputImage.fromBitmap(bitmap,0))).also { labelsComputed=true }
                                .filter { it.confidence>=.65f }.sortedByDescending { it.confidence }.take(8).map { it.text.lowercase() }
                        } catch(_:Exception) { emptyList() }
                        currentCoroutineContext().ensureActive()
                        try {
                            val faces = Tasks.await(detector.value.process(InputImage.fromBitmap(bitmap, 0)))
                                .filter { it.boundingBox.width() >= bitmap.width * .12f }
                            val scores = faces.filter { kotlin.math.abs(it.headEulerAngleY) <= 18f }.map { face ->
                                val visible = listOf(FaceLandmark.LEFT_EYE, FaceLandmark.RIGHT_EYE, FaceLandmark.NOSE_BASE)
                                    .count { face.getLandmark(it) != null }
                                PhotoVisualMath.portraitScore(face.smilingProbability, face.leftEyeOpenProbability,
                                    face.rightEyeOpenProbability, visible)
                            }
                            features = features.copy(faceCount=faces.size, facesComputed=true,
                                portraitBonus=if (scores.isEmpty()) 0 else scores.average().toInt())
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { /* Keep labels and optical scores if detection is unavailable. */ }
                        val category=when {
                            features.faceCount > 0 -> "people"
                            labels.any { it in setOf("person","people","selfie","portrait","baby","child") } -> "people"
                            labels.any { it in setOf("food","cuisine","meal","drink","dessert") } -> "food"
                            labels.any { it in setOf("sport","sports","vehicle","boat","bicycle","car","adventure") } -> "activity"
                            labels.any { it in setOf("building","architecture","tower","temple","city") } -> "places"
                            labels.any { it in setOf("landscape","mountain","sky","water","beach","forest","nature","plant") } -> "scenery"
                            else -> "other"
                        }
                        features=features.copy(category=category,labels=labels,labelsComputed=labelsComputed)
                        if (region != null) {
                            val subject=vision.recognize(region,bitmap)?.takeIf { it.supported(item.location) }
                            if (plan != null && vision.failed(region)) error("명소 모델을 실행하지 못했습니다.")
                            features=features.copy(subjectCandidate=subject?.name,subjectScore=subject?.score ?: 0f,subjectModel=region.slug)
                        }
                        val temp=File.createTempFile(key,".tmp",directory)
                        try { temp.writeText(json.encodeToString(features)); java.nio.file.Files.move(temp.toPath(),cached.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
                        finally { temp.delete() }
                        features
                    } finally { bitmap.recycle() }
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { null }
                item.copy(visualFeatures=feature)
            }.also {
                currentCoroutineContext().ensureActive()
                progress(items.size,items.size)
                // Small descriptors only; bound cache independently of media library size.
                val files=directory.listFiles().orEmpty().sortedByDescending { it.lastModified() }
                files.drop(20_000).forEach { it.delete() }
            }
        } finally {
            vision.close()
            if (detector.isInitialized()) detector.value.close()
            if (labelerUsed) labeler.close()
        }
    }

    private fun fingerprint(uri: Uri, item: MediaItem): String {
        val evidence=runCatching {
            context.contentResolver.query(uri,arrayOf(MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.DATE_MODIFIED),null,null,null)?.use {
                if(it.moveToFirst()) "${it.getLong(0)}:${it.getLong(1)}" else ""
            }
        }.getOrNull().orEmpty()
        return MessageDigest.getInstance("SHA-256").digest("v3:$uri:$evidence:${item.timestampEpochMs}:${item.location?.latitude}:${item.location?.longitude}".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
