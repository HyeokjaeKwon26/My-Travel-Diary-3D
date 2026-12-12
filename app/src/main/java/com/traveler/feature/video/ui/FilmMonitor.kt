package com.traveler.feature.video.ui

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.traveler.feature.map.Atlas
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.video.FilmFrames
import com.traveler.feature.video.FilmPlan
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import com.traveler.feature.video.PreviewRun
import com.traveler.feature.video.play
import java.util.concurrent.Executors

private data class Still(val time: Float, val bitmap: Bitmap)

/** One renderer per open plan. Discard intermediate slider positions, not the last seek. */
@Composable
internal fun FilmMonitor(plan: FilmPlan, theme: JourneyTheme, landscape: Boolean, at: Float,
                         large: Boolean, toggle: () -> Unit, run: PreviewRun?,
                         onRendered: (Float) -> Unit, onEnd: (PreviewRun) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val position = rememberUpdatedState(at)
    val request = rememberUpdatedState(run)
    val rendered = rememberUpdatedState(onRendered)
    val ended = rememberUpdatedState(onEnd)
    var silent by remember { mutableStateOf<PreviewRun?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember(plan, theme, landscape, retry) { mutableStateOf(false) }
    var still by remember(plan, theme, landscape, retry) { mutableStateOf<Still?>(null) }
    LaunchedEffect(plan, theme, landscape, retry) {
        try {
            // A GL context has thread affinity. Finish renderer cleanup even on a fast back gesture.
            Executors.newSingleThreadExecutor { r -> Thread(r, "Film preview") }.asCoroutineDispatcher().use { worker ->
                withContext(worker) {
                    delay(105)
                    FilmFrames.open(context, plan, theme, landscape).use { renderer ->
                        val owner = currentCoroutineContext().job
                        renderer.prepare(plan.seconds) { owner.ensureActive() }
                        snapshotFlow { request.value ?: position.value }.collectLatest { command ->
                            if (command is PreviewRun) {
                                renderer.play(context, plan, command,
                                    onFocusLost = { ended.value(command) },
                                    onSilent = { silent = command }
                                ) { seconds, frame ->
                                    withContext(Dispatchers.Main.immediate) {
                                        if (request.value === command) {
                                            still = Still(seconds, frame)
                                            rendered.value(seconds)
                                        } else frame.recycle()
                                    }
                                }
                                withContext(Dispatchers.Main.immediate) { ended.value(command) }
                            } else {
                                val seconds = command as Float
                                ensureActive()
                                val frame = renderer.draw(seconds)
                                ensureActive()
                                if (position.value == seconds && request.value == null) {
                                    withContext(Dispatchers.Main.immediate) {
                                        if (position.value == seconds && request.value == null) {
                                            still = Still(seconds, frame)
                                            rendered.value(seconds)
                                        } else frame.recycle()
                                    }
                                } else frame.recycle()
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.w("FilmMonitor", "Preview unavailable", e)
            error = true
            request.value?.let { ended.value(it) }
        }
    }
    Box(modifier.background(Color(0xff091c18), RoundedCornerShape(17.dp))
        .testTag("film.monitor"), contentAlignment = Alignment.Center) {
        val frame = still
        if (error && run != null) LaunchedEffect(run) { ended.value(run) }
        if (frame != null) Image(frame.bitmap.asImageBitmap(), "영상 장면 " + clockText(frame.time),
            Modifier.fillMaxSize().clickable(onClick = toggle).testTag("film.frame"), contentScale = ContentScale.Fit)
        if (error) {
            TextButton({ retry++ }) { Text("이 장면 다시 불러오기", color = Atlas.card) }
        } else if (frame == null || (run == null && frame.time != at)) {
            CircularProgressIndicator(Modifier.size(26.dp), color = Atlas.brass, strokeWidth = 2.dp)
        }
        IconButton(toggle, Modifier.align(Alignment.TopEnd)) {
            Icon(if (large) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                if (large) "편집으로 돌아가기" else "장면 크게 보기", tint = Color.White,
                modifier = Modifier.background(Atlas.hud, RoundedCornerShape(9.dp)).padding(5.dp))
        }
        if (run != null && silent === run) Text("소리 없이 미리보기", Modifier.align(Alignment.BottomCenter)
            .padding(9.dp).background(Atlas.hud, RoundedCornerShape(7.dp)).padding(6.dp),
            color = Atlas.card, fontSize = 12.sp)
        Text(theme.label, Modifier.align(Alignment.TopStart).padding(10.dp)
            .background(Atlas.hud, RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            color = Atlas.card, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
