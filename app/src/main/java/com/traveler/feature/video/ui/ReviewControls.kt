package com.traveler.feature.video.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import com.traveler.feature.map.Atlas
import com.traveler.feature.video.*
import kotlin.math.*

@Stable
internal class ReviewControls {
    var motion by mutableStateOf<PreviewRun?>(null)
    var loop by mutableStateOf<ReviewSpan?>(null)
    var rate by mutableFloatStateOf(1f)
    var muted by mutableStateOf(false)
    var stepping by mutableStateOf(false)
    var resumeAfterDrag = false
    fun pause() {
        motion = null
        stepping = false
        resumeAfterDrag = false
    }
    fun reset() { pause(); loop = null }
}

@Composable
internal fun ReviewLifecycle(controls: ReviewControls) {
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    DisposableEffect(lifecycle, controls) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) controls.pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (controls.motion != null || controls.stepping) DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReviewBar(
    plan: FilmPlan, time: Float, controls: ReviewControls, music: Boolean,
    scenes: List<FilmScene>, nearest: Int, enabled: Boolean, full: Boolean,
    seek: (Float) -> Unit, jump: (Int) -> Unit, playFrom: (Float) -> Unit
) {
    val running = controls.motion != null
    val span = controls.loop
    val hasAudio = remember(plan, music) {
        music || plan.photos.any { it.photo.videoClip?.let { c -> c.enabled && c.originalVolume > 0 } == true }
    }
    val end = plan.seconds.coerceAtLeast(.01f)
    val progress = time.coerceIn(0f, end)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(clockText(progress) + " / " + clockText(end), color = Atlas.pine, fontSize = 13.sp,
                fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
            Spacer(Modifier.weight(1f))
            IconButton({
                controls.muted = !controls.muted
                if (running) playFrom(time)
            }, enabled = hasAudio, modifier = Modifier.size(40.dp)) {
                Icon(if (controls.muted || !hasAudio) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    if (!hasAudio) "소리가 없는 영상" else if (controls.muted) "미리보기 소리 켜기" else "미리보기 음소거",
                    modifier = Modifier.size(21.dp))
            }
            val speed = when (controls.rate) { .5f -> "0.5×"; 1.5f -> "1.5×"; 2f -> "2×"; else -> "1×" }
            Box(Modifier.clip(RoundedCornerShape(11.dp)).background(Atlas.well).clickable {
                controls.rate = when (controls.rate) { 1f -> 1.5f; 1.5f -> 2f; 2f -> .5f; else -> 1f }
                if (running) playFrom(time)
            }.testTag("review.rate").semantics { contentDescription = "미리보기 속도 $speed" }
                .size(48.dp, 34.dp), contentAlignment = Alignment.Center) {
                Text(speed, color = Atlas.pine, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            IconButton({
                controls.pause()
                if (span != null) {
                    controls.loop = null
                    if (running) playFrom(time)
                } else {
                    val scene = scenes.getOrNull(nearest) ?: return@IconButton
                    val window = ReviewSpan.around(scene, end)
                    controls.loop = window
                    playFrom(window.start)
                }
            }, enabled = enabled && scenes.isNotEmpty(), modifier = Modifier.size(42.dp).testTag("review.loop")
                .semantics { selected = span != null }) {
                Icon(Icons.Default.Repeat, if (span == null) "이 장면 반복" else "구간 반복 해제",
                    tint = if (span != null) Atlas.pine else Atlas.secondary, modifier = Modifier.size(21.dp))
            }
        }
        Box(Modifier.height(34.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Slider(progress, { to ->
                if (controls.motion != null) controls.resumeAfterDrag = true
                controls.motion = null
                controls.stepping = false
                if (span != null && to !in span) controls.loop = null
                seek(to)
            }, enabled = enabled, valueRange = 0f..end, onValueChangeFinished = {
                if (controls.resumeAfterDrag) {
                    controls.resumeAfterDrag = false
                    playFrom(time)
                }
            }, modifier = Modifier.fillMaxWidth().testTag("review.seek").semantics { contentDescription = "영상 위치" })
            Canvas(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(5.dp).align(Alignment.TopCenter)) {
                if (span != null) drawLine(Atlas.pine, Offset(size.width * span.start/end, size.height/2),
                    Offset(size.width * span.end/end, size.height/2), strokeWidth = 3.dp.toPx())
                var lastX = -100f
                for (moment in plan.photos) {
                    val x = size.width * moment.displayStartStorySeconds/end
                    if (x - lastX < 3.dp.toPx()) continue
                    drawLine(Atlas.brass, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                    lastX = x
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            IconButton({ seek(0f); controls.reset() }, enabled = enabled) {
                Icon(Icons.Default.Replay, "처음으로")
            }
            IconButton({ jump(nearest - 1) }, enabled = nearest > 0 && enabled) {
                Icon(Icons.Default.SkipPrevious, "이전 장면")
            }
            FilledIconButton({
                if (running || controls.stepping) controls.pause() else playFrom(time)
            }, enabled = enabled, modifier = Modifier.width(78.dp).height(44.dp).testTag("review.play")) {
                Icon(if (running || controls.stepping) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (running || controls.stepping) "미리보기 일시 정지" else "영상 미리보기 재생", Modifier.size(28.dp))
            }
            IconButton({ jump(nearest + 1) }, enabled = nearest < scenes.lastIndex && enabled) {
                Icon(Icons.Default.SkipNext, "다음 장면")
            }
            IconButton({
                val start = !controls.stepping
                controls.reset()
                controls.stepping = start
            }, enabled = enabled && scenes.isNotEmpty()) {
                Icon(Icons.Default.Slideshow, if (controls.stepping) "넘기기 정지" else "장면 자동 넘기기")
            }
        }
        if (span != null && !full) {
            Surface(color = Atlas.well, shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("구간 반복", fontWeight = FontWeight.Bold, color = Atlas.pine, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text(clockText(span.start) + " – " + clockText(span.end), color = Atlas.pine,
                            fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        IconButton({ controls.loop = null; if (running) playFrom(time) }, Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, "반복 끄기", Modifier.size(18.dp))
                        }
                    }
                    RangeSlider(span.start..span.end, onValueChange = { value ->
                        val left = value.start
                        val right = value.endInclusive
                        if (right - left >= minOf(1f, end)) {
                            controls.pause()
                            seek(if (span.start != left) left else right)
                            controls.loop = ReviewSpan(left, right)
                        }
                    }, valueRange = 0f..end,
                        onValueChangeFinished = { controls.loop?.let { playFrom(it.start) } },
                        modifier = Modifier.fillMaxWidth().height(32.dp).testTag("review.range"))
                }
            }
        }
    }
}
