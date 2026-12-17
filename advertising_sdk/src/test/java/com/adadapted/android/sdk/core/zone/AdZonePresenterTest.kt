package com.adadapted.android.sdk.core.zone

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.adadapted.android.sdk.constants.Config as SdkConfig
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.ad.Ad
import com.adadapted.android.sdk.core.ad.AdActionType
import com.adadapted.android.sdk.core.ad.AdClient
import com.adadapted.android.sdk.core.ad.AdZoneData
import com.adadapted.android.sdk.core.atl.AddToListItem
import com.adadapted.android.sdk.core.concurrency.TransporterCoroutineScope
import com.adadapted.android.sdk.core.device.DeviceInfo
import com.adadapted.android.sdk.core.device.DeviceInfoClient
import com.adadapted.android.sdk.core.event.AdEvent
import com.adadapted.android.sdk.core.event.AdEventTypes
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.event.ZoneUnfilledReasons
import com.adadapted.android.sdk.core.interfaces.AdAdapter
import com.adadapted.android.sdk.core.interfaces.EventClientListener
import com.adadapted.android.sdk.core.payload.Payload
import com.adadapted.android.sdk.core.session.SessionClient
import com.adadapted.android.sdk.core.view.AaWebViewPopupActivity
import com.adadapted.android.sdk.core.view.AdViewHandler
import com.adadapted.android.sdk.core.view.AdWebView
import com.adadapted.android.sdk.core.view.AdZonePresenter
import com.adadapted.android.sdk.core.view.AdZonePresenterListener
import com.adadapted.android.sdk.tools.TestDeviceInfoExtractor
import com.adadapted.android.sdk.tools.TestEventAdapter
import com.adadapted.android.sdk.tools.TestTransporter
import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.whenever
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33]) //temp until java21
class AdZonePresenterTest {
    private var testContext = InstrumentationRegistry.getInstrumentation().targetContext
    private var mockContext = mock<Context>()
    private lateinit var testAdZonePresenter: AdZonePresenter
    private lateinit var testAaWebViewPopupActivity: AaWebViewPopupActivity
    private var testTransporter = UnconfinedTestDispatcher()
    private val testTransporterScope: TransporterCoroutineScope = TestTransporter(testTransporter)
    private var mockWebView: AdWebView? = null
    private var testAdAdapter: TestAdAdapter = TestAdAdapter()
    private var fakeClockSeconds = 0L //The presenter's wall clock, advanced alongside the virtual one

    @Before
    fun setup() {
        whenever(mockContext.applicationContext).thenReturn(mock())
        whenever(mockContext.resources).thenReturn(mock())
        whenever(mockContext.resources.displayMetrics).thenReturn(mock())
        mockWebView = AdWebView(ApplicationProvider.getApplicationContext(), mock())
        testAdAdapter.setMockData(
            AdZoneData(
                Ad(
                    id = "TestAdId", "123", "testUrl", "action", "path", Payload(
                        "payloadId", "msg", "img", "campaign", "appid", 0, listOf(
                            AddToListItem(
                                "trackingId",
                                "TestAdItem",
                                "brand",
                                "category",
                                "upc",
                                "sku",
                                "retail",
                                "img"
                            )
                        )
                    )
                )
            )
        )

        Dispatchers.setMain(testTransporter)
        DeviceInfoClient.createInstance("", false, HashMap(), "", TestDeviceInfoExtractor(), testTransporterScope)
        SessionClient.createOrResumeSession()
        AdClient.createInstance(testAdAdapter, testTransporterScope)
        EventClient.createInstance(TestEventAdapter, testTransporterScope)
        EventClient.onPublishEvents()
        TestEventAdapter.cleanupEvents()

        val testIntent = Intent(testContext, AaWebViewPopupActivity::class.java)
        testIntent.putExtra(AaWebViewPopupActivity::class.java.name + ".EXTRA_POPUP_AD", Json.encodeToString(
            serializer(), Ad()))
        testIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        testAaWebViewPopupActivity = Robolectric.buildActivity(AaWebViewPopupActivity::class.java, testIntent)
                .create()
                .resume()
                .get()

        fakeClockSeconds = 0L
        testAdZonePresenter = AdZonePresenter(AdViewHandler(testContext), AdClient) { fakeClockSeconds }
    }

    @After
    fun tearDown() {
        //These tests share one virtual clock and AdClient is a singleton, so a repeating zone timer
        //left running would fire ad requests against the next test's adapter
        testAdZonePresenter.onDetach()
    }

    //The virtual clock runs in milliseconds, the refresh times under test are in seconds. Both
    //clocks move together, so time spent frozen still counts against the ad's age
    private fun advanceTimeBySeconds(seconds: Long) {
        fakeClockSeconds += seconds
        testTransporter.scheduler.advanceTimeBy(TimeUnit.SECONDS.toMillis(seconds))
    }

    @Test
    fun testOnAttach() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(testListener)

