package com.aatorque.stats.obd

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Process-wide state read by both WebViews. Never substitutes simulated values. */
object ObdRuntime {
    @Volatile private var frame = ""
    @Volatile private var vehicleInfo = ""
    @Volatile private var lastConnected = ""
    @Volatile private var generation = 0L
    private var reserved: Long? = null
    private var scanRequested=false
    private var scanInProgress=false
    private var scanStopRequested=false
    @Volatile private var scanReport=""

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("obd_runtime", Context.MODE_PRIVATE)

    fun tripLocationEnabled(c: Context) = prefs(c).getBoolean("trip_location",false)
    fun setTripLocationEnabled(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean("trip_location",enabled).apply { if(!enabled)putBoolean("trip_route",false) }.apply()
    }
    fun tripRouteEnabled(c: Context) = tripLocationEnabled(c) && prefs(c).getBoolean("trip_route",false)
    fun setTripRouteEnabled(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean("trip_route",enabled && tripLocationEnabled(c)).apply()
    }

    @Synchronized fun begin(c: Context, identity: String): Long? {
        if(reserved!=null)return null
        generation++
        reserved=generation
        scanRequested=false; scanInProgress=false; scanStopRequested=false
        vehicleInfo=""; lastConnected=""
        prefs(c).edit().putBoolean("real", true).commit()
        frame = status("connecting", identity, "A ligar ao adaptador").toString()
        return generation
    }
    @Synchronized fun recoverIfNewProcess(c: Context) {
        if(generation==0L)ObdTripJournal.recover(c)
    }
    @Synchronized fun release(token: Long) {
        if(reserved==token){reserved=null;scanRequested=false;scanInProgress=false;scanStopRequested=false}
    }
    @Synchronized fun requestSensorScan(c: Context): Boolean {
        if(reserved==null||scanInProgress||scanRequested)return false
        val f=runCatching { JSONObject(read(c)) }.getOrNull()?:return false
        if(f.optString("state")!="connected"||f.optJSONObject("values")?.optDouble("speed",Double.NaN)!=0.0||
            System.currentTimeMillis()-f.optLong("timestamp") !in 0L..1500L)return false
        scanRequested=true;scanStopRequested=false
        return true
    }
    @Synchronized fun takeSensorScan(token: Long): Boolean {
        if(!valid(token)||!scanRequested)return false
        scanRequested=false;scanInProgress=true;return true
    }
    @Synchronized fun beginAutomaticSensorScan(token: Long): Boolean {
        if(!valid(token)||reserved!=token||scanRequested||scanInProgress||scanStopRequested)return false
        scanInProgress=true
        return true
    }
    @Synchronized fun stopSensorScan() { scanRequested=false;scanStopRequested=true }
    @Synchronized fun sensorScanStopped(token: Long)=!valid(token)||scanStopRequested
    @Synchronized fun publishSensorScan(c: Context,token: Long,report: JSONObject,persist: Boolean) {
        if(!valid(token))return
        scanReport=report.toString()
        scanInProgress=report.optString("state")=="scanning"
        if(persist)prefs(c).edit().putString("lastSensorScan",scanReport).apply()
    }
    @Synchronized fun sensorScanReport(c: Context): String {
        if(scanRequested)return JSONObject().put("state","queued").toString()
        val raw=scanReport.ifEmpty { prefs(c).getString("lastSensorScan","{}")?:"{}" }
        val f=runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        if(!scanInProgress&&f.optString("state")=="scanning")f.put("state","interrupted")
        return f.toString()
    }
    fun valid(token: Long) = generation == token
    @Synchronized fun publishVehicleInfo(token: Long, info: JSONObject) { if(valid(token)) vehicleInfo=info.toString() }
    fun vehicleInfo(): String = vehicleInfo.ifEmpty { "{}" }
    @Synchronized fun publish(token: Long, value: JSONObject) {
        if (valid(token)) {
            frame = value.toString()
            if(value.optString("state")=="connected")lastConnected=frame
        }
    }
    fun lastSessionDiagnostic(c: Context): JSONObject {
        val current=lastConnected
        if(current.isEmpty())return runCatching { JSONObject(prefs(c).getString("lastDiagnostic","{}") ?: "{}") }.getOrDefault(JSONObject())
        val f=JSONObject(current)
        return JSONObject().put("timestamp",f.optLong("timestamp")).put("pids",f.optJSONArray("pids")?:JSONArray()).put("supported",f.optJSONArray("supported")?:JSONArray()).put("fuelLevelStatus",f.optString("fuelLevelStatus")).put("fuelLevelDetail",f.optString("fuelLevelDetail")).put("acceleratorPid",f.optString("acceleratorPid")).put("acceleratorStatus",f.optString("acceleratorStatus")).put("brakePedalStatus",f.optString("brakePedalStatus")).put("controlSamples",f.optJSONObject("controlSamples")?:JSONObject()).put("routeCoverage",f.optJSONObject("routeCoverage")?:JSONObject())
    }
    @Synchronized fun persistSessionDiagnostic(c: Context, token: Long, routeCoverage: JSONObject? = null) {
        if(valid(token)&&lastConnected.isNotEmpty()){
            if(routeCoverage!=null)lastConnected=JSONObject(lastConnected).put("routeCoverage",routeCoverage).toString()
            prefs(c).edit().putString("lastDiagnostic",lastSessionDiagnostic(c).toString()).apply()
        }
    }
    /** One re-arm per user foreground entry; never retry a protected session while parked in the background. */
    @Synchronized fun rearmProtected(c: Context) {
        val current = runCatching { JSONObject(read(c)) }.getOrNull() ?: return
        if (reserved==null && current.optString("state")=="protected" &&
            System.currentTimeMillis()-current.optLong("timestamp",System.currentTimeMillis())>=60000L) {
            frame=status("idle","","Nova abertura da aplicação · ligação disponível").toString()
        }
    }
    @Synchronized fun selectReal(c: Context) {
        if(!prefs(c).getBoolean("real",false)){
            generation++
            prefs(c).edit().putBoolean("real",true).commit()
            frame=status("idle","","Liga o adaptador para receber dados").toString()
        }
    }
    @Synchronized fun demo(c: Context) {
        generation++
        reserved=null
        scanRequested=false;scanInProgress=false;scanStopRequested=true
        vehicleInfo=""
        prefs(c).edit().putBoolean("real", false).commit()
        frame = ""
    }
    fun read(c: Context): String = frame.ifEmpty {
        if (prefs(c).getBoolean("real", false)) status("idle", "", "Liga o adaptador para receber dados").toString()
        else JSONObject().put("mode","demo").toString()
    }
    fun status(state: String, identity: String, message: String): JSONObject =
        JSONObject().put("mode","real").put("state",state).put("identity",identity)
            .put("message",message).put("timestamp",System.currentTimeMillis()).put("values",JSONObject()).put("supported",JSONArray())
}

