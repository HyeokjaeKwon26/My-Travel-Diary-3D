package com.traveler.feature.home

import com.traveler.core.diagnostics.SessionMetrics
import com.traveler.core.diagnostics.Operation
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.traveler.BuildConfig
import com.traveler.R
import com.traveler.core.update.UpdatePolicy
import com.traveler.feature.map.Atlas

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppInfoTitle(compact: Boolean = false, onCheckUpdate: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val appName = stringResource(R.string.app_name)
    Row(
        Modifier.heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "앱 정보 열기") { open = true },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(if (compact) appName.substringAfterLast(' ') else appName, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold,
            fontSize = 18.sp, lineHeight = 21.sp, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Outlined.Info, "앱 정보", Modifier.size(20.dp), tint = Atlas.pine)
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }) {
            MaterialTheme(colorScheme = Atlas.palette) {
                Surface(shape = RoundedCornerShape(24.dp), color = Atlas.card) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        Surface(color = Atlas.pine, contentColor = Atlas.card) {
                            Row(Modifier.fillMaxWidth().padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(shape = RoundedCornerShape(14.dp), color = Atlas.deep) {
                                    // The launcher wraps this PNG in an inset drawable, which Compose cannot decode.
                                    Image(painterResource(R.drawable.launcher_folded_map),
                                        contentDescription = null, modifier = Modifier.size(50.dp).padding(5.dp))
                                }
                                Column {
                                    Text(appName, style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold)
                                    Text("버전 ${BuildConfig.VERSION_NAME} · 빌드 ${BuildConfig.VERSION_CODE}",
                                        style = MaterialTheme.typography.bodyMedium, color = Atlas.brass)
                                }
                            }
                        }
                        Column(Modifier.padding(horizontal = 22.dp, vertical = 18.dp)) {
                            Text(stringResource(R.string.app_summary), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(12.dp))
                            Surface(color = Atlas.pine.copy(alpha = .07f), shape = RoundedCornerShape(14.dp)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("이번 버전에서 달라진 점", color = Atlas.pine,
                                        style = MaterialTheme.typography.titleSmall)
                                    Text("지명과 경로가 겹치는지 확인하고, 영상에서 지도가 잘리지 않도록 확대 범위를 조정합니다.",
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("사진 분석 중 기기 상태에 맞춰 처리량을 조절합니다. 분할 백업을 저장할 때는 복원 과정도 미리 확인합니다.",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            Text("제작자", style = MaterialTheme.typography.labelLarge, color = Atlas.copper)
                            Text("Hyeokjae Kwon, M.D., Ph.D.", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            InfoLink("제작자 홈페이지", "https://hyeokjaekwon26.github.io/")
                            Text("여행을 다시 즐기는 방법",style=MaterialTheme.typography.titleMedium)
                            Text("서재  ·  검색창 오른쪽에서 검색 방법과 지난 이맘때 추천을 관리하세요.")
                            Text("사진 취향  ·  원하는 주제와 학습 강도를 정할 수 있습니다.")
                            Text("영상 장면 편집  ·  이야기 자동 편집으로 사진마다 보여 줄 시간을 제안받으세요.")
                            Text("사진책 → 더보기  ·  자동 편집, PDF와 오프라인 HTML 저장을 제공합니다.")
                            Text("공개 전 위치 보호  ·  경로 카드를 저장하기 전에 가려진 구간을 확인하세요.")
                            SessionReport()
                            InfoLink("GitHub 프로젝트", "https://github.com/${UpdatePolicy.repository(BuildConfig.APPLICATION_ID)}")
                            Spacer(Modifier.height(10.dp))
                            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { open = false }) { Text("닫기") }
                                Spacer(Modifier.width(10.dp))
                                Button(onClick = { open = false; onCheckUpdate() }) { Text("업데이트 확인") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionReport() {
    val scenes = com.traveler.core.media.SceneAnalysis
    var photo by remember { mutableStateOf(scenes.summary()) }
    var visible by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf(SessionMetrics.snapshot()) }
    TextButton(onClick = { photo=scenes.summary(); data = SessionMetrics.snapshot(); visible = !visible }) {
        Text(if (visible) "성능 기록 접기" else "이 기기의 성능 기록")
    }
    if (visible) {
        Text("이번 실행 중 항목별 최근 128건까지 집계합니다. 외부로 보내지 않습니다.",
            style = MaterialTheme.typography.bodySmall)
        if (photo.isNotEmpty()) Text(photo, style = MaterialTheme.typography.bodySmall)
        if (data.isEmpty() && photo.isEmpty()) Text("아직 측정한 작업이 없습니다.")
        data.forEach { metric ->
            Text(metric.op.caption, color = Atlas.pine, fontWeight = FontWeight.Bold)
            Text("성공 ${metric.successes} · 실패 ${metric.errors} · 취소 ${metric.cancelled}",
                style = MaterialTheme.typography.bodySmall)
            if (metric.successes > 0) Text("중앙값 ${metric.median} ms · P95 ${metric.p95} ms",
                style = MaterialTheme.typography.bodySmall)
        }
        Row {
            TextButton(onClick = { photo=scenes.summary(); data = SessionMetrics.snapshot() }) { Text("새로고침") }
            TextButton(onClick = { SessionMetrics.clear(); scenes.clear(); photo=""; data = emptyList() }) { Text("기록 지우기") }
        }
    }
}

@Composable
private fun InfoLink(label: String, url: String) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) {
        try {
            handler.openUri(url)
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, "링크를 열 수 있는 브라우저가 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Atlas.pine, style = MaterialTheme.typography.bodyLarge)
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp), tint = Atlas.pine)
    }
}
