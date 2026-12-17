package com.adadapted.android.sdk.core.atl

abstract class TrackedAddToListContent internal constructor(private val items: List<AddToListItem>) : AddToListContent {
    private var handled = false

    protected abstract fun onAcknowledged()
    protected abstract fun onItemAcknowledged(item: AddToListItem)
    protected abstract fun onFailed(message: String)
    protected abstract fun onItemFailed(item: AddToListItem, message: String)

    @Synchronized
    final override fun acknowledge() {
        if (markHandled()) onAcknowledged()
    }

    @Synchronized
    final override fun itemAcknowledge(item: AddToListItem) {
        if (markHandled()) onAcknowledged()
        onItemAcknowledged(item)
    }

    @Synchronized
    final override fun failed(message: String) {
        if (markHandled()) onFailed(message)
    }

    @Synchronized
    final override fun itemFailed(item: AddToListItem, message: String) {
        if (markHandled()) onFailed(message)
        onItemFailed(item, message)
    }

    //The first acknowledge or failure is the content's outcome; later calls only report items
    @Synchronized
    protected fun markHandled(): Boolean {
        if (handled) return false
        handled = true
        return true
    }

    final override fun getItems(): List<AddToListItem> = items

    final override fun hasNoItems(): Boolean = items.isEmpty()
}