/** Durable outbox. The phone acknowledges a record only after saving it to its original vehicle. */
object ObdTripJournal {
    private const val LIMIT = 200
    private fun folder(c: Context) = File(c.applicationContext.filesDir,"obd_trips").apply { mkdirs() }
    private fun active(c: Context) = AtomicFile(File(folder(c),"active.json"))
    private fun pending(c: Context) = folder(c).listFiles()?.filter { it.name.matches(Regex("[a-f0-9-]{36}\\.json")) } ?: emptyList()
    private fun read(f: AtomicFile): JSONObject? = runCatching { JSONObject(f.readFully().toString(Charsets.UTF_8)) }.getOrNull()
    private fun write(f: AtomicFile, value: JSONObject): Boolean {
        val out = try { f.startWrite() } catch (_: Exception) { return false }
        return try { out.write(value.toString().toByteArray(Charsets.UTF_8)); f.finishWrite(out); true }
        catch (_: Exception) { f.failWrite(out); false }
    }
    @Synchronized fun checkpoint(c: Context, envelope: JSONObject): Boolean = write(active(c),envelope)
    @Synchronized fun current(c: Context): String = read(active(c))?.toString() ?: "{}"
    @Synchronized fun recover(c: Context): Boolean {
        val source=active(c)
        val item = read(source) ?: return !source.baseFile.exists() && !File(source.baseFile.path+".bak").exists()
        return complete(c,item)
    }
    @Synchronized fun canStart(c: Context): Boolean = recover(c) && pending(c).size < LIMIT
    @Synchronized fun complete(c: Context, envelope: JSONObject): Boolean {
        val trip = envelope.optJSONObject("trip") ?: return false
        val id = trip.optString("id")
        if (!id.matches(Regex("[a-f0-9-]{36}"))) return false
        if(trip.optString("endReason") !in setOf("engine-off","session-ended","connection-lost","protected"))trip.put("endReason","interrupted")
        val ok = write(AtomicFile(File(folder(c),"$id.json")),envelope)
        if (ok) active(c).delete()
        return ok
    }
    @Synchronized fun revision(c: Context): String = pending(c).sortedBy { it.name }
        .joinToString("|") { it.name+":"+it.lastModified()+":"+it.length() }
    @Synchronized fun list(c: Context): String {
        val items=JSONArray()
        for (f in pending(c).sortedBy { it.lastModified() }) {
            read(AtomicFile(f))?.let { items.put(it) }
        }
        return items.toString()
    }
    @Synchronized fun ack(c: Context,id: String) {
        if (id.matches(Regex("[a-f0-9-]{36}"))) AtomicFile(File(folder(c),"$id.json")).delete()
    }
}

