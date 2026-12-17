package com.adadapted.android.sdk.core.interfaces

import com.adadapted.android.sdk.core.ad.AdZoneData
import com.adadapted.android.sdk.core.device.DeviceInfo

interface AdAdapter {
    //Null when the request failed; an empty AdZoneData is a no-fill
    suspend fun requestAd(
        sessionId: String,
        deviceInfo: DeviceInfo,
        zoneId: String,
        storeId: String = "",
        contextId: String = "",
        extra: String = ""
    ): AdZoneData?
}
