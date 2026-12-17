package com.adadapted.android.sdk.core.keyword

import com.adadapted.android.sdk.constants.Config
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.concurrency.Timer
import com.adadapted.android.sdk.core.concurrency.Transporter
import com.adadapted.android.sdk.core.concurrency.TransporterCoroutineScope
import com.adadapted.android.sdk.core.device.DeviceInfoClient
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.interfaces.InterceptListener
import com.adadapted.android.sdk.core.log.AALogger
import com.adadapted.android.sdk.core.session.SessionClient
import kotlin.jvm.Synchronized

object InterceptClient {
    private lateinit var adapter: InterceptAdapter
    private var transporter: TransporterCoroutineScope = Transporter()
    private var interceptEventTimerRunning = false
    private val events: MutableSet<InterceptEvent> = HashSet()

    private fun performInitialize(interceptListener: InterceptListener?) {
        if (interceptListener == null) {
            return
        }

        transporter.dispatchToThread {
            adapter.retrieve(SessionClient.getSessionId(), DeviceInfoClient.getCachedDeviceInfo())
                ?.let { deliverIntercept(interceptListener, it) }
        }
    }

    private fun deliverIntercept(listener: InterceptListener, data: InterceptData) {
        try {
            listener.onKeywordInterceptInitialized(data)
        } catch (e: Exception) {
            val message = e.message ?: e.toString()
            AALogger.logError("Keyword intercept handling failed: $message")
            EventClient.trackSdkError(EventStrings.KI_INIT_HANDLING_FAILED, message)
        }
    }

    @Synchronized
    private fun fileEvent(event: InterceptEvent) {
        val currentEvents: Set<InterceptEvent> = events.toSet()
        events.clear()
        val resultingEvents = consolidateEvents(event, currentEvents)
        events.addAll(resultingEvents)
    }

    private fun consolidateEvents(
        event: InterceptEvent,
        events: Set<InterceptEvent>
    ): Set<InterceptEvent> {
        val resultingEvents: MutableSet<InterceptEvent> = HashSet()
        // Creates a new Set of Events not superseded by the current Event
        for (e in events) {
            if (!event.supersedes(e)) {
                resultingEvents.add(e)
            }
        }
        resultingEvents.add(event)
        return resultingEvents
    }

    @Synchronized
    private fun trackEvent(
        searchId: String,
        termId: String,
        term: String,
        userInput: String,
        eventType: String
    ) {

        val event = InterceptEvent(
            searchId,
            eventType,
            userInput,
            termId,
            term
        )

        transporter.dispatchToThread {
            fileEvent(event)
        }
    }

    @Synchronized
    fun performPublishEvents() {
        if (events.isEmpty() || !::adapter.isInitialized) {
            return
        }
        val currentEvents: Set<InterceptEvent> = events.toSet()
        events.clear()
        transporter.dispatchToThread {
            adapter.sendEvents(SessionClient.getSessionId(), DeviceInfoClient.getCachedDeviceInfo(), currentEvents)
        }
    }

    @Synchronized
    private fun startPublishTimer() {
        if (interceptEventTimerRunning) {
            return
        }
        interceptEventTimerRunning = true

        Timer(
            { performPublishEvents() },
            repeatSeconds = Config.DEFAULT_EVENT_POLLING_SECONDS,
            delaySeconds = Config.DEFAULT_EVENT_POLLING_SECONDS
        )
    }

    fun initialize(interceptListener: InterceptListener?) {
        transporter.dispatchToThread {
            performInitialize(interceptListener)
        }
    }

    @Synchronized
    fun trackMatched(
        searchId: String,
        termId: String,
        term: String,
        userInput: String
    ) {
        trackEvent(searchId, termId, term, userInput, InterceptEvent.MATCHED)
    }

    @Synchronized
    fun trackPresented(
        searchId: String,
        termId: String,
        term: String,
        userInput: String
    ) {
        trackEvent(searchId, termId, term, userInput, InterceptEvent.PRESENTED)
    }

    @Synchronized
    fun trackSelected(
        searchId: String,
        termId: String,
        term: String,
        userInput: String
    ) {
        trackEvent(searchId, termId, term, userInput, InterceptEvent.SELECTED)
    }

    @Synchronized
    fun trackNotMatched(searchId: String, userInput: String) {
        trackEvent(searchId, "", "NA", userInput, InterceptEvent.NOT_MATCHED)
    }

    fun createInstance(adapter: InterceptAdapter, transporter: TransporterCoroutineScope, isKeywordInterceptEnabled: Boolean) {
        InterceptClient.adapter = adapter
        InterceptClient.transporter = transporter
        if (isKeywordInterceptEnabled) {
            startPublishTimer()
        }
    }
}