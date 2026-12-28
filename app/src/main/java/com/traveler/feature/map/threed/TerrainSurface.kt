package com.traveler.feature.map.threed

import android.opengl.GLES20 as GL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One context owns this cache. A patch keeps no copy of its CPU grid after upload. */
internal class TerrainSurface(private val scene:SceneGeometry) {
    private val bounds=scene.packs.map(::TerrainBounds)
    private val tiles=arrayOfNulls<Patch>(bounds.size)
    private class Batch(vertices:FloatArray,size:Int,indices:ShortArray,private val count:Int,
                        private val grid:GridVisibility?=null) {
        private val names=IntArray(2)
        init {
            GL.glGenBuffers(2,names,0)
            val v=ByteBuffer.allocateDirect(size*24).order(ByteOrder.nativeOrder()).asFloatBuffer()
            v.put(vertices,0,size*6).rewind()
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER,names[0])
            GL.glBufferData(GL.GL_ARRAY_BUFFER,size*24,v,GL.GL_STATIC_DRAW)
            grid?.measure(v,TerrainGeometry.STRIDE)
            val e=ByteBuffer.allocateDirect(count*2).order(ByteOrder.nativeOrder()).asShortBuffer()
            e.put(grid?.indices() ?: indices,0,count).rewind()
            GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER,names[1])
            GL.glBufferData(GL.GL_ELEMENT_ARRAY_BUFFER,count*2,e,GL.GL_STATIC_DRAW)
        }
        fun draw(m:FloatArray,pos:Int,tone:Int,uv:Int) {
            GL.glBindBuffer(GL.GL_ARRAY_BUFFER,names[0])
            GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER,names[1])
            GL.glVertexAttribPointer(pos,3,GL.GL_FLOAT,false,24,0)
            GL.glVertexAttribPointer(tone,1,GL.GL_FLOAT,false,24,12)
            GL.glVertexAttribPointer(uv,2,GL.GL_FLOAT,false,24,16)
            if(grid==null) GL.glDrawElements(GL.GL_TRIANGLES,count,GL.GL_UNSIGNED_SHORT,0)
            else grid.spans(m) { first,n -> GL.glDrawElements(GL.GL_TRIANGLES,n,GL.GL_UNSIGNED_SHORT,first*2) }
        }
        fun release()=GL.glDeleteBuffers(2,names,0)
    }
    private class Patch(data:TerrainGeometry) {
        // Cull whole 8x8 blocks only on complete rectangular grids. Irregular imports and
        // no-data holes retain their exact, explicit triangle list.
        val mesh=if(data.indexCount==0) null else Batch(data.vertices,data.gridSize,data.indices,data.indexCount,
            if(data.indexCount==data.indices.size && data.rows%8==0 && data.columns%8==0)
                GridVisibility(data.rows,data.columns) else null)
        val rim=if(data.rimCount==0) null else Batch(data.rim,data.rimSize,data.rimIndices,data.rimCount)
        fun release() { mesh?.release();rim?.release() }
    }
    fun draw(m:FloatArray,film:Boolean,pos:Int,tone:Int,uv:Int) {
        GL.glEnableVertexAttribArray(pos)
        GL.glEnableVertexAttribArray(tone)
        GL.glEnableVertexAttribArray(uv)
        for(i in bounds.indices) {
            if(!bounds[i].visible(m)) {
                tiles[i]?.release()
                tiles[i]=null
                continue
            }
            val tile=tiles[i] ?: Patch(TerrainGeometry(scene.packs[i],film,scene::ground)).also { tiles[i]=it }
            tile.mesh?.draw(m,pos,tone,uv)
            tile.rim?.draw(m,pos,tone,uv)
        }
        GL.glDisableVertexAttribArray(pos)
        GL.glDisableVertexAttribArray(tone)
        GL.glDisableVertexAttribArray(uv)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER,0)
        GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER,0)
    }
    fun release() {
        for(i in tiles.indices) { tiles[i]?.release();tiles[i]=null }
    }
}
