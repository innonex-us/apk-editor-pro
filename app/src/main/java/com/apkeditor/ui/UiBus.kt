package com.apkeditor.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** App-wide messages. Collect on the main dispatcher and show them in the root snackbar. */
class UiBus {
    private val events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val messages = events.asSharedFlow()

    fun show(message: String) {
        events.tryEmit(message)
    }
}
