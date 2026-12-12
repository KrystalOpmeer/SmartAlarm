package com.smartalarm.core.domain

import java.time.Instant
import java.time.ZoneId

/**
 * The only way code outside the decision engine reads the clock, so tests can fix it.
 * [zone] is read on every call: the device time zone can change while the process runs.
 */
interface TimeSource {
    fun now(): Instant
    fun zone(): ZoneId
}

object SystemTimeSource : TimeSource {
    override fun now(): Instant = Instant.now()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}
