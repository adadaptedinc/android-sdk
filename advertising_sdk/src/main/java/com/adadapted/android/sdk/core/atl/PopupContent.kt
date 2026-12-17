package com.adadapted.android.sdk.core.atl

import com.adadapted.android.sdk.constants.EventParams
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.event.EventClient

class PopupContent(val payloadId: String, items: List<AddToListItem>) : TrackedAddToListContent(items) {

    override fun onAcknowledged() = EventClient.trackSdkEvent(
        EventStrings.POPUP_ADDED_TO_LIST,
        mapOf(EventParams.PAYLOAD_ID to payloadId)
    )

    override fun onItemAcknowledged(item: AddToListItem) = EventClient.trackSdkEvent(
        EventStrings.POPUP_ITEM_ADDED_TO_LIST,
        mapOf(
            EventParams.PAYLOAD_ID to payloadId,
            EventParams.TRACKING_ID to item.trackingId,
            EventParams.ITEM_NAME to item.title
        )
    )

    override fun onFailed(message: String) = EventClient.trackSdkError(
        EventStrings.POPUP_CONTENT_FAILED,
        message,
        mapOf(EventParams.PAYLOAD_ID to payloadId)
    )

    override fun onItemFailed(item: AddToListItem, message: String) = EventClient.trackSdkError(
        EventStrings.POPUP_CONTENT_ITEM_FAILED,
        message,
        mapOf(EventParams.PAYLOAD_ID to payloadId, EventParams.TRACKING_ID to item.trackingId)
    )

    override fun getSource(): String = AddToListContent.Sources.IN_APP

    companion object {
        fun createPopupContent(payloadId: String, items: List<AddToListItem>): PopupContent {
            return PopupContent(payloadId, items)
        }
    }
}
