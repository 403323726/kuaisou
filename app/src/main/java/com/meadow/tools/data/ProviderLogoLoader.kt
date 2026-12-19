package com.meadow.tools.data

import android.content.Context
import android.graphics.Picture
import com.caverock.androidsvg.SVG
import com.meadow.tools.core.Logs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Provider SVG logos with a two-level cache:
 *  1. in-process parsed [Picture] cache (instant after first load);
 *  2. on-disk SVG cache under filesDir/provider_logos, so reopening the sheet or
 *     restarting the app never downloads the same logo again.
 * Concurrent requests for the same provider share one in-flight load.
 */
object ProviderLogoLoader {
    private val cache = ConcurrentHashMap<String, Picture>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Picture?>>()
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun getPicture(context: Context, providerId: String): Picture? {
        if (providerId.isBlank()) return null
        cache[providerId]?.let { return it }
        val owner = CompletableDeferred<Picture?>()
        val running = inFlight.putIfAbsent(providerId, owner)
        if (running != null) return running.await()
        return try {
            val loaded = withContext(Dispatchers.IO) {
                load(context.applicationContext, providerId)
            }
            loaded?.let { cache[providerId] = it }
            owner.complete(loaded)
            loaded
        } catch (e: CancellationException) {
            owner.complete(null)
            throw e
        } catch (e: Exception) {
            Logs.w("Logo", "load $providerId failed: ${e.message}")
            owner.complete(null)
            null
        } finally {
            inFlight.remove(providerId, owner)
        }
    }

    private fun load(context: Context, providerId: String): Picture? {
        cache[providerId]?.let { return it }
        val dir = File(context.filesDir, "provider_logos").apply { if (!exists()) mkdirs() }
        val file = File(dir, "${providerId.replace(Regex("[^A-Za-z0-9._-]"), "_")}.svg")

        if (file.isFile) {
            val fromDisk = runCatching { parsePicture(file.readText()) }.getOrNull()
            if (fromDisk != null) {
                Logs.i("Logo", "disk cache hit: $providerId")
                return fromDisk
            }
            file.delete()
        }

        return try {
            val request = Request.Builder().url("https://models.dev/logos/$providerId.svg").get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val svg = response.body?.string() ?: return null
                val picture = parsePicture(svg) ?: return null
                runCatching { file.writeText(svg) }
                Logs.i("Logo", "downloaded: $providerId")
                picture
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parsePicture(svg: String): Picture? =
        runCatching { SVG.getFromString(svg).renderToPicture() }.getOrNull()
}
