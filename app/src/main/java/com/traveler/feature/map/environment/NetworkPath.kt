package com.traveler.feature.map.environment

import com.traveler.core.model.TransportMode
import java.util.PriorityQueue
import kotlin.math.*

/** A small, directed subgraph around a pair of fixes. Distances are in metres.
 * Junctions require identical vector vertices on the same grade. Crossings of
 * lines on screen, missing tiles and nearby parallel tracks are not junctions. */
internal object NetworkPath {
    data class Point(val x:Double,val y:Double) {
        fun distance(p:Point)=hypot(p.x-x,p.y-y)
    }
    data class Link(val from:Point,val to:Point,val kind:String,val grade:String="",val direction:Int=0)
    private data class Hit(val link:Link,val point:Point,val error:Double)
    private data class Step(val p:Point,val cost:Double)
    private fun hit(origin:Point,links:List<Link>,range:Double):Hit? {
        var best:Hit?=null
        var rival=Double.POSITIVE_INFINITY
        for(edge in links) {
            val a=edge.from;val b=edge.to
            val dx=b.x-a.x;val dy=b.y-a.y
            val len=dx*dx+dy*dy
            if(len<.25)continue
            val u=(((origin.x-a.x)*dx+(origin.y-a.y)*dy)/len).coerceIn(0.0,1.0)
            val q=Point(a.x+dx*u,a.y+dy*u)
            val d=q.distance(origin)
            if(d>range+3)continue
            val prior=best
            val distinct=prior!=null && (prior.link.grade!=edge.grade || prior.point.distance(q)>3.0)
            if(prior==null || d<prior.error) {
                if(prior!=null && distinct)rival=min(rival,prior.error)
                best=Hit(edge,q,d)
            } else if(distinct)rival=min(rival,d)
        }
        return best?.takeIf { it.error<=range && rival-it.error>=2.5 }
    }
    fun connect(mode:TransportMode,a:Point,b:Point,edges:List<Link>):List<Point>? {
        val chord=a.distance(b)
        val spec=TravelCorridor.forMode(mode) ?: return null
        if(chord !in 12.0..spec.span || edges.size !in 1..2400)return null
        val accepted=edges.filter { RouteAlignment.compatible(mode,it.kind) }
        val first=hit(a,accepted,min(chord*.2,spec.snap)) ?: return null
        val last=hit(b,accepted,min(chord*.2,spec.snap)) ?: return null
        if(first.link.grade!=last.link.grade)return null
        val start=first.point
        val end=last.point
        if(start.distance(end)<chord*.65)return null
        val graph=hashMapOf<Point,MutableSet<Point>>()
        val respect=mode!=TransportMode.WALK && mode!=TransportMode.RUN
        fun arc(p:Point,q:Point) { if(p!=q)graph.getOrPut(p){ linkedSetOf() }.add(q) }
        for(edge in accepted) {
            if(edge.grade!=first.link.grade)continue
            val forward=!respect || edge.direction>=0
            val backward=!respect || edge.direction<=0
            if(forward)arc(edge.from,edge.to)
            if(backward)arc(edge.to,edge.from)
            if(edge==first.link) {
                if(forward)arc(start,edge.to)
                if(backward)arc(start,edge.from)
            }
            if(edge==last.link) {
                if(forward)arc(edge.from,end)
                if(backward)arc(edge.to,end)
            }
            if(edge==first.link && edge==last.link) {
                if(if(edge.from.distance(start)<edge.from.distance(end))forward else backward)arc(start,end)
            }
        }
        val bound=min(chord*spec.stretch,chord+spec.extra)
        val queue=PriorityQueue(compareBy<Step>{it.cost}.thenBy{it.p.x}.thenBy{it.p.y})
        val dist=hashMapOf(start to 0.0)
        val parent=hashMapOf<Point,Point>()
        val ambiguous=hashSetOf<Point>()
        queue.add(Step(start,0.0))
        var touched=0
        while(queue.isNotEmpty()) {
            val (at,cost)=queue.remove()
            if(cost!=dist[at])continue
            if(++touched>1100)return null
            if(at==end)break
            for(to in graph[at].orEmpty()) {
                if(to==parent[at])continue
                val score=cost+at.distance(to)
                if(score+to.distance(end)>bound)continue
                val old=dist[to] ?: Double.POSITIVE_INFINITY
                if(abs(score-old)<min(6.0,chord*.02) && parent[to]!=at)ambiguous.add(to)
                if(score>=old)continue
                if(old-score>=min(6.0,chord*.02))ambiguous.remove(to)
                dist[to]=score
                parent[to]=at
                queue.add(Step(to,score))
            }
        }
        if(end !in dist)return null
        var at=end
        val route=mutableListOf(end)
        while(at!=start) {
            if(at in ambiguous || route.size>=96)return null
            at=parent[at] ?: return null
            val u=((at.x-a.x)*(b.x-a.x)+(at.y-a.y)*(b.y-a.y))/(chord*chord)
            if(u !in -.13..1.13)return null
            route.add(at)
        }
        route.reverse()
        return route
    }
}
