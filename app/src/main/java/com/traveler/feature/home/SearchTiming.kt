package com.traveler.feature.home

import kotlinx.coroutines.delay

/** Keep short lists instantaneous. Filter changes and explicit IME actions never wait for typing. */
internal suspend fun settleSearch(text: String, size: Int, immediate: Boolean): String {
    if (!immediate && text.isNotBlank() && size >= 24) delay(220)
    return text
}
