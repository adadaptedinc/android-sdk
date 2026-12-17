package com.adadapted.android.sdk.core.keyword

import com.adadapted.android.sdk.core.device.DeviceInfo

interface InterceptAdapter {
    suspend fun retrieve(sessionId: String, deviceInfo: DeviceInfo): InterceptData?
    suspend fun sendEvents(sessionId: String, deviceInfo: DeviceInfo, events: Set<InterceptEvent>)
}
