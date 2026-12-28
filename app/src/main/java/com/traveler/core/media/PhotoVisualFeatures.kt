package com.traveler.core.media

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable
data class PhotoVisualFeatures(val hash: Long, val sharpness: Float, val exposure: Float,
    val color: List<Float>, val category: String = "other", val labels: List<String> = emptyList(), val labelsComputed: Boolean = false,
    val composition: Float = 0f,
    val faceCount: Int = 0,
    val portraitBonus: Int = 0,
    val facesComputed: Boolean = false,
    val subjectCandidate: String? = null,
    val subjectScore: Float = 0f,
    val subjectModel: String? = null,
    // A deliberate screening decision is different from a failed detector.
    val emptyFrame: Boolean = false,
    val faceScreened: Boolean = false,
    val landmarkScreened: Boolean = false,
    val regionalLabel: String? = null,
    val regionalScore: Float = 0f,
    val geographicHint: Boolean = false,
    val sceneStatus: SceneStatus = SceneStatus.LEGACY
) {
    val qualityScore: Int get() = (min(1f, sharpness / 900f)*240 + exposure*120 + composition*60).toInt() + portraitBonus
    fun similar(other: PhotoVisualFeatures): Boolean = java.lang.Long.bitCount(hash xor other.hash) <= 6 &&
        color.zip(other.color).sumOf { (a,b) -> abs(a-b).toDouble() } < .22
}

/** Bitmap-independent features for reproducible selection and synthetic image tests. */
object PhotoVisualMath {
    // Missing or side-facing observations are neutral. Keep only the aggregate, never face geometry.
    fun portraitScore(smile: Float?, left: Float?, right: Float?, visible: Int): Int {
        val eyes = if (left != null && right != null) min(left, right) else null
        return ((smile ?: 0f) * 28 + (eyes ?: 0f) * 32 + visible.coerceIn(0, 3) * 5).toInt()
    }

    fun extract(pixels: IntArray, width: Int, height: Int): PhotoVisualFeatures {
        require(width >= 9 && height >= 8 && pixels.size == width*height)
        val light = DoubleArray(pixels.size) { i ->
            val p=pixels[i]
            (p shr 16 and 255)*.299+(p shr 8 and 255)*.587+(p and 255)*.114
        }
        fun gray(x: Int,y: Int) = light[y*width+x]
        var hash=0L
        for(y in 0..7) for(x in 0..7) if(gray(x*width/9,y*height/8)>gray((x+1)*width/9,y*height/8))
            hash=hash or (1L shl (y*8+x))
        var lapSum=0.0;var lapSq=0.0;var n=0;var clipped=0
        var energy=0.0
        var balanced=0.0
        var luminance=0.0
        var squares=0.0
        val color=DoubleArray(8)
        for(y in 1 until height-1) for(x in 1 until width-1) {
            val g=gray(x,y)
            val lap=gray(x-1,y)+gray(x+1,y)+gray(x,y-1)+gray(x,y+1)-4*g
            // Edge energy near the middle and thirds, plus tonal range. No hard cut for night scenes.
            val edge = min(90.0, abs(lap))
            val border = min(min(x, width-1-x).toDouble()/width, min(y, height-1-y).toDouble()/height)
            energy += edge
            balanced += edge * min(1.0, border * 3.0)
            luminance += g
            squares += g*g
            lapSum+=lap;lapSq+=lap*lap;n++
            if(g<5 || g>250) clipped++
            val p=pixels[y*width+x]
            val bucket=((p shr 23 and 1) shl 2) or ((p shr 15 and 1) shl 1) or (p shr 7 and 1)
            color[bucket]++
        }
        // Exposure is a small ranking signal; night/artistic photos are never discarded.
        val contrast = sqrt(max(0.0, squares/n - (luminance/n).pow(2)))
        val composition = .65 * balanced / max(1.0, energy) + .35 * min(1.0, contrast/55)
        return PhotoVisualFeatures(hash,max(0.0,lapSq/n-(lapSum/n).pow(2)).toFloat(),
            (1.0-clipped.toDouble()/n).toFloat(),color.map { (it/n).toFloat() }, composition=composition.toFloat())
    }
}