/** Motion-started session, never interprets zero RPM as ignition off. */
internal class ObdTrip(private val identity: String, private val powertrain: String, private val started: Long) {
    var startLocation: JSONObject?=null
    var endLocation: JSONObject?=null
    var route: TripLocationPolicy.Route?=null
    private val id=UUID.randomUUID().toString()
    private var end=started
    private var duration=0.0
    private var distance=0.0
    private var observed=0.0
    private var moving=0.0
    private var fuel=0.0
    private var fuelSeconds=0.0
    private var fuelDistance=0.0
    private var rpmSum=0.0
    private var rpmSeconds=0.0
    private var maxSpeed=0.0
    private var maxCoolant: Double?=null
    private var maxPower: Double?=null
    private val samples=ArrayDeque<JSONArray>()
    private var sampleAt=-5.0
    private var sampleInterval=5.0
    fun sample(now: Long, dt: Double, values: Map<String,Double>) {
        end=maxOf(end,now)
        duration=maxOf(duration,(end-started)/1000.0,observed+dt)
        val speed=values["speed"]
        if (speed!=null) {
            observed+=dt
            distance+=speed.coerceAtLeast(0.0)*dt/3600
            maxSpeed=maxOf(maxSpeed,speed)
            if(speed>1) moving+=dt
        }
        val rate=values["fuelRate"]
        if(rate!=null && speed!=null && powertrain!="bev") {
            fuel+=rate.coerceAtLeast(0.0)*dt/3600; fuelSeconds+=dt
            fuelDistance+=speed.coerceAtLeast(0.0)*dt/3600
        }
        values["rpm"]?.let { rpmSum+=it*dt;rpmSeconds+=dt }
        values["coolant"]?.let { maxCoolant=maxOf(maxCoolant?:it,it) }
        values["power"]?.let { maxPower=maxOf(maxPower?:it,it) }
        val seconds=duration
        if(seconds-sampleAt>=sampleInterval) {
            sampleAt=seconds
            samples.add(JSONArray().put(seconds).put(speed?:JSONObject.NULL)
                .put((if(powertrain=="bev") null else values["rpm"])?:JSONObject.NULL)
                .put((if(powertrain=="bev") null else rate)?:JSONObject.NULL)
                .put(JSONObject.NULL).put((if(powertrain!="bev") values["coolant"] else null)?:JSONObject.NULL))
            if(samples.size>240) {
                // Decimate across the whole trip rather than deleting its beginning.
                val keep=samples.toList().filterIndexed { index, _ -> index%2==0 }
                samples.clear(); samples.addAll(keep); sampleInterval*=2
            }
        }
    }
    fun metrics(): Map<String,Double> = buildMap {
        if(observed>0) { put("distance",distance); put("tripSeconds",duration); put("tripMovingSeconds",moving); put("tripMaxSpeed",maxSpeed); if(duration>0)put("tripAvgSpeed",distance*3600/duration) }
        if(fuelSeconds>0) put("fuelUsed",fuel)
        if(fuelSeconds>0&&fuelDistance>.01)put("fuelAvg",fuel*100/fuelDistance)
    }
    fun envelope(reason: String = "checkpoint"): JSONObject {
        val t=JSONObject().put("id",id).put("start",started).put("end",end)
            .put("seconds",duration).put("observedSeconds",observed)
            .put("distance",distance).put("movingSeconds",moving).put("maxSpeed",maxSpeed)
            .put("fuel",fuel).put("fuelSeconds",fuelSeconds).put("fuelDistance",fuelDistance)
            .put("rpmSum",rpmSum).put("rpmSeconds",rpmSeconds).put("maxCoolant",maxCoolant?:JSONObject.NULL)
            .put("maxPower",maxPower?:JSONObject.NULL).put("powertrain",powertrain)
            .put("source","obd").put("endReason",reason).put("samplesV2",JSONArray(samples.toList()))
        startLocation?.let { t.put("startLocation",it) }
        endLocation?.let { t.put("endLocation",it) }
        route?.let { route ->
            val points=JSONArray()
            for(fix in route.snapshot()) points.put(JSONArray().put(fix.timestamp)
                .put(kotlin.math.round(fix.latitude*100000)/100000)
                .put(kotlin.math.round(fix.longitude*100000)/100000)
                .put(kotlin.math.round(fix.accuracy*10)/10))
            if(points.length()>0)t.put("routePoints",points)
        }
        return JSONObject().put("identity",identity).put("trip",t)
    }
}
