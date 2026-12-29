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
 * Experimental host-sized projection using the same instrument renderer as the phone.
 * Normal mode exposes read-only dashboard, vehicle and current-trip navigation. Opt-in stationary Studio mode uses a temporary
 * local copy with editing/statistics. Dashboard edits are queued for the phone to merge.
 * Neither mode directly writes the phone saves or accesses documents.
 */
class StudioCarFragment : CarFragment() {
    private var web: WebView? = null
    private var parking: StudioParking? = null
    private val pulseHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pulseActive = false
    private var pulseInFlight = false
    private val projectionPulse = object : Runnable {
        override fun run() {
            if (!pulseActive) return
            parking?.refresh()
            val view = web
            if (view != null && view.isAttachedToWindow && !pulseInFlight) {
                pulseInFlight = true
                view.evaluateJavascript("window.revlineProjectionPulse && window.revlineProjectionPulse()") {
                    pulseInFlight = false
                    if (web === view && pulseActive) view.postInvalidateOnAnimation()
                }
            }
            pulseHandler.postDelayed(this, 1000)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val root = FrameLayout(ctx).apply { setBackgroundColor(Color.BLACK) }
        title = ""
        try {
            val view = WebView(ctx)
            web = view
            StudioWeb.configure(view, phone = false)
            // A projected SurfaceControlViewHost can report visual readiness even
            // when its hardware WebView layer has not produced visible content.
            // Start the car renderer in software; leave the phone renderer unchanged.
            view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            view.webViewClient = object : StudioWeb.LocalClient(ctx) {
                override fun onPageFinished(view: WebView, url: String) {
                    if (url == StudioWeb.CAR_URL) Timber.i("Revline: car assets loaded")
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
            val gate = StudioParking(ctx.applicationContext)
            parking = gate
            view.addJavascriptInterface(ProjectionBridge(ctx.applicationContext, gate), "AutoTelemetryProjection")
            val fill = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            root.addView(view, fill)
            val loading = TextView(ctx).apply {
                text = "REVLINE\n\nA carregar o painel..."
                textSize = 18f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(16, 21, 27))
                gravity = Gravity.CENTER
            }
            root.addView(loading, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            var epoch = 0
            var presented = false
            var visualRequested = false
            // A cold projection may receive its viewport after the page loads.
            // Do not mistake a successfully loaded HTML asset for a painted dashboard.
            fun probe(attempt: Int) {
                if (web !== view || presented || attempt != epoch) return
                view.evaluateJavascript(
                    "window.autoTelemetryProjectionReady === true && typeof window.revlineProjectionLayoutReady === 'function' && window.revlineProjectionLayoutReady()"
                ) { result ->
                    if (web !== view || presented || attempt != epoch) return@evaluateJavascript
                    if (result == "true" && view.width > 0 && view.height > 0) {
                        if (visualRequested) return@evaluateJavascript
                        visualRequested = true
                        view.postVisualStateCallback(attempt.toLong(), object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (web !== view || attempt != epoch || presented) return
                                presented = true
                                root.removeView(loading)
                                view.postInvalidateOnAnimation()
                                Timber.i("Revline: car dashboard ready (%dx%d, software=%s)", view.width, view.height,
                                    view.layerType == View.LAYER_TYPE_SOFTWARE)
                            }
                        })
                    } else {
                        view.postDelayed({ probe(attempt) }, 350)
                    }
                }
            }
            fun beginLoad(software: Boolean) {
                val attempt = ++epoch
                visualRequested = false
                if (software) {
                    Timber.w("Revline: cold projection paint timeout; retrying with software layer")
                    loading.text = "REVLINE\n\nA recuperar a interface..."
                    view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                }
                view.loadUrl(StudioWeb.CAR_URL)
                view.postDelayed({ probe(attempt) }, 350)
                root.postDelayed({
                    if (web === view && attempt == epoch && !presented) {
                        if (attempt == 1) beginLoad(true)
                        else showFailure(root, view, "Dashboard initialization / paint timeout")
                    }
                }, 8000)
            }
            view.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                StudioParking.recordViewport(right-left,bottom-top)
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    view.evaluateJavascript("window.revlineProjectionRefresh && window.revlineProjectionRefresh()", null)
                    view.postInvalidateOnAnimation()
                }
            }
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    Timber.i("Revline: car WebView attached (presented=%s)", presented)
                    refreshProjection(view)
                }
                override fun onViewDetachedFromWindow(v: View) {
                    Timber.i("Revline: car WebView detached")
                }
            })
            beginLoad(false)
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
            text = "REVLINE\n\nNão foi possível iniciar o painel.\n$reason\n\nFecha e volta a abrir o Revline no Android Auto. Se continuar, abre o Revline no smartphone e tenta novamente."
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
        parking?.start()
        pulseActive = true; pulseInFlight = false
        pulseHandler.removeCallbacks(projectionPulse); pulseHandler.post(projectionPulse)
        web?.let(::refreshProjection)
    }

    private fun refreshProjection(view: WebView) {
        if (web !== view || !view.isAttachedToWindow) return
        view.onResume()
        view.post {
            if (web === view && view.isAttachedToWindow) {
                view.evaluateJavascript("window.revlineProjectionRefresh && window.revlineProjectionRefresh()") {
                    if (web === view && view.isAttachedToWindow) {
                        view.requestLayout()
                        view.invalidate()
                        (view.parent as? View)?.invalidate()
                        view.postInvalidateOnAnimation()
                    }
                }
            }
        }
    }

    override fun onPause() {
        pulseActive = false; pulseHandler.removeCallbacks(projectionPulse)
        parking?.stop()
        web?.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        pulseActive = false; pulseHandler.removeCallbacks(projectionPulse)
        parking?.stop()
        parking = null
        web?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.removeJavascriptInterface("AutoTelemetryProjection")
            view.destroy()
        }
        web = null
        super.onDestroyView()
    }

    private class ProjectionBridge(private val context: Context, private val parking: StudioParking) {
        @JavascriptInterface
        fun enqueueEdit(json: String): String = StudioEditQueue.enqueue(context,json,parking.allowed())

        @JavascriptInterface
        fun editQueue(): String = StudioEditQueue.state(context)

        @JavascriptInterface
        fun editStatus(): String = StudioEditQueue.status(context)

        @JavascriptInterface
        fun readSnapshot(): String = runCatching {
            val raw=StudioProjection.read(context)
            if(raw.isBlank())return@runCatching ""
            val snap=org.json.JSONObject(raw)
            if(!parking.allowed()) {
                snap.remove("studio");snap.remove("history")
            } else if(!StudioProjection.fullUiEnabled(context)) {
                // Older phone snapshots may have a full Studio payload but no separate history.
                if(!snap.has("history")) {
                    val studio=snap.optJSONObject("studio")
                    val slots=studio?.optJSONArray("slots")
                    if(studio!=null&&slots!=null)for(i in 0 until slots.length()) {
                        val slot=slots.optJSONObject(i)?:continue
                        if(slot.optString("id")!=studio.optString("activeId"))continue
                        val trips=slot.optJSONObject("data")?.optJSONArray("trips")?:break
                        snap.put("history",org.json.JSONObject().put("trips",trips).put("name",slot.optString("name")))
                        break
                    }
                }
                snap.remove("studio")
            }
            snap.toString()
        }.getOrDefault("")

        @JavascriptInterface
        fun obdSnapshot(): String = StudioParking.mergeHostFuel(ObdRuntime.read(context))

        @JavascriptInterface
        fun obdActiveTrip(): String = if (parking.allowed()) com.aatorque.stats.obd.ObdTripJournal.current(context) else "{}"

        @JavascriptInterface
        fun snapshotRevision(): String = StudioProjection.revision(context)

        @JavascriptInterface
        fun fullUiEnabled(): Boolean = StudioProjection.fullUiEnabled(context)

        @JavascriptInterface
        fun parkingStatus(): String = parking.status()
    }
}
