package com.adadapted.android.sdk.core.atl

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.payload.PayloadClient

data class AdditContent(
    val payloadId: String,
    val message: String,
    val image: String,
    val type: Int,
    private val source: String,
    val additSource: String,
    private val items: List<AddToListItem>,
    private val payloadClient: PayloadClient = PayloadClient,
    private val eventClient: EventClient = EventClient
) : TrackedAddToListContent(items) {

    internal object AdditSources {
        const val DEEPLINK = "deeplink"
        const val PAYLOAD = "payload"
    }

    init {
        if (items.isEmpty()) {
            eventClient.trackSdkError(
                EventStrings.ADDIT_PAYLOAD_IS_EMPTY,
                "Payload $payloadId has empty payload"
            )
        }
    }

    val isPayloadSource: Boolean
        get() = additSource == AdditSources.PAYLOAD

    @Synchronized
    fun duplicate() {
        if (markHandled()) payloadClient.markContentDuplicate(this)
    }

    override fun onAcknowledged() = payloadClient.markContentAcknowledged(this)

    override fun onItemAcknowledged(item: AddToListItem) = payloadClient.markContentItemAcknowledged(this, item)

    override fun onFailed(message: String) = payloadClient.markContentFailed(this, message)

    override fun onItemFailed(item: AddToListItem, message: String) =
        payloadClient.markContentItemFailed(this, item, message)

    override fun getSource(): String = source
}
