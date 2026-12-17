package com.adadapted.android.sdk.core.ad

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.concurrency.Transporter
import com.adadapted.android.sdk.core.concurrency.TransporterCoroutineScope
import com.adadapted.android.sdk.core.device.DeviceInfoClient
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.interfaces.AdAdapter
import com.adadapted.android.sdk.core.interfaces.ZoneAdListener
import com.adadapted.android.sdk.core.log.AALogger
import com.adadapted.android.sdk.core.session.SessionClient
import java.util.concurrent.ConcurrentLinkedQueue

object AdClient {
    private var adapter: AdAdapter? = null
    private var transporter: TransporterCoroutineScope = Transporter()
    private val pendingRequests = ConcurrentLinkedQueue<() -> Unit>()

    fun fetchNewAd(
        zoneId: String,
        listener: ZoneAdListener,
        storeId: String = "",
        contextId: String = "",
        extra: String = ""
    ) {
        val adapter = adapter ?: run {
            pendingRequests.add { fetchNewAd(zoneId, listener, storeId, contextId, extra) }
            return
        }

        transporter.dispatchToThread {
            val sessionId = SessionClient.getSessionId()
            val deviceInfo = DeviceInfoClient.getCachedDeviceInfo()
            val adZoneData = adapter.requestAd(sessionId, deviceInfo, zoneId, storeId, contextId, extra)
            deliverResult(listener, adZoneData)
        }
    }

    //A failure handling the response must not crash the host app; the zone falls back to a failed load
    private fun deliverResult(listener: ZoneAdListener, adZoneData: AdZoneData?) {
        try {
            if (adZoneData != null) listener.onAdLoaded(adZoneData) else listener.onAdLoadFailed()
        } catch (e: Exception) {
            val message = e.message ?: e.toString()
            AALogger.logError("Ad response handling failed: $message")
            EventClient.trackSdkError(EventStrings.AD_RESPONSE_HANDLING_FAILED, message)
            if (adZoneData != null) deliverResult(listener, null)
        }
    }

    fun createInstance(adapter: AdAdapter, transporter: TransporterCoroutineScope) {
        AdClient.adapter = adapter
        AdClient.transporter = transporter

        // Process any pending requests now that adapter is available
        while (pendingRequests.isNotEmpty()) {
            pendingRequests.poll()?.invoke()
        }
    }
}
