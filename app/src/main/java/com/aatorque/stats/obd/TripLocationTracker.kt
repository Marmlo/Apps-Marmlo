package com.aatorque.stats.obd

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Smartphone location only. No path, GPS samples or address lookup history is stored. */
internal class TripLocationTracker(private val context: Context, private val testOnly: Boolean=false) : LocationListener {
    companion object {
        @Volatile private var activeTracker: TripLocationTracker? = null
        fun granted(c: Context) = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
        fun available(c: Context): Boolean = runCatching {
            val m=c.getSystemService(LocationManager::class.java) ?: return false
            if(Build.VERSION.SDK_INT>=28)m.isLocationEnabled else m.isProviderEnabled(LocationManager.GPS_PROVIDER)||m.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
        fun status(c: Context, test: TripLocationTracker?=null) = JSONObject().put("enabled",ObdRuntime.tripLocationEnabled(c))
            .put("granted",granted(c)).put("available",available(c)).put("active",activeTracker!=null&&ObdRuntime.tripLocationEnabled(c)&&granted(c))
            .put("precise",c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)
            .put("testActive",test?.listening==true)
            .put("accuracy", (test ?: activeTracker)?.recent(SystemClock.elapsedRealtime())?.accuracy ?: JSONObject.NULL)
            .put("fixCount",activeTracker?.fixCount ?: 0)
            .put("testFixCount",test?.fixCount ?: 0)
        private val resolver=Executors.newFixedThreadPool(2)
        fun json(fix: TripLocationPolicy.Fix?, confirmed: Boolean?=null, locality: String?=null): JSONObject? {
            if(fix==null)return null
            return JSONObject().put("latitude",fix.latitude).put("longitude",fix.longitude)
                .put("accuracy",fix.accuracy).put("timestamp",fix.timestamp).apply {
                    if(confirmed!=null)put("confirmed",confirmed)
                    if(!locality.isNullOrBlank())put("locality",locality)
                }
        }
        // Only resolve the two saved endpoints, off the telemetry polling thread.
        @Suppress("DEPRECATION")
        fun resolve(c: Context, policy: TripLocationPolicy): Pair<JSONObject?,JSONObject?> {
            val start=policy.start(); val end=policy.end()
            fun lookup(fix: TripLocationPolicy.Fix?): String? {
                if(fix==null||!Geocoder.isPresent())return null
                return runCatching {
                    val a=Geocoder(c,Locale("pt","PT")).getFromLocation(fix.latitude,fix.longitude,1)?.firstOrNull()
                    // Locality only: do not store street, house number, or full address.
                    listOfNotNull(a?.locality,a?.subAdminArea,a?.adminArea).firstOrNull { it.isNotBlank() }?.take(100)
                }.getOrNull()
            }
            val first=resolver.submit<String?> { lookup(start) }
            val last=resolver.submit<String?> { lookup(end) }
            val deadline=SystemClock.elapsedRealtime()+2500L
            fun waitFor(f: java.util.concurrent.Future<String?>): String? =
                runCatching { f.get((deadline-SystemClock.elapsedRealtime()).coerceAtLeast(1L),TimeUnit.MILLISECONDS) }.getOrElse { f.cancel(true);null }
            return Pair(json(start,locality=waitFor(first)),json(end,policy.confirmed(),waitFor(last)))
        }
    }

    private val manager=context.getSystemService(LocationManager::class.java)
    @Volatile private var latest: TripLocationPolicy.Fix?=null
    @Volatile private var listening=false
    @Volatile private var fixCount=0
    private fun allowed() = granted(context) && (testOnly || ObdRuntime.tripLocationEnabled(context))

    @SuppressLint("MissingPermission")
    fun start() {
        if(!allowed()||!available(context))return
        val m=manager?:return
        listening=true
        var registered=false
        val providers=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER)
        for(p in providers) {
            if(runCatching { m.isProviderEnabled(p) }.getOrDefault(false)) {
                runCatching {
                    m.requestLocationUpdates(p,2000L,0f,this,Looper.getMainLooper())
                    registered=true
                    if(!testOnly)m.getLastKnownLocation(p)?.let { onLocationChanged(it) }
                }
            }
        }
        listening=registered;if(registered&&!testOnly)activeTracker=this
    }

    @Synchronized override fun onLocationChanged(location: Location) {
        if(!listening)return
        if(!allowed()){close();return}
        if(!location.hasAccuracy())return
        val fix=TripLocationPolicy.Fix(location.latitude,location.longitude,location.accuracy.toDouble(),location.time,location.elapsedRealtimeNanos/1_000_000L)
        val now=SystemClock.elapsedRealtime()
        if(!TripLocationPolicy.valid(fix,now))return
        fixCount++
        val old=latest
        if(old==null||!TripLocationPolicy.valid(old,now)||fix.elapsed>=old.elapsed &&
            (fix.accuracy<=old.accuracy*2||fix.elapsed-old.elapsed>5000L))latest=fix
    }
    fun recent(now: Long): TripLocationPolicy.Fix? {
        if(!listening)return null
        if(!allowed()){close();return null}
        return latest?.takeIf { TripLocationPolicy.valid(it,now) }
    }
    @Synchronized fun close() {
        listening=false;if(activeTracker===this)activeTracker=null;latest=null
        runCatching { manager?.removeUpdates(this) }
    }
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
}
