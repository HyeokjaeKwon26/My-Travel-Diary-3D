package com.traveler.feature.video

import android.media.MediaCodecList
import android.media.MediaFormat

enum class VideoResolution(val width:Int,val height:Int,val label:String) {
    FULL_HD(1080,1920,"1080p"),HD(720,1280,"720p"),
    LANDSCAPE_FULL_HD(1920,1080,"1080p"),LANDSCAPE_HD(1280,720,"720p");
    val landscape: Boolean get() = width > height
    fun oriented(landscape: Boolean): VideoResolution = if (width == 1080 || width == 1920) {
        if (landscape) LANDSCAPE_FULL_HD else FULL_HD
    } else if (landscape) LANDSCAPE_HD else HD
    fun supportedOrFallback(): VideoResolution = select(30).resolution

    /** Only advertise AVC encoders accepting an EGL input surface at this size and rate. */
    internal fun encoder(fps: Int): EncodeSpec? {
        require(fps == 30 || fps == 60)
        val target = (if (maxOf(width,height) >= 1920) 12_000_000 else 6_000_000) * (if (fps==60) 2 else 1)
        for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
            if (!info.isEncoder || info.supportedTypes.none { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC,true) }) continue
            val caps = runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull() ?: continue
            if (android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface !in caps.colorFormats) continue
            val video = caps.videoCapabilities ?: continue
            if (!video.areSizeAndRateSupported(width,height,fps.toDouble())) continue
            val rate = video.bitrateRange.clamp(target)
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,width,height).apply {
                setInteger(MediaFormat.KEY_FRAME_RATE,fps)
                setInteger(MediaFormat.KEY_BIT_RATE,rate)
                setInteger(MediaFormat.KEY_COLOR_FORMAT,android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            }
            if (caps.isFormatSupported(format)) return EncodeSpec(this,fps,rate,info.name)
        }
        return null
    }

    internal fun select(fps: Int): EncodeSpec {
        val hd = if (landscape) LANDSCAPE_HD else HD
        return encoder(fps) ?: encoder(30) ?: hd.encoder(30)
            ?: error("이 기기에서 지원하는 영상 해상도가 없습니다.")
    }
}

internal data class EncodeSpec(val resolution: VideoResolution, val fps: Int, val bitrate: Int, val name: String)
