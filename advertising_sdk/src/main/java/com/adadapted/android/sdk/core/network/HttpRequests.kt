package com.adadapted.android.sdk.core.network

import com.adadapted.android.sdk.core.log.AALogger
import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType

internal suspend inline fun <reified T> HttpClient.postJson(
    url: String,
    appId: String,
    body: T,
    requireSuccess: Boolean = false
): HttpResponse = post(url) {
    expectSuccess = requireSuccess
    contentType(ContentType.Application.Json)
    setBody(body)
    header(HttpConnector.API_HEADER, appId)
}

//Returns null when the request failed, after logging it and reporting it as errorCode
internal inline fun <T> reportingHttpFailure(errorCode: String, url: String, request: () -> T): T? =
    try {
        request()
    } catch (e: Exception) {
        val message = e.message ?: e.toString()
        AALogger.logError(message)
        HttpErrorTracker.trackHttpError((e.cause ?: e).toString(), message, errorCode, url)
        null
    }
