package com.adadapted.android.sdk.core.network

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.device.DeviceInfo
import com.adadapted.android.sdk.core.keyword.InterceptAdapter
import com.adadapted.android.sdk.core.keyword.InterceptData
import com.adadapted.android.sdk.core.keyword.InterceptEvent
import com.adadapted.android.sdk.core.keyword.InterceptEventWrapper
import com.adadapted.android.sdk.core.keyword.InterceptResponse
import com.adadapted.android.sdk.core.keyword.KeywordRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body

internal class HttpInterceptAdapter(
    private val keywordRequestUrl: String,
    private val eventUrl: String,
    private val client: HttpClient = HttpConnector.client
) : InterceptAdapter {
    override suspend fun retrieve(sessionId: String, deviceInfo: DeviceInfo): InterceptData? {
        val keywordRequest = KeywordRequest(
            sdkId = deviceInfo.sdkVersion,
            bundleId = deviceInfo.bundleId,
            userId = deviceInfo.udid,
            zoneId = "",
            sessionId = sessionId,
            extra = ""
        )
        return reportingHttpFailure(EventStrings.KI_INIT_REQUEST_FAILED, keywordRequestUrl) {
            client.postJson(keywordRequestUrl, deviceInfo.appId, keywordRequest).body<InterceptResponse>().data
        }
    }

    override suspend fun sendEvents(sessionId: String, deviceInfo: DeviceInfo, events: Set<InterceptEvent>) {
        val request = InterceptEventWrapper(
            sessionId,
            deviceInfo.appId,
            deviceInfo.udid,
            deviceInfo.sdkVersion,
            events
        )
        reportingHttpFailure(EventStrings.KI_EVENT_REQUEST_FAILED, eventUrl) {
            client.postJson(eventUrl, deviceInfo.appId, request)
        }
    }
}
