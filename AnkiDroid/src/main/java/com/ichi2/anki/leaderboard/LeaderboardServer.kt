// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import com.ichi2.anki.web.HttpFetcher
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

internal object LeaderboardServer {
    const val ROOT = "https://shigeyuki.pythonanywhere.com/"

    private const val API = ROOT + "api/v2/"

    const val ADDON_VERSION = "v6.0 (Fixed by Shige)"

    fun post(
        endpoint: String,
        form: Map<String, String>,
        totalSeconds: Long? = null,
    ): String {
        val (code, text) = request(endpoint, form, totalSeconds)
        if (code !in 200..299) throw IOException(text.take(300).ifBlank { "Leaderboard server error $code" })
        return text
    }

    fun get(
        endpoint: String,
        totalSeconds: Long? = null,
    ): String {
        val (code, text) = request(endpoint, null, totalSeconds)
        if (code !in 200..299) throw IOException(text.take(300).ifBlank { "Leaderboard server error $code" })
        return text
    }

    fun bytes(url: String): ByteArray =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.byteStream().use { it.readCapped() }
        }

    fun upload(
        url: String,
        form: Map<String, String>,
        png: ByteArray,
    ): String {
        val body =
            MultipartBody
                .Builder()
                .setType(MultipartBody.FORM)
                .apply { form.forEach { (key, value) -> addFormDataPart(key, value) } }
                .addFormDataPart("image", "temp_image.png", png.toRequestBody("image/png".toMediaType()))
                .build()
        val call =
            client.newCall(
                Request
                    .Builder()
                    .url(url)
                    .post(body)
                    .build(),
            )
        call.timeout().timeout(60, TimeUnit.SECONDS)
        return call.execute().use { response ->
            val text = decode(response.body.byteStream().use { it.readCapped() })
            if (!response.isSuccessful) throw IOException(text.take(300).ifBlank { "Leaderboard server error ${response.code}" })
            text
        }
    }

    fun season() = request("season/", null).second

    private val client by lazy {
        HttpFetcher
            .getOkHttpBuilder(fakeUserAgent = false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private fun request(
        endpoint: String,
        form: Map<String, String>?,
        totalSeconds: Long? = null,
    ): Pair<Int, String> {
        val request = Request.Builder().url(if (endpoint.startsWith("http")) endpoint else API + endpoint)
        if (form != null) request.post(FormBody.Builder().apply { form.forEach { (key, value) -> add(key, value) } }.build())
        val call = client.newCall(request.build())
        totalSeconds?.let { call.timeout().timeout(it, TimeUnit.SECONDS) }
        return call.execute().use { response ->
            response.code to decode(response.body.byteStream().use { it.readCapped() })
        }
    }

    private fun decode(bytes: ByteArray): String {
        fun byte(index: Int) = bytes[index].toInt() and 0xff
        val unpacked =
            try {
                when {
                    bytes.size > 2 && byte(0) == 0x1f && byte(1) == 0x8b ->
                        GZIPInputStream(bytes.inputStream()).use { it.readCapped() }
                    bytes.size > 2 && (byte(0) and 0x0f) == 8 && (byte(0) * 256 + byte(1)) % 31 == 0 ->
                        InflaterInputStream(bytes.inputStream()).use { it.readCapped() }
                    else -> bytes
                }
            } catch (e: IOException) {
                bytes
            }
        return unpacked.toString(Charsets.UTF_8)
    }

    private const val MAX_REPLY = 32 shl 20

    private fun InputStream.readCapped(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val read = read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
            if (out.size() > MAX_REPLY) error("leaderboard reply over $MAX_REPLY bytes")
        }
    }
}

internal fun decimal(value: Double) = String.format(Locale.US, "%.1f", value)

internal fun timestamp(time: LocalDateTime) =
    time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + String.format(Locale.US, ".%06d", time.nano / 1000)
