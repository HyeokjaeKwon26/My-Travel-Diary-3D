package com.traveler.feature.video

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.abs

/** Applied to the closed MP4 in private storage, before delivery. Timestamps may be reordered. */
internal object FinishedFilmAudit {
    suspend fun verify(file: File, width: Int, height: Int, fps: Int, seconds: Float, audio: Boolean): Float {
        filmLengthWarning(seconds)?.let { error(it) }
        val context = currentCoroutineContext()
        val expected = maxOf(30, (seconds * fps).toInt())
        val samples=FilmSamples(fps,expected,audio)
        val reader = MediaExtractor()
        try {
            reader.setDataSource(file.absolutePath)
            var videoTrack = -1
            var soundTrack = -1
            for (i in 0 until reader.trackCount) {
                val format = reader.getTrackFormat(i)
                val type = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (type.startsWith("video/")) {
                    check(format.getInteger(MediaFormat.KEY_WIDTH) == width &&
                        format.getInteger(MediaFormat.KEY_HEIGHT) == height) { "영상의 해상도가 설정과 다릅니다." }
                    videoTrack = i
                } else if (type.startsWith("audio/")) soundTrack = i
            }
            check(videoTrack >= 0) { "영상 트랙이 없습니다." }
            check(!audio || soundTrack >= 0) { "요청한 오디오 트랙이 없습니다." }
            reader.selectTrack(videoTrack)
            if (soundTrack >= 0) reader.selectTrack(soundTrack)
            var count = 0
            var last = -1L
            var lastAudio = -1L
            while (true) {
                context.ensureActive()
                when (reader.sampleTrackIndex) {
                    -1 -> break
                    videoTrack -> {
                        samples.video(reader.sampleTime)
                        count++
                        last = maxOf(last, reader.sampleTime)
                    }
                    soundTrack -> {
                        lastAudio = maxOf(lastAudio, reader.sampleTime)
                        samples.sound(reader.sampleTime)
                    }
                }
                if (!reader.advance()) break
            }
            check(count == expected && abs(last / 1e6 - (expected - 1.0) / fps) < .25) {
                "영상 프레임이 완성되지 않았습니다. $count / $expected"
            }
            samples.verify()
            check(!audio || lastAudio >= 0 && lastAudio / 1e6 >= seconds - .35) { "오디오가 도중에 끊겼습니다." }
        } finally {
            reader.release()
        }
        val probe = MediaMetadataRetriever()
        try {
            probe.setDataSource(file.absolutePath)
            val ms = probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val actual = ms / 1000f
            check(actual > 0 && actual <= 3600.35f && abs(actual - seconds) <= maxOf(1.5f, seconds * .08f)) {
                "완성된 영상 길이가 계획과 다릅니다."
            }
            check(probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION).isNullOrEmpty()) {
                "영상 파일의 위치 태그를 확인해 주세요."
            }
            for (percent in listOf(5, 50, 95)) {
                context.ensureActive()
                val timeUs = ms * 10 * percent
                val option = MediaMetadataRetriever.OPTION_CLOSEST
                val bitmap = if (Build.VERSION.SDK_INT >= 27)
                    probe.getScaledFrameAtTime(timeUs, option, 160, 160)
                else probe.getFrameAtTime(timeUs, option)
                checkNotNull(bitmap) { "영상 $percent% 지점의 화면을 읽지 못했습니다." }.recycle()
            }
            return actual
        } finally {
            probe.release()
        }
    }
}
