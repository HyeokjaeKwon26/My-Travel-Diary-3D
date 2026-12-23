package com.traveler.feature.home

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

@Composable
internal fun AppInfoTitle(onCheckUpdate: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val appName = stringResource(R.string.app_name)
    Row(
        Modifier.heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "앱 정보 열기") { open = true },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(appName, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold,
            fontSize = 18.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                            HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            Text("제작자", style = MaterialTheme.typography.labelLarge, color = Atlas.copper)
                            Text("Hyeokjae Kwon, M.D., Ph.D.", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            InfoLink("제작자 홈페이지", "https://hyeokjaekwon26.github.io/")
                            InfoLink("GitHub 프로젝트", "https://github.com/${UpdatePolicy.repository(BuildConfig.APPLICATION_ID)}")
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically) {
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
