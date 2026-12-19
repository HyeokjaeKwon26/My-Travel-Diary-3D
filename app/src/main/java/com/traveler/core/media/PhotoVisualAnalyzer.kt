package com.traveler.core.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.label.ImageLabel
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

/** Group by interpreter, restore caller order, read at most one photo ahead. Results survive restarts; originals are never uploaded. */
class PhotoVisualAnalyzer(private val context: Context, private val useCache: Boolean = true, private val precision: Boolean = false) {
    internal var journal: AnalysisJournal? = null
    internal var identical = 0
        private set
    internal var reused = 0
        private set
    private val directory=File(context.cacheDir,"photo_features_v2").apply { mkdirs() }
    private val json=Json { ignoreUnknownKeys=true }
    suspend fun analyze(items: List<MediaItem>, progress: (Int,Int)->Unit = {_,_->}): List<MediaItem> =
        analyzePlanned(items, null, progress)

    internal suspend fun analyzePlanned(items: List<MediaItem>, plan: Map<String, RegionModel>?,
                                        progress: (Int,Int)->Unit): List<MediaItem> = withContext(Dispatchers.IO) {
        reused = 0
        identical = 0
        val labeler = lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }
        val detector = lazy {
            FaceDetection.getClient(FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())
        }
        val staged = useCache && !precision && PhotoTriage.splitPass(items.count { !it.isVideo },Runtime.getRuntime().availableProcessors())
        val scout = lazy {
            FaceDetection.getClient(FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
        }
        val large = if (!useCache || precision || items.size < 64) emptySet() else items.asSequence()
            .filterNot { it.isVideo }.mapNotNull { item -> if (plan != null) plan[item.id] else item.location?.let(RegionModel::suggested) }
            .groupingBy { it }.eachCount().filterValues { it >= 64 }.keys
        val vision=LandmarkVision(context, large)
        suspend fun infer(bitmap: Bitmap, initial: PhotoVisualFeatures, region: RegionModel?,
                          item: MediaItem, firstPass: Task<List<ImageLabel>>?, protect: Boolean): PhotoVisualFeatures {
            var features = initial
            // Launch independent ML Kit tasks on one immutable bitmap. Drain both even
            // when the job was cancelled before releasing the pixels or closing clients.
            currentCoroutineContext().ensureActive()
            val scene = firstPass ?: try {
                labeler.value.process(InputImage.fromBitmap(bitmap,0))
            } catch (_: Exception) { null }
            val portrait = try { (if (protect || !staged) detector else scout).value.process(InputImage.fromBitmap(bitmap,0)) }
                catch (_: Exception) { null }
            val subject = try {
                val point = item.location
                val eligible = staged && !protect && point != null &&
                    item.locationConfidence == com.traveler.core.model.LocationConfidenceLevel.GPS_EXACT
                // Keep inference overlapped on unlocated photos. A positive geographic hint wins.
                val skip = region != null && eligible && firstPass != null && runCatching {
                    val labels = firstPass.result.filter { it.confidence >= .65f }.map { it.text.lowercase() }
                    PhotoTriage.skipSight(labels, eligible, item.isRepresentative) {
                        WorldPlaces.index == null || WorldPlaces.nearby(checkNotNull(point),500.0).isNotEmpty()
                    }
                }.getOrDefault(false)
                if (skip) {
                    features = features.copy(landmarkScreened=true)
                    null
                } else region?.let { vision.recognize(it,bitmap)?.takeIf { match -> match.supported(point) } }
            } finally {
                for (task in listOfNotNull(scene, portrait)) {
                    while (!task.isComplete) {
                        try { Tasks.await(task) } catch (_: Exception) { /* retry interruptions */ }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            var labelsComputed=false
            val labels=try {
                checkNotNull(scene).result.also { labelsComputed=true }
                    .filter { it.confidence>=.65f }.sortedByDescending { it.confidence }.take(8).map { it.text.lowercase() }
            } catch(_:Exception) { emptyList() }
            currentCoroutineContext().ensureActive()
            val direct = protect || !staged
            val boxes = runCatching { portrait?.result }.getOrNull()
            if (!direct && !PhotoTriage.needsPortrait(false, labels, boxes?.size)) {
                features = features.copy(faceScreened=true)
            } else try {
                // People in scenery and low-confidence portraits still receive full scoring.
                val detailed = if (direct) checkNotNull(portrait) else detector.value.process(InputImage.fromBitmap(bitmap,0))
                while (!detailed.isComplete) {
                    try { Tasks.await(detailed) } catch (_: Exception) { /* drain before bitmap release */ }
                }
                val faces = detailed.result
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
                if (plan != null && vision.failed(region)) error("명소 모델을 실행하지 못했습니다.")
                features=features.copy(subjectCandidate=subject?.name,subjectScore=subject?.score ?: 0f,subjectModel=region.slug)
            }
            return features
        }
        val available=RegionModel.entries.filter { it.installed(context) }
        try {
            val versions = mutableMapOf<String,String>()
            val regions = items.map { item ->
                if (plan != null) plan[item.id]
                else if (item.location == null) available.singleOrNull()
                else RegionModel.suggested(checkNotNull(item.location)).takeIf { it in available }
            }
            val results = items.toMutableList()
            val candidates = BurstIndex.candidates(items.map { if (it.isVideo) null else it.timestampEpochMs })
            val bursts = BurstIndex()
            data class Frame(val bitmap: Bitmap? = null, val cached: File? = null,
                             val burstKey: String? = null, val saved: PhotoVisualFeatures? = null,
                             val firstPass: Task<List<ImageLabel>>? = null,
                             val sample: IntArray? = null, val prepared: PhotoVisualFeatures? = null)
            fun read(original: Int): Frame {
                val item = items[original]
                if (item.isVideo) return Frame()
                val region = regions[original]
                val stamp = generation(Uri.parse(item.contentUriString), versions)
                fun cacheFile(identity: String, legacy: Boolean = false): File {
                    val prefix = if (legacy) "pixels4|$identity|" else "pixels9|$identity|${item.isRepresentative}|"
                    val key = TripMediaFiles.hash(prefix +
                        region?.sha+"|"+item.location?.latitude+"|"+item.location?.longitude)
                    return File(directory, "$key.json")
                }
                fun hit(file: File): PhotoVisualFeatures? {
                    if (!useCache) return null
                    val stored = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
                    val entry = stored ?: journal?.find(file.nameWithoutExtension) ?: return null
                    val value = runCatching { json.decodeFromString<PhotoVisualFeatures>(entry) }.getOrNull()
                        ?: return null
                    return value.takeIf { PhotoTriage.reusable(it,region?.slug,precision || item.isRepresentative) }
                }
                val stamped = stamp?.let { cacheFile(it) }
                if (stamp != null && stamped != null) {
                    (hit(stamped) ?: hit(cacheFile(stamp,true)))?.let { return Frame(saved=it) }
                }
                val bitmap = MediaBitmapDecoder.analysisPhoto(context,item) ?: return Frame()
                var owned = true
                try {
                    val digest = if (stamped == null || candidates[original]) pixelKey(bitmap) else null
                    val cached = stamped ?: cacheFile(checkNotNull(digest))
                    if (stamped == null) (hit(cached) ?: hit(cacheFile(checkNotNull(digest),true)))?.let {
                        return Frame(saved=it)
                    }
                    val burstKey = digest?.let { "$it|${region?.slug}|${item.location?.latitude}|${item.location?.longitude}" }
                    val small=Bitmap.createScaledBitmap(bitmap,64,64,true)
                    val pixels=IntArray(64*64)
                    try { small.getPixels(pixels,0,64,0,0,64,64) } finally { if(small!==bitmap) small.recycle() }
                    // Overlap the NEXT scene scan with the current landmark model. Don't start
                    // speculative ML on a burst: the prior frame may cover it already.
                    val firstPass = if (candidates[original] || region == null || !staged ||
                        PhotoTriage.emptyFrame(pixels,item.isRepresentative)) null else try {
                        labeler.value.process(InputImage.fromBitmap(bitmap,0)).also { job ->
                            while (!job.isComplete) {
                                try { Tasks.await(job) } catch (_: Exception) { /* wait for safe hand-off */ }
                            }
                        }
                    } catch (_: Exception) { null }
                    val prepared = if (candidates[original]) null else PhotoVisualMath.extract(pixels,64,64)
                    return Frame(bitmap,cached,burstKey,firstPass=firstPass,sample=pixels,prepared=prepared)
                        .also { owned=false }
                } finally { if (owned) bitmap.recycle() }
            }
            var completed = 0
            val order = items.indices.sortedWith(compareBy<Int> { regions[it]?.ordinal ?: -1 }.thenBy { items[it].timestampEpochMs })
            analyzeWindow(order, { index ->
                try { read(index) } catch (e: CancellationException) { throw e } catch (_: Exception) { Frame() }
            }, { it.bitmap?.recycle() }) { original, frame ->
                progress(completed++,items.size)
                val item = items[original]
                if (item.isVideo) return@analyzeWindow
                val region = regions[original]
                val feature = try {
                    if (frame.saved != null) {
                        reused++
                        frame.saved
                    } else if (frame.bitmap != null) {
                        val bitmap = frame.bitmap
                        val cached = checkNotNull(frame.cached)
                        val burstKey = frame.burstKey
                        val matching = bursts.find(burstKey)?.takeIf { result ->
                            !item.isRepresentative || (result.facesComputed && !result.landmarkScreened)
                        }
                        if (matching != null) identical++
                        val features = matching ?: run {
                            val pixels=checkNotNull(frame.sample)
                            var features=frame.prepared ?: PhotoVisualMath.extract(pixels,64,64)
                            if (useCache && !precision && PhotoTriage.emptyFrame(pixels,item.isRepresentative)) {
                                features = features.copy(emptyFrame=true, subjectModel=region?.slug)
                            } else {
                                val protect = item.isRepresentative ||
                                    (candidates[original] && bursts.sensitiveNeighbor(features))
                                features = infer(bitmap, features, region, item, frame.firstPass, protect)
                            }
                            bursts.remember(burstKey, features)
                            features
                        }
                        val temp=File.createTempFile("feature-",".tmp",directory)
                        try {
                            val data = json.encodeToString(features)
                            journal?.record(cached.nameWithoutExtension,data)
                            temp.writeText(data)
                            java.nio.file.Files.move(temp.toPath(),cached.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        } finally { temp.delete() }
                        features
                    } else null
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { null }
                results[original] = item.copy(visualFeatures=feature)
            }
            results.also {
                currentCoroutineContext().ensureActive()
                progress(items.size,items.size)
                val files = directory.listFiles { _, name -> name.endsWith(".json") }.orEmpty()
                if (files.size > 20_000) files.sortedByDescending { it.lastModified() }.drop(18_000).forEach { it.delete() }
            }
        } finally {
            vision.close()
            if (scout.isInitialized()) scout.value.close()
            if (detector.isInitialized()) detector.value.close()
            if (labeler.isInitialized()) labeler.value.close()
        }
    }

    // A scoped MediaStore generation is invalidated even by edits within the same second.
    // Unversioned providers are validated against the actual model input.
    private fun generation(uri: Uri, versions: MutableMap<String,String>): String? {
        if (android.os.Build.VERSION.SDK_INT >= 27 && uri.authority == context.packageName+".fileprovider") {
            // Only trust this app's private files. A failed open must fall through to a real read.
            return runCatching {
                context.contentResolver.openFileDescriptor(uri,"r")?.use { fd ->
                    val stat = android.system.Os.fstat(fd.fileDescriptor)
                    if (stat.st_size<=0 || stat.st_mtim.tv_nsec==0L && stat.st_ctim.tv_nsec==0L) null
                    else listOf(uri, stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtim.tv_sec, stat.st_mtim.tv_nsec,
                        stat.st_ctim.tv_sec, stat.st_ctim.tv_nsec).joinToString("|")
                }
            }.getOrNull()
        }
        if (android.os.Build.VERSION.SDK_INT < 30 || uri.authority != MediaStore.AUTHORITY) return null
        return runCatching {
            val volume = MediaStore.getVolumeName(uri)
            val version = versions.getOrPut(volume) { MediaStore.getVersion(context, volume) }
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.GENERATION_MODIFIED,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED),null,null,null)?.use {
                if (!it.moveToFirst() || it.getLong(0) <= 0 || it.getLong(1) <= 0) null
                else "$uri|$version|"+it.getLong(0)+"|"+it.getLong(1)+"|"+it.getLong(2)
            }
        }.getOrNull()
    }

    private fun pixelKey(bitmap: Bitmap): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val pixels = IntArray(bitmap.width * 16)
        val block = java.nio.ByteBuffer.allocate(pixels.size * 4)
        val ints = block.asIntBuffer()
        for (y in 0 until bitmap.height step 16) {
            val rows = minOf(16,bitmap.height-y)
            bitmap.getPixels(pixels,0,bitmap.width,0,y,bitmap.width,rows)
            ints.rewind()
            ints.put(pixels,0,rows * bitmap.width)
            digest.update(block.array(),0,rows * bitmap.width * 4)
        }
        return "${bitmap.width}x${bitmap.height}|"+digest.digest().fastDigestHex()
    }
}
