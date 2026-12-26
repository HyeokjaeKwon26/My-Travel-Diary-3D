package com.traveler.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Actual window width includes split-screen resizing. Keep every action on a full touch target. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun LibraryBar(
    onCheckUpdate: () -> Unit, openBackup: () -> Unit,
    tasks: @Composable (compact: Boolean) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 340.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        TopAppBar(
            title = { AppInfoTitle(compact, onCheckUpdate) },
            actions = {
                IconButton(onClick = onCheckUpdate) { Icon(Icons.Default.SystemUpdate, "업데이트 확인") }
                tasks(compact)
                if (compact) IconButton(onClick = openBackup) { Icon(Icons.Default.Backup, "백업·복원·휴지통") }
                else TextButton(onClick = openBackup) { Text("백업") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
        )
    }
}

@Composable internal fun TaskButton(active: Int, compact: Boolean, show: () -> Unit) {
    if (!compact) TextButton(onClick = show) { Text(if (active == 0) "작업" else "작업 $active") }
    else IconButton(onClick = show) {
        BadgedBox(badge = { if (active > 0) Badge() }) {
            Icon(Icons.Default.Checklist, if (active == 0) "작업" else "작업 · 진행 중 ${active}개")
        }
    }
}

/** Scroll the body independently so close remains reachable in a short window. */
@Composable internal fun RecoveryDialog(
    title: String, close: () -> Unit, state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 640.dp).fillMaxWidth().heightIn(max = 780.dp),
            shape = MaterialTheme.shapes.extraLarge, tonalElevation = 4.dp) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (state.canScrollBackward) IconButton({ scope.launch { state.scrollToItem(0) } }) {
                        Icon(Icons.Default.VerticalAlignTop, "맨 위로")
                    }
                    IconButton(close) { Icon(Icons.Default.Close, "닫기") }
                }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().testTag("recovery-list"), state,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 8.dp), content = content)
            }
        }
    }
}

internal enum class LibrarySection(val title: String) {
    BACKUP("백업"), RESTORE("복원"), TRASH("휴지통")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun LibrarySections(current: LibrarySection, busy: Boolean, open: (LibrarySection) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LibrarySection.entries.forEach { section ->
            FilterChip(selected = section == current, onClick = { open(section) },
                enabled = !busy, label = { Text(section.title) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}
