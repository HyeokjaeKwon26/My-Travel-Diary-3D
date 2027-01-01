package com.traveler.feature.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Compact live-player chrome. Every button retains a 48dp touch target. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackControls(
    progress: Float, timeLabel: String, isPlaying: Boolean, speed: Float,
    musicEnabled: Boolean, fullscreen: Boolean, canToggleFullscreen: Boolean,
    onPressChanged: (Boolean) -> Unit, onSeek: (Float) -> Unit, onSeekFinished: () -> Unit,
    onPlayPause: () -> Unit, onRestart: () -> Unit, onSpeed: () -> Unit,
    onMusic: () -> Unit, onFullscreen: () -> Unit, onClose: () -> Unit,
    modifier: Modifier = Modifier, marks: JourneyMarks = JourneyMarks()
) {
    var choosing by remember { mutableStateOf(false) }
    var resume by remember { mutableStateOf(false) }
    val change = LocalThemeChange.current
    if (choosing) {
        val close = {
            choosing = false
            if (resume && !isPlaying) onPlayPause()
        }
        ThemeSheet(LocalMapTheme.current, false, close) { change(it); close() }
    }
    val pressChanged by rememberUpdatedState(onPressChanged)
    BoxWithConstraints(modifier.fillMaxWidth().testTag("playback-controls")
         .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99101A22))))
        // The inline map is already inside the diary's safe content area; adding
        // navigation insets there would create an empty strip above the diary.
        .then(if (fullscreen) Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)) else Modifier)
        .padding(horizontal = 6.dp)
        .background(mapHud, RoundedCornerShape(mapCorner))
        .border(1.dp, mapEdge, RoundedCornerShape(mapCorner))
        .padding(horizontal = 8.dp)
        .pointerInput(Unit) {
            // Observe without consuming: sliders/buttons still own their gestures.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                pressChanged(true)
                try {
                    do { val event = awaitPointerEvent(PointerEventPass.Initial) }
                    while (event.changes.any { it.pressed })
                } finally { pressChanged(false) }
            }
        }) {
        val scale = LocalDensity.current.fontScale
        val oneRow = maxWidth >= 600.dp && scale <= 1.3f
        val fixed = if (canToggleFullscreen) 4 else 3 // play, mute, full screen, close
        val wrap = maxWidth < 48.dp * (fixed + 1)
        val moveRestart = !wrap && maxWidth < 48.dp * (fixed + 1) + (if (scale > 1.4f) 68.dp else 48.dp)
        val speedBudget = maxWidth - 48.dp * (fixed + if (moveRestart) 0 else 1)
        val speedWidth = if (scale <= 1.4f || wrap) 48.dp else speedBudget.coerceIn(48.dp,68.dp)
        val clockWidth = (maxWidth - (if (moveRestart) 96.dp else 48.dp) - 88.dp).coerceAtLeast(42.dp)
        val clock: @Composable () -> Unit = {
            IconButton(onClick = {
                resume = isPlaying
                if (isPlaying) onPlayPause()
                choosing = true
            }, modifier = Modifier.size(48.dp).testTag("playback-theme")) {
                Icon(Icons.Default.Palette, "지도 테마", tint = Atlas.paper, modifier = Modifier.size(21.dp))
            }
            Text(timeLabel, color = Atlas.brass, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2,
                modifier = Modifier.widthIn(max = clockWidth).testTag("playback-time"))
            if (moveRestart) ControlIcon(Icons.Default.Refresh, "Restart", onRestart)
        }
        val seek: @Composable (Modifier) -> Unit = { seekModifier ->
            Slider(value = progress, onValueChange = onSeek, onValueChangeFinished = onSeekFinished,
                modifier = seekModifier.testTag("playback-seek")
                    .semantics { contentDescription = "Playback position" },
                thumb = { Box(Modifier.size(15.dp).background(Atlas.card, CircleShape)
                    .border(3.dp, Atlas.amber, CircleShape)) },
                track = { JourneyRule(progress, marks, Modifier.fillMaxWidth()) })
        }
        val actions: @Composable RowScope.() -> Unit = {
            ControlIcon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (isPlaying) "Pause" else "Play", onPlayPause)
            if (!moveRestart) ControlIcon(Icons.Default.Refresh, "Restart", onRestart)
            if (!oneRow && !wrap) Spacer(Modifier.weight(1f))
            TextButton(onClick = onSpeed, modifier = Modifier.size(speedWidth,48.dp)
                .semantics { contentDescription = "Playback speed" }, contentPadding = PaddingValues(0.dp)) {
                Text("${if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()}×", color = Color.White, fontSize = (12f * minOf(1f, speedWidth.value / (36f * scale))).sp, maxLines = 1, softWrap = false)
            }
            ControlIcon(if (musicEnabled) Icons.Default.MusicNote else Icons.Default.MusicOff,
                if (musicEnabled) "Mute music" else "Enable music", onMusic)
            if (canToggleFullscreen) ControlIcon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                if (fullscreen) "Exit fullscreen" else "Fullscreen", onFullscreen)
            ControlIcon(Icons.Default.Close, "Exit Playback", onClose)
        }
        if (oneRow) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            clock()
            seek(Modifier.weight(1f).height(48.dp).padding(horizontal = 8.dp))
            actions()
        } else Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                clock()
                seek(Modifier.weight(1f).height(48.dp).padding(start = 8.dp))
            }
            if (wrap) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { actions() }
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

@Composable
private fun ControlIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        val primary = label == "Play" || label == "Pause"
        val accent = label == "Mute music"
        Box(Modifier.size(if (primary) 40.dp else 36.dp)
            .background(if (primary) Atlas.brass else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = if (primary) Atlas.deep else if (accent) Atlas.brass else Atlas.paper,
                modifier = Modifier.size(if (primary) 25.dp else 21.dp))
        }
    }
}
