package com.traveler.feature.atlas

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import com.traveler.core.media.MediaBitmapDecoder
import com.traveler.core.media.MediaMigration
import com.traveler.core.model.MediaItem
import com.traveler.feature.video.TravelVideoEncoder
import kotlinx.coroutines.*
import java.io.File
import java.io.OutputStream
import java.util.Locale
import kotlin.math.*

internal enum class Stock(val display: String, val paper: Int, val ink: Int, val accent: Int) {
    LINEN("아이보리", 0xfff6f1e6.toInt(),0xff173c32.toInt(),0xffa15226.toInt()),
    NIGHT("밤바다", 0xff0a2231.toInt(),0xfffff1d5.toInt(),0xfff3bb70.toInt())
}

/** An isolated, positive selection. Neither exporter receives the source trip or its labels. */
internal class ImageReel(private val context: Context, images: List<MediaItem>, val stock: Stock, year: String?) {
    init {
        require(images.size in 1..60 && images.none { it.isVideo })
        require(year == null || year.matches(Regex("[0-9]{4}")))
    }
    private val images = images.toList()
    private val heading = year ?: "TRAVEL"
    val seconds = 3.5f * images.size
    private var current = -1
    private var bitmap: Bitmap? = null
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val serif = Typeface.create(Typeface.SERIF,Typeface.NORMAL)
    private val sans = Typeface.create(Typeface.SANS_SERIF,Typeface.BOLD)
    private fun image(i: Int): Bitmap {
        if (current == i && bitmap != null) return checkNotNull(bitmap)
        close()
        val photo = images[i]
        MediaMigration.requireIdentity(context,photo)
        val decoded = MediaBitmapDecoder.decode(context,photo,1680,2000)
            ?: error("${i+1}번째 사진이 열리지 않습니다. 사진 연결을 확인해 주세요.")
        bitmap = decoded
        current = i
        return decoded
    }
    fun close() { bitmap?.recycle(); bitmap = null; current = -1 }
    private fun label(c:Canvas, text:String,x:Float,y:Float,size:Float,book:Boolean=false,end:Boolean=false) {
        ink.color = if (book) stock.ink else stock.accent
        ink.typeface = if (book) serif else sans
        ink.textSize = size
        ink.letterSpacing = if (book) -.03f else .16f
        ink.textAlign = if (end) Paint.Align.RIGHT else Paint.Align.LEFT
        c.drawText(text,x,y,ink)
    }
    private fun frame(c:Canvas, b:Bitmap, box:RectF, zoom:Float=1f) {
        val ratio = min(box.width()/b.width,box.height()/b.height)*zoom
        val dx = ratio*b.width*.5f
        val dy = ratio*b.height*.5f
        val x = box.centerX()
        val y = box.centerY()
        ink.color = Color.WHITE
        c.drawBitmap(b,null,RectF(x-dx,y-dy,x+dx,y+dy),ink)
    }
    private fun page(c:Canvas,i:Int,motion:Float) {
        c.save()
        val scale=c.width/720f
        c.scale(scale,scale)
        val h=c.height/scale
        c.drawColor(stock.paper)
        val b = image(i)
        val number = String.format(Locale.ROOT,"%02d   /   %02d",i+1,images.size)
        label(c,"PHOTOGRAPHS",42f,60f,15f)
        label(c,number,678f,60f,15f,end=true)
        ink.strokeWidth=1.5f
        c.drawLine(42f,83f,678f,83f,ink)
        val landscape = b.width > b.height
        val margin = if (landscape) 18f else 44f
        val center = if (landscape) h*.51f else h*.495f
        val extent = min(center-128f,h-140f-center)
        frame(c,b,RectF(margin,center-extent,720-margin,center+extent),motion)
        val y = if (landscape) min(center + 340f*b.height/b.width+112f,h-60f) else h-60f
        label(c,heading,42f,y,57f,true)
        label(c,"FIELD NOTES",678f,y-3f,14f,end=true)
        c.restore()
    }
    fun draw(c:Canvas,t:Float) {
        val i=(t/3.5f).toInt().coerceIn(0,images.lastIndex)
        val elapsed=t-i*3.5f
        val pos=(elapsed/3.5f).coerceIn(0f,1f)
        page(c,i,.985f+.04f*pos*pos*(3-2*pos))
        val fade = (1-min(elapsed,3.5f-elapsed)/.32f).coerceIn(0f,1f)
        if (fade>0f) c.drawColor((stock.paper and 0xffffff) or ((fade*255).toInt() shl 24))
    }

    private fun front(c:Canvas) {
        c.drawColor(stock.paper)
        label(c,"TRAVEL  /  PHOTOGRAPHS",40f,66f,17f)
        label(c,"%02d".format(Locale.ROOT,images.size)+"   PLATES",680f,66f,15f,end=true)
        c.drawLine(40f,92f,680f,92f,ink)
        label(c,heading,34f,250f,if (heading=="TRAVEL") 112f else 156f,true)
        val indices=listOf(0,images.lastIndex/2,images.lastIndex)
        val boxes=listOf(RectF(40f,305f,680f,674f),RectF(40f,684f,354f,930f),RectF(364f,684f,680f,930f))
        for ((position,i) in indices.withIndex()) {
            val b=image(i)
            val rect=boxes[position]
            val fill=max(rect.width()/b.width,rect.height()/b.height)
            val w=b.width*fill*.5f
            val h=b.height*fill*.5f
            c.save()
            c.clipRect(rect)
            ink.color=Color.WHITE
            c.drawBitmap(b,null,RectF(rect.centerX()-w,rect.centerY()-h,rect.centerX()+w,rect.centerY()+h),ink)
            c.restore()
        }
        label(c,"MY TRAVEL DIARY",40f,974f,13f)
        label(c,"PHOTO EDITION",680f,974f,13f,end=true)
    }

    suspend fun pdf(out:OutputStream,progress:(Float)->Unit) {
        try {
            val doc=PdfDocument()
            try {
                val cover = if (images.size>=3) 1 else 0
                if (cover==1) {
                    val first=doc.startPage(PdfDocument.PageInfo.Builder(720,1008,1).create())
                    try { front(first.canvas) } finally { doc.finishPage(first) }
                }
                for (i in images.indices) {
                    currentCoroutineContext().ensureActive()
                    val p = doc.startPage(PdfDocument.PageInfo.Builder(720,1008,i+1+cover).create())
                    try { page(p.canvas,i,1f) } finally { doc.finishPage(p) }
                    progress((i+1f)/images.size)
                }
                doc.writeTo(out)
            } finally { doc.close() }
        } finally { close() }
    }
    suspend fun movie(file:File,progress:(Float)->Unit) {
        check(TravelVideoEncoder(context,this).encodeToMp4(file,720,1280,30,includeMusic=true,onProgress=progress))
    }
}
