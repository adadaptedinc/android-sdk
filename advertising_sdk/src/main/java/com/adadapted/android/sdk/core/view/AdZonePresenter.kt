package com.adadapted.android.sdk.core.view

import android.os.Handler
import android.os.Looper
import com.adadapted.android.sdk.constants.Config
import com.adadapted.android.sdk.constants.EventParams
import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.ad.Ad
import com.adadapted.android.sdk.core.ad.AdActionType
import com.adadapted.android.sdk.core.ad.AdClient
import com.adadapted.android.sdk.core.ad.AdContentPublisher
import com.adadapted.android.sdk.core.ad.AdZoneData
import com.adadapted.android.sdk.core.concurrency.Timer
import com.adadapted.android.sdk.core.concurrency.monotonicSeconds
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.event.ZoneUnfilledReasons
import com.adadapted.android.sdk.core.interfaces.ZoneAdListener
import com.adadapted.android.sdk.core.log.AALogger

interface AdZonePresenterListener {
    fun onZoneAvailable(adZoneData: AdZoneData)
    fun onAdAvailable(ad: Ad)
    fun onNoAdAvailable()
    fun onAdVisibilityChanged(ad: Ad)
}

class AdZonePresenter(
    private val adViewHandler: AdViewHandler,
    private val adClient: AdClient,
    private val now: () -> Long = ::monotonicSeconds //The countdown's own clock, not the wall clock
) : ZoneAdListener {
    @Volatile private var currentAd: Ad = Ad()
    private var zoneId: String = ""
    @Volatile private var isZoneVisible: Boolean = true
    @Volatile private var isAppInForeground: Boolean = true
    @Volatile private var isInWindow: Boolean = true
    private var adZonePresenterListener: AdZonePresenterListener? = null
    @Volatile private var attached: Boolean = false
    @Volatile private var zoneMounted = false
    @Volatile private var unfilledReported = false
    private var zoneContextId: String = ""
    @Volatile private var zoneLoaded: Boolean = false
    @Volatile private var isCurrentAdRendered = false
    @Volatile private var zoneUpdateMissed = false
    @Volatile private var adUpdateMissed = false
    @Volatile private var pendingUnfilledReason: String? = null
    private var currentAdZoneData: AdZoneData = AdZoneData()
    private var adFetchedAt: Long = 0
    private var secondsLeftOnRefresh: Long = 0
    private var countdownResumedAt: Long = 0
    private var timerRunning = false
    private lateinit var timer: Timer
    private val eventClient: EventClient = EventClient
    private var webView: AdWebView? = null
    private val viewportWatcher = ViewportWatcher()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun init(zoneId: String, webView: AdWebView) {
        if (this.zoneId.isEmpty()) {
            this.zoneId = zoneId
        }
        this.webView = webView
    }

    fun onStart(adZonePresenterListener: AdZonePresenterListener?, isShown: Boolean = true) {
        if (!zoneMounted && zoneId.isEmpty()) {
            AALogger.logError("AdZoneId is empty. Was onStart() called before init()?")
        }
        mountZone()
        if (isShown) onAttach(adZonePresenterListener)
    }

    private fun mountZone() {
        if (zoneMounted || zoneId.isEmpty()) return
        zoneMounted = true
        eventClient.trackZoneMounted(zoneId)
    }

    fun onStop() {
        onDetach()
        if (zoneMounted) {
            zoneMounted = false
            eventClient.trackZoneUnmounted(zoneId)
        }
    }

    fun onAttach(adZonePresenterListener: AdZonePresenterListener?) {
        if (adZonePresenterListener == null) {
            AALogger.logError("NULL Listener provided")
            return
        }
        if (!attached) {
            attached = true
            this.adZonePresenterListener = adZonePresenterListener
            mountZone()
            if (!zoneLoaded) {
                fetchAd(this) //FIRST INITIAL CALL
            } else {
                replayMissedPresentation()
            }
            resumeIfOnScreen()
        }
    }

    fun onDetach() {
        if (attached) {
            attached = false
            adZonePresenterListener = null
            leaveScreen()
        }
    }

    fun onAppForegrounded() {
        isAppInForeground = true
        resumeIfOnScreen()
    }

    fun onAppBackgrounded() {
        isAppInForeground = false
        leaveScreen(publishNow = true) //The process can be frozen before the next publish tick
    }

    fun onEnteredWindow() {
        isInWindow = true
        resumeIfOnScreen()
    }

    fun onExitedWindow() {
        isInWindow = false
        leaveScreen()
    }

    fun setZoneContext(contextId: String) {
        this.zoneContextId = contextId
        eventClient.trackRecipeContextEvent(contextId, this.zoneId)
    }

    fun removeZoneContext() {
        this.zoneContextId = ""
    }

    private fun getNextAd() {
        restartTimer()
        if (!zoneLoaded) return

        endImpression() //Rotated out, the ad the zone was showing is done

        fetchAd(object : ZoneAdListener {
            override fun onAdLoaded(adZoneData: AdZoneData) {
                updateCurrentZone(adZoneData)
                notifyZoneAvailable()
            }

            override fun onAdLoadFailed() {
                reportZoneUnfilled(ZoneUnfilledReasons.REQUEST_FAILED)
                handleAd(clearedAdBackingOffAfterFailedRequest())
            }
        })
    }

    private fun fetchAd(listener: ZoneAdListener) {
        unfilledReported = false
        pendingUnfilledReason = null
        adClient.fetchNewAd(zoneId = zoneId, contextId = zoneContextId, listener = listener)
    }

    @Synchronized
    private fun reportZoneUnfilled(reason: String) {
        if (unfilledReported) return
        val firstReason = pendingUnfilledReason ?: reason
        if (!isOnMainThread()) {
            pendingUnfilledReason = firstReason
            mainHandler.post { reportPendingZoneUnfilled() } //The viewport can only be read on main
            return
        }
        if (!zoneIsOnScreen() || !isZoneInViewport()) {
            pendingUnfilledReason = firstReason
            watchViewportIfWaitingOnIt()
            return
        }
        unfilledReported = true
        pendingUnfilledReason = null
        eventClient.trackZoneUnfilled(zoneId, firstReason)
        watchViewportIfWaitingOnIt()
    }

    private fun reportPendingZoneUnfilled() {
        val reason = pendingUnfilledReason ?: return
        if (currentAd.isEmpty) reportZoneUnfilled(reason)
    }

    private fun handleAd(ad: Ad) {
        endImpression()
        currentAd = ad
        isCurrentAdRendered = false
        restartTimer() //Pick up the new Ad's refresh time
        displayAd()
    }

    private fun displayAd() {
        if (currentAd.isEmpty) {
            reportZoneUnfilled(ZoneUnfilledReasons.NO_AD)
            notifyNoAdAvailable()
        } else {
            notifyAdAvailable(currentAd)
        }
    }

    fun onAdDisplayed(ad: Ad, isAdVisible: Boolean) {
        //Drop stale loads; by instance, since a re-served creative shares the id
        if (ad !== currentAd) return
        isZoneVisible = isAdVisible
        isCurrentAdRendered = true
        if (isAdVisible) resumeTimer() else pauseTimer()
        trackAdImpression()
    }

    fun onAdVisibilityChanged(isAdVisible: Boolean) {
        isZoneVisible = isAdVisible
        adZonePresenterListener?.onAdVisibilityChanged(currentAd)
        if (isAdVisible) {
            resumeIfOnScreen()
        } else {
            leaveScreen()
        }
    }

    fun onAdDisplayFailed() {
        clearCurrentAd()
        reportZoneUnfilled(ZoneUnfilledReasons.RENDER_FAILED)
    }

    fun onBlankDisplayed() {
        clearCurrentAd()
    }

    private fun clearCurrentAd() {
        endImpression()
        currentAd = clearedAdKeepingRefreshTime()
        isCurrentAdRendered = false
        resumeTimer()
    }

    private fun clearedAdKeepingRefreshTime() = Ad(refreshTime = currentAd.refreshTime)

    private fun clearedAdBackingOffAfterFailedRequest() =
        Ad(refreshTime = maxOf(currentAd.refreshTimeOrDefault, Config.DEFAULT_AD_REFRESH_SECONDS))

    fun onAdClicked(ad: Ad) {
        val actionType = ad.actionType
        val params = mapOf(EventParams.ID to ad.id)

        when (actionType) {
            AdActionType.CONTENT -> {
                eventClient.trackSdkEvent(EventStrings.ATL_AD_CLICKED, params)
                handleContentAction(ad)
            }
            AdActionType.LINK, AdActionType.EXTERNAL_LINK -> {
                eventClient.trackInteraction(ad)
                handleLinkAction(ad)
            }
            AdActionType.POPUP -> {
                eventClient.trackInteraction(ad)
                handlePopupAction(ad)
            }
            AdActionType.CONTENT_POPUP -> {
                eventClient.trackSdkEvent(EventStrings.POPUP_AD_CLICKED, params)
                handlePopupAction(ad)
            }
            else -> AALogger.logError("AdZonePresenter Cannot handle Action type: $actionType")
        }

        getNextAd()
    }

    fun onReportAdClicked(adId: String, udid: String) {
        adViewHandler.handleReportAd(adId, udid)
    }

    private fun trackAdImpression() {
        if (zoneIsOnScreen() && isZoneInViewport() && isCurrentAdRendered && !currentAd.impressionWasTracked() && !currentAd.isEmpty) {
            callPixelTrackingJavaScript()
            eventClient.trackImpression(currentAd)
        }
        watchViewportIfWaitingOnIt()
    }

    private fun leaveScreen(publishNow: Boolean = false) {
        endImpression(publishNow)
        viewportWatcher.stop()
        pauseTimer()
    }

    private fun isWaitingOnViewport(): Boolean {
        if (!zoneIsOnScreen()) return false
        val impressionHeld = isCurrentAdRendered && !currentAd.isEmpty && !currentAd.impressionWasTracked()
        val unfilledHeld = pendingUnfilledReason != null && currentAd.isEmpty
        return impressionHeld || unfilledHeld
    }

    //Hosts are not required to report scrolling, so a held zone checks again as it scrolls
    private fun watchViewportIfWaitingOnIt() {
        val zoneView = webView
        if (!isWaitingOnViewport() || zoneView == null) {
            viewportWatcher.stop()
            return
        }
        viewportWatcher.watch(zoneView) {
            trackAdImpression()
            reportPendingZoneUnfilled()
        }
    }

    //Being in the window is tracked on its own, so only a zone that is there gets measured
    private fun isZoneInViewport() = webView?.takeIf { it.isAttachedToWindow }?.isPositionedInViewport() ?: true

    private fun isOnMainThread() = Looper.myLooper() == Looper.getMainLooper()

    private fun resumeIfOnScreen() {
        trackAdImpression()
        reportPendingZoneUnfilled()
        resumeTimer()
    }

    //Only fires once, and only if a real impression was tracked
    internal fun endImpression(publishNow: Boolean = false) {
        eventClient.trackImpressionEnd(currentAd)
        if (publishNow) {
            eventClient.onPublishEvents()
        }
    }

    private fun callPixelTrackingJavaScript() {
        webView?.evaluateJavascript(PIXEL_TRACKING_JS) {}
        AALogger.logDebug("Pixel Tracking Called.")
    }

    //A zone is only in front of someone while it is attached and visible, in the window, and the app
    //is in the foreground. The countdown and the no-fill report both hang off that
    private fun zoneIsOnScreen() = attached && isZoneVisible && isAppInForeground && isInWindow

    //Arms the countdown fresh from the current Ad's refresh time
    @Synchronized
    private fun restartTimer() {
        cancelTimer()
        adFetchedAt = now()
        secondsLeftOnRefresh = currentAd.refreshTimeOrDefault
        if (currentAd.refreshTimeWasRejected) {
            AALogger.logError("Ad refresh time of ${currentAd.refreshTime}s was served but not honored. Using ${secondsLeftOnRefresh}s")
        }
        startTimer()
    }

    //Freezes what is left of the countdown, so a zone off screen or an app in the background
    //neither refreshes nor fetches
    @Synchronized
    private fun pauseTimer() {
        if (!timerRunning) return
        secondsLeftOnRefresh = (secondsLeftOnRefresh - (now() - countdownResumedAt)).coerceAtLeast(0)
        cancelTimer()
        AALogger.logDebug("Zone timer paused with ${secondsLeftOnRefresh}s left")
    }

    //An Ad that outlived its own refresh time while the countdown was frozen is refetched instead
    //of being shown for the leftover time it never spent on screen
    @Synchronized
    private fun resumeTimer() {
        if (timerRunning || !zoneIsOnScreen()) return
        if (zoneLoaded && now() - adFetchedAt >= currentAd.refreshTimeOrDefault) {
            getNextAd()
        } else {
            startTimer()
        }
    }

    private fun startTimer() {
        if (!zoneLoaded || timerRunning || !zoneIsOnScreen()) return
        AALogger.logDebug("Zone timer starting with ${secondsLeftOnRefresh}s left of a ${currentAd.refreshTimeOrDefault}s refresh")
        timerRunning = true
        countdownResumedAt = now()
        timer = Timer({ getNextAd() }, repeatSeconds = 0, delaySeconds = secondsLeftOnRefresh)
    }

    private fun cancelTimer() {
        if (::timer.isInitialized) {
            timer.cancelTimer()
        }
        timerRunning = false
    }

    private fun handleContentAction(ad: Ad) {
        val zoneId = ad.zoneId
        AdContentPublisher.publishContent(zoneId, ad.getContent())
    }

    private fun handleLinkAction(ad: Ad) {
        adViewHandler.handleLink(ad)
        AdContentPublisher.publishNonContentNotification(zoneId, ad.id)
    }

    private fun handlePopupAction(ad: Ad) {
        adViewHandler.handlePopup(ad)
        AdContentPublisher.publishNonContentNotification(zoneId, ad.id)
    }

    private fun replayMissedPresentation() {
        if (zoneUpdateMissed) {
            zoneUpdateMissed = false
            notifyZoneAvailable()
        }
        if (adUpdateMissed) {
            adUpdateMissed = false
            displayAd()
        }
    }

    private fun notifyZoneAvailable() {
        adZonePresenterListener?.onZoneAvailable(currentAdZoneData) ?: run { zoneUpdateMissed = true }
    }

    private fun notifyAdAvailable(ad: Ad) {
        adZonePresenterListener?.onAdAvailable(ad) ?: run { adUpdateMissed = true }
    }

    private fun notifyNoAdAvailable() {
        AALogger.logInfo("No ad available")
        adZonePresenterListener?.onNoAdAvailable() ?: run { adUpdateMissed = true }
    }

    private fun updateCurrentZone(adZoneData: AdZoneData) {
        zoneLoaded = true
        currentAdZoneData = adZoneData
        if(DimensionConverter.isTablet()) {
            currentAdZoneData.rescaleDimensionsForTablet()
        }
        handleAd(adZoneData.ad)
    }

    override fun onAdLoaded(adZoneData: AdZoneData) {
        if (zoneId.isEmpty()) {
            AALogger.logError("AdZoneId is empty. Was onStop() called outside the host view's overriding function?")
        }
        updateCurrentZone(adZoneData)
        notifyZoneAvailable()
    }

    override fun onAdLoadFailed() {
        reportZoneUnfilled(ZoneUnfilledReasons.REQUEST_FAILED)
        updateCurrentZone(AdZoneData())
    }

    companion object {
        private const val PIXEL_TRACKING_JS = "loadTrackingPixels()"
    }
}