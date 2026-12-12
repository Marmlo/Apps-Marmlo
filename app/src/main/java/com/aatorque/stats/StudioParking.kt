@file:Suppress("MISSING_DEPENDENCY_CLASS", "MISSING_DEPENDENCY_SUPERCLASS")
package com.aatorque.stats

import android.content.Context
import android.support.car.Car
import android.support.car.CarConnectionCallback
import android.support.car.hardware.CarSensorEvent
import android.support.car.hardware.CarSensorManager
import timber.log.Timber
import com.aatorque.stats.obd.ObdRuntime
import org.json.JSONObject

/** Trust host restrictions and parking brake, never OBD zero speed alone. */
internal class StudioParking(private val context: Context) {
    @Volatile private var car: Car? = null
    @Volatile private var manager: CarSensorManager? = null
    @Volatile private var active = false
    @Volatile private var drivingAllowed = false
    @Volatile private var brakeApplied = false
    @Volatile private var connected = false
    @Volatile private var drivingKnown = false
    @Volatile private var brakeKnown = false
    @Volatile private var lastStatus = ""
    private var lastConnectAttempt = 0L
    private var lastRefresh = 0L
    private var failedRefreshes = 0

    private val listener = CarSensorManager.OnSensorChangedListener { source, event ->
        if (active && source === manager) update(event)
    }

    private fun update(event: CarSensorEvent) {
        try {
            when (event.sensorType) {
                CarSensorManager.SENSOR_TYPE_DRIVING_STATUS -> { drivingAllowed = event.drivingStatusData.status == 0; drivingKnown = true }
                CarSensorManager.SENSOR_TYPE_PARKING_BRAKE -> { brakeApplied = event.parkingBrakeData.isEngaged; brakeKnown = true }
            }
        } catch (_: Exception) { drivingAllowed = false; brakeApplied = false; drivingKnown = false; brakeKnown = false }
    }

    private val callback = object : CarConnectionCallback() {
        override fun onConnected(source: Car) {
            if (!active || source !== car) return
            try {
                val m = source.getCarManager(Car.SENSOR_SERVICE) as CarSensorManager
                manager = m
                for (type in listOf(CarSensorManager.SENSOR_TYPE_DRIVING_STATUS, CarSensorManager.SENSOR_TYPE_PARKING_BRAKE)) {
                    // An unsupported sensor must not prevent registration of the other.
                    try {
                        m.addListener(listener, type, CarSensorManager.SENSOR_RATE_NORMAL)
                        m.getLatestSensorEvent(type)?.let(::update)
                    } catch (e: Exception) {
                        Timber.w(e, "Revline: host sensor %d unavailable", type)
                    } catch (_: LinkageError) {
                        Timber.w("Revline: host sensor %d unsupported", type)
                    }
                }
                connected = true
            } catch (e: Exception) {
                connected = false
                Timber.w(e, "Revline: parking sensors unavailable")
            } catch (_: LinkageError) { connected = false }
        }
        override fun onDisconnected(source: Car) {
            if (source !== car) return
            connected = false; drivingAllowed = false; brakeApplied = false; drivingKnown = false; brakeKnown = false; manager = null
        }
    }

    fun start() {
        if (active) return
        active = true
        lastRefresh = 0L
        connect()
    }

    private fun connect() {
        lastConnectAttempt = android.os.SystemClock.elapsedRealtime()
        connected = false; drivingAllowed = false; brakeApplied = false; drivingKnown = false; brakeKnown = false
        val previous = car
        car = null; manager = null
        runCatching { previous?.disconnect() }
        failedRefreshes = 0
        try {
            val c = Car.createCar(context, callback)
            car = c
            c.connect()
        } catch (e: Exception) {
            Timber.w(e, "Revline: no host parking state")
        } catch (_: LinkageError) { connected = false }
    }

    /** Called on the projection main-thread heartbeat, not the WebView bridge thread. */
    fun refresh() {
        if (!active) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastRefresh < 1000L) return
        lastRefresh = now
        val m = manager
        if (!connected || m == null) {
            if (now - lastConnectAttempt >= 5000L) connect()
            return
        }
        var failed = false
        for (type in listOf(CarSensorManager.SENSOR_TYPE_DRIVING_STATUS, CarSensorManager.SENSOR_TYPE_PARKING_BRAKE)) {
            try {
                val latest = m.getLatestSensorEvent(type)
                if (latest != null) update(latest)
                else {
                    failed = true
                    if (type == CarSensorManager.SENSOR_TYPE_DRIVING_STATUS) { drivingKnown = false; drivingAllowed = false }
                    else { brakeKnown = false; brakeApplied = false }
                }
            } catch (_: Exception) {
                failed = true
                if (type == CarSensorManager.SENSOR_TYPE_DRIVING_STATUS) { drivingKnown = false; drivingAllowed = false }
                else { brakeKnown = false; brakeApplied = false }
            } catch (_: LinkageError) {
                failed = true
                drivingKnown = false; brakeKnown = false; drivingAllowed = false; brakeApplied = false
            }
        }
        // Missing host information never unlocks Studio. Re-establish the subscription
        // after repeated failures without restarting the WebView or OBD session.
        failedRefreshes = if (failed) failedRefreshes + 1 else 0
        if (failedRefreshes >= 5 && now - lastConnectAttempt >= 10000L) connect()
    }

    fun stop() {
        active = false; connected = false; drivingAllowed = false; brakeApplied = false; drivingKnown = false; brakeKnown = false
        val old = car
        car = null; manager = null
        runCatching { old?.disconnect() }
    }

    fun allowed(): Boolean {
        if (!active || !connected || !drivingKnown || !brakeKnown || !drivingAllowed || !brakeApplied) return false
        // Any observed movement overrides the host state. An OBD session without
        // fresh speed data cannot be used to unlock the extended interface.
        return runCatching {
            val frame = JSONObject(ObdRuntime.read(context))
            val state = frame.optString("state")
            val fresh = System.currentTimeMillis() - frame.optLong("timestamp") in 0L..3000L
            val speed = frame.optJSONObject("values")?.optDouble("speed", Double.NaN) ?: Double.NaN
            if (frame.optString("mode") != "real") true
            else if (fresh && speed.isFinite() && speed != 0.0) false
            else if (state == "connected") fresh && speed == 0.0
            // The host has already independently confirmed unrestricted driving status
            // and parking brake. A stopped/protected OBD session is not a permanent lock.
            else state in setOf("idle", "protected", "error")
        }.getOrDefault(false)
    }

    fun status(): String {
        val result = JSONObject().put("available", connected)
            .put("drivingKnown", drivingKnown).put("brakeKnown", brakeKnown)
            .put("unrestricted", drivingAllowed).put("brake", brakeApplied)
            .put("parked", allowed()).toString()
        if (result != lastStatus) {
            lastStatus = result
            Timber.i("Revline: parking state %s", result)
        }
        return result
    }
}
