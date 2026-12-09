package com.adadapted.android.sdk.core.network

import com.adadapted.android.sdk.constants.EventStrings
import com.adadapted.android.sdk.core.concurrency.TransporterCoroutineScope
import com.adadapted.android.sdk.core.device.DeviceInfo
import com.adadapted.android.sdk.core.device.DeviceInfoClient
import com.adadapted.android.sdk.core.event.EventClient
import com.adadapted.android.sdk.core.session.SessionClient
import com.adadapted.android.sdk.tools.TestDeviceInfoExtractor
import com.adadapted.android.sdk.tools.TestEventAdapter
import com.adadapted.android.sdk.tools.TestTransporter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HttpAdAdapterTest {
    private var testTransporter = UnconfinedTestDispatcher()
    private val testTransporterScope: TransporterCoroutineScope = TestTransporter(testTransporter)

    @Before
    fun setup() {
        Dispatchers.setMain(testTransporter)
        DeviceInfoClient.createInstance("", false, HashMap(), "", TestDeviceInfoExtractor(), testTransporterScope)
        SessionClient.createOrResumeSession()
        EventClient.createInstance(TestEventAdapter, testTransporterScope)
        EventClient.onPublishEvents()
        TestEventAdapter.cleanupEvents()
    }

    @Test
    fun aServerErrorWithAJsonBodyIsAFailedRequestNotANoFill() = runBlocking {
        val loaded = adapterRespondingWith(HttpStatusCode.ServiceUnavailable, """{"error":"upstream timeout"}""")
            .requestAd("", DeviceInfo(), "testZoneId")
        EventClient.onPublishEvents()

        assertNull("It should be a failed request, not a loaded (empty) ad", loaded)
        val error = TestEventAdapter.testSdkErrors.firstOrNull { it.code == EventStrings.AD_REQUEST_FAILED }
        assertNotNull("The failure should be tracked as an ad request error", error)
        assertNotEquals("null", error?.params?.get("data"))
        assertNotEquals("null", error?.message)
    }

    @Test
    fun aNoFillIsStillALoadedEmptyAd() = runBlocking {
        val loaded = adapterRespondingWith(HttpStatusCode.OK, """{"data":{"ad":{"refresh_time":300}},"success":true}""")
            .requestAd("", DeviceInfo(), "testZoneId")

        assertTrue("It should arrive as an empty Ad, not a failure", loaded?.ad?.isEmpty == true)
        assertEquals(300L, loaded?.ad?.refreshTime)
    }

    private fun adapterRespondingWith(status: HttpStatusCode, body: String): HttpAdAdapter {
        val client = HttpClient(MockEngine {
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }) {
            install(ContentNegotiation) {
                json(HttpConnector.jsonParser)
            }
            install(HttpRequestRetry) {
                delayMillis { 0L }
            }
        }
        return HttpAdAdapter("https://ads.test/zone", client)
    }
}
