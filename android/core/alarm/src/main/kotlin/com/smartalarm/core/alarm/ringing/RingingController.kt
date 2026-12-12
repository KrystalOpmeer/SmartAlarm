package com.smartalarm.core.alarm.ringing

import com.smartalarm.core.alarm.RingContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Starts and stops the ringing service. */
interface RingingController {
    fun start(ring: RingContext)
    fun stop()
}

/** What is ringing right now, for the ringing screen. Null when nothing rings. */
@Singleton
class RingingState @Inject constructor() {
    private val current = MutableStateFlow<RingContext?>(null)
    val ringing: StateFlow<RingContext?> = current.asStateFlow()

    fun set(ring: RingContext?) {
        current.value = ring
    }
}
