package com.aatorque.stats

import android.annotation.SuppressLint
import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.aatorque.stats.obd.ObdRuntime
import com.aatorque.stats.obd.ObdService
import com.aatorque.stats.obd.ObdTripJournal
import org.json.JSONArray
import org.json.JSONObject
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
    private var obdRecovered = false
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(this, "Permissão Bluetooth necessária para ligar o adaptador", Toast.LENGTH_SHORT).show()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    private fun bluetoothAllowed(): Boolean =
        Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun pairedObdDevices(): String {
        if (!bluetoothAllowed()) return JSONObject().put("permission",false).put("devices",JSONArray()).toString()
        return runCatching {
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            val list = JSONArray()
            adapter?.bondedDevices?.sortedBy { it.name ?: it.address }?.forEach {
                list.put(JSONObject().put("name",it.name ?: "Bluetooth").put("address",it.address))
            }
            JSONObject().put("permission",true).put("enabled",adapter?.isEnabled == true).put("devices",list).toString()
        }.getOrElse { JSONObject().put("permission",true).put("devices",JSONArray()).put("error","Bluetooth indisponível").toString() }
    }

    private fun startObdSession(transport: String, address: String, port: Int, identity: String, powertrain: String) {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            Toast.makeText(this,"Abre o Revline no smartphone para ligar",Toast.LENGTH_SHORT).show()
            return
        }
        if (transport == "bluetooth" && !bluetoothAllowed()) {
            if (Build.VERSION.SDK_INT >= 31) bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        val state = runCatching { JSONObject(ObdRuntime.read(this)).optString("state") }.getOrDefault("")
        if (state in setOf("connecting","connected")) return
        if (identity.isBlank() || identity.length > 300 || transport !in setOf("bluetooth","wifi")) return
        if (transport == "wifi" && (!ObdService.localIpv4(address) || port !in 1..65535)) { Toast.makeText(this,"IP local ou porta inválidos",Toast.LENGTH_SHORT).show();return }
        if (transport == "bluetooth" && !android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address.uppercase())) return
        val token=ObdRuntime.begin(this,identity) ?: run {
            Toast.makeText(this,"A sessão anterior ainda está a terminar. Tenta novamente.",Toast.LENGTH_SHORT).show()
            return
        }
        val intent=Intent(this,ObdService::class.java).setAction(ObdService.ACTION_START)
            .putExtra("token",token).putExtra("transport",transport).putExtra("address",address)
            .putExtra("port",port).putExtra("identity",identity).putExtra("powertrain",powertrain)
        try { ContextCompat.startForegroundService(this,intent) }
        catch(e: Exception){ObdRuntime.publish(token,ObdRuntime.status("error",identity,"Não foi possível iniciar: "+e.javaClass.simpleName));ObdRuntime.release(token)}
    }

    private val backupFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && uri.scheme == "content") {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                StudioExternalBackup.select(this, uri)
            } catch (_: Exception) {
                Toast.makeText(this, "Não foi possível autorizar a pasta de backup", Toast.LENGTH_SHORT).show()
            }
        }
    }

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
                    "(function(){if(typeof window.revlineSettingsBack==='function'&&window.revlineSettingsBack())return true;if(typeof selectedTripId!=='undefined'&&selectedTripId){selectedTripId=null;drawMyCar();return true}if(typeof detailMode!=='undefined'&&detailMode){closeOverlay();return true}if(typeof view!=='undefined'&&view!=='dash'){show('dash');return true}return false})()"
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
        fun obdSnapshot(): String = ObdRuntime.read(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun obdVehicleInfo(): String = ObdRuntime.vehicleInfo()

        @JavascriptInterface
        fun obdPaired(): String = pairedObdDevices()

        @JavascriptInterface
        fun obdNotificationAllowed(): Boolean = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this@TelemetryStudioActivity,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED

        @JavascriptInterface
        fun obdNotificationPermission() {
            runOnUiThread { if(Build.VERSION.SDK_INT>=33&&!isDestroyed)notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }

        @JavascriptInterface
        fun obdPermission() {
            runOnUiThread { if (Build.VERSION.SDK_INT >= 31 && !bluetoothAllowed() && !isDestroyed) bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) }
        }

        @JavascriptInterface
        fun obdStart(transport: String,address: String,port: Int,identity: String,powertrain: String) {
            runOnUiThread { if (!isDestroyed) startObdSession(transport,address,port,identity,powertrain) }
        }

        @JavascriptInterface
        fun obdStop() {
            runOnUiThread { stopService(Intent(this@TelemetryStudioActivity,ObdService::class.java)) }
        }

        @JavascriptInterface
        fun obdSelectReal() = ObdRuntime.selectReal(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun obdTripRevision(): String = ObdTripJournal.revision(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun obdDemo() {
            runOnUiThread {
                stopService(Intent(this@TelemetryStudioActivity,ObdService::class.java))
                ObdRuntime.demo(this@TelemetryStudioActivity)
            }
        }

        @JavascriptInterface
        fun obdTrips(): String {
            if(!obdRecovered){
                obdRecovered=true
                ObdRuntime.recoverIfNewProcess(this@TelemetryStudioActivity)
            }
            return ObdTripJournal.list(this@TelemetryStudioActivity)
        }

        @JavascriptInterface
        fun obdAckTrip(id: String) = ObdTripJournal.ack(this@TelemetryStudioActivity,id)

        @JavascriptInterface
        fun projectionEdits(): String = StudioEditQueue.state(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun projectionEditStatus(): String = StudioEditQueue.status(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun resolveProjectionEdit(id: String,accepted: Boolean): Boolean =
            StudioEditQueue.resolve(this@TelemetryStudioActivity,id,accepted)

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
        fun backupStatus(): String = StudioExternalBackup.status(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun backupChooseFolder() {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    try { backupFolder.launch(null) }
                    catch (_: Exception) { Toast.makeText(this@TelemetryStudioActivity, "Seletor de pasta indisponível", Toast.LENGTH_SHORT).show() }
                }
            }
        }

        @JavascriptInterface
        fun backupEnable(enabled: Boolean) = StudioExternalBackup.enable(this@TelemetryStudioActivity, enabled)

        @JavascriptInterface
        fun backupOffer(json: String, force: Boolean) = StudioExternalBackup.offer(this@TelemetryStudioActivity, json, force)

        @JavascriptInterface
        fun exportJson(filename: String, json: String) {
            // Only packaged local UI can access this bridge. No arbitrary paths or network.
            val limit = if (filename == "revline-backup.json") 16 * 1024 * 1024 else 6_000_000
            if (json.toByteArray(Charsets.UTF_8).size > limit) {
                runOnUiThread { Toast.makeText(this@TelemetryStudioActivity, "Save demasiado grande para exportar", Toast.LENGTH_SHORT).show() }
                return
            }
            runOnUiThread {
                if (pendingExport != null || isFinishing || isDestroyed) return@runOnUiThread
                pendingExport = json
                val name = if (filename in setOf("auto-telemetry-trips.json", "revline-backup.json")) filename else "auto-telemetry-save.json"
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
        StudioExternalBackup.flush(this)
        if (::studio.isInitialized) studio.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        if (::studio.isInitialized) {
            studio.removeJavascriptInterface("AutoTelemetryAndroid")
            // Detach only the phone WebView before destroying it; the car owns its own view.
            (studio.parent as? android.view.ViewGroup)?.removeView(studio)
            studio.destroy()
        }
        super.onDestroy()
    }

}
