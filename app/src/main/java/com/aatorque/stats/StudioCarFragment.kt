@file:Suppress("MISSING_DEPENDENCY_CLASS", "MISSING_DEPENDENCY_SUPERCLASS")
package com.aatorque.stats

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.apps.auto.sdk.StatusBarController
import timber.log.Timber

/**
 * Stationary-only experimental projection using the same instrument renderer as the phone.
 * Normal mode exposes dashboard navigation. Opt-in stationary Studio mode uses a temporary
 * local copy with editing/statistics. Neither mode writes the phone saves or accesses documents.
 */
class StudioCarFragment : CarFragment() {
    private var web: WebView? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val root = FrameLayout(ctx).apply { setBackgroundColor(Color.BLACK) }
        title = ""
        try {
            val view = WebView(ctx)
            web = view
            StudioWeb.configure(view, phone = false)
            view.webViewClient = object : StudioWeb.LocalClient(ctx) {
                override fun onPageFinished(view: WebView, url: String) {
                    if (url != StudioWeb.CAR_URL) return
                    view.postDelayed({
                        if (web === view) view.evaluateJavascript("window.autoTelemetryProjectionReady === true") { ready ->
                            if (web === view && ready != "true") showFailure(root, view, "Dashboard initialization incomplete")
                        }
                    }, 3000)
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) showFailure(root, view, error.description.toString())
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    showFailure(root, view, "WebView renderer stopped")
                    return true
                }
            }
            view.addJavascriptInterface(ReadOnlyBridge(ctx.applicationContext), "AutoTelemetryProjection")
            root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            view.loadUrl(StudioWeb.CAR_URL)
        } catch (e: Exception) {
            Timber.e(e, "Auto Telemetry projection initialization failed")
            showFailure(root, web, e.javaClass.simpleName)
        } catch (e: LinkageError) {
            Timber.e(e, "Auto Telemetry projection unavailable")
            showFailure(root, web, e.javaClass.simpleName)
        }
        return root
    }

    private fun showFailure(root: FrameLayout, failed: WebView?, reason: String) {
        Timber.e("Auto Telemetry projection failure: %s", reason)
        if (failed != null) {
            root.removeView(failed)
            if (web === failed) web = null
            runCatching { failed.removeJavascriptInterface("AutoTelemetryProjection") }
            runCatching { failed.destroy() }
        }
        root.removeAllViews()
        val label = TextView(root.context).apply {
            text = "Auto Telemetry · Demo\n\nProjection unavailable.\n\nOn the phone, open Settings → Android Auto and select AA Torque original. Reconnect Android Auto."
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
        }
        root.addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun setupStatusBar(sc: StatusBarController) {
        sc.hideTitle()
    }

    override fun onResume() {
        super.onResume()
        web?.onResume()
    }

    override fun onPause() {
        web?.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        web?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.removeJavascriptInterface("AutoTelemetryProjection")
            view.destroy()
        }
        web = null
        super.onDestroyView()
    }

    private class ReadOnlyBridge(private val context: Context) {
        @JavascriptInterface
        fun readSnapshot(): String = StudioProjection.read(context)

        @JavascriptInterface
        fun snapshotRevision(): String = StudioProjection.revision(context)

        @JavascriptInterface
        fun fullUiEnabled(): Boolean = StudioProjection.fullUiEnabled(context)
    }
}
