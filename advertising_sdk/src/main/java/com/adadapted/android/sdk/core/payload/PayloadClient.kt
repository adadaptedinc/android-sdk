package com.adadapted.android.sdk.core.payload

import com.adadapted.android.sdk.constants.EventParams
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.atl.AdditContent
import com.adadapted.android.sdk.core.atl.AddToListItem
import com.adadapted.android.sdk.core.concurrency.Transporter
import com.adadapted.android.sdk.core.concurrency.TransporterCoroutineScope
import com.adadapted.android.sdk.core.device.DeviceInfoClient
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.log.AALogger
import kotlin.jvm.Synchronized

object PayloadClient {
    private var adapter: PayloadAdapter? = null
    private var eventClient: EventClient? = null
    private var transporter: TransporterCoroutineScope = Transporter()
    private var deeplinkInProgress = false

    private fun trackPayload(content: AdditContent, result: String) {
        val event = PayloadEvent(content.payloadId, result)
        transporter.dispatchToThread {
            val deviceInfo = DeviceInfoClient.getCachedDeviceInfo()
            if (deviceInfo.udid.isNotEmpty()) {
                adapter?.publishEvent(deviceInfo, event)
            }
        }
    }

    @Synchronized
    fun pickupPayloads(callback: (content: List<AdditContent>) -> Unit) {
        if (deeplinkInProgress) {
            return
        }
        transporter.dispatchToThread {
            eventClient?.trackSdkEvent(EventStrings.PAYLOAD_PICKUP_ATTEMPT)
            val deviceInfo = DeviceInfoClient.getCachedDeviceInfo()
            if (deviceInfo.udid.isNotEmpty()) {
                adapter?.pickup(deviceInfo)?.let { deliverPayloads(callback, it) }
            }
        }
    }

    private fun deliverPayloads(callback: (content: List<AdditContent>) -> Unit, content: List<AdditContent>) {
        try {
            callback(content)
        } catch (e: Exception) {
            val message = e.message ?: e.toString()
            AALogger.logError("Payload pickup handling failed: $message")
            eventClient?.trackSdkError(EventStrings.PAYLOAD_PICKUP_HANDLING_FAILED, message)
        }
    }

    @Synchronized
    fun deeplinkInProgress() {
        deeplinkInProgress = true
    }

    @Synchronized
    fun deeplinkCompleted() {
        deeplinkInProgress = false
    }

    fun markContentAcknowledged(content: AdditContent) {
        transporter.dispatchToThread {
            eventClient?.trackSdkEvent(
                EventStrings.ADDIT_ADDED_TO_LIST,
                mapOf(EventParams.PAYLOAD_ID to content.payloadId, EventParams.SOURCE to content.additSource)
            )
            if (content.isPayloadSource) {
                trackPayload(content, "delivered")
            }
        }
    }

    fun markContentItemAcknowledged(content: AdditContent, item: AddToListItem) {
        transporter.dispatchToThread {
            eventClient?.trackSdkEvent(
                EventStrings.ADDIT_ITEM_ADDED_TO_LIST,
                mapOf(
                    EventParams.PAYLOAD_ID to content.payloadId,
                    EventParams.TRACKING_ID to item.trackingId,
                    EventParams.ITEM_NAME to item.title,
                    EventParams.SOURCE to content.additSource
                )
            )
        }
    }

    fun markContentDuplicate(content: AdditContent) {
        transporter.dispatchToThread {
            eventClient?.trackSdkEvent(
                EventStrings.ADDIT_DUPLICATE_PAYLOAD,
                mapOf(EventParams.PAYLOAD_ID to content.payloadId)
            )
            if (content.isPayloadSource) {
                trackPayload(content, "duplicate")
            }
        }
    }

    fun markContentFailed(content: AdditContent, message: String) {
        transporter.dispatchToThread {
            eventClient?.trackSdkError(
                EventStrings.ADDIT_CONTENT_FAILED,
                message,
                mapOf(EventParams.PAYLOAD_ID to content.payloadId)
            )
            if (content.isPayloadSource) {
                trackPayload(content, "rejected")
            }
        }
    }

    fun markContentItemFailed(content: AdditContent, item: AddToListItem, message: String) {
        transporter.dispatchToThread {
            eventClient?.trackSdkError(
                EventStrings.ADDIT_CONTENT_ITEM_FAILED,
                message,
                mapOf(EventParams.PAYLOAD_ID to content.payloadId, EventParams.TRACKING_ID to item.trackingId)
            )
        }
    }

    fun createInstance(
        adapter: PayloadAdapter,
        eventClient: EventClient,
        transporter: TransporterCoroutineScope
    ) {
        PayloadClient.adapter = adapter
        PayloadClient.eventClient = eventClient
        PayloadClient.transporter = transporter
    }
}