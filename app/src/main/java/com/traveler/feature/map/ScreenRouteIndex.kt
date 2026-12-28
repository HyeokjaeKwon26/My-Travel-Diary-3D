package com.traveler.feature.map

import kotlin.math.*

/** Index every projected edge, including crossings with both ends off screen.
 * Reuse storage between frames. An invisible point breaks the polyline. */
internal class ScreenRouteIndex {
    private val heads = IntArray(32)
    private var edges = FloatArray(1024)
    private var next = IntArray(512)
    private var offset = IntArray(512)
    private var count = 0
    private var size = 0
    private var width = 0
    private var height = 0
    private var x = Float.NaN
    private var y = 0f
    fun reset(w:Int,h:Int) {
        width=w; height=h.coerceAtLeast(1)
        heads.fill(-1); count=0; size=0; gap()
    }
    fun gap() { x=Float.NaN }
    private fun row(v:Float)=(v*heads.size/height).toInt().coerceIn(0,heads.lastIndex)
    fun add(a:Float,b:Float) {
        if (!a.isFinite() || !b.isFinite()) return gap()
        val l=x; val t=y
        x=a; y=b
        if (l.isNaN() || max(l,a)<0 || min(l,a)>width || max(t,b)<0 || min(t,b)>height) return
        if (size==edges.size) edges=edges.copyOf(size*2)
        edges[size]=l; edges[size+1]=t; edges[size+2]=a; edges[size+3]=b
        for (r in row(min(t,b))..row(max(t,b))) {
            if (count==next.size) {
                next=next.copyOf(count*2); offset=offset.copyOf(count*2)
            }
            next[count]=heads[r]; offset[count]=size; heads[r]=count++
        }
        size+=4
    }
    fun intersects(l:Float,t:Float,r:Float,b:Float):Boolean {
        val first=row(t)
        for (j in first..row(b)) {
            var link=heads[j]
            while (link>=0) {
                val i=offset[link]; link=next[link]
                val a=edges[i]; val c=edges[i+1]; val d=edges[i+2]; val e=edges[i+3]
                if (min(a,d)>r || max(a,d)<l || min(c,e)>b || max(c,e)<t) continue
                if (j!=first && row(min(c,e))!=j) continue
                // Separating axis perpendicular to the segment (x/y tested above).
                val dx=d-a; val dy=e-c
                if (abs(dx*((t-c)+(b-c))-dy*((l-a)+(r-a)))<=
                    abs(dx)*(b-t)+abs(dy)*(r-l)) return true
            }
        }
        return false
    }
}
