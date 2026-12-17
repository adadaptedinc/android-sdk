package com.adadapted.android.sdk.core.network

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.atl.AddItContentParser
import com.adadapted.android.sdk.core.atl.AdditContent
import com.adadapted.android.sdk.core.device.DeviceInfo
import com.adadapted.android.sdk.core.payload.PayloadAdapter
import com.adadapted.android.sdk.core.payload.PayloadEvent
import com.adadapted.android.sdk.core.payload.PayloadRequestBuilder
import com.adadapted.android.sdk.core.payload.PayloadResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body

internal class HttpPayloadAdapter(
    private val pickupUrl: String,
    private val trackUrl: String,
    private val client: HttpClient = HttpConnector.client
) : PayloadAdapter {
    override suspend fun pickup(deviceInfo: DeviceInfo): List<AdditContent>? =
        reportingHttpFailure(EventStrings.PAYLOAD_PICKUP_REQUEST_FAILED, pickupUrl) {
            val response = client.postJson(pickupUrl, deviceInfo.appId, PayloadRequestBuilder.buildRequest(deviceInfo))
            AddItContentParser.generateAddItContentFromPayloads(response.body<PayloadResponse>())
        }

    override suspend fun publishEvent(deviceInfo: DeviceInfo, event: PayloadEvent) {
        reportingHttpFailure(EventStrings.PAYLOAD_EVENT_REQUEST_FAILED, trackUrl) {
            client.postJson(trackUrl, deviceInfo.appId, PayloadRequestBuilder.buildEventRequest(deviceInfo, event))
        }
    }
}
