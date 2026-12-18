package com.shizhang.ledger.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CaptureRuntimeState(
    val connected: Boolean = false,
    val lastCaptureAt: Long? = null,
    val lastMessage: String? = null,
)

class CaptureRuntime {
    private val mutable = MutableStateFlow(CaptureRuntimeState())
    val state: StateFlow<CaptureRuntimeState> = mutable.asStateFlow()

    fun update(transform: (CaptureRuntimeState) -> CaptureRuntimeState) {
        mutable.value = transform(mutable.value)
    }
}
