package com.traveler.feature.home

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.traveler.MainActivity
import com.traveler.core.tasks.TravelTask
import com.traveler.feature.map.PlaybackControls
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ResponsiveLibraryAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun offlineNotesAndUpdateCheckRemainReachable() {
        var checks = 0
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent { MaterialTheme { AppInfoTitle { checks++ } } }
        }
        compose.onNodeWithContentDescription("앱 정보").performClick()
        compose.onNodeWithText("이번 버전에서 달라진 점").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(com.traveler.R.string.release_summary)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("이 기기의 성능 기록").performScrollTo().performClick()
        compose.onNodeWithText("업데이트 확인").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, checks) }
    }

    @Test fun splitPhoneAndTabletKeepControlsAndSeekAccessible() {
        val viewport = mutableStateOf(320 to 2f)
        var unit = 0f
        var speed = 0
        var close = 0
        var backup = 0
        compose.activityRule.scenario.onActivity { it.setContent {
            MaterialTheme {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val (width, scale) = viewport.value
                    val px = constraints.maxWidth.toFloat() / width
                    SideEffect { unit = px }
                    CompositionLocalProvider(LocalDensity provides Density(px, scale)) {
                        Column(Modifier.width(width.dp)) {
                            LibraryBar({}, { backup++ }) { compact -> TaskButton(0,compact) {} }
                            PlaybackControls(.3f,"3:18 / 8:16",true,.5f,true,false,true,
                                {}, {}, {}, {}, {}, { speed++ }, {}, {}, { close++ })
                        }
                    }
                }
            }
        } }
        val labels = listOf("지도 테마", "Pause", "Restart", "Playback speed", "Mute music", "Fullscreen", "Exit Playback")
        for ((width,scale) in listOf(320 to 2f, 280 to 2f, 240 to 1.5f, 320 to 1f, 840 to 1f)) {
            compose.runOnIdle { viewport.value = width to scale }
            compose.waitForIdle()
            val bar = compose.onNodeWithTag("playback-controls").fetchSemanticsNode().boundsInRoot
            val seek = compose.onNodeWithTag("playback-seek").fetchSemanticsNode().boundsInRoot
            assertTrue("seek on $width",seek.width >= unit*65-2)
            val bounds = labels.map { label ->
                val rect = compose.onNodeWithContentDescription(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue("$label clipped at $width", rect.left >= bar.left && rect.right <= bar.right)
                assertTrue("$label size on $width ($rect, $unit)", minOf(rect.width,rect.height) >= 48*unit-2)
                rect
            }
            for ((i,a) in bounds.withIndex()) for (b in bounds.drop(i+1)) {
                assertFalse("overlap at $width", a.overlaps(b))
            }
            if (width < 360) {
                compose.onNodeWithContentDescription("백업·복원·휴지통").assertIsDisplayed().performClick()
                compose.onNodeWithContentDescription("작업").assertIsDisplayed()
            } else {
                compose.onNodeWithText("백업").assertIsDisplayed().performClick()
                assertEquals(bounds[0].center.y,bounds[1].center.y,1f)
            }
            compose.onNodeWithContentDescription("업데이트 확인").assertIsDisplayed()
            compose.onNodeWithContentDescription("Playback speed").performClick()
            compose.onNodeWithContentDescription("Exit Playback").performClick()
        }
        compose.runOnIdle { assertEquals(5,speed); assertEquals(5,close); assertEquals(5,backup) }
    }

    @Test fun emptyHomeScrollAndArchiveNavigationAtDoubleFont() {
        var open by mutableStateOf(false)
        compose.activityRule.scenario.onActivity { activity -> activity.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density,2f)) {
                MaterialTheme {
                    Box(Modifier.width(320.dp).height(180.dp)) { EmptyStateView { open = true } }
                    if (open) LibraryManagerDialog({}, { open = false })
                }
            }
        } }
        compose.onNodeWithText("여행 만들기").performScrollTo().assertIsDisplayed().performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("복원").fetchSemanticsNodes().isNotEmpty() }
        val list = compose.onNodeWithTag("recovery-list")
        list.performScrollToNode(hasText("ZIP · JSON 검사 및 복원"))
        compose.onNodeWithText("ZIP · JSON 검사 및 복원").assertIsDisplayed()
        list.performScrollToNode(hasText("휴지통"))
        compose.onNodeWithText("휴지통").performClick()
        list.performScrollToNode(hasText("백업"))
        compose.onNodeWithText("백업").performClick()
        list.performScrollToNode(hasText("전체 선택"))
        compose.onNodeWithText("전체 선택").assertIsDisplayed()
        compose.onNodeWithContentDescription("닫기").performClick()
        compose.onNodeWithTag("recovery-list").assertDoesNotExist()
    }

    @Test fun recoveredJobSupersedesOldRetryAndPendingWorkStaysFirst() {
        val failed = TravelTask(kind="VIDEO",label="video",status="INTERRUPTED")
        val done = failed.copy(id="retry",status="DONE")
        val other = TravelTask(kind="BACKUP", label="backup", status="FAILED")
        val active = TravelTask(kind="VIDEO",label="video")
        val tasks = listOf(done,other,failed,active)
        assertFalse(canRetryTask(failed,tasks))
        assertTrue(canRetryTask(other,tasks))
        assertEquals(listOf(active,other,done,failed),orderTaskHistory(tasks))
    }
}
