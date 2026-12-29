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
import com.aatorque.stats.obd.TripLocationTracker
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
    @Volatile private var updateStatus = JSONObject().put("state", "idle").toString()
    @Volatile private var updateReleaseUrl: String? = null
    private var checkingUpdates = false
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(this, "Permissão Bluetooth necessária para ligar o adaptador", Toast.LENGTH_SHORT).show()
    }

    @Volatile private var gpsTest: TripLocationTracker? = null
    private var gpsTestPermissionPending=false
    private fun stopGpsTest() { gpsTest?.close(); gpsTest=null }
    private fun startGpsTest() {
        stopGpsTest()
        val tracker=TripLocationTracker(this,true)
        gpsTest=tracker
        tracker.start()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if(gpsTest===tracker)stopGpsTest()
        },60_000L)
    }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted=TripLocationTracker.granted(this)
        if(gpsTestPermissionPending) {
            gpsTestPermissionPending=false
            if(granted && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))startGpsTest()
            return@registerForActivityResult
        }
        ObdRuntime.setTripLocationEnabled(this,granted)
        if(granted) Toast.makeText(this,"Localização autorizada. Volta a ligar o OBD para ativar.",Toast.LENGTH_LONG).show()
        else Toast.makeText(this,"Localização não autorizada. OBD continua disponível.",Toast.LENGTH_SHORT).show()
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

    @SuppressLint("MissingPermission")
    private fun autoObdReady(transport: String, address: String, port: Int): Boolean {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || isFinishing || isDestroyed) return false
        return runCatching {
            when (transport) {
                "bluetooth" -> {
                    if (!bluetoothAllowed() || !android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address.uppercase())) false
                    else getSystemService(BluetoothManager::class.java)?.adapter?.let { adapter ->
                        adapter.isEnabled && adapter.bondedDevices.any { it.address.equals(address, true) }
                    } == true
                }
                "wifi" -> {
                    val cm = getSystemService(android.net.ConnectivityManager::class.java)
                    ObdService.localIpv4(address) && port in 1..65535 && cm != null &&
                        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun startObdSession(transport: String, address: String, port: Int, identity: String, powertrain: String, automatic: Boolean = false) {
        if (automatic && !autoObdReady(transport, address, port)) return
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            Toast.makeText(this,"Abre o Revline no smartphone para ligar",Toast.LENGTH_SHORT).show()
            return
        }
        if (transport == "bluetooth" && !bluetoothAllowed()) {
            if (Build.VERSION.SDK_INT >= 31) bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        val state = runCatching { JSONObject(ObdRuntime.read(this)).optString("state") }.getOrDefault("")
        if (state in setOf("connecting","connected") || automatic && state=="protected") return
        if (identity.isBlank() || identity.length > 300 || transport !in setOf("bluetooth","wifi")) return
        if (transport == "wifi" && (!ObdService.localIpv4(address) || port !in 1..65535)) { Toast.makeText(this,"IP local ou porta inválidos",Toast.LENGTH_SHORT).show();return }
        if (transport == "bluetooth" && !android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address.uppercase())) return
        val token=ObdRuntime.begin(this,identity) ?: run {
            if (!automatic) Toast.makeText(this,"A sessão anterior ainda está a terminar. Tenta novamente.",Toast.LENGTH_SHORT).show()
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

    @Volatile private var modelImportStatusJson = JSONObject().put("state", "idle").toString()
    private var modelRequest: String? = null
    private val modelDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val request = modelRequest ?: return@registerForActivityResult
        if (uri == null) {
            modelImportStatusJson = JSONObject().put("state", "cancelled").put("request", request).toString()
            modelRequest = null
            return@registerForActivityResult
        }
        modelImportStatusJson = JSONObject().put("state", "importing").put("request", request).toString()
        lifecycleScope.launch {
            val model = withContext(Dispatchers.IO) { runCatching { StudioCarModels.importModel(this@TelemetryStudioActivity, uri) }.getOrNull() }
            modelImportStatusJson = JSONObject().put("state", if (model != null) "ready" else "error").put("request", request).put("model", model ?: JSONObject.NULL).toString()
            modelRequest = null
        }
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
                    "(function(){if(typeof window.revlineGarageBack==='function'&&window.revlineGarageBack())return true;if(typeof window.revlineSettingsBack==='function'&&window.revlineSettingsBack())return true;if(typeof selectedTripId!=='undefined'&&selectedTripId){selectedTripId=null;drawMyCar();return true}if(typeof detailMode!=='undefined'&&detailMode){closeOverlay();return true}if(typeof view!=='undefined'&&view!=='dash'){show('dash');return true}return false})()"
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
        fun obdMapTileToken(): String {
            if(isDestroyed||!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return ""
            return StudioMapTiles.authorize()
        }

        @JavascriptInterface
        fun obdSnapshot(): String = StudioParking.mergeHostFuel(ObdRuntime.read(this@TelemetryStudioActivity))

        @JavascriptInterface
        fun obdLocationStatus(): String = TripLocationTracker.status(this@TelemetryStudioActivity,gpsTest).toString()

        @JavascriptInterface
        fun obdLocationTest(enabled: Boolean) {
            runOnUiThread {
                if(!enabled){stopGpsTest();return@runOnUiThread}
                if(isDestroyed||!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@runOnUiThread
                if(TripLocationTracker.granted(this@TelemetryStudioActivity))startGpsTest()
                else {
                    gpsTestPermissionPending=true
                    locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            }
        }

        @JavascriptInterface
        fun obdRouteEnable(enabled: Boolean) {
            runOnUiThread {
                if(isDestroyed||!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@runOnUiThread
                if(!enabled || TripLocationTracker.granted(this@TelemetryStudioActivity)) {
                    ObdRuntime.setTripRouteEnabled(this@TelemetryStudioActivity,enabled)
                    if(enabled)Toast.makeText(this@TelemetryStudioActivity,"Volta a ligar o OBD para iniciar o registo do percurso.",Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun obdLocationEnable(enabled: Boolean) {
            runOnUiThread {
                if(isDestroyed||!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@runOnUiThread
                if(!enabled)ObdRuntime.setTripLocationEnabled(this@TelemetryStudioActivity,false)
                else if(TripLocationTracker.granted(this@TelemetryStudioActivity)) {
                    ObdRuntime.setTripLocationEnabled(this@TelemetryStudioActivity,true)
                    Toast.makeText(this@TelemetryStudioActivity,"Volta a ligar o OBD para ativar a localização.",Toast.LENGTH_LONG).show()
                } else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        }

        @JavascriptInterface
        fun obdSensorScanStart(): Boolean = ObdRuntime.requestSensorScan(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun obdSensorScanStop() = ObdRuntime.stopSensorScan()

        @JavascriptInterface
        fun obdSensorScanReport(): String = ObdRuntime.sensorScanReport(this@TelemetryStudioActivity)

        @JavascriptInterface
        fun obdVehicleInfo(): String = ObdRuntime.vehicleInfo()

        @JavascriptInterface
        fun obdPaired(): String = pairedObdDevices()

        @JavascriptInterface
        fun obdDiscoveryNotice(message: String) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                    Toast.makeText(this@TelemetryStudioActivity, message.take(160), Toast.LENGTH_SHORT).show()
            }
        }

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
        fun obdAutoStart(transport: String,address: String,port: Int,identity: String,powertrain: String) {
            runOnUiThread { if (!isDestroyed) startObdSession(transport,address,port,identity,powertrain,true) }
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
        fun obdActiveTrip(): String = ObdTripJournal.current(this@TelemetryStudioActivity)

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
        fun updateStatus(): String = updateStatus

        @JavascriptInterface
        fun checkUpdates() {
            runOnUiThread {
                if (checkingUpdates || isFinishing || isDestroyed) return@runOnUiThread
                checkingUpdates = true
                updateReleaseUrl = null
                updateStatus = JSONObject().put("state", "checking").toString()
                lifecycleScope.launch {
                    try {
                        val installed = packageManager.getPackageInfo(packageName, 0).longVersionCode
                        val result = withContext(Dispatchers.IO) {
                            val connection = java.net.URL("https://api.github.com/repos/Marmlo/Apps-Marmlo/releases?per_page=30")
                                .openConnection() as javax.net.ssl.HttpsURLConnection
                            try {
                                connection.connectTimeout = 8000
                                connection.readTimeout = 8000
                                connection.setRequestProperty("Accept", "application/vnd.github+json")
                                connection.setRequestProperty("User-Agent", "Revline-Android")
                                if (connection.responseCode != 200) error("HTTP " + connection.responseCode)
                                val bytes = connection.inputStream.use { input ->
                                    val out = java.io.ByteArrayOutputStream()
                                    val buf = ByteArray(8192)
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        if (out.size() + n > 2_000_000) error("Response too large")
                                        out.write(buf, 0, n)
                                    }
                                    out.toByteArray()
                                }
                                val releases = JSONArray(bytes.toString(Charsets.UTF_8))
                                var bestCode = 0L
                                var bestTag = ""
                                var bestName = ""
                                for (i in 0 until releases.length()) {
                                    val release = releases.getJSONObject(i)
                                    val tag = release.optString("tag_name")
                                    if (release.optBoolean("draft") || !release.optBoolean("prerelease") ||
                                        !tag.matches(Regex("revline-staging-[0-9]+-[0-9]+"))) continue
                                    val code = Regex("(?m)^VersionCode: ([0-9]+)$").find(release.optString("body"))
                                        ?.groupValues?.get(1)?.toLongOrNull() ?: continue
                                    val assets = release.optJSONArray("assets") ?: continue
                                    if (!(0 until assets.length()).any { assets.optJSONObject(it)?.optString("name") == "revline-staging.apk" }) continue
                                    if (code > bestCode) { bestCode = code; bestTag = tag; bestName = release.optString("name") }
                                }
                                if (bestCode > installed) {
                                    updateReleaseUrl = "https://github.com/Marmlo/Apps-Marmlo/releases/tag/" + bestTag
                                    JSONObject().put("state", "available").put("name", bestName).put("versionCode", bestCode)
                                } else JSONObject().put("state", if (bestCode == 0L) "unavailable" else "current")
                            } finally { connection.disconnect() }
                        }
                        updateStatus = result.toString()
                    } catch (_: Exception) {
                        updateStatus = JSONObject().put("state", "error").toString()
                    } finally { checkingUpdates = false }
                }
            }
        }

        @JavascriptInterface
        fun openUpdateRelease() {
            runOnUiThread {
                val url = updateReleaseUrl ?: "https://github.com/Marmlo/Apps-Marmlo/releases"
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    .onFailure { Toast.makeText(this@TelemetryStudioActivity, "Não foi possível abrir o GitHub", Toast.LENGTH_SHORT).show() }
            }
        }

        // A local package-manager check is useful when the car launcher hides the
        // app. It does NOT prove that the Android Auto host has admitted the app.
        @Suppress("DEPRECATION")
        private fun projectionRegistrationData(): JSONObject {
            val context=this@TelemetryStudioActivity
            val pm=context.packageManager
            val packageName=context.packageName
            val component=android.content.ComponentName(packageName,"com.aatorque.stats.CarService")
            val appInfo=runCatching { pm.getApplicationInfo(packageName,PackageManager.GET_META_DATA) }.getOrNull()
            val service=runCatching { pm.getServiceInfo(component,PackageManager.MATCH_DISABLED_COMPONENTS) }.getOrNull()
            fun matches(category:String):Boolean? = runCatching {
                val intent=Intent(Intent.ACTION_MAIN).setPackage(packageName).addCategory(category)
                pm.queryIntentServices(intent,0).any { it.serviceInfo.name==component.className }
            }.getOrNull()
            val source=JSONObject()
            if(Build.VERSION.SDK_INT>=30)runCatching {
                val info=pm.getInstallSourceInfo(packageName)
                source.put("installing",info.installingPackageName?:JSONObject.NULL)
                    .put("initiating",info.initiatingPackageName?:JSONObject.NULL)
            } else runCatching { source.put("installing",pm.getInstallerPackageName(packageName)?:JSONObject.NULL) }
            return JSONObject()
                .put("serviceDeclared",service!=null)
                .put("serviceExported",service?.exported?:JSONObject.NULL)
                .put("serviceEnabled",service?.enabled?:JSONObject.NULL)
                .put("componentEnabledSetting",runCatching { pm.getComponentEnabledSetting(component) }.getOrNull()?:JSONObject.NULL)
                .put("applicationEnabled",appInfo?.enabled?:JSONObject.NULL)
                .put("automotiveMetadata",appInfo?.metaData?.getInt("com.google.android.gms.car.application",0)?.let { it!=0 }?:JSONObject.NULL)
                .put("projectionIntentMatches",matches("com.google.android.gms.car.category.CATEGORY_PROJECTION")?:JSONObject.NULL)
                .put("projectionOemIntentMatches",matches("com.google.android.gms.car.category.CATEGORY_PROJECTION_OEM")?:JSONObject.NULL)
                .put("installSource",source)
        }

        @JavascriptInterface
        fun projectionRegistration(): String = projectionRegistrationData().toString()

        @JavascriptInterface
        fun diagnosticSummary(): String {
            val f = runCatching { JSONObject(StudioParking.mergeHostFuel(ObdRuntime.read(this@TelemetryStudioActivity))) }.getOrDefault(JSONObject())
            // No VIN, adapter address, location, trip history or raw logcat.
            return JSONObject().put("version", BuildConfig.VERSION_NAME)
                .put("versionCode", BuildConfig.VERSION_CODE)
                .put("android", Build.VERSION.SDK_INT)
                .put("mode", f.optString("mode"))
                .put("state", f.optString("state"))
                .put("supported", f.optJSONArray("supported") ?: JSONArray())
                .put("pids", f.optJSONArray("pids") ?: JSONArray())
                .put("fuelLevelStatus", f.optString("fuelLevelStatus", "unknown"))
                .put("acceleratorPid", f.optString("acceleratorPid"))
                .put("acceleratorStatus",f.optString("acceleratorStatus"))
                .put("brakePedalStatus",f.optString("brakePedalStatus","unavailable"))
                .put("controlSamples",f.optJSONObject("controlSamples")?:JSONObject())
                .put("fuelLevelSource",f.optString("fuelLevelSource",if(f.optString("fuelLevelStatus")=="available")"obd" else "unavailable"))
                .put("projection",StudioParking.diagnostics())
                .put("projectionRegistration",projectionRegistrationData())
                .put("tripLocation",TripLocationTracker.status(this@TelemetryStudioActivity))
                .put("lastSession",ObdRuntime.lastSessionDiagnostic(this@TelemetryStudioActivity))
                .put("recording", f.optBoolean("recording"))
                .put("pendingTrips", runCatching { JSONArray(ObdTripJournal.list(this@TelemetryStudioActivity)).length() }.getOrDefault(-1))
                .put("fullUiEnabled", StudioProjection.fullUiEnabled(this@TelemetryStudioActivity))
                .put("legacyProjection", StudioProjection.useLegacy(this@TelemetryStudioActivity)).toString()
        }

        @JavascriptInterface
        fun chooseCarModel(request: String) {
            if (!request.matches(Regex("[A-Za-z0-9-]{1,80}"))) return
            runOnUiThread {
                if (isFinishing || isDestroyed || modelRequest != null) return@runOnUiThread
                modelRequest = request
                modelImportStatusJson = JSONObject().put("state", "choosing").put("request", request).toString()
                try { modelDocument.launch(arrayOf("*/*")) }
                catch (_: Exception) {
                    modelRequest = null
                    modelImportStatusJson = JSONObject().put("state", "error").put("request", request).toString()
                }
            }
        }

        @JavascriptInterface
        fun carModelImportStatus(): String = modelImportStatusJson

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
                val name = if (filename in setOf("auto-telemetry-trips.json", "revline-backup.json", "revline-diagnostics.json", "revline-sensor-scan.json")) filename else "auto-telemetry-save.json"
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
        ObdRuntime.rearmProtected(this)
        if (::studio.isInitialized) {
            studio.onResume()
            studio.evaluateJavascript("window.revlinePhoneResume && window.revlinePhoneResume()", null)
        }
    }

    override fun onPause() {
        stopGpsTest()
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
