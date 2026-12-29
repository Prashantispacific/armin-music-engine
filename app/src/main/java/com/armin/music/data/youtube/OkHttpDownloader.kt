package com.armin.music.data.youtube

import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.util.concurrent.TimeUnit

class OkHttpDownloader(
    val client: OkHttpClient = defaultClient(),
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val okHeaders = LinkedHashMap<String, String>()
        for ((key, values) in headers) {
            if (values.isNotEmpty()) {
                okHeaders[key] = values.joinToString(", ")
            }
        }
        if (!okHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            okHeaders["User-Agent"] = USER_AGENT
        }

        val body = when {
            dataToSend != null -> {
                val contentType = okHeaders.entries
                    .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                    ?.value
                    ?.toMediaType()
                    ?: "application/x-www-form-urlencoded; charset=utf-8".toMediaType()
                dataToSend.toRequestBody(contentType)
            }
            httpMethod == "POST" || httpMethod == "PUT" -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val okRequest = okhttp3.Request.Builder()
            .url(url)
            .headers(okHeaders.toHeaders())
            .method(httpMethod, body)
            .build()

        client.newCall(okRequest).execute().use { response ->
            if (response.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }
            val responseBody = response.body?.string().orEmpty()
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                responseBody,
                response.request.url.toString(),
            )
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