        assertEquals("TestAdId", testListener.testAd.id)
    }

    @Test
    fun testOnDetach() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)

        val testListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(testListener)
        assertEquals("TestAdId", testListener.testAd.id)

        val testAdEventListener = TestAdEventClientListener()
        EventClient.addListener(testAdEventListener)

        testAdZonePresenter.onAdDisplayed(Ad("TestAdId"), true)
        testAdZonePresenter.onDetach()

        assertEquals("TestAdId", testListener.testAd.id)
    }

    @Test
    fun testOnAdDisplayed() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(testListener)

        val testAdEventListener = TestAdEventClientListener()
        EventClient.addListener(testAdEventListener)
        testAdZonePresenter.onAdDisplayed(testListener.testAd, true)

        assertEquals(AdEventTypes.IMPRESSION, testAdEventListener.testAdEvent?.eventType)
    }

    @Test
    fun testOnAdDisplayedButZoneNotVisible() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)

        val testAdEventListener = TestAdEventClientListener()
        EventClient.addListener(testAdEventListener)
        testAdZonePresenter.onAdDisplayed(Ad("TestAdId"), false)

        assert(testAdEventListener.testAdEvent == null)
    }

    @Test
    fun testAdNotCompletedBecauseThereIsOnlyOne() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testAd = Ad(id = "TestAdId")
        val testAdEventListener = TestAdEventClientListener()
        EventClient.addListener(testAdEventListener)
        testAdZonePresenter.onAdDisplayed(testAd, false)
        testAdZonePresenter.onAttach(object : AdZonePresenterListener{
            override fun onZoneAvailable(adZoneData: AdZoneData) {}
            override fun onAdAvailable(ad: Ad) {}
            override fun onNoAdAvailable() {}
            override fun onAdVisibilityChanged(ad: Ad) {}
        })
        testAdZonePresenter.onAdClicked(testAd)

        assertEquals(
            "The only event should be the zone's own mount, nothing about the ad",
            AdEventTypes.ZONE_MOUNTED,
            testAdEventListener.testAdEvent?.eventType
        )
    }

   @Test
   fun testOnAdClickedContent() {
       testAdZonePresenter.init("testZoneId", mockWebView!!)
       val testAd = Ad("TestAdId", "impressionId", "url", AdActionType.CONTENT)
       val testAdEventListener = TestAdEventClientListener()
       EventClient.addListener(testAdEventListener)
       testAdZonePresenter.onAdDisplayed(testAd, true)
       testAdZonePresenter.onAdClicked(testAd)

       EventClient.onPublishEvents()
       assert(TestEventAdapter.testSdkEvents.any { event -> event.name == EventStrings.ATL_AD_CLICKED })
   }

    @Test
    fun testOnAdClickedLink() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testAd = Ad("TestAdId", "impressionId", "url", AdActionType.LINK)
        val testAdEventListener = TestAdEventClientListener()
        EventClient.addListener(testAdEventListener)
        testAdZonePresenter.onAdDisplayed(testAd, true)
        testAdZonePresenter.onAdClicked(testAd)

        assertEquals(AdEventTypes.INTERACTION, testAdEventListener.testAdEvent?.eventType)
    }

    @Test
    fun testOnAdClickedPopup() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testAd = Ad("TestAdId", "impressionId", "url", AdActionType.POPUP)
        val testAdEventListener = TestAdEventClientListener()
        EventClient.addListener(testAdEventListener)
        testAdZonePresenter.onAdDisplayed(testAd, true)
        testAdZonePresenter.onAdClicked(testAd)

        assertEquals(AdEventTypes.INTERACTION, testAdEventListener.testAdEvent?.eventType)
    }

    @Test
    fun testOnAdClickedContentPopup() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testAd = Ad("TestAdId", "impressionId", "url", AdActionType.CONTENT_POPUP)
        val testAdEventListener = TestAdEventClientListener()
        EventClient.addListener(testAdEventListener)
        testAdZonePresenter.onAdDisplayed(testAd, true)
        testAdZonePresenter.onAdClicked(testAd)

        EventClient.onPublishEvents()
        assert(TestEventAdapter.testSdkEvents.any { event -> event.name == EventStrings.POPUP_AD_CLICKED })
    }

    @Test
    fun zoneTimerRefetchesOnTheServerSuppliedRefreshTime() {
        val serverRefreshSeconds = 30L //Faster than the default, above the floor
        val testAd = Ad(id = "TestAdId", impressionId = "123", refreshTime = serverRefreshSeconds)
        testAdAdapter.setMockData(AdZoneData(testAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(testAd, true)

        val requestsBeforeRefresh = testAdAdapter.requestCount
        advanceTimeBySeconds(serverRefreshSeconds - 1)
        assertEquals(
            "Should not have refreshed before the server's refresh time elapsed",
            requestsBeforeRefresh,
            testAdAdapter.requestCount
        )

        advanceTimeBySeconds(2)
        assertEquals(
            "Should have refreshed once the server's refresh time elapsed",
            requestsBeforeRefresh + 1,
            testAdAdapter.requestCount
        )
    }

    @Test
    fun zoneTimerHonorsAServerRefreshTimeSlowerThanTheDefault() {
        val serverRefreshSeconds = 70L //Slower than the 60 second default
        val testAd = Ad(id = "TestAdId", impressionId = "123", refreshTime = serverRefreshSeconds)
        testAdAdapter.setMockData(AdZoneData(testAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(testAd, true)

        val requestsBeforeRefresh = testAdAdapter.requestCount
        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1)
        assertEquals(
            "Should not have refreshed at the default refresh time when the server asked for a slower one",
            requestsBeforeRefresh,
            testAdAdapter.requestCount
        )

        advanceTimeBySeconds(serverRefreshSeconds - SdkConfig.DEFAULT_AD_REFRESH_SECONDS)
        assertEquals(
            "Should have refreshed once the server's slower refresh time elapsed",
            requestsBeforeRefresh + 1,
            testAdAdapter.requestCount
        )
    }

    @Test
    fun zoneTimerDoesNotRefreshFasterThanTheFloorWhenTheServerAsksItTo() {
        val testAd = Ad(id = "TestAdId", impressionId = "123", refreshTime = 1) //Below the floor
        testAdAdapter.setMockData(AdZoneData(testAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(testAd, true)

        val requestsBeforeRefresh = testAdAdapter.requestCount
        advanceTimeBySeconds(Ad.MINIMUM_REFRESH_TIME_SECONDS - 1)
        assertEquals(
            "Should not have refreshed faster than the floor the below-floor value clamps up to",
            requestsBeforeRefresh,
            testAdAdapter.requestCount
        )

        advanceTimeBySeconds(2)
        assertEquals(
            "Should have refreshed once the floor elapsed, not waited out the default",
            requestsBeforeRefresh + 1,
            testAdAdapter.requestCount
        )
    }

    //A no-fill carries the server's backoff on an otherwise empty Ad. In production the response
    //lands after onAttach returns, so the zone timer is first armed from the blank-displayed
    //callback - which must not have discarded the served refresh by then.
    @Test
    fun noFillBacksOffOnTheServedRefreshTimeWhenTheResponseLandsAfterAttach() {
        val serverRefreshSeconds = 300L
        val noFill = Ad(refreshTime = serverRefreshSeconds)
        val silentAdapter = SilentAdAdapter()
        AdClient.createInstance(silentAdapter, testTransporterScope)
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener()) //Fetch dispatched, no response yet

        testAdZonePresenter.onAdLoaded(AdZoneData(noFill)) //Response lands late
        testAdZonePresenter.onBlankDisplayed() //View finished loading blank

        val requestsBeforeRefresh = silentAdapter.requestCount
        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1)
        assertEquals(
            "Should not have refetched at the default when the server asked to back off",
            requestsBeforeRefresh,
            silentAdapter.requestCount
        )

        advanceTimeBySeconds(serverRefreshSeconds - SdkConfig.DEFAULT_AD_REFRESH_SECONDS)
        assertEquals(
            "Should have refetched once the server's backoff elapsed",
            requestsBeforeRefresh + 1,
            silentAdapter.requestCount
        )
    }

    //A no-fill is a valid response carrying an empty Ad, and the host app can only hide the zone if
    //the refetch reports it the way the first fetch does.
    @Test
    fun refreshingIntoANoFillReportsTheZoneAsHavingNoAds() {
        val servedRefreshSeconds = 30L
        val noFillRefreshSeconds = 300L
        val servedAd = Ad(id = "TestAdId", impressionId = "123", refreshTime = servedRefreshSeconds)
        val noFillAdapter = NoFillAfterFirstAdAdapter(servedAd, Ad(refreshTime = noFillRefreshSeconds))
        AdClient.createInstance(noFillAdapter, testTransporterScope)
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(testListener)
        testAdZonePresenter.onAdDisplayed(servedAd, true)
        assertTrue("The zone should start out reported as filled", testListener.testZoneData.hasAd())

        advanceTimeBySeconds(servedRefreshSeconds + 1) //Refetch fires and comes back a no-fill

        assertFalse(
            "A no-fill on refresh should report the zone as having no ads instead of leaving the host app on the previous ad",
            testListener.testZoneData.hasAd()
        )

        val requestsAfterNoFill = noFillAdapter.requestCount
        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1)
        assertEquals(
            "The no-fill's served refresh should back off the next fetch rather than polling on the default",
            requestsAfterNoFill,
            noFillAdapter.requestCount
        )

        advanceTimeBySeconds(noFillRefreshSeconds - SdkConfig.DEFAULT_AD_REFRESH_SECONDS)
        assertEquals(
            "Should have refetched once the no-fill's backoff elapsed",
            requestsAfterNoFill + 1,
            noFillAdapter.requestCount
        )
    }

    @Test
    fun reattachingAZoneDoesNotSkipTheNoFillBackoff() {
        val noFillRefreshSeconds = 300L
        testAdAdapter.setMockData(AdZoneData(Ad(refreshTime = noFillRefreshSeconds)))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        val requestsAfterNoFill = testAdAdapter.requestCount

        repeat(3) {
            advanceTimeBySeconds(10)
            testAdZonePresenter.onDetach()
            testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        }
        assertEquals(
            "Re-attaching inside the backoff should not refetch",
            requestsAfterNoFill,
            testAdAdapter.requestCount
        )

        testAdZonePresenter.onDetach()
        advanceTimeBySeconds(noFillRefreshSeconds)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        assertEquals(
            "Re-attaching after the backoff should refetch exactly once",
            requestsAfterNoFill + 1,
            testAdAdapter.requestCount
        )
    }

    @Test
    fun zoneTimerWaitsForTheDefaultRefreshTimeWhenTheServerSuppliesNone() {
        val testAd = Ad(id = "TestAdId", impressionId = "123")
        testAdAdapter.setMockData(AdZoneData(testAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(testAd, true)

        val requestsBeforeRefresh = testAdAdapter.requestCount
        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS / 2)
        assertEquals(
            "Should not have refreshed halfway through the default refresh time",
            requestsBeforeRefresh,
            testAdAdapter.requestCount
        )

        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS / 2 + 1)
        assertEquals(
            "Should have refreshed once the default refresh time elapsed",
            requestsBeforeRefresh + 1,
            testAdAdapter.requestCount
        )
    }

    //A refetch that fails hands the presenter an empty Ad. The served backoff has to survive that,
    //or a server that asked to be hit every 300s gets hit every 60s from the first failure onward.
    @Test
    fun aFailedRefetchKeepsTheServedRefreshTimeInsteadOfDroppingToTheDefault() {
        val serverRefreshSeconds = 300L
        val servedAd = Ad(id = "TestAdId", impressionId = "123", refreshTime = serverRefreshSeconds)
        val failingAdapter = FailAfterFirstAdAdapter(servedAd)
        AdClient.createInstance(failingAdapter, testTransporterScope)
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(servedAd, true)

        advanceTimeBySeconds(serverRefreshSeconds + 1)
        assertEquals(
            "The first refetch should have fired once the served refresh time elapsed",
            2,
            failingAdapter.requestCount
        )

        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1)
        assertEquals(
            "A failed refetch should not drop the zone back to the default refresh time",
            2,
            failingAdapter.requestCount
        )

        advanceTimeBySeconds(serverRefreshSeconds - SdkConfig.DEFAULT_AD_REFRESH_SECONDS)
        assertEquals(
            "Should have refetched again once the served refresh time elapsed a second time",
            3,
            failingAdapter.requestCount
        )
    }

    @Test
    fun aFailedRefetchOfAFastAdRetriesOnTheDefaultInsteadOfTheServedRefreshTime() {
        val serverRefreshSeconds = 30L
        val servedAd = Ad(id = "TestAdId", impressionId = "123", refreshTime = serverRefreshSeconds)
        val failingAdapter = FailAfterFirstAdAdapter(servedAd)
        AdClient.createInstance(failingAdapter, testTransporterScope)
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(servedAd, true)

        advanceTimeBySeconds(serverRefreshSeconds + 1)
        assertEquals(
            "The first refetch should have fired once the served refresh time elapsed",
            2,
            failingAdapter.requestCount
        )

        advanceTimeBySeconds(serverRefreshSeconds + 1)
        assertEquals(
            "A failed refetch should not retry on the fast ad's refresh time",
            2,
            failingAdapter.requestCount
        )

        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS - serverRefreshSeconds)
        assertEquals(
            "Should have retried once the default refresh time elapsed",
            3,
            failingAdapter.requestCount
        )
    }

    //A zone nobody can see has no reason to keep burning through ads, and the time it spent off
    //screen is not time the ad it was holding was ever shown. Every way a zone leaves the screen -
    //hidden by the host, the app backgrounded, the row recycled - freezes the same countdown
    @Test
    fun aZoneScrolledOutOfViewFreezesItsRefreshAndPicksUpTheTimeItHadLeft() =
        assertTheRefreshFreezesAndPicksBackUp(
            freeze = { testAdZonePresenter.onAdVisibilityChanged(false) },
            unfreeze = { testAdZonePresenter.onAdVisibilityChanged(true) }
        )

    @Test
    fun aBackgroundedAppFreezesItsRefreshAndPicksUpTheTimeItHadLeft() =
        assertTheRefreshFreezesAndPicksBackUp(
            freeze = { testAdZonePresenter.onAppBackgrounded() },
            unfreeze = { testAdZonePresenter.onAppForegrounded() }
        )

    @Test
    fun aZoneTakenOutOfTheWindowFreezesItsRefreshAndPicksUpTheTimeItHadLeft() =
        assertTheRefreshFreezesAndPicksBackUp(
            freeze = { testAdZonePresenter.onExitedWindow() },
            unfreeze = { testAdZonePresenter.onEnteredWindow() }
        )

    private fun assertTheRefreshFreezesAndPicksBackUp(freeze: () -> Unit, unfreeze: () -> Unit) {
        val servedRefreshSeconds = 300L
        displayAVisibleAd(servedRefreshSeconds)
        val requestsBeforeFreezing = testAdAdapter.requestCount

        advanceTimeBySeconds(100) //100s of the refresh spent on screen, 200 left
        freeze()
        advanceTimeBySeconds(150)
        assertEquals(
            "A zone off screen should not have refreshed or fetched anything",
            requestsBeforeFreezing,
            testAdAdapter.requestCount
        )

        unfreeze()
        advanceTimeBySeconds(servedRefreshSeconds - 100 - 1)
        assertEquals(
            "Coming back should pick the countdown up where it froze, not restart it",
            requestsBeforeFreezing,
            testAdAdapter.requestCount
        )

        advanceTimeBySeconds(2)
        assertEquals(
            "Should have refreshed once the time the countdown had left ran out",
            requestsBeforeFreezing + 1,
            testAdAdapter.requestCount
        )
    }

    //An ad that sat off screen longer than it was ever meant to be shown is stale, and resuming it
    //for its leftover seconds would show an ad the server has since moved on from. Every way back
    //on screen resumes through the same check, so one of them covers it
    @Test
    fun aZoneComingBackToAnAdOlderThanItsRefreshTimeRefetchesImmediately() {
        displayAVisibleAd(refreshSeconds = 30L)
        val requestsBeforeHiding = testAdAdapter.requestCount

        advanceTimeBySeconds(10)
        testAdZonePresenter.onAdVisibilityChanged(false)
        advanceTimeBySeconds(100) //Well past the ad's own refresh time
        assertEquals(
            "A zone off screen should not have refetched on its own",
            requestsBeforeHiding,
            testAdAdapter.requestCount
        )

        testAdZonePresenter.onAdVisibilityChanged(true)

        assertEquals(
            "An ad older than its refresh time should be refetched as soon as the zone is back",
            requestsBeforeHiding + 1,
            testAdAdapter.requestCount
        )
    }

    //Backgrounding an app whose zone is also out of view must not arm anything on the way back in
    @Test
    fun aZoneOutOfViewStaysFrozenWhenTheAppComesBackToTheForeground() {
        displayAVisibleAd(refreshSeconds = 300L)
        val requestsBeforeHiding = testAdAdapter.requestCount

        testAdZonePresenter.onAdVisibilityChanged(false)
        testAdZonePresenter.onAppBackgrounded()
        testAdZonePresenter.onAppForegrounded()
        advanceTimeBySeconds(301)

        assertEquals(
            "A zone still out of view should stay frozen no matter what the app does",
            requestsBeforeHiding,
            testAdAdapter.requestCount
        )
    }

    //The zone's mount is the host's start/stop. It has to be reported for a zone that never gets an
    //ad back, and going out of view and back is not a second mount
    @Test
    fun zoneMountsOnceOnStartAndUnmountsOnStopWithoutAnAd() {
        startZoneThatNeverGetsAnAd()

        testAdZonePresenter.onDetach() //Zone goes GONE
        testAdZonePresenter.onAttach(TestAdZonePresenterListener()) //And comes back VISIBLE
        EventClient.onPublishEvents()

        assertEquals("Going out of view and back should not report a second mount", 1, countOf(AdEventTypes.ZONE_MOUNTED))
        assertEquals("Going out of view should not report the zone unmounted", 0, countOf(AdEventTypes.ZONE_UNMOUNTED))

        testAdZonePresenter.onStop()
        EventClient.onPublishEvents()

        assertEquals("Stopping the zone should report it unmounted once", 1, countOf(AdEventTypes.ZONE_UNMOUNTED))
        val zoneEvents = TestEventAdapter.testAdEvents.filter {
            it.eventType == AdEventTypes.ZONE_MOUNTED || it.eventType == AdEventTypes.ZONE_UNMOUNTED
        }
        zoneEvents.forEach { event ->
            assertEquals("mountedZoneId", event.zoneId)
            assertTrue("${event.eventType} is a zone event and carries no ad", event.adId.isEmpty())
            assertTrue("${event.eventType} is a zone event and carries no impression", event.impressionId.isEmpty())
        }
    }

    //init() and onStart() are two separate calls on the host's side with nothing ordering them. A
    //zone event carries no impression_id, so a mount reported with an empty zone_id is a row the
    //server cannot attribute to anything - better to report nothing and say so in the log
    @Test
    fun aZoneStartedBeforeItIsInitialisedReportsNothingAndStillMountsOnceItHasAnId() {
        testAdZonePresenter.onStart(TestAdZonePresenterListener()) //No init() yet
        testAdZonePresenter.onStop()
        EventClient.onPublishEvents()

        assertEquals(0, countOf(AdEventTypes.ZONE_MOUNTED))
        assertEquals("An unmount cannot fire for a mount that never did", 0, countOf(AdEventTypes.ZONE_UNMOUNTED))

        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onStart(TestAdZonePresenterListener())
        EventClient.onPublishEvents()

        assertEquals(1, countOf(AdEventTypes.ZONE_MOUNTED))
        assertEquals("testZoneId", TestEventAdapter.testAdEvents.first { it.eventType == AdEventTypes.ZONE_MOUNTED }.zoneId)
    }

    @Test
    fun aZoneShownAgainAfterOnStopIsMountedAgain() {
        startZoneThatNeverGetsAnAd()
        testAdZonePresenter.onStop()
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        EventClient.onPublishEvents()

        assertEquals("A zone serving again after onStop should be mounted again", 2, countOf(AdEventTypes.ZONE_MOUNTED))

        testAdZonePresenter.onStop()
        EventClient.onPublishEvents()

        assertEquals("And its second mount should be closed out by the next onStop", 2, countOf(AdEventTypes.ZONE_UNMOUNTED))
    }

    @Test
    fun aZoneTheHostNeverStartsIsStillMountedWhenItIsShown() {
        AdClient.createInstance(SilentAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("mountedZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        EventClient.onPublishEvents()

        assertEquals(1, countOf(AdEventTypes.ZONE_MOUNTED))
        assertEquals("mountedZoneId", TestEventAdapter.testAdEvents.first { it.eventType == AdEventTypes.ZONE_MOUNTED }.zoneId)
    }

    //A zone stopped while it is out of view is already detached, and still has to report itself
    //unmounted or its mount is never closed out
    @Test
    fun zoneStoppedWhileOutOfViewIsStillReportedUnmounted() {
        startZoneThatNeverGetsAnAd()
        testAdZonePresenter.onDetach() //Zone goes GONE and stays there
        testAdZonePresenter.onStop()
        EventClient.onPublishEvents()

        assertEquals(1, countOf(AdEventTypes.ZONE_UNMOUNTED))
    }

    //The silent adapter leaves the zone unloaded, so it reports its own lifecycle with no ad and no
    //zone timer running
    private fun startZoneThatNeverGetsAnAd() {
        AdClient.createInstance(SilentAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("mountedZoneId", mockWebView!!)
        testAdZonePresenter.onStart(TestAdZonePresenterListener())
    }

    private fun countOf(eventType: String) =
        TestEventAdapter.testAdEvents.count { it.eventType == eventType }

    //Dwell is end minus impression, so the end has to name the impression it closes out
    @Test
    fun anImpressionEndsWhenTheAdRotatesOutAndNamesTheImpressionItCloses() {
        val servedAd = displayAVisibleAd()

        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1) //The ad rotates out
        EventClient.onPublishEvents()

        assertEquals(1, countOf(AdEventTypes.IMPRESSION_END))
        val end = TestEventAdapter.testAdEvents.first { it.eventType == AdEventTypes.IMPRESSION_END }
        assertEquals(servedAd.impressionId, end.impressionId)
        assertEquals(servedAd.id, end.adId)
    }

    //Android can freeze the process the moment the app backgrounds, so the publish timer may never
    //tick again. The end backgrounding produces has to reach the adapter without waiting for one
    @Test
    fun theEndAnAppBackgroundingProducesIsPublishedWithoutWaitingForTheNextTick() {
        val servedAd = displayAVisibleAd()

        testAdZonePresenter.onAppBackgrounded() //No publish tick and no onPublishEvents() after this

        assertEquals(1, countOf(AdEventTypes.IMPRESSION_END))
        val end = TestEventAdapter.testAdEvents.first { it.eventType == AdEventTypes.IMPRESSION_END }
        assertEquals(servedAd.impressionId, end.impressionId)
    }

    //A zone scrolling in and out of view is still the one impression, and dwell only closes once
    @Test
    fun anImpressionEndsOnceNoMatterHowOftenTheZoneIsHiddenAndShown() {
        displayAVisibleAd()

        val ends = impressionEndsFiledDuring {
            testAdZonePresenter.onAdVisibilityChanged(false) //Scrolled out of view
            testAdZonePresenter.onAdVisibilityChanged(true) //And back in
            testAdZonePresenter.onAdVisibilityChanged(false) //And out again
        }

        assertEquals(1, ends)
    }

    @Test
    fun anImpressionEndsOnceWhenTheZoneIsDetached() {
        displayAVisibleAd()

        val ends = impressionEndsFiledDuring {
            testAdZonePresenter.onDetach() //Zone goes GONE
            testAdZonePresenter.onAttach(TestAdZonePresenterListener()) //And comes back VISIBLE
            testAdZonePresenter.onDetach()
        }

        assertEquals(1, ends)
    }

    //Where AaZoneView routes both the app being backgrounded and the view leaving the window, in
    //neither case having gone through detach. AaZoneViewTest covers it reaching here
    @Test
    fun anImpressionEndsOnceWhenTheZoneEndsItOutsideOfDetach() {
        displayAVisibleAd()

        val ends = impressionEndsFiledDuring {
            testAdZonePresenter.endImpression()
            testAdZonePresenter.endImpression() //Backgrounded, resumed, and backgrounded again
        }

        assertEquals(1, ends)
    }

    private fun impressionEndsFiledDuring(block: () -> Unit): Int {
        val counter = ImpressionEndCounter()
        EventClient.addListener(counter)
        block()
        EventClient.removeListener(counter)
        return counter.filed
    }

    //The fetch that replaces an ad can land after the zone came back and impressed it, past the end the fetch already ran
    @Test
    fun anImpressionEndsWhenTheNextAdArrives() {
        displayAVisibleAd()

        val ends = impressionEndsFiledDuring {
            testAdZonePresenter.onAdLoaded(AdZoneData(Ad(id = "NextAdId", impressionId = "testZoneId:124")))
        }

        assertEquals(1, ends)
    }

    //The end reports how long a rendered ad was on screen, and a click does not cut that short
    @Test
    fun aClickedAdStillEndsItsImpression() {
        val servedAd = displayAVisibleAd()

        testAdZonePresenter.onAdClicked(servedAd)
        EventClient.onPublishEvents()

        assertEquals(1, countOf(AdEventTypes.IMPRESSION_END))
    }

    @Test
    fun anImpressionEndsWhenTheAdItWasShowingFailsToDisplay() {
        displayAVisibleAd()

        testAdZonePresenter.onAdDisplayFailed()
        EventClient.onPublishEvents()

        assertEquals(1, countOf(AdEventTypes.IMPRESSION_END))
    }

    @Test
    fun anImpressionEndsWhenTheZoneGoesBlank() {
        displayAVisibleAd()

        testAdZonePresenter.onBlankDisplayed()
        EventClient.onPublishEvents()

        assertEquals(1, countOf(AdEventTypes.IMPRESSION_END))
    }

    //An ad the user never saw is not an impression, so there is nothing to report and nothing to end
    @Test
    fun anAdRenderedWhileTheZoneIsNotVisibleReportsNoImpressionAtAll() {
        val servedAd = Ad(id = "TestAdId", impressionId = "testZoneId:456")
        testAdAdapter.setMockData(AdZoneData(servedAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(servedAd, false) //Rendered while the zone was not visible

        testAdZonePresenter.onDetach()
        EventClient.onPublishEvents()

        assertEquals(0, countOf(AdEventTypes.IMPRESSION))
        assertEquals(0, countOf(AdEventTypes.IMPRESSION_END))
    }

    @Test
    fun anAdRenderedWhileTheAppIsBackgroundedReportsNoImpression() {
        assertAnAdRenderedOffScreenReportsNoImpression { testAdZonePresenter.onAppBackgrounded() }
    }

    @Test
    fun anAdRenderedWhileTheZoneIsOutOfTheWindowReportsNoImpression() {
        assertAnAdRenderedOffScreenReportsNoImpression { testAdZonePresenter.onExitedWindow() }
    }

    @Test
    fun anAdRenderedWhileTheAppIsBackgroundedIsImpressedOnceTheUserComesBack() {
        assertAnAdRenderedOffScreenIsImpressedOnceWhenItComesBack(
            leaveTheScreen = { testAdZonePresenter.onAppBackgrounded() },
            comeBack = { testAdZonePresenter.onAppForegrounded() }
        )
    }

    @Test
    fun anAdRenderedWhileTheZoneIsOutOfTheWindowIsImpressedOnceItIsBack() {
        assertAnAdRenderedOffScreenIsImpressedOnceWhenItComesBack(
            leaveTheScreen = { testAdZonePresenter.onExitedWindow() },
            comeBack = { testAdZonePresenter.onEnteredWindow() }
        )
    }

    @Test
    fun anAdStillLoadingWhenTheUserComesBackIsNotImpressed() {
        serveAnAd()
        testAdZonePresenter.onAppBackgrounded()
        testAdZonePresenter.onAppForegrounded()

        testAdZonePresenter.onDetach()
        EventClient.onPublishEvents()

        assertEquals("An ad the web view has not rendered yet was never seen", 0, countOf(AdEventTypes.IMPRESSION))
    }

    private fun assertAnAdRenderedOffScreenReportsNoImpression(leaveTheScreen: () -> Unit) {
        val servedAd = serveAnAd()
        leaveTheScreen()
        testAdZonePresenter.onAdDisplayed(servedAd, true)

        testAdZonePresenter.onDetach()
        EventClient.onPublishEvents()

        assertEquals("An ad that rendered with nothing on screen was never impressed", 0, countOf(AdEventTypes.IMPRESSION))
    }

    private fun assertAnAdRenderedOffScreenIsImpressedOnceWhenItComesBack(leaveTheScreen: () -> Unit, comeBack: () -> Unit) {
        val servedAd = serveAnAd()
        leaveTheScreen()
        testAdZonePresenter.onAdDisplayed(servedAd, true)
        comeBack()
        leaveTheScreen()
        comeBack()

        testAdZonePresenter.onDetach()
        EventClient.onPublishEvents()

        assertEquals("The user saw the ad once they were back, and it is still the one impression", 1, countOf(AdEventTypes.IMPRESSION))
    }

    private fun serveAnAd(): Ad {
        val servedAd = Ad(id = "TestAdId", impressionId = "testZoneId:789")
        testAdAdapter.setMockData(AdZoneData(servedAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        return servedAd
    }

    //The served Ad instance is the presenter's current ad, the same way the web view hands back the
    //instance it was given
    private fun displayAVisibleAd(refreshSeconds: Long = Ad.NO_REFRESH_TIME): Ad {
        val servedAd = Ad(id = "TestAdId", impressionId = "testZoneId:123", refreshTime = refreshSeconds)
        testAdAdapter.setMockData(AdZoneData(servedAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(servedAd, true)
        return servedAd
    }

    //A zone that requested an ad and rendered nothing is unfilled, and the report carries the zone
    //and the reason it ended up empty. There is no ad or impression to name
    @Test
    fun aNoFillReportsTheZoneUnfilledWithTheReasonAndNothingElse() {
        testAdAdapter.setMockData(AdZoneData()) //The server answers fine with nothing to serve
        testAdZonePresenter.init("unfilledZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        EventClient.onPublishEvents()

        assertEquals(
            "A visible zone that got no ad should report itself unfilled once",
            1,
            unfilledEvents().size
        )
        val unfilled = unfilledEvents().first()
        assertEquals(ZoneUnfilledReasons.NO_AD, unfilled.eventName)
        assertEquals("unfilledZoneId", unfilled.zoneId)
        assertTrue("An unfilled zone has no ad to name", unfilled.adId.isEmpty())
        assertTrue("An unfilled zone has no impression to name", unfilled.impressionId.isEmpty())
    }

    //A request that failed is a different problem from a server with nothing to serve, so the empty
    //Ad the presenter falls back to must not report the same fetch a second time as a no-fill
    @Test
    fun aFailedRequestReportsRequestFailedInsteadOfNoAd() {
        AdClient.createInstance(AlwaysFailingAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("unfilledZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        EventClient.onPublishEvents()

        assertEquals(
            "A failed fetch should report the zone unfilled once, naming the request",
            listOf(ZoneUnfilledReasons.REQUEST_FAILED),
            unfilledEvents().map { it.eventName }
        )
    }

    //An ad the WebView cannot render leaves the zone as empty as one that was never served
    @Test
    fun anAdTheWebViewCannotRenderReportsRenderFailed() {
        testAdZonePresenter.init("unfilledZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayFailed()
        EventClient.onPublishEvents()

        assertEquals(
            listOf(ZoneUnfilledReasons.RENDER_FAILED),
            unfilledEvents().map { it.eventName }
        )
    }

    //Off screen there is no missing ad for anyone to have seen, so there is nothing to report
    @Test
    fun aZoneThatIsNotVisibleDoesNotReportItselfUnfilled() {
        AdClient.createInstance(SilentAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("unfilledZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdVisibilityChanged(false) //Host app reports the zone out of view
        testAdZonePresenter.onAdLoadFailed() //And the fetch it started comes back with nothing
        EventClient.onPublishEvents()

        assertEquals(emptyList<String>(), unfilledEvents().map { it.eventName })
    }

    @Test
    fun aZoneThatComesBackIntoViewStillEmptyReportsItselfUnfilled() {
        AdClient.createInstance(SilentAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("unfilledZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdVisibilityChanged(false)
        testAdZonePresenter.onAdLoadFailed()

        testAdZonePresenter.onAdVisibilityChanged(true)
        testAdZonePresenter.onAdVisibilityChanged(false)
        testAdZonePresenter.onAdVisibilityChanged(true)
        EventClient.onPublishEvents()

        assertEquals(listOf(ZoneUnfilledReasons.REQUEST_FAILED), unfilledEvents().map { it.eventName })
    }

    //A backgrounded app and a zone out of the window are as unseen as one scrolled out of view, and
    //the fetch each one started can still land afterwards
    @Test
    fun aZoneInABackgroundedAppDoesNotReportItselfUnfilled() =
        assertAZoneNobodyCanSeeDoesNotReportItselfUnfilled { testAdZonePresenter.onAppBackgrounded() }

    @Test
    fun aZoneOutOfTheWindowDoesNotReportItselfUnfilled() =
        assertAZoneNobodyCanSeeDoesNotReportItselfUnfilled { testAdZonePresenter.onExitedWindow() }

    private fun assertAZoneNobodyCanSeeDoesNotReportItselfUnfilled(leaveTheScreen: () -> Unit) {
        AdClient.createInstance(SilentAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("unfilledZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())

        leaveTheScreen()
        testAdZonePresenter.onAdLoadFailed()
        EventClient.onPublishEvents()

        assertEquals(emptyList<String>(), unfilledEvents().map { it.eventName })
    }

    //One report per fetch attempt, not one per zone. A zone that refetches into another no-fill is
    //unfilled again, and a fetch that fails only reports the one time
    @Test
    fun everyFetchThatFillsNothingReportsItsOwnUnfilledEvent() {
        testAdAdapter.setMockData(AdZoneData())
        testAdZonePresenter.init("unfilledZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        EventClient.onPublishEvents() //Published between fetches, the two events are identical
        assertEquals(1, unfilledEvents().size)

        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1) //Refetch, still a no-fill
        EventClient.onPublishEvents()

        assertEquals(
            "The refetch that came back empty should report the zone unfilled again",
            2,
            unfilledEvents().size
        )
    }

    private fun unfilledEvents() =
        TestEventAdapter.testAdEvents.filter { it.eventType == AdEventTypes.ZONE_UNFILLED }

    //A host app hides its zone off onNoAdAvailable, so reporting the same empty fetch twice makes
    //it do that work twice for one thing that happened
    @Test
    fun aFailedFetchTellsTheHostAppNoAdIsAvailableOnceRatherThanTwice() {
        AdClient.createInstance(AlwaysFailingAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(testListener)

        assertEquals(1, testListener.noAdAvailableCount)
    }

    @Test
    fun aLateRenderOfThePreviousAdIsNotCountedAsTheNextAdsImpression() {
        val firstAd = Ad(id = "TestAdId", impressionId = "testZoneId:1")
        testAdAdapter.setMockData(AdZoneData(firstAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        val testListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(testListener)
        testAdZonePresenter.onAdDisplayed(firstAd, true)

        val nextAd = Ad(id = "TestAdId", impressionId = "testZoneId:2")
        testAdAdapter.setMockData(AdZoneData(nextAd))
        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1)
        assertTrue("The refresh should have served the next Ad", testListener.testAd === nextAd)

        testAdZonePresenter.onAdDisplayed(firstAd, true)
        assertFalse("A stale render must not impress the next Ad", nextAd.impressionWasTracked())

        testAdZonePresenter.onAdDisplayed(nextAd, true)
        assertTrue(nextAd.impressionWasTracked())
    }

    @Test
    fun aNoFillThatLandsWhileDetachedIsShownOnReattachWithoutRefetching() {
        val servedAd = Ad(id = "TestAdId", impressionId = "testZoneId:1")
        testAdAdapter.setMockData(AdZoneData(servedAd))
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onAdDisplayed(servedAd, true)

        testAdZonePresenter.onDetach()
        testAdZonePresenter.onAdLoaded(AdZoneData())

        val requestsBeforeReattach = testAdAdapter.requestCount
        val reattachedListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(reattachedListener)

        assertEquals("The missed no-fill should be shown on reattach", 1, reattachedListener.noAdAvailableCount)
        assertEquals("Showing it should not refetch", requestsBeforeReattach, testAdAdapter.requestCount)

        testAdZonePresenter.onDetach()
        testAdZonePresenter.onAttach(reattachedListener)
        assertEquals("Once shown, it is not shown again", 1, reattachedListener.noAdAvailableCount)
    }

    @Test
    fun aFailedRequestThatLandsWhileDetachedIsReplayedAsTheFailureItWas() {
        AdClient.createInstance(SilentAdAdapter(), testTransporterScope)
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        testAdZonePresenter.onDetach()
        testAdZonePresenter.onAdLoadFailed()

        val reattachedListener = TestAdZonePresenterListener()
        testAdZonePresenter.onAttach(reattachedListener)
        EventClient.onPublishEvents()

        assertEquals(listOf(ZoneUnfilledReasons.REQUEST_FAILED), unfilledEvents().map { it.eventName })
        assertEquals(1, reattachedListener.noAdAvailableCount)
        assertEquals("A live failure sends no zone update, so the replay should not either", 0, reattachedListener.zoneAvailableCount)
    }

    @Test
    fun aZoneStartedWhileNotShownWaitsToAttachUntilItIs() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onStart(TestAdZonePresenterListener(), isShown = false)
        assertEquals(0, testAdAdapter.requestCount)

        testAdZonePresenter.onAttach(TestAdZonePresenterListener())
        assertEquals(1, testAdAdapter.requestCount)
    }

    @Test
    fun theNextAdIsNotImpressedOnAResumeBeforeItRenders() {
        displayAVisibleAd()
        val nextAd = Ad(id = "NextAdId", impressionId = "testZoneId:456")
        testAdAdapter.setMockData(AdZoneData(nextAd))
        advanceTimeBySeconds(SdkConfig.DEFAULT_AD_REFRESH_SECONDS + 1)

        testAdZonePresenter.onAppBackgrounded()
        testAdZonePresenter.onAppForegrounded()

        assertFalse(nextAd.impressionWasTracked())
    }

    @Test
    fun testNullListener() {
        testAdZonePresenter.init("testZoneId", mockWebView!!)
        testAdZonePresenter.onAttach(null)

        assertNotNull(testAdZonePresenter)
    }
}

class TestAdAdapter: AdAdapter {
    private var adZoneData: AdZoneData = AdZoneData()
    var requestCount = 0

    fun setMockData(adZoneData: AdZoneData) {
        this.adZoneData = adZoneData
    }

    override suspend fun requestAd(
        sessionId: String,
        deviceInfo: DeviceInfo,
        zoneId: String,
        storeId: String,
        contextId: String,
        extra: String
    ): AdZoneData? {
        requestCount++
        return adZoneData
    }
}

//Serves the Ad once and fails every fetch after it, the shape of a zone that loaded and then lost
//the server
class FailAfterFirstAdAdapter(private val ad: Ad): AdAdapter {
    var requestCount = 0

    override suspend fun requestAd(
        sessionId: String,
        deviceInfo: DeviceInfo,
        zoneId: String,
        storeId: String,
        contextId: String,
        extra: String
    ): AdZoneData? {
        requestCount++
        return if (requestCount == 1) AdZoneData(ad) else null
    }
}

//Serves the Ad once and no-fills every fetch after it, the shape of a zone whose campaign ran out
class NoFillAfterFirstAdAdapter(private val ad: Ad, private val noFill: Ad): AdAdapter {
    var requestCount = 0

    override suspend fun requestAd(
        sessionId: String,
        deviceInfo: DeviceInfo,
        zoneId: String,
        storeId: String,
        contextId: String,
        extra: String
    ): AdZoneData? {
        requestCount++
        return AdZoneData(if (requestCount == 1) ad else noFill)
    }
}

//Fails every fetch, the shape of a zone that cannot reach the server at all
class AlwaysFailingAdAdapter: AdAdapter {
    override suspend fun requestAd(
        sessionId: String,
        deviceInfo: DeviceInfo,
        zoneId: String,
        storeId: String,
        contextId: String,
        extra: String
    ): AdZoneData? {
        return null
    }
}

//Dispatches nothing back, so the presenter stays unloaded until a response is delivered by hand
class SilentAdAdapter: AdAdapter {
    var requestCount = 0
    private var pending: CompletableDeferred<AdZoneData?>? = null

    fun deliver(ad: Ad) {
        pending?.also { pending = null }?.complete(AdZoneData(ad))
    }

    override suspend fun requestAd(
        sessionId: String,
        deviceInfo: DeviceInfo,
        zoneId: String,
        storeId: String,
        contextId: String,
        extra: String
    ): AdZoneData? {
        requestCount++
        return CompletableDeferred<AdZoneData?>().also { pending = it }.await()
    }
}

class TestAdZonePresenterListener: AdZonePresenterListener {
    var testZoneData = AdZoneData()
    var testAd = Ad()
    var noAdAvailableCount = 0
    var zoneAvailableCount = 0

    override fun onZoneAvailable(adZoneData: AdZoneData) {
        testZoneData = adZoneData
        zoneAvailableCount++
    }

    override fun onAdAvailable(ad: Ad) {
        testAd = ad
    }

    override fun onNoAdAvailable() {
        testAd = Ad("NoAdAvail")
        noAdAvailableCount++
    }

    override fun onAdVisibilityChanged(ad: Ad) {
        testAd = ad
    }
}

class TestAdEventClientListener: EventClientListener {
    var testAdEvent: AdEvent? = null

    override fun onAdEventTracked(event: AdEvent?) {
        testAdEvent = event
    }
}

//Counted as they are filed rather than as they are published, so the assertion is about the event
//firing once and not about what a batch did or did not keep on its way out
class ImpressionEndCounter: EventClientListener {
    var filed = 0

    override fun onAdEventTracked(event: AdEvent?) {
        if (event?.eventType == AdEventTypes.IMPRESSION_END) filed++
    }
}
