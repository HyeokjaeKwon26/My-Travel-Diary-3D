package com.traveler.feature.map.environment

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Derived files are disposable. Never show one without rechecking the source tile.
 * Source hash and schema version also identify tiles inside immutable film snapshots. */
internal class RasterShelf(private val dir:File) {
    companion object {
        const val MAX=24L*1024*1024
        fun folder(c:android.content.Context)=File(c.cacheDir,"street_maps_v1/ink18")
        private val lock=Any()
    }
    private fun name(data:ByteArray):File {
        val key=MessageDigest.getInstance("SHA-256").digest(data)
        return File(dir,"v1-"+Base64.encodeToString(key,Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)+".ink")
    }
    fun get(data:ByteArray,labels:MutableList<VectorInk.Anchor>):Bitmap? {
        val file=name(data)
        if(file.length() !in 1..1048576L)return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                check(input.readInt()==0x494E4B31)
                val count=input.readInt().also { require(it in 0..64) }
                val names=List(count) { VectorInk.Anchor(input.readFloat(),input.readFloat(),input.readUTF(),input.readUTF()) }
                val bytes=input.readBytes()
                val dim=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,dim)
                require(dim.outWidth==384 && dim.outHeight==384)
                val bitmap=checkNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))
                labels.addAll(names)
                bitmap
            }
        } catch(_:Exception) { null }
    }

    /** Only a download or local preparation job writes the cache. */
    fun put(data:ByteArray,bitmap:Bitmap,names:List<VectorInk.Anchor>) {
        try {
            val file=name(data)
            if(file.isFile || (!dir.isDirectory && !dir.mkdirs()) || dir.usableSpace<32L*1024*1024)return
            val tmp=File.createTempFile("map",".part",dir)
            try {
                DataOutputStream(tmp.outputStream().buffered()).use { out ->
                    out.writeInt(0x494E4B31)
                    out.writeInt(names.size)
                    for(p in names) { out.writeFloat(p.x);out.writeFloat(p.y);out.writeUTF(p.text);out.writeUTF(p.kind) }
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out))
                }
                synchronized(lock) {
                    var total=tmp.length()
                    for(old in dir.listFiles().orEmpty().filter { it.extension=="ink" }.sortedByDescending { it.lastModified() }) {
                        if(total+old.length()>MAX)old.delete() else total+=old.length()
                    }
                    Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                }
            } finally { tmp.delete() }
        } catch(_:Exception) { /* A cache miss will decode the original vector. */ }
    }

    fun clear()=synchronized(lock) {
        dir.listFiles().orEmpty().filter { it.extension=="ink" }.forEach { it.delete() }
    }
}
