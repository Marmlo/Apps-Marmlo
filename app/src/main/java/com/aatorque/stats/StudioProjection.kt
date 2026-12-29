package com.aatorque.stats

import android.annotation.SuppressLint
import android.content.Context
import android.util.AtomicFile
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Phone is the only writer of this small, versioned projection snapshot.
 * Normal mode excludes trip history and photos; it may include the local model reference for a locked view. The explicitly enabled stationary mode
 * includes a sanitized copy of local saves, including profile photos and trip history.
 * Neither mode publishes VIN or OBD connection credentials; the car never writes phone saves.
 */
object StudioProjection {
    private const val MAX_BYTES = 8_000_000
    private var lastPublished: String? = null
    private var generation = 0L

    private fun file(context: Context) =
        AtomicFile(File(context.applicationContext.filesDir, "studio_projection_v1.json"))

    @Synchronized
    fun publish(context: Context, json: String): Boolean {
        if (json.length > MAX_BYTES) return false
        if (json == lastPublished) return true
        val bytes = json.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return false
        val parsed = runCatching { JSONObject(json) }.getOrNull() ?: return false
        if (parsed.optInt("version") != 1 || parsed.optJSONObject("config") == null) return false
        val destination = file(context)
        val output = try { destination.startWrite() } catch (_: Exception) { return false }
        return try {
            output.write(bytes)
            destination.finishWrite(output)
            lastPublished = json
            generation++
            true
        } catch (_: Exception) {
            destination.failWrite(output)
            false
        }
    }

    @Synchronized
    fun revision(context: Context): String {
        val source = file(context).baseFile
        return "${source.lastModified()}:${source.length()}:$generation"
    }

    @Synchronized
    fun read(context: Context): String {
        return runCatching {
            val source = file(context)
            if (source.baseFile.length() > MAX_BYTES) "" else source.readFully().toString(Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun fullUiEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences("studio_projection", Context.MODE_PRIVATE)
            .getBoolean("full_ui", true)

    fun setFullUi(context: Context, value: Boolean): Boolean =
        context.applicationContext.getSharedPreferences("studio_projection", Context.MODE_PRIVATE)
            .edit().putBoolean("full_ui", value).commit()

    fun useLegacy(context: Context): Boolean =
        context.applicationContext.getSharedPreferences("studio_projection", Context.MODE_PRIVATE)
            .getBoolean("legacy", false)

    fun setLegacy(context: Context, value: Boolean): Boolean =
        context.applicationContext.getSharedPreferences("studio_projection", Context.MODE_PRIVATE)
            .edit().putBoolean("legacy", value).commit()
}

/** Both surfaces load the same APK assets without permitting external pages. */
object StudioWeb {
    const val HOST = "appassets.androidplatform.net"
    const val PHONE_URL = "https://appassets.androidplatform.net/studio/index.html"
    const val CAR_URL = "https://appassets.androidplatform.net/studio/index.html?projection=1"

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView, phone: Boolean) {
        web.setBackgroundColor(android.graphics.Color.BLACK)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = phone
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
    }

    open class LocalClient(context: Context) : WebViewClient() {
        private val appContext = context.applicationContext
        private val assets = appContext.assets

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val url = request.url
            if (url.scheme == "https" && url.host == HOST && url.port == -1 && request.method == "GET") {
                if(url.path.orEmpty().startsWith("/studio/maptiles/"))StudioMapTiles.response(appContext,url)?.let { return it }
                val modelId = Regex("^/studio/models/([a-f0-9]{32})[.]glb$").matchEntire(url.path.orEmpty())?.groupValues?.get(1)
                if (modelId != null) {
                    val file = StudioCarModels.modelFile(appContext, modelId)
                    val input = runCatching { file?.inputStream() }.getOrNull()
                    if (input != null && file != null) return WebResourceResponse("model/gltf-binary", null, 200, "OK",
                        mapOf("Cache-Control" to "no-store", "Content-Length" to file.length().toString(), "X-Content-Type-Options" to "nosniff"), input)
                }
                val asset = when (url.path) {
                    "/studio/index.html" -> "index.html" to "text/html"
                    "/studio/manifest.webmanifest" -> "manifest.webmanifest" to "application/manifest+json"
                    "/studio/icon.svg" -> "icon.svg" to "image/svg+xml"
                    "/studio/garage-viewer.bundle.js" -> "garage-viewer.bundle.js" to "text/javascript"
                    else -> null
                }
                if (asset != null) {
                    val input = runCatching { assets.open(asset.first) }.getOrNull()
                    if (input != null) return WebResourceResponse(asset.second, "UTF-8", 200, "OK",
                        mapOf("Content-Security-Policy" to "default-src 'none'; script-src 'unsafe-inline' 'self'; style-src 'unsafe-inline'; img-src data: blob: 'self'; manifest-src 'self'; base-uri 'none'; frame-src 'none'; connect-src 'self' blob: data:; form-action 'none'",
                            "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"), input)
                }
            }
            return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
    }
}
