package com.adadapted.android.sdk.core.network

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.ad.AdZoneData
import com.adadapted.android.sdk.core.ad.AdZoneResponse
import com.adadapted.android.sdk.core.ad.ZoneAdRequest
import com.adadapted.android.sdk.core.device.DeviceInfo
import com.adadapted.android.sdk.core.interfaces.AdAdapter
import io.ktor.client.HttpClient
import io.ktor.client.call.body

internal class HttpAdAdapter(
    private val zoneAdRequestUrl: String,
    private val client: HttpClient = HttpConnector.client
) : AdAdapter {
    override suspend fun requestAd(
        sessionId: String,
        deviceInfo: DeviceInfo,
        zoneId: String,
        storeId: String,
        contextId: String,
        extra: String
    ): AdZoneData? {
        val zoneAdRequest = ZoneAdRequest(
            sdkId = deviceInfo.sdkVersion,
            bundleId = deviceInfo.bundleId,
            userId = deviceInfo.udid,
            zoneId = zoneId,
            storeId = storeId,
            contextId = contextId,
            sessionId = sessionId,
            extra = extra
        )
        return reportingHttpFailure(EventStrings.AD_REQUEST_FAILED, zoneAdRequestUrl) {
            //Otherwise a 5xx JSON body decodes as a no-fill
            client.postJson(zoneAdRequestUrl, deviceInfo.appId, zoneAdRequest, requireSuccess = true)
                .body<AdZoneResponse>()
                .data
        }
    }
}
