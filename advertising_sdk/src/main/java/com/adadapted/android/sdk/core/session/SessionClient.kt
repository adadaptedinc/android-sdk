package com.adadapted.android.sdk.core.session

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.adadapted.android.sdk.constants.EventParams
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.concurrency.nowInSeconds
import com.adadapted.android.sdk.core.event.EventClient
import kotlin.jvm.Synchronized

object SessionClient {
    private const val PREFIX = "ANDROID"
    private const val THIRTY_MINUTES_IN_SECONDS = 30 * 60L
    private val ID_CHARACTERS by lazy { ('A'..'Z') + ('0'..'9') }
    private var sessionId: String = ""
    private var backgroundTime: Long = nowInSeconds()
    private var isObserving = false

    fun start() {
        if (isObserving) return
        isObserving = true
        createOrResumeSession()

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            private var isFirstStart = true

            override fun onStart(owner: LifecycleOwner) {
                if (isFirstStart) { isFirstStart = false; return }
                createOrResumeSession()
            }

            override fun onStop(owner: LifecycleOwner) {
                sessionBackgrounded()
            }
        })
    }

    @Synchronized
    fun getSessionId(): String {
        return sessionId
    }

    @Synchronized
    internal fun createOrResumeSession() {
        val currentTime = nowInSeconds()
        val isNewSession = sessionId.isEmpty() || (currentTime - backgroundTime) >= THIRTY_MINUTES_IN_SECONDS

        if (isNewSession) sessionId = generateId() else backgroundTime = currentTime

        trackEvent(if (isNewSession) EventStrings.SESSION_CREATED else EventStrings.SESSION_RESUMED)
    }

    internal fun sessionBackgrounded() {
        markBackgrounded()
        EventClient.onPublishEvents()
    }

    @Synchronized
    private fun markBackgrounded() {
        backgroundTime = nowInSeconds()
        trackEvent(EventStrings.SESSION_BACKGROUNDED)
    }

    private fun trackEvent(event: String) {
        EventClient.trackSdkEvent(event, mapOf(EventParams.SESSION_ID to sessionId))
    }

    private fun generateId(): String = PREFIX + List(32) { ID_CHARACTERS.random() }.joinToString("")

    @Synchronized
    internal fun reset() {
        sessionId = ""
        backgroundTime = nowInSeconds()
        isObserving = false
    }
}