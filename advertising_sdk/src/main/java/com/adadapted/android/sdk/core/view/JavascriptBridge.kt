package com.adadapted.android.sdk.core.view

import android.webkit.JavascriptInterface
import com.adadapted.android.sdk.constants.EventParams
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.ad.Ad
import com.adadapted.android.sdk.core.ad.AdContent.Companion.createAddToListContent
import com.adadapted.android.sdk.core.atl.AddItContentPublisher
import com.adadapted.android.sdk.core.atl.AddToListItem
import com.adadapted.android.sdk.core.atl.PopupContent.Companion.createPopupContent
import com.adadapted.android.sdk.core.event.EventClient

class JavascriptBridge internal constructor(private val ad: Ad) {
    @JavascriptInterface
    fun deliverAdContent() {
        EventClient.trackSdkEvent(EventStrings.POPUP_CONTENT_CLICKED, mapOf(EventParams.AD_ID to ad.id))
        val content = createAddToListContent(ad)
        AddItContentPublisher.publishAdContent(content)
    }

    @JavascriptInterface
    fun addItemToList(
        payloadId: String,
        trackingId: String,
        title: String,
        brand: String,
        category: String,
        barCode: String,
        retailerSku: String,
        discount: String,
        productImage: String
    ) {
        EventClient.trackSdkEvent(EventStrings.POPUP_ATL_CLICKED, mapOf(EventParams.TRACKING_ID to trackingId))

        val item = AddToListItem(trackingId, title, brand, category, barCode, retailerSku, discount, productImage)
        val content = createPopupContent(payloadId, listOf(item))
        AddItContentPublisher.publishPopupContent(content)
    }
}