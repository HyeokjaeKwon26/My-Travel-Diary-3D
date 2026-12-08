package com.traveler.feature.map.environment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import kotlin.math.*

/** A small illustrated strategy board. All ornament is procedural and uses the map's world grid. */
internal object RealmArt {
    fun terrain(c: Canvas, tx: Int, ty: Int, count: Int, side: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cell = Path()
        val xStep = side/6f
        val yStep = side/5f
        val radius = xStep*2/3
        for (i in 0..6) for (j in -1..5) {
            val u = (tx*6+i)%(count*6)
            val v = ty*5+j
            val seed = (u*15731 xor v*789221) * 1376312589
            val x = i*xStep
            val y = (j + .5f*(i and 1))*yStep
            cell.rewind()
            cell.moveTo(x-radius,y)
            cell.lineTo(x-radius/2,y-yStep/2)
            cell.lineTo(x+radius/2,y-yStep/2)
            cell.lineTo(x+radius,y)
            cell.lineTo(x+radius/2,y+yStep/2)
            cell.lineTo(x-radius/2,y+yStep/2)
            cell.close()
            p.style = Paint.Style.FILL
            p.color = if (seed and 2 == 0) 0xfff9dfaa.toInt() else 0xff235942.toInt()
            p.alpha = 8 + ((seed ushr 21) and 31)
            c.drawPath(cell,p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = .85f
            p.color = 0x3c42512b
            c.drawPath(cell,p)
            p.color = 0x7affefbd
            c.drawLine(x-radius*.47f,y-yStep/2+1,x+radius*.47f,y-yStep/2+1,p)
            // Scattered grass catches the light on the top face of a tile.
            p.strokeWidth = 1.05f
            for (k in 0..3) {
                val dx = x+((seed ushr (k*5)) and 31)-15
                val dy = y+((seed ushr (k*5+5)) and 31)-15
                p.color = 0x45516b30
                c.drawLine(dx,dy,dx-1.4f,dy-2.2f,p)
                p.color = 0x74fff3bd
                c.drawLine(dx,dy,dx+2.1f,dy-2.4f,p)
            }
        }
    }

    fun landmark(b: Bitmap) {
        val c = Canvas(b)
        c.clipRect(b.width/2,0,b.width,b.height/2)
        c.drawColor(0,PorterDuff.Mode.CLEAR)
        c.translate(b.width/2f,0f)
        c.scale(b.width/128f,b.height/128f)
        Artist(c).fort()
    }

    fun draw(c: Canvas, type: String, variant: Int): Boolean = Artist(c).draw(type,variant)

    private class Artist(val c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
        val path = Path()
        fun polygon(rgb: Int, vararg pts: Int) {
            path.rewind()
            path.moveTo(pts[0].toFloat(),pts[1].toFloat())
            for (i in 2 until pts.size step 2) path.lineTo(pts[i].toFloat(),pts[i+1].toFloat())
            path.close()
            p.color = rgb or -0x1000000
            c.drawPath(path,p)
        }
        fun shadow() {
            p.color = 0x31263227
            c.drawOval(6f,40f,63f,57f,p)
            p.color = 0x45243528
            c.drawOval(11f,43f,58f,54f,p)
        }
        fun tower(x: Int,y: Int,h: Int,r: Int, roof: Int) {
            val t = y-h
            polygon(0x493a32,x-r-1,y+1,x-r-1,t,x,t-r-5,x+r+1,t,x+r+1,y+1,x,y+4)
            polygon(0xffdf95,x-r,t,x,t+2,x,y+2,x-r,y)
            polygon(0xb17b50,x,t+2,x+r,t,x+r,y,x,y+2)
            polygon(0x3b3334,x-r-2,t,x,t-r-6,x+r+2,t,x,t+4)
            polygon(roof,x-r-1,t,x,t-r-5,x+r+1,t,x,t+2)
            polygon(mix(roof,0x361f32,113),x,t-r-4,x+r+1,t,x,t+2)
            polygon(0xffd071,x-r,t-1,x,t-r-5,x-2,t-1)
            polygon(0x392e32,x-3,t+5,x-1,t+4,x-1,t+8,x-3,t+8)
        }
        fun fort() {
            shadow()
            polygon(0x453c33,3,44,32,32,61,44,57,52,32,61,6,52)
            polygon(0xffcf75,3,44,32,31,61,44,32,56)
            polygon(0x48765a,7,44,32,34,57,44,32,54)
            tower(31,38,17,9,0x166878)
            tower(15,44,11,6,0xbe4930)
            tower(49,44,11,6,0xbe4930)
            polygon(0x75523a,12,42,32,47,52,42,52,49,32,56,12,49)
            polygon(0xffcf88,12,42,32,47,32,55,12,49)
            tower(31,52,10,7,0xcd4427)
            polygon(0x392c2a,28,54,28,49,31,46,34,49,34,54,31,55)
            polygon(0x513129,30,16,30,2,32,2,32,16)
            polygon(0xd83626,32,2,48,4,43,7,47,10,32,9)
            polygon(0xffdd78,33,3,45,5,33,5)
        }
        fun draw(type: String, v: Int): Boolean {
            when(type) {
                "CITY","ROOFS","FROST_TOWN" -> {
                    shadow()
                    val roof = if (type=="FROST_TOWN") 0xf4f7ea else if (v==1) 0x267782 else 0xbe5132
                    polygon(0x91723d,5,43,30,31,60,45,34,57)
                    polygon(0xefca76,5,41,30,29,60,43,34,55)
                    tower(23,38,11,7,roof)
                    tower(40,40,if(type=="CITY") 18 else 10,8,roof)
                    tower(29,49,10,7,roof)
                }
                "PINE","FIR","LEAF","BLOOM","MAPLE","GOLD","WINTER" -> {
                    shadow()
                    val hue = when(type) {
                        "FIR","WINTER" -> 0xd3eee4
                        "BLOOM" -> 0xf89c89
                        "MAPLE" -> 0xd65425
                        "GOLD" -> 0xe8a526
                        "PINE" -> 0x27745a
                        else -> if (v%2==0) 0x5c9d37 else 0x3b965b
                    }
                    fun tree(x:Int,y:Int,s:Float) {
                        c.save()
                        c.translate(x.toFloat(),y.toFloat())
                        c.scale(s,s)
                        polygon(0x513a27,-2,0,-1,-24,2,-24,2,0)
                        val shade = mix(hue,0x123c36,147)
                        val light = mix(hue,0xfff296,105)
                        if (type=="FIR" || type=="PINE") {
                            for (j in 0..2) {
                                val w=13-j*2
                                val b=-5-j*9
                                polygon(shade,0,b-22,-w,b-2,0,b+2,w,b-2)
                                polygon(hue,0,b-22,-w,b-2,1,b-5)
                                polygon(light,0,b-22,-w+1,b-5,-3,b-10)
                            }
                        } else {
                            polygon(shade,-13,-12,-15,-23,-7,-35,3,-39,14,-30,16,-16,6,-8,-4,-7)
                            polygon(hue,-14,-24,-8,-34,2,-38,11,-28,5,-17,-8,-12)
                            polygon(light,-14,-24,-7,-35,2,-38,0,-28,-8,-21)
                            polygon(mix(hue,light,110),-2,-27,9,-31,13,-22,5,-17)
                            polygon(shade,0,-12,7,-22,2,-10)
                        }
                        c.restore()
                    }
                    tree(27+v*3,36,.75f)
                    tree(16,46,.77f)
                    tree(44,48,.85f)
                    tree(29+v,54,1.02f)
                }
                "RIDGE","SNOWCAP" -> {
                    shadow()
                    polygon(0x47594d,2,48,19,20,24,26,36,6,61,47,42,53,22,50)
                    polygon(0xb39268,2,48,19,20,16,42,36,6,30,39,22,50)
                    polygon(0xe6bd78,36,6,42,30,34,25,30,40)
                    polygon(if (type=="SNOWCAP") 0xf6fcf6 else 0xffdfa2,22,29,36,6,49,27,39,22,35,26,32,19)
                }
                else -> return false
            }
            return true
        }
    }
}
