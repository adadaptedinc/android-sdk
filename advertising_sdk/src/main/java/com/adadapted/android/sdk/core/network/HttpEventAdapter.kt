package com.adadapted.android.sdk.core.network

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.device.DeviceInfo
import com.adadapted.android.sdk.core.event.AdEvent
import com.adadapted.android.sdk.core.event.EventAdapter
import com.adadapted.android.sdk.core.event.EventRequestBuilder
import com.adadapted.android.sdk.core.event.SdkError
import com.adadapted.android.sdk.core.event.SdkEvent
import com.adadapted.android.sdk.core.log.AALogger
import io.ktor.client.HttpClient

internal class HttpEventAdapter(
    private val adEventUrl: String,
    private val sdkEventUrl: String,
    private val errorUrl: String,
    private val client: HttpClient = HttpConnector.client
) : EventAdapter {
    override suspend fun publishAdEvents(sessionId: String, deviceInfo: DeviceInfo, adEvents: List<AdEvent>) {
        reportingHttpFailure(EventStrings.AD_EVENT_TRACK_REQUEST_FAILED, adEventUrl) {
            client.postJson(adEventUrl, deviceInfo.appId, EventRequestBuilder.buildAdEventRequest(sessionId, deviceInfo, adEvents))
        }
    }

    override suspend fun publishSdkEvents(sessionId: String, deviceInfo: DeviceInfo, events: List<SdkEvent>) {
        reportingHttpFailure(EventStrings.SDK_EVENT_REQUEST_FAILED, sdkEventUrl) {
            client.postJson(sdkEventUrl, deviceInfo.appId, EventRequestBuilder.buildEventRequest(sessionId, deviceInfo, sdkEvents = events))
        }
    }

    //Only logged: reporting a failed error upload as another error would loop
    override suspend fun publishSdkErrors(sessionId: String, deviceInfo: DeviceInfo, errors: List<SdkError>) {
        try {
            client.postJson(errorUrl, deviceInfo.appId, EventRequestBuilder.buildEventRequest(sessionId, deviceInfo, sdkErrors = errors))
        } catch (e: Exception) {
            AALogger.logError("SDK Error Request Failed -> " + e.message)
        }
    }
}
