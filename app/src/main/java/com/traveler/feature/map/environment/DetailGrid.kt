package com.traveler.feature.map.environment

import kotlin.math.*

/** The coverage decision belongs to the frame, never to one tile. Coordinates are
 * unwrapped around the page centre, even when a journey crosses the date line. */
internal class DetailGrid(val level:Int, val left:Int, val top:Int, val side:Int, private val cells:BooleanArray) {
    init {
        require(level in 6..14 && side in 1..8 && cells.size==side*side)
    }
    val scale=1 shl level
    fun offset(x:Double):Double {
        val dx=x*scale-left
        return dx-round((dx-side*.5)/scale)*scale
    }

    // Minimum space to an outer edge or a missing cell. A zero-width contact
    // is allowed on Canvas; GL also asks for a sampling margin outside the view.
    fun clearance(x:Double,y:Double,width:Double,height:Double):Double {
        if(width<=0 || height<=0 || !x.isFinite() || !y.isFinite() ||
            !width.isFinite() || !height.isFinite())return -1.0
        val l=offset(x)
        val t=y*scale-top
        val r=l+width*scale
        val b=t+height*scale
        var space=min(min(l,t),min(side-r,side-b))
        if(space<0)return space
        for(i in cells.indices) {
            if(cells[i])continue
            val col=i%side
            val row=i/side
            val gap=max(max(col-r,l-col-1),max(row-b,t-row-1))
            if(gap<0)return gap
            space=min(space,gap)
        }
        return space
    }
}

/** Area a layer would actually have to fill. A whole level is rejected before
 * any draw or large allocation if it cannot fit the configured decode budget. */
internal data class TileRange(val z:Int,val x0:Int,val y0:Int,val cols:Int,val rows:Int) {
    fun key(i:Int)=GeoDetail.Key(z,Math.floorMod(x0+i%cols,1 shl z),y0+i/cols)
    companion object {
        fun covering(z:Int,x:Double,y:Double,w:Double,h:Double,limit:Int):TileRange? {
            if(z !in 6..14 || !x.isFinite() || !y.isFinite() || !w.isFinite() || !h.isFinite() ||
                w<=0 || h<=0 || w>1 || y<0 || y+h>1)return null
            val n=1 shl z
            val x0=floor(x*n).toInt()
            val y0=floor(y*n).toInt()
            val cols=ceil((x+w)*n).toInt()-x0
            val rows=ceil((y+h)*n).toInt()-y0
            if(cols<=0 || rows<=0 || cols.toLong()*rows>limit)return null
            return TileRange(z,x0,y0,cols,rows)
        }
    }
}
