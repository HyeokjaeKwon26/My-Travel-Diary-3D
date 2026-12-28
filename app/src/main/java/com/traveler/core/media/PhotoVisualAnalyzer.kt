package com.traveler.core.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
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

/** Group by interpreter, restore caller order, read at most two photos ahead. Results survive restarts; originals are never uploaded. */
class PhotoVisualAnalyzer(private val context: Context, private val useCache: Boolean = true, private val precision: Boolean = false) {
    internal var journal: AnalysisJournal? = null
    internal var identical = 0
        private set
    internal var reused = 0
        private set
    internal var previous: Map<String,SavedPhotoFeatures> = emptyMap()
    internal val imageKeys = java.util.concurrent.ConcurrentHashMap<String,String>()
    internal val inferenceKeys = HashMap<String,String>()
    internal var sightOnly = 0
    internal var restored = 0
    internal var onlyLandmarks=false
    private val directory=File(context.cacheDir,"photo_features_v2").apply { mkdirs() }
    private val json=Json { ignoreUnknownKeys=true }
    suspend fun analyze(items: List<MediaItem>, progress: (Int,Int)->Unit = {_,_->}): List<MediaItem> =
        analyzePlanned(items, null, progress)

    internal suspend fun analyzePlanned(items: List<MediaItem>, plan: Map<String, RegionModel>?,
                                        progress: (Int,Int)->Unit): List<MediaItem> = withContext(Dispatchers.IO) {
        reused = 0
        identical = 0
        sightOnly = 0
        restored = 0
        imageKeys.clear()
        inferenceKeys.clear()
        val labeler = lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }
        val detector = lazy {
            FaceDetection.getClient(FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build())
        }
        val policy = FramePolicy.device(context,items.size)
        val staged = useCache && !precision && PhotoTriage.splitPass(items.count { !it.isVideo },Runtime.getRuntime().availableProcessors())
        val scout = lazy {
            FaceDetection.getClient(FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
        }
        val large = if (!useCache || precision || items.size < 64) emptySet() else items.asSequence()
            .filterNot { it.isVideo }.mapNotNull { item -> if (plan != null) plan[item.id] else item.location?.let(RegionModel::suggested) }
            .groupingBy { it }.eachCount().filterValues { it >= 64 }.keys
        val vision=LandmarkVision(context, large)
        // At most two buffers in flight on a normal phone, three with the extra prefetch slot.
        val packer by lazy { LandmarkPixels() }
        val buffers = java.util.concurrent.ArrayBlockingQueue<java.nio.ByteBuffer>(3)
        fun pack(bitmap: Bitmap) = packer.fill(bitmap,buffers.poll() ?: LandmarkPixels.buffer())
        suspend fun infer(bitmap: Bitmap, rgb:java.nio.ByteBuffer?, initial: PhotoVisualFeatures, region: RegionModel?,
                          item: MediaItem, firstPass: Task<List<ImageLabel>>?, firstFace: Task<List<Face>>?,
                          burst: Boolean, protect: Boolean): PhotoVisualFeatures {
            var features = initial
            // Launch independent ML Kit tasks on one immutable bitmap. Drain both even
            // when the job was cancelled before releasing the pixels or closing clients.
            currentCoroutineContext().ensureActive()
            val needFace = !(initial.facesComputed || (initial.faceScreened && !protect && !precision))
            check(!onlyLandmarks || (initial.labelsComputed && !needFace)) { "사진이 변경됐습니다." }
            val scene = if (initial.labelsComputed) null else firstPass ?: try {
                labeler.value.process(InputImage.fromBitmap(bitmap,0))
            } catch (_: Exception) { null }
            // A preceding frame can cause a burst to require detailed face classification.
            // In that case an early scout result never replaces the original detailed detector.
            val portrait = if (!needFace) null else firstFace?.takeUnless {
                burst && staged && protect && !item.isRepresentative
            } ?: try {
                (if (protect || !staged) detector else scout).value.process(InputImage.fromBitmap(bitmap,0))
            } catch (_: Exception) { null }
            if (initial.labelsComputed && !needFace && region!=null) sightOnly++
            val subject = try {
                val point = item.location
                val eligible = staged && !protect && point != null &&
                    item.locationConfidence == com.traveler.core.model.LocationConfidenceLevel.GPS_EXACT
                // Keep exactly the previous sight-screening eligibility. Speculative scene
                // labels on bursts must not make a previously mandatory inference optional.
                val known = initial.labels.takeIf { initial.labelsComputed } ?: if (eligible && !burst && region != null)
                    runCatching {
                        firstPass?.let { Tasks.await(it) }?.filter { it.confidence >= .65f }?.map { it.text.lowercase() }
                    }.getOrNull() else null
                val skip = region != null && eligible && known != null &&
                    PhotoTriage.skipSight(known,true,item.isRepresentative) {
                        WorldPlaces.index == null || WorldPlaces.nearby(checkNotNull(point),500.0).isNotEmpty()
                    }
                if (skip) {
                    features=features.copy(landmarkScreened=true)
                    null
                } else region?.let { vision.recognize(it,bitmap,rgb) }
            } finally {
                for (task in listOfNotNull(scene, portrait, firstFace?.takeUnless { it === portrait })) {
                    while (!task.isComplete) {
                        try { Tasks.await(task) } catch (_: Exception) { /* retry interruptions */ }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val decision = if (initial.labelsComputed) null else {
                val raw=runCatching { checkNotNull(scene).result }.getOrNull()
                val tags=raw.orEmpty().filter { it.confidence>=.65f }.sortedByDescending { it.confidence }
                    .take(8).map { it.text.lowercase() }
                SceneAnalysis.decide(raw?.size,tags,previous[item.id],imageKeys[item.id])
            }
            val labels=decision?.labels ?: initial.labels
            val labelsComputed=decision?.complete ?: initial.labelsComputed
            currentCoroutineContext().ensureActive()
            val direct = protect || !staged
            val boxes = runCatching { portrait?.result }.getOrNull()
            if (needFace) if (!direct && !PhotoTriage.needsPortrait(false, labels, boxes?.size)) {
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
                features = features.copy(faceCount=faces.size, facesComputed=true,faceScreened=false,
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
            features=features.copy(category=category,labels=labels,labelsComputed=labelsComputed,
                sceneStatus=decision?.status ?: initial.sceneStatus)
            if (region != null) {
                if (plan != null && vision.failed(region)) error("명소 모델을 실행하지 못했습니다.")
                val accepted = if(features.landmarkScreened) null else LandmarkEvidence.resolve(
                    subject, item.location, item.locationConfidence == com.traveler.core.model.LocationConfidenceLevel.GPS_EXACT, features)
                features=features.copy(subjectCandidate=accepted?.name, subjectScore=accepted?.score ?: 0f,subjectModel=region.slug,
                    regionalLabel=subject?.name, regionalScore=subject?.score ?: 0f, geographicHint=accepted!=null && accepted!=subject)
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
                             val firstFace: Task<List<Face>>? = null,
                             val sample: IntArray? = null, val prepared: PhotoVisualFeatures? = null,
                             val rgb:java.nio.ByteBuffer? = null)
            // Only the producer reads this list. A match suppresses speculative work, never
            // the actual inference unless the consumer confirms the corresponding result.
            val ahead = ArrayDeque<String>()
            val pixelHasher by lazy { AnalysisPixelHasher() }
            // A duplicate often immediately follows the original. One extra slot lets the
            // next distinct photo enter ML Kit before the current landmark inference finishes.
            val runtime = Runtime.getRuntime()
            val window = policy.forBursts(candidates.count { it }, runtime.availableProcessors(),
                runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory())
            var overlap = window != FramePolicy.SERIAL && items.size > 1
            fun read(original: Int): Frame {
                val item = items[original]
                if (item.isVideo) return Frame()
                val region = regions[original]
                val stamp = generation(Uri.parse(item.contentUriString), versions)
                val strict = precision || item.isRepresentative
                var base: PhotoVisualFeatures? = null
                var cached: File? = null
                fun find(identity:String): PhotoVisualFeatures? {
                    val imageKey=TripMediaFiles.hash("input9|$identity")
                    val location="${item.location?.latitude}|${item.location?.longitude}"
                    val inferenceKey=sightKey(region,item)
                    imageKeys[item.id]=imageKey
                    inferenceKeys[item.id]=inferenceKey
                    val prefix="pixels9|$identity|${item.isRepresentative}|"
                    fun file(key:String)=File(directory,TripMediaFiles.hash(key)+".json")
                    val full=file(if(region==null) prefix+"null|$location" else "$prefix$inferenceKey")
                    cached=full
                    if(!useCache) return null
                    val prior=previous[item.id]?.takeIf { it.imageKey==imageKey }
                    val value=prior?.features
                    if(value!=null && prior.inferenceKey==inferenceKey &&
                        PhotoTriage.reusable(value,region?.slug,strict)) {
                        restored++
                        return value
                    }
                    fun get(path:File):PhotoVisualFeatures? {
                        val text=if(path.isFile) runCatching { path.readText() }.getOrNull() else null
                        val raw=text ?: journal?.find(path.nameWithoutExtension) ?: return null
                        return runCatching { json.decodeFromString<PhotoVisualFeatures>(raw) }.getOrNull()
                    }
                    if(value!=null && region!=null && prior.inferenceKey?.startsWith(region.sha+":")==true &&
                        !value.landmarkScreened && !value.emptyFrame && PhotoTriage.reusable(value,region.slug,strict)) {
                        val raw=value.regionalLabel?.let { Recognition(it,value.regionalScore) }
                        val accepted=LandmarkEvidence.resolve(raw,item.location,
                            item.locationConfidence==com.traveler.core.model.LocationConfidenceLevel.GPS_EXACT,value)
                        restored++
                        return value.copy(subjectCandidate=accepted?.name,subjectScore=accepted?.score ?: 0f,
                            geographicHint=accepted!=null && accepted!=raw)
                    }
                    val exact=get(full)
                    if(exact!=null && PhotoTriage.reusable(exact,region?.slug,strict)) return exact
                    // Upgrade 8.x/9.0 without assuming that a model result is valid for a new place.
                    val old=value ?: exact ?: if(region==null)
                        get(file("pixels4|$identity|null|$location"))
                    else get(file(prefix+"null|$location")) ?: get(file(prefix+region.sha+"|$location"))
                    base=old?.takeIf { !it.emptyFrame && (it.labelsComputed || it.facesComputed) }
                        ?.copy(subjectCandidate=null,subjectScore=0f,subjectModel=null,landmarkScreened=false,regionalLabel=null,regionalScore=0f,geographicHint=false)
                    if(region==null && base?.let { PhotoTriage.reusable(it,null,strict) }==true) return base
                    return null
                }
                if(stamp!=null) find(stamp)?.let { return Frame(saved=it) }
                if (onlyLandmarks && (stamp==null || base==null || region==null ||
                    !PhotoTriage.reusable(checkNotNull(base),null,item.isRepresentative))) return Frame()
                val bitmap = MediaBitmapDecoder.analysisPhoto(context,item) ?: return Frame()
                var owned = true
                try {
                    val digest = if (stamp == null || candidates[original]) pixelHasher.key(bitmap) else null
                    if(stamp==null) find(checkNotNull(digest))?.let { return Frame(saved=it) }
                    val burstKey = digest?.let { "$it|${inferenceKeys[item.id]}" }
                    val repeated = burstKey!=null && burstKey in ahead
                    if (burstKey!=null && !repeated) {
                        if (ahead.size==16) ahead.removeFirst()
                        ahead.addLast(burstKey)
                    }
                    if(base!=null) return Frame(bitmap,cached,burstKey,prepared=base,
                        rgb=if(region!=null && !repeated) pack(bitmap) else null).also { owned=false }
                    val small=Bitmap.createScaledBitmap(bitmap,64,64,true)
                    val pixels=IntArray(64*64)
                    try { small.getPixels(pixels,0,64,0,0,64,64) } finally { if(small!==bitmap) small.recycle() }
                    val prepare = !repeated && !PhotoTriage.emptyFrame(pixels,item.isRepresentative)
                    val prepared = if (prepare) PhotoVisualMath.extract(pixels,64,64) else null
                    val rgb = if (prepare && region!=null) pack(bitmap) else null
                    // Start work only after all fallible bitmap transforms. A frame now owns
                    // its tasks until consume or cancellation, so the producer never waits.
                    val labelEarly = prepare && (overlap || region != null && staged && !candidates[original])
                    val firstPass = if (!labelEarly) null else try {
                        labeler.value.process(InputImage.fromBitmap(bitmap,0))
                    } catch (_: Exception) { null }
                    val firstFace = if (!prepare || !overlap) null else try {
                        (if (item.isRepresentative || !staged) detector else scout).value
                            .process(InputImage.fromBitmap(bitmap,0))
                    } catch (_: Exception) { null }
                    return Frame(bitmap,cached,burstKey,firstPass=firstPass,firstFace=firstFace,
                        sample=pixels,prepared=prepared,rgb=rgb).also { owned=false }
                } finally { if (owned) bitmap.recycle() }
            }
            var completed = 0
            val order = items.indices.sortedWith(compareBy<Int> { regions[it]?.ordinal ?: -1 }.thenBy { items[it].timestampEpochMs })
            val abandoned = java.util.concurrent.ConcurrentLinkedQueue<Frame>()
            fun release(frame: Frame) {
                frame.bitmap?.recycle()
                frame.rgb?.let { buffers.offer(it) }
            }
            fun releaseAfterTasks(frame: Frame) {
                // A channel's undelivered callback can run on the cancelling UI thread.
                // Never block that thread or recycle a bitmap while ML Kit still owns it.
                if (frame.firstPass?.isComplete == false || frame.firstFace?.isComplete == false)
                    abandoned.offer(frame)
                else release(frame)
            }
            fun drain() {
                while (true) {
                    val frame = abandoned.poll() ?: return
                    for (task in listOfNotNull(frame.firstPass, frame.firstFace)) while (!task.isComplete) {
                        try { Tasks.await(task) } catch (_: Exception) { /* retry interruptions */ }
                    }
                    release(frame)
                }
            }
            // Keep the crash journal synchronous. Overlap only the replaceable disk cache
            // with inference. The worker never receives bitmaps or touches the result list.
            data class Write(val index: Int, val file: File, val data: String)
            fun save(write: Write) {
                val temp = File.createTempFile("feature-", ".tmp", directory)
                try {
                    temp.writeText(write.data)
                    java.nio.file.Files.move(temp.toPath(),write.file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } finally { temp.delete() }
            }
            val failed = mutableListOf<Int>()
            val queue = if (overlap) kotlinx.coroutines.channels.Channel<Write>(2) else null
            val writer = queue?.let { channel ->
                launch(start = CoroutineStart.UNDISPATCHED) {
                    withContext(NonCancellable) {
                        for (write in channel) try { save(write) }
                        catch (_: Exception) { failed.add(write.index) }
                    }
                }
            }
            try {
                adaptiveAnalysis(order, { index ->
                    try { read(index) } catch (e: CancellationException) { throw e } catch (_: Exception) { Frame() }
                }, ::releaseAfterTasks, window,
                    sample={ FramePolicy.device(context,items.size) },
                    activate={ overlap=it!=FramePolicy.SERIAL && items.size>1 }) { original, frame ->
                    drain()
                    progress(completed++,items.size)
                    val item = items[original]
                    if (item.isVideo) return@adaptiveAnalysis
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
                                val pixels=frame.sample
                                var features=frame.prepared ?: PhotoVisualMath.extract(checkNotNull(pixels),64,64)
                                if (useCache && !precision && pixels!=null && PhotoTriage.emptyFrame(pixels,item.isRepresentative)) {
                                    features = features.copy(emptyFrame=true, subjectModel=region?.slug)
                                } else {
                                    val protect = item.isRepresentative ||
                                        (candidates[original] && bursts.sensitiveNeighbor(features))
                                    features = infer(bitmap, frame.rgb, features, region, item, frame.firstPass,
                                        frame.firstFace, candidates[original], protect)
                                }
                                if (features.labelsComputed || features.emptyFrame) bursts.remember(burstKey, features)
                                features
                            }
                            if (features.labelsComputed || features.emptyFrame) {
                            val data = json.encodeToString(features)
                            journal?.record(cached.nameWithoutExtension,data)
                            val write = Write(original, cached, data)
                            if (queue == null) save(write) else queue.send(write)
                            }
                            features
                        } else null
                    } catch(e:CancellationException) { throw e }
                    catch(_:Exception) { null }
                    results[original] = item.copy(visualFeatures=feature)
                }
            } finally {
                // analyzeWindow has joined its producer. No more frames can be enqueued.
                queue?.close()
                drain()
                if (writer != null) withContext(NonCancellable) { writer.join() }
            }
            for (i in failed) results[i] = items[i].copy(visualFeatures = null)
            results.also {
                currentCoroutineContext().ensureActive()
                progress(items.size,items.size)
                val files = directory.listFiles { _, name -> name.endsWith(".json") }.orEmpty()
                if (files.size > 20_000) files.map { it to it.lastModified() }
                    .sortedByDescending { it.second }.drop(18_000).forEach { it.first.delete() }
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
    internal fun generation(uri: Uri, versions: MutableMap<String,String>): String? {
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

}

/** Per-producer scratch. Preserve the exact big-endian ARGB digest and dimensions. */
internal class AnalysisPixelHasher {
    private val digest = MessageDigest.getInstance("SHA-256")
    private val pixels = IntArray(512 * 64)
    private val block = java.nio.ByteBuffer.allocate(pixels.size * 4)
    private val ints = block.asIntBuffer()

    fun key(bitmap: Bitmap): String {
        digest.reset()
        val stride = pixels.size / bitmap.width
        for (y in 0 until bitmap.height step stride) {
            val rows = minOf(stride,bitmap.height-y)
            bitmap.getPixels(pixels,0,bitmap.width,0,y,bitmap.width,rows)
            ints.rewind()
            ints.put(pixels,0,rows * bitmap.width)
            digest.update(block.array(),0,rows * bitmap.width * 4)
        }
        return "${bitmap.width}x${bitmap.height}|"+digest.digest().fastDigestHex()
    }
}
