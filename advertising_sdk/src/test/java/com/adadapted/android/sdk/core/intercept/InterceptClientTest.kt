package com.adadapted.android.sdk.core.intercept

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.concurrency.TransporterCoroutineScope
import com.adadapted.android.sdk.core.device.DeviceInfo
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.interfaces.InterceptListener
import com.adadapted.android.sdk.core.keyword.InterceptAdapter
import com.adadapted.android.sdk.core.keyword.InterceptClient
import com.adadapted.android.sdk.core.keyword.InterceptData
import com.adadapted.android.sdk.core.keyword.InterceptEvent
import com.adadapted.android.sdk.core.session.SessionClient
import com.adadapted.android.sdk.tools.TestEventAdapter
import com.adadapted.android.sdk.tools.TestTransporter
import com.nhaarman.mockitokotlin2.any
import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.doThrow
import com.nhaarman.mockitokotlin2.verify
import junit.framework.Assert.assertEquals
import junit.framework.Assert.assertNotNull
import junit.framework.Assert.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InterceptClientTest {
    private var testTransporter = UnconfinedTestDispatcher()
    private val testTransporterScope: TransporterCoroutineScope = TestTransporter(testTransporter)
    private var testInterceptClient = InterceptClient
    private var testInterceptAdapter = TestInterceptAdapter()
    private val testEvent = InterceptEvent("testId", "testTermId", "testTerm", "testInput")

    @Before
    fun setup() {
        Dispatchers.setMain(testTransporter)
        SessionClient.createOrResumeSession()
        testInterceptClient.createInstance(testInterceptAdapter, testTransporterScope, true)
    }

    @Test
    fun createInstance() {
        assertNotNull(testInterceptClient)
    }

    @Test
    fun initialize() {
        val mockListener = mock<InterceptListener>()
        testInterceptClient.initialize(mockListener)
        verify(mockListener).onKeywordInterceptInitialized(any())
    }

    @Test
    fun `a listener that throws on initialize is reported`() {
        EventClient.createInstance(TestEventAdapter, testTransporterScope)
        TestEventAdapter.testSdkErrors = mutableListOf()
        val throwingListener = mock<InterceptListener> {
            on { onKeywordInterceptInitialized(any()) } doThrow IllegalStateException("handling failed")
        }

        testInterceptClient.initialize(throwingListener)
        EventClient.onPublishEvents()

        assertTrue(TestEventAdapter.testSdkErrors.any { it.code == EventStrings.KI_INIT_HANDLING_FAILED })
    }

    @Test
    fun trackMatched() {
        testInterceptClient.trackMatched(testEvent.searchId, testEvent.termId, testEvent.term, testEvent.userInput)
        testInterceptClient.performPublishEvents()

        assertEquals(InterceptEvent.MATCHED, testInterceptAdapter.testEvents.first().event)
    }

    @Test
    fun trackPresented() {
        testInterceptClient.trackPresented(testEvent.searchId, testEvent.termId, testEvent.term, testEvent.userInput)
        testInterceptClient.performPublishEvents()

        assertEquals(InterceptEvent.PRESENTED, testInterceptAdapter.testEvents.first().event)
    }

    @Test
    fun trackSelected() {
        testInterceptClient.trackSelected(testEvent.searchId, testEvent.termId, testEvent.term, testEvent.userInput)
        testInterceptClient.performPublishEvents()

        assertEquals(InterceptEvent.SELECTED, testInterceptAdapter.testEvents.first().event)
    }

    @Test
    fun trackNotMatched() {
        testInterceptClient.trackNotMatched(testEvent.searchId, testEvent.userInput)
        testInterceptClient.performPublishEvents()

        assertEquals(InterceptEvent.NOT_MATCHED, testInterceptAdapter.testEvents.first().event)
    }
}

class TestInterceptAdapter: InterceptAdapter {
    var testEvents = mutableSetOf<InterceptEvent>()
    var testIntercept = InterceptData()
    override suspend fun retrieve(sessionId: String, deviceInfo: DeviceInfo): InterceptData? {
        return testIntercept
    }

    override suspend fun sendEvents(sessionId: String, deviceInfo: DeviceInfo, events: Set<InterceptEvent>) {
        testEvents = events.toMutableSet()
    }
}