package com.smartalarm.core.alarm

import android.content.Context
import android.os.UserManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Whether credential-encrypted storage (and so the database) is available. */
interface DeviceState {
    fun isUserUnlocked(): Boolean
}

class AndroidDeviceState @Inject constructor(@ApplicationContext private val context: Context) : DeviceState {
    override fun isUserUnlocked(): Boolean = context.getSystemService(UserManager::class.java).isUserUnlocked
}
