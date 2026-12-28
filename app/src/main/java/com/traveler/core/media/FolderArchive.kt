package com.traveler.core.media

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Documents
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.core.terrain.TripArchive
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.video.FilmDrafts
import java.io.*
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** Flat SAF folder, immutable content-addressed chunks. Manifest is written and checked last. */
@Serializable internal data class PartsBook(val version:Int=1,val manifest:PortableManifest,val pieces:Map<String,List<String>>)
private const val chunkSize=32L*1024*1024
private const val maxTotal=32L*1024*1024*1024
private val allowed=Regex("[a-f0-9]{64}")

/** 64-bit preflight before restoring files. Every part and reconstructed original are then hashed. */
internal fun PartsBook.validateForRestore() {
    val doc = this
    val meta=doc.manifest
    TripArchive.validate(meta.trip)
    val photos=meta.trip.allMedia()
    require(doc.version==1 && meta.version==2 && meta.format=="MyTravelDiaryMedia")
    require(photos.all { it.mimeType.startsWith("image/") || it.isVideo })
    require(photos.size==meta.media.size && photos.size<=TripMediaFiles.MAX_MEDIA &&
        photos.map { it.id }.toSet()==doc.pieces.keys && meta.media.map { it.id }.toSet()==doc.pieces.keys &&
        doc.pieces.size==photos.size)
    var sum=0L
    for (file in meta.media){
        require(file.bytes in 1..maxTotal && file.sha256.matches(allowed))
        sum+=file.bytes
        require(sum<=maxTotal)
        val keys=doc.pieces.getValue(file.id)
        require(keys.size.toLong()==(file.bytes+chunkSize-1)/chunkSize && keys.all { it.matches(allowed) })
    }
}

/** Exercise the actual import transformations before publishing the receipt
 * or creating staging files. This preflight has no database or disk side effects. */
internal fun PartsBook.rehearseRestore(id:String) {
    val mapped=PortableTripArchive.remap(manifest.trip,id)
    TripArchive.validate(mapped)
    val expected=manifest.media.mapTo(HashSet()) { "$id:${it.id}" }
    require(mapped.allMedia().mapTo(HashSet()) { it.id }==expected)
    com.traveler.feature.video.remapDrafts(manifest.movieDrafts,id)
}

