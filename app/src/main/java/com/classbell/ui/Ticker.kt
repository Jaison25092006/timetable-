package com.classbell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import java.time.LocalDateTime

/**
 * A clock that recomposes its readers every [periodMillis].
 * One second on Home (live countdown), slower elsewhere.
 */
@Composable
fun rememberNow(periodMillis: Long = 1_000L): State<LocalDateTime> {
    val state = remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(periodMillis) {
        while (true) {
            state.value = LocalDateTime.now()
            delay(periodMillis)
        }
    }
    return state
}

/** Convenience for `val now = rememberNowValue()`. */
@Composable
fun rememberNowValue(periodMillis: Long = 1_000L): LocalDateTime {
    val now by rememberNow(periodMillis)
    return now
}
