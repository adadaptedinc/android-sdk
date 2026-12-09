package com.adadapted.android.sdk.core.ad

import com.adadapted.android.sdk.constants.EventParams
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.atl.AddToListContent
import com.adadapted.android.sdk.core.atl.AddToListItem
import com.adadapted.android.sdk.core.atl.TrackedAddToListContent
import com.adadapted.android.sdk.core.event.EventClient

class AdContent private constructor(
    private val ad: Ad,
    items: List<AddToListItem>,
    private val eventClient: EventClient = EventClient
) : TrackedAddToListContent(items) {

    init {
        if (items.isEmpty()) {
            eventClient.trackSdkError(EventStrings.AD_PAYLOAD_IS_EMPTY, "Ad ${ad.id} has empty payload")
        }
    }

    val zoneId: String
        get() = ad.zoneId

    override fun onAcknowledged() = eventClient.trackInteraction(ad)

    override fun onItemAcknowledged(item: AddToListItem) = eventClient.trackSdkEvent(
        EventStrings.ATL_ITEM_ADDED_TO_LIST,
        mapOf(EventParams.AD_ID to ad.id, EventParams.ITEM_NAME to item.title)
    )

    override fun onFailed(message: String) = eventClient.trackSdkError(
        EventStrings.ATL_ADDED_TO_LIST_FAILED,
        message.ifEmpty { UNKNOWN_REASON },
        mapOf(EventParams.AD_ID to ad.id)
    )

    override fun onItemFailed(item: AddToListItem, message: String) = eventClient.trackSdkError(
        EventStrings.ATL_ADDED_TO_LIST_ITEM_FAILED,
        message.ifEmpty { UNKNOWN_REASON },
        mapOf(EventParams.AD_ID to ad.id, EventParams.ITEM to item.title)
    )

    override fun getSource(): String = AddToListContent.Sources.IN_APP

    companion object {
        private const val UNKNOWN_REASON = "Unknown Reason"

        fun createAddToListContent(ad: Ad): AdContent {
            return AdContent(ad, ad.payload.detailedListItems)
        }
    }
}
