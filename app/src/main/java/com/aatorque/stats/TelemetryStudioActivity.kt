package com.aatorque.stats

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aatorque.prefs.SettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.16 first Android milestone: local, offline phone UI.
 * This is intentionally separate from MainCarActivity and real telemetry.
 */
class TelemetryStudioActivity : AppCompatActivity() {
    private lateinit var studio: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingExport: String? = null

    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = fileCallback
        fileCallback = null
        callback?.onReceiveValue(if (uri != null && uri.scheme == "content") arrayOf(uri) else null)
    }

    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val json = pendingExport
        pendingExport = null
        if (uri == null) return@registerForActivityResult
        if (json == null) {
            Toast.makeText(this, "Exportação interrompida. Tenta novamente.", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("No output stream")
                }.isSuccess
            }
            Toast.makeText(this@TelemetryStudioActivity, if (ok) "Ficheiro guardado" else "Não foi possível guardar", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        studio = WebView(this)
        setContentView(studio)
        StudioWeb.configure(studio, phone = true)
        studio.webViewClient = StudioWeb.LocalClient(this)
        updateSystemBars(false)
        studio.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val images = params.acceptTypes.any { it.startsWith("image/") }
                try {
                    openDocument.launch(if (images) arrayOf("image/*") else arrayOf("application/json", "text/plain", "application/octet-stream"))
                } catch (_: Exception) {
                    fileCallback = null
                    callback.onReceiveValue(null)
                }
                return true
            }
        }
        studio.addJavascriptInterface(StudioBridge(), "AutoTelemetryAndroid")
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                studio.evaluateJavascript(
                    "(function(){if(typeof selectedTripId!=='undefined'&&selectedTripId){selectedTripId=null;drawMyCar();return true}if(typeof detailMode!=='undefined'&&detailMode){closeOverlay();return true}if(typeof view!=='undefined'&&view!=='dash'){show('dash');return true}return false})()"
                ) { handled -> if (handled != "true") finish() }
            }
        })
        studio.loadUrl(StudioWeb.PHONE_URL)
    }

    @Suppress("DEPRECATION")
    private fun updateSystemBars(light: Boolean) {
        window.statusBarColor = if (light) android.graphics.Color.WHITE else android.graphics.Color.rgb(17, 19, 23)
        window.navigationBarColor = if (light) android.graphics.Color.WHITE else android.graphics.Color.rgb(17, 19, 23)
        val mask = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val old = window.decorView.systemUiVisibility
        window.decorView.systemUiVisibility = (old and mask.inv()) or (if (light) mask else 0)
    }

    private inner class StudioBridge {
        @JavascriptInterface
        fun publishProjection(json: String): Boolean =
            StudioProjection.publish(this@TelemetryStudioActivity, json)

        @JavascriptInterface
        fun fullUiEnabled(): Boolean = StudioProjection.fullUiEnabled(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun setFullUi(value: Boolean): Boolean =
            StudioProjection.setFullUi(this@TelemetryStudioActivity, value)

        @JavascriptInterface
        fun legacyProjection(): Boolean = StudioProjection.useLegacy(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun setLegacyProjection(value: Boolean): Boolean =
            StudioProjection.setLegacy(this@TelemetryStudioActivity, value)

        @JavascriptInterface
        fun setSystemBars(light: Boolean) {
            runOnUiThread { if (!isDestroyed) updateSystemBars(light) }
        }

        @JavascriptInterface
        fun exportJson(filename: String, json: String) {
            // Only packaged local UI can access this bridge. No arbitrary paths or network.
            if (json.length > 6_000_000) {
                runOnUiThread { Toast.makeText(this@TelemetryStudioActivity, "Save demasiado grande para exportar", Toast.LENGTH_SHORT).show() }
                return
            }
            runOnUiThread {
                if (pendingExport != null || isFinishing || isDestroyed) return@runOnUiThread
                pendingExport = json
                val name = if (filename == "auto-telemetry-trips.json") filename else "auto-telemetry-save.json"
                try { createDocument.launch(name) } catch (_: Exception) {
                    pendingExport = null
                    Toast.makeText(this@TelemetryStudioActivity, "Não foi possível abrir o seletor de ficheiros", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun openLegacy() {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) startActivity(Intent(this@TelemetryStudioActivity, SettingsActivity::class.java))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::studio.isInitialized) studio.onResume()
    }

    override fun onPause() {
        if (::studio.isInitialized) studio.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        if (::studio.isInitialized) {
            studio.removeJavascriptInterface("AutoTelemetryAndroid")
            studio.destroy()
        }
        super.onDestroy()
    }

}