/** Rotation applies only to a verified mismatch in a file already on disk. */
internal class DamagedStoredPart : IOException("기존 분할 백업이 손상되었습니다. 이전 파일은 유지됩니다.")
internal data class FolderCopy(val name:String,val title:String,val photos:Int,val size:Long)
internal class FolderArchive(private val c:Context,private val root:Uri,
    private val currentTrip: (suspend () -> Trip?)? = null) {
    private val cr=c.contentResolver
    // Automatic archives can live in a child directory of the persisted tree grant.
    private val folderId = if (root.pathSegments.getOrNull(2) == "document")
        Documents.getDocumentId(root) else Documents.getTreeDocumentId(root)
    private val parent=Documents.buildDocumentUriUsingTree(root,folderId)
    private val files=mutableMapOf<String,Uri>()
    private val json=Json { ignoreUnknownKeys=true }
    private val suffix=".travel-parts.json"
    private val metaLimit=32L*1024*1024
    private fun sha()=MessageDigest.getInstance("SHA-256")
    private fun MessageDigest.hex()=digest().joinToString(""){"%02x".format(it)}
    private suspend fun refresh() {
        files.clear()
        val uri=Documents.buildChildDocumentsUriUsingTree(root,folderId)
        checkNotNull(cr.query(uri,arrayOf(Documents.Document.COLUMN_DOCUMENT_ID,Documents.Document.COLUMN_DISPLAY_NAME),null,null,null)).use {
            while(it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val name=it.getString(1) ?: continue
                if (name.startsWith("mtd-")) {
                    val location = Documents.buildDocumentUriUsingTree(root,it.getString(0))
                    check(files.put(name,location)==null) { "같은 이름의 분할 백업 파일이 여럿입니다. 전용 폴더를 확인하세요." }
                }
            }
        }
    }
    suspend fun manifestNames(): Set<String> {
        refresh()
        return files.keys.filterTo(mutableSetOf()) { it.endsWith(suffix) }
    }

    private suspend fun transfer(input:InputStream,out:OutputStream?,max:Long,whole:MessageDigest?=null):Pair<Long,String> {
        var n=0L
        val hash=sha()
        val buf=ByteArray(128*1024)
        while(n<max){
            currentCoroutineContext().ensureActive()
            val len=input.read(buf,0,minOf(max-n,buf.size.toLong()).toInt())
            if(len<0) break
            hash.update(buf,0,len); whole?.update(buf,0,len);out?.write(buf,0,len)
            n+=len
        }
        return n to hash.hex()
    }
    private suspend fun readChecked(uri:Uri,limit:Long,expected:String,out:OutputStream?=null,whole:MessageDigest?=null,stored:Boolean=false):Long {
        val (bytes,digest)=checkNotNull(cr.openInputStream(uri)).use { transfer(it,out,limit+1,whole) }
        if (stored && (bytes !in 1..limit || digest!=expected)) throw DamagedStoredPart()
        check(bytes in 1..limit && digest==expected) { "분할 백업 파일이 손상됐습니다. 새 전용 폴더에 다시 백업하세요." }
        return bytes
    }
    private suspend fun store(name:String,expected:String,max:Long,source:()->InputStream) {
        val existing=files[name]
        if(existing!=null){ readChecked(existing,max,expected,stored=true);return }
        val mime = if (name.endsWith(suffix)) "application/json" else "application/octet-stream"
        val dest=checkNotNull(Documents.createDocument(cr,parent,mime,name))
        try {
            val actual=cr.query(dest,arrayOf(Documents.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null }
            check(actual==name) { "파일 이름을 그대로 유지하는 폴더를 선택하세요." }
            checkNotNull(cr.openOutputStream(dest,"wt")).use { out ->
                source().use { check(transfer(it,out,max).second==expected) }
            }
            readChecked(dest,max,expected)
            files[name]=dest
        } catch (e:Throwable) {
            runCatching { Documents.deleteDocument(cr,dest) }
            throw e
        }
    }
    suspend fun write(trip:Trip,progress:(Int,Int)->Unit):String=withContext(Dispatchers.IO) {
        TripMediaFiles.lock.withLock {
            refresh()
            val resolved=TripMediaFiles.resolve(c,trip)
            val media=resolved.allMedia()
            require(media.size<=TripMediaFiles.MAX_MEDIA)
            var total=0L
            val pieces=mutableMapOf<String,List<String>>()
            val packed=media.mapIndexed { index,photo ->
                MediaMigration.requireIdentity(c,photo)
                val chunks=mutableListOf<String>()
                val hash=sha()
                var sum=0L
                checkNotNull(TripMediaFiles.openSource(c,photo)) { "원본을 확인하세요 · ${photo.fileName}" }.use { stream ->
                    while(true) {
                        val tmp=File.createTempFile("part-",".bin",c.cacheDir)
                        try {
                            val (n,key)=tmp.outputStream().use { transfer(stream,it,chunkSize,hash) }
                            if(n==0L) break
                            total+=n;sum+=n
                            require(total<=maxTotal) { "여행당 분할 백업 한도는 32 GiB입니다." }
                            store("mtd-$key.part",key,chunkSize){tmp.inputStream()}
                            chunks+=key
                            if(n<chunkSize) break
                        } finally {tmp.delete()}
                    }
                }
                require(sum>0)
                pieces[photo.id]=chunks
                progress(index+1,media.size)
                PackedMedia(photo.id,"media/$index.bin",sum,hash.hex())
            }
            val keys=packed.associateBy { it.id }
            val portable=resolved.mapMedia { it.copy(contentUriString="content://travel-backup/"+keys.getValue(it.id).path) }
            val drafts=FilmDrafts(c,trip.id).snapshot()
            val doc=PartsBook(manifest=PortableManifest(trip=portable,media=packed,movieDrafts=drafts),pieces=pieces)
            doc.validateForRestore()
            val bytes=json.encodeToString(doc).toByteArray()
            require(bytes.size<=metaLimit)
            val key=sha().apply { update(bytes) }.hex()
            val name="mtd-$key$suffix"
            // A scheduled backup must never certify a stale snapshot after a concurrent edit.
            currentTrip?.let { load ->
                val latest = checkNotNull(load())
                check(BackupCatalog.fingerprint(latest,FilmDrafts(c,latest.id).snapshot()) ==
                    BackupCatalog.fingerprint(resolved,drafts))
            }
            store(name,key,metaLimit){bytes.inputStream()}
            currentCoroutineContext().ensureActive()
            // Re-open the provider's persisted manifest, not our in-memory object.
            book(name).rehearseRestore(UUID.randomUUID().toString())
            BackupCatalog.recordZip(c,resolved,drafts,
                BackupReceipt(root.toString(), key, System.currentTimeMillis(), packed.size, total, name), packed)
            name
        }
    }
    private suspend fun book(name:String):PartsBook {
        val digest=name.removePrefix("mtd-").removeSuffix(suffix)
        require(digest.matches(allowed) && name=="mtd-$digest$suffix")
        val buf=ByteArrayOutputStream()
        readChecked(files.getValue(name),metaLimit,digest,buf)
        val doc=json.decodeFromString<PartsBook>(buf.toString("UTF-8"))
        doc.validateForRestore()
        return doc
    }
    suspend fun list():List<FolderCopy> = withContext(Dispatchers.IO) {
        refresh()
        files.keys.filter { it.endsWith(suffix) }.mapNotNull { name ->
            try {
                val doc=book(name).manifest
                FolderCopy(name,doc.trip.title+" · "+doc.trip.startDateIso,doc.media.size,doc.media.sumOf { it.bytes })
            } catch(e:CancellationException){throw e} catch(_:Exception){null}
        }
    }
    private suspend fun checkFile(doc:PartsBook,packed:PackedMedia,output:OutputStream?) {
        val whole=sha()
        var n=0L
        for (key in doc.pieces.getValue(packed.id)) {
            val part=files["mtd-$key.part"] ?: error("백업 조각이 누락됐습니다. 같은 폴더에서 다시 백업하세요.")
            val needed=minOf(chunkSize,packed.bytes-n)
            check(readChecked(part,needed,key,output,whole)==needed)
            n+=needed
        }
        check(n==packed.bytes && whole.hex()==packed.sha256) { "백업 원본을 확인할 수 없습니다." }
    }

    suspend fun verify(name:String,progress:suspend (Int,Int)->Unit) = withContext(Dispatchers.IO) {
        refresh()
        val doc=book(name)
        doc.rehearseRestore(UUID.randomUUID().toString())
        doc.manifest.media.forEachIndexed { index,packed ->
            currentCoroutineContext().ensureActive()
            checkFile(doc,packed,null)
            progress(index+1,doc.manifest.media.size)
        }
    }

    suspend fun restore(name:String,restoreId:String,progress:(Int,Int)->Unit):String=withContext(Dispatchers.IO) {
        require(UUID.fromString(restoreId).toString()==restoreId)
        val repo=TripRepositoryImpl(TravelerDatabase.getDatabase(c))
        TripMediaFiles.lock.withLock {
            if(repo.getTripById(restoreId)!=null) return@withLock restoreId
            refresh()
            val doc=book(name)
            doc.rehearseRestore(restoreId)
            val rootDir=TripMediaFiles.root(c)
            val filesById=doc.manifest.media.associateBy { it.id }
            val transfer=RestoreFiles(c,restoreId)
            val stage=transfer.prepare()
            val target=transfer.target
            var committed=false
            try {
                require(rootDir.usableSpace > filesById.values.sumOf { it.bytes }+32*1024*1024) { "복원 공간이 부족합니다." }
                doc.manifest.trip.allMedia().forEachIndexed { i,m ->
                    require(m.mimeType.startsWith("image/") || m.isVideo)
                    val packed=filesById.getValue(m.id)
                    val dest=File(stage,TripMediaFiles.name(m.copy(id="$restoreId:${m.id}")))
                    dest.outputStream().use { output -> checkFile(doc,packed,output) }
                    progress(i+1,filesById.size)
                }
                currentCoroutineContext().ensureActive()
                transfer.publish(stage)
                val trip=PortableTripArchive.remap(doc.manifest.trip,restoreId).mapMedia {
                    it.copy(contentUriString=TripMediaFiles.uri(c,File(target,TripMediaFiles.name(it))))
                }
                withContext(NonCancellable) {
                    FilmDrafts(c,restoreId).restoreWith(doc.manifest.movieDrafts) {
                        repo.saveTrip(trip)
                        committed=true
                    }
                }
                restoreId
            } finally {
                transfer.finish(committed)
            }
        }
    }
}
