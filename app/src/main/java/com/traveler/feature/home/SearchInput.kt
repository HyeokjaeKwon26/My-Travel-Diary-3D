package com.traveler.feature.home

import androidx.compose.runtime.*

@Composable
internal fun appliedSearch(raw: String, size: Int, controls: Any? = null): String {
    var result by remember { mutableStateOf(raw) }
    var previous by remember { mutableStateOf(controls) }
    LaunchedEffect(raw, size, controls) {
        val immediate = previous != controls
        previous = controls
        result = settleSearch(raw, size, immediate)
    }
    return if (raw.isBlank() || size < 24) raw else result
}
