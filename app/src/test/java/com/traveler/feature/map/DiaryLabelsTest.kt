package com.traveler.feature.map

import kotlin.math.abs
import org.junit.Test

class DiaryLabelsTest {
    private data class Flag(val text: String, val x: Float, val y: Float, val width: Float)

    @Test fun bostonAndNiagaraStayLegibleOnCanvasAndScaledGl() {
        // Measured in the 680 x 618 diary map, after removing the outer Compose offset.
        val flat = listOf(Flag("Boston Back Bay",606f,366f,230f),
            Flag("Boston Logan Airport",611f,363f,288f),
            Flag("Toronto Pearson Airport",67f,251f,282f),
            Flag("Niagara Falls",103f,303f,193f))
        val globe = listOf(Flag("Boston Back Bay",508f,411f,230f),
            Flag("Boston Logan Airport",512f,409f,288f),
            Flag("Toronto Pearson Airport",253f,362f,282f),
            Flag("Niagara Falls",263f,385f,193f))
        for (scale in listOf(1f,.82f,.6f)) for (flight in listOf(false,true)) {
            val flags = if (flight) globe else flat
            val u = 618f/360f * scale
            val dp = 1.75f * scale
            val pins = mutableListOf<DiaryBox>()
            fun pin(x:Float,y:Float) {
                pins += pinObstacle(x/1.75f,y/1.75f,x/1.75f,y/1.75f+29,dp,dp)
            }
            if (flight) { pin(263f,334f); pin(379f,334f); pin(508f,363f) }
            else { pin(103f,252f); pin(343f,251f); pin(606f,315f) }
            pins += DiaryBox(680*scale-142*dp,618*scale-64*dp,680*scale,618*scale)
            pins += DiaryBox(0f,0f,144*dp,54*dp)
            val occupied = flags.map { f -> DiaryBox(f.x*scale-15*u,f.y*scale-5*u,
                f.x*scale+15*u,f.y*scale+6*u) }.toMutableList()
            fun free(l:Float,t:Float,r:Float,b:Float) =
                t>=26*u && b<=618*scale-42*u && occupied.none { it.intersects(l-4*u,t-3*u,r+4*u,b+3*u) }
            for (flag in flags) {
                val box = checkNotNull(diaryCaption(flag.x*scale,flag.y*scale,flag.width*scale,
                    29*u,680*scale,u,true,false,pins,::free)) { "$flag, scale=$scale globe=$flight" }
                check(pins.none { it.intersects(box.left,box.top,box.right,box.bottom) })
                check(abs(box.right-box.left-flag.width*scale)<.001f)
                check(box.left>=0 && box.right<=680*scale)
                occupied += DiaryBox(box.left-4*u,box.top-3*u,box.right+4*u,box.bottom+3*u)
            }
            if (flight) {
                // GL projection and density rounding move a capital a few pixels between frames.
                for (cy in 297..303) {
                    val ottawa = diaryCaption(362*scale,cy*scale,106*scale,23*u,680*scale,u,
                        false,false,pins,::free)
                    checkNotNull(ottawa) { "Ottawa hidden at y=$cy, scale=$scale: $occupied" }
                    check(pins.none { it.intersects(ottawa.left,ottawa.top,ottawa.right,ottawa.bottom) })
                }
            }
        }
    }

    @Test fun townUnderPhotoAndLongMarkerStemMoveWithoutCoveringIt() {
        val pin = pinObstacle(180f,155f,180f,245f,1f,1f)
        val label = checkNotNull(diaryCaption(175f,135f,61f,23f,360f,1f,false,false,listOf(pin))
            { _,t,_,b -> t>=20f && b<=300f })
        check(!pin.intersects(label.left,label.top,label.right,label.bottom))
        check(label.bottom < pin.top)
        check(diaryCaption(180f,180f,116f,29f,360f,1f,true,false,listOf(pin))
            { _,_,_,_ -> false } == null)
    }
}
