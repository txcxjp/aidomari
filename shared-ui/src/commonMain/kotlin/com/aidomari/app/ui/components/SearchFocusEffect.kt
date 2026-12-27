package com.aidomari.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.first

/**
 * Creates a [FocusRequester] that requests focus and shows the soft keyboard once active.
 * If the host window is not focused on the first frame (e.g. a newly opened Dialog), it retries
 * once the window gains focus.
 */
@Composable
fun rememberAutoFocusRequester(active: Boolean = true): FocusRequester {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(active, keyboardController) {
        if (!active) return@LaunchedEffect
        withFrameNanos { }
        focusRequester.requestFocus()
        keyboardController?.show()
        if (!windowInfo.isWindowFocused) {
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    return focusRequester
}
