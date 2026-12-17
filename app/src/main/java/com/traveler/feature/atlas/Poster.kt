package com.traveler.feature.atlas

import android.content.Context
import android.graphics.*
import com.traveler.core.media.MediaBitmapDecoder
import com.traveler.core.media.MediaMigration
import com.traveler.core.model.MediaItem
import java.io.OutputStream
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.*

/** A fresh raster. No source EXIF, address, file name, coordinates or trip title. */
internal object Poster {
    suspend fun print(c:Context, order:List<Plate>, stock:Stock, year:String?, out:OutputStream) {
        val sheet=draw(c,order,stock,year,1440)
        try {
            currentCoroutineContext().ensureActive()
            check(sheet.compress(Bitmap.CompressFormat.PNG,100,out))
        } finally { sheet.recycle() }
    }
    suspend fun draw(c:Context, order:List<Plate>, stock:Stock, year:String?, pixels:Int):Bitmap {
        require(order.isNotEmpty() && (year==null || year.matches(Regex("[0-9]{4}"))))
        val frames=order.take(4)
        val sheet=Bitmap.createBitmap(pixels,pixels*5/4,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(sheet)
            canvas.scale(pixels/1440f,pixels/1440f)
            canvas.drawColor(stock.paper)
            val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val roman=Typeface.create("serif",Typeface.NORMAL)
            val sans=Typeface.create(Typeface.SANS_SERIF,Typeface.BOLD)
            fun text(label:String,x:Float,y:Float,sz:Float,display:Boolean=false,right:Boolean=false) {
                p.color=if (display) stock.ink else stock.accent
                p.typeface=if(display) roman else sans
                p.textSize=sz
                p.letterSpacing=if(display) -.035f else .13f
                p.textAlign=if(right) Paint.Align.RIGHT else Paint.Align.LEFT
                canvas.drawText(label,x,y,p)
            }
            suspend fun fill(photo:MediaItem,box:RectF) {
                currentCoroutineContext().ensureActive()
                MediaMigration.requireIdentity(c,photo)
                val image=checkNotNull(MediaBitmapDecoder.decode(c,photo,pixels,pixels*5/4)) { "원본 사진을 열 수 없습니다." }
                try {
                    val k=max(box.width()/image.width,box.height()/image.height)
                    val w=image.width*k/2
                    val h=image.height*k/2
                    canvas.save()
                    canvas.clipRect(box)
                    p.color=Color.WHITE
                    canvas.drawBitmap(image,null,RectF(box.centerX()-w,box.centerY()-h,box.centerX()+w,box.centerY()+h),p)
                    canvas.restore()
                } finally { image.recycle() }
            }
            text("MY TRAVEL DIARY",72f,96f,28f)
            text(if(year==null) "FIELD EDITION" else "YEAR IN REVIEW",1368f,96f,26f,right=true)
            p.strokeWidth=3f
            canvas.drawLine(72f,132f,1368f,132f,p)
            text(year ?: "Travel",63f,338f,216f,true)
            text("VOL.   01",1368f,325f,25f,right=true)
            val many=frames.size>1
            fill(frames[0].photo,RectF(72f,394f,1368f,if(many)1196f else 1608f))
            if (many) {
                val n=frames.size-1
                val width=(1296f-20f*(n-1))/n
                for (i in 0 until n) {
                    val x=72f+(width+20f)*i
                    fill(frames[i+1].photo,RectF(x,1216f,x+width,1608f))
                }
            }
            p.color=stock.ink
            canvas.drawLine(72f,1650f,1368f,1650f,p)
            text(if (year==null) "On the road" else "A year in photographs",72f,1731f,58f,true)
            text(String.format(Locale.ROOT,"%02d   /   %02d",frames.size,order.size),1368f,1726f,28f,right=true)
            return sheet
        } catch (e:Throwable) { sheet.recycle();throw e }
    }
}
