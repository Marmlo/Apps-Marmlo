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
import android.webkit.ConsoleMessage
import android.webkit.JsResult
import android.webkit.JsPromptResult
import android.webkit.WebChromeClient
import android.webkit.ValueCallback
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.apps.auto.sdk.StatusBarController
import timber.log.Timber
import com.aatorque.stats.obd.ObdRuntime

/**
 * Stationary-only experimental projection using the same instrument renderer as the phone.
 * Normal mode exposes dashboard navigation. Opt-in stationary Studio mode uses a temporary
 * local copy with editing/statistics. Dashboard edits are queued for the phone to merge.
 * Neither mode directly writes the phone saves or accesses documents.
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
            // The projected context is not a normal Android Activity. Native popup
            // windows/IME-dependent prompts can fail here; Studio uses in-page controls.
            view.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR ||
                        message.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
                        Timber.w("Studio JS (%s:%d): %s", message.sourceId().substringAfterLast('/'),
                            message.lineNumber(), message.message().take(500))
                    }
                    return true
                }

                override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    Timber.w("Studio blocked native JS alert")
                    result.confirm()
                    return true
                }

                override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    Timber.w("Studio blocked native JS confirm")
                    result.cancel()
                    return true
                }

                override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult): Boolean {
                    Timber.w("Studio blocked native JS prompt")
                    result.cancel()
                    return true
                }

                override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean {
                    filePathCallback.onReceiveValue(null)
                    return true
                }
            }
            view.addJavascriptInterface(ProjectionBridge(ctx.applicationContext), "AutoTelemetryProjection")
            root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            view.loadUrl(StudioWeb.CAR_URL)
        } catch (e: Exception) {
            Timber.e(e, "Revline projection initialization failed")
            showFailure(root, web, e.javaClass.simpleName)
        } catch (e: LinkageError) {
            Timber.e(e, "Revline projection unavailable")
            showFailure(root, web, e.javaClass.simpleName)
        }
        return root
    }

    private fun showFailure(root: FrameLayout, failed: WebView?, reason: String) {
        Timber.e("Revline projection failure: %s", reason)
        if (failed != null) {
            root.removeView(failed)
            if (web === failed) web = null
            runCatching { failed.removeJavascriptInterface("AutoTelemetryProjection") }
            runCatching { failed.destroy() }
        }
        root.removeAllViews()
        val label = TextView(root.context).apply {
            text = "Revline · Demo\n\nProjection unavailable.\n\nOn the phone, open Settings → Android Auto and select AA Torque original. Reconnect Android Auto."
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
        web?.evaluateJavascript("window.revlineProjectionRefresh && window.revlineProjectionRefresh()", null)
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

    private class ProjectionBridge(private val context: Context) {
        @JavascriptInterface
        fun enqueueEdit(json: String): String = StudioEditQueue.enqueue(context,json)

        @JavascriptInterface
        fun editQueue(): String = StudioEditQueue.state(context)

        @JavascriptInterface
        fun editStatus(): String = StudioEditQueue.status(context)

        @JavascriptInterface
        fun readSnapshot(): String = StudioProjection.read(context)

        @JavascriptInterface
        fun obdSnapshot(): String = ObdRuntime.read(context)

        @JavascriptInterface
        fun snapshotRevision(): String = StudioProjection.revision(context)

        @JavascriptInterface
        fun fullUiEnabled(): Boolean = StudioProjection.fullUiEnabled(context)
    }
}
