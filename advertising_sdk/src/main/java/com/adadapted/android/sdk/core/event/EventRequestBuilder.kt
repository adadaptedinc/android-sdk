package com.adadapted.android.sdk.core.event

import com.adadapted.android.sdk.core.device.DeviceInfo

object EventRequestBuilder {
    fun buildAdEventRequest(sessionId: String, deviceInfo: DeviceInfo, adEvents: List<AdEvent>): AdEventRequest {
        deviceInfo.run {
            return AdEventRequest(
                sessionId,
                deviceInfo.appId,
                deviceInfo.udid,
                deviceInfo.sdkVersion,
                adEvents
            )
        }
    }

    fun buildEventRequest(sessionId: String, deviceInfo: DeviceInfo, sdkEvents: List<SdkEvent> = emptyList(), sdkErrors: List<SdkError> = emptyList()): EventRequest {
        deviceInfo.run {
            return EventRequest(
                sessionId,
                appId,
                bundleId,
                bundleVersion,
                udid,
                deviceName,
                deviceUdid,
                os,
                osv,
                locale,
                timezone,
                carrier,
                dw,
                dh,
                density,
                sdkVersion,
                if (isAllowRetargetingEnabled) 1 else 0,
                sdkEvents,
                sdkErrors
            )
        }
    }
}