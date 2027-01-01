package com.traveler.feature.importtrip

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.traveler.MainActivity
import org.junit.Rule
import org.junit.Test

class NewTripOptionsAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun newTripsUsePhotosTimelineOrBackup() {
        compose.activityRule.scenario.onActivity { activity ->
            val vm = ImportTripViewModel(activity.application)
            activity.setContent { MaterialTheme { ImportTripScreen(vm, {}, {}) } }
        }

        fun checkNoDemos() {
            compose.onNodeWithText("먼저 둘러보기").assertDoesNotExist()
            compose.onNodeWithText("예시", substring = true).assertDoesNotExist()
        }

        compose.onNodeWithText("사진만 불러오기").assertIsDisplayed()
        checkNoDemos()
        compose.onNodeWithText("타임라인").performClick()
        compose.onNodeWithText("타임라인 JSON 선택").assertExists()
        checkNoDemos()
        compose.onNodeWithText("사진").performClick()
        compose.onNodeWithText("사진만 불러오기").performClick()
        compose.onNodeWithText("사진 선택 후 만들기").assertExists()
        compose.onNodeWithText("백업 복원").performClick()
        compose.onNodeWithText("백업·복원·휴지통").assertIsDisplayed()
    }
}
