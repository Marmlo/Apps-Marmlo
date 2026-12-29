package com.aatorque.stats.obd

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.aatorque.stats.TelemetryStudioActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Single explicit, user-started, read-only ELM connection. No ECU coding or diagnostic writes. */
class ObdService : Service() {
    companion object {
        const val ACTION_START="com.aatorque.stats.OBD_START"
        const val ACTION_STOP="com.aatorque.stats.OBD_STOP"
        const val CHANNEL="auto_telemetry_obd"
        const val NOTIFICATION_ID=1701
        private val serial=Executors.newSingleThreadExecutor()
        private val watchdog=Executors.newSingleThreadScheduledExecutor()
        private val spp=UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        private val powertrains=setOf("ice","mhev","hev","phev","bev")
        fun localIpv4(host: String): Boolean {
            val p=host.split(".")
            if(p.size!=4||p.any { it.isEmpty()||it.length>3||!it.all(Char::isDigit) })return false
            val a=p.map { it.toIntOrNull()?:return false }
            if(a.any { it !in 0..255 })return false
            return a[0]==10 || a[0]==172&&a[1] in 16..31 || a[0]==192&&a[1]==168 || a[0]==169&&a[1]==254
        }
    }

    private val stopping=AtomicBoolean(false)
    @Volatile private var connection: Closeable?=null
    private var started=false
    private var token=0L
    private var identity=""
    private var wake: PowerManager.WakeLock?=null
    private var locationTracker: TripLocationTracker?=null

    override fun onBind(intent: Intent?): IBinder?=null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(intent?.action==ACTION_STOP){stopping.set(true);closeConnection();stopSelf();return START_NOT_STICKY}
        if(intent?.action!=ACTION_START){stopSelf();return START_NOT_STICKY}
        if(started){
            val incoming=intent.getLongExtra("token",-1L)
            if(incoming!=token){ObdRuntime.publish(incoming,ObdRuntime.status("error",intent.getStringExtra("identity").orEmpty(),"A sessão anterior ainda está a terminar"));ObdRuntime.release(incoming)}
            return START_NOT_STICKY
        }
        token=intent.getLongExtra("token",-1L)
        identity=intent.getStringExtra("identity").orEmpty()
        if(!ObdRuntime.valid(token)){ObdRuntime.release(token);stopSelf();return START_NOT_STICKY}
        val transport=intent.getStringExtra("transport").orEmpty()
        val address=intent.getStringExtra("address").orEmpty()
        val port=intent.getIntExtra("port",35000)
        val powertrain=intent.getStringExtra("powertrain").orEmpty().takeIf { it in powertrains }?:"ice"
        try {
            val notification=notification()
            val wantLocation=ObdRuntime.tripLocationEnabled(this)&&TripLocationTracker.granted(this)&&TripLocationTracker.available(this)
            var captureLocation=false
            if(Build.VERSION.SDK_INT>=29) {
                val connected=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                if(wantLocation) {
                    captureLocation=runCatching {
                        startForeground(NOTIFICATION_ID,notification,connected or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                        true
                    }.getOrDefault(false)
                }
                if(!captureLocation)startForeground(NOTIFICATION_ID,notification,connected)
            } else {
                startForeground(NOTIFICATION_ID,notification)
                captureLocation=wantLocation
            }
            if(captureLocation) {
                locationTracker=TripLocationTracker(this)
                runCatching { locationTracker?.start() }
            }
            val manager=getSystemService(PowerManager::class.java) ?: error("PowerManager indisponível")
            wake=manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AutoTelemetry:OBD").apply { setReferenceCounted(false);acquire(6*60*60*1000L) }
        } catch(e: Exception) {
            ObdRuntime.publish(token,ObdRuntime.status("error",identity,"Não foi possível iniciar o serviço OBD: "+e.javaClass.simpleName))
            stopSelf();return START_NOT_STICKY
        }
        started=true
        serial.execute {
            try { runSession(transport,address,port,powertrain) }
            finally {
                closeConnection()
                // stopSelf is safe from this worker; a later session uses a different token.
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val manager=getSystemService(NotificationManager::class.java) ?: error("NotificationManager indisponível")
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Revline · OBD",NotificationManager.IMPORTANCE_LOW))
        val launch=PendingIntent.getActivity(this,0,Intent(this,TelemetryStudioActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop=PendingIntent.getService(this,1,Intent(this,ObdService::class.java).setAction(ACTION_STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Revline · OBD").setContentText("Sessão de telemetria ativa · toca para abrir")
            .setContentIntent(launch).addAction(Notification.Action.Builder(null,"Desligar",stop).build())
            .setOngoing(true).setOnlyAlertOnce(true).build()
    }

    private fun alive()=!stopping.get()&&ObdRuntime.valid(token)
    private fun closeConnection(){runCatching { connection?.close() }}
    override fun onDestroy(){
        stopping.set(true);closeConnection()
        locationTracker?.close()
        if(started) {
            // If stopped externally while active, do not leave old values on the dashboard.
            val state=runCatching { JSONObject(ObdRuntime.read(this)).optString("state") }.getOrDefault("")
            if(state=="connected"||state=="connecting")ObdRuntime.publish(token,ObdRuntime.status("idle",identity,"Ligação terminada"))
        }
        runCatching { wake?.let { if(it.isHeld)it.release() } }
        wake=null
        ObdRuntime.release(token)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private class Elm(private val input: InputStream,private val output: OutputStream,private val close: Closeable) {
        fun ask(command: String, timeout: Long=3500): String {
            val expired=AtomicBoolean(false)
            val alarm=watchdog.schedule({expired.set(true);runCatching { close.close() }},timeout,TimeUnit.MILLISECONDS)
            try {
                output.write((command+"\r").toByteArray(Charsets.US_ASCII));output.flush()
                val response=StringBuilder()
                while(response.length<16384){
                    val n=input.read()
                    if(n<0)throw IOException("Adaptador desligado")
                    if(n==62){
                        if(expired.get())throw IOException("Tempo de resposta excedido")
                        return response.toString()
                    }
                    response.append(n.toChar())
                }
                throw IOException("Resposta ELM demasiado longa")
            } catch(e: Exception) {
                if(expired.get())throw IOException("Adaptador não respondeu a tempo")
                throw e
            } finally {alarm.cancel(false)}
        }
        fun configure(){
            ask("ATZ",8000)
            for(c in listOf("ATE0","ATL0","ATS1","ATH0","ATSP0")){
                if(!ask(c,3500).uppercase().contains("OK"))throw IOException("Adaptador incompatível ($c)")
            }
            ask("ATAT1");ask("ATST64")
        }
    }

    @SuppressLint("MissingPermission")
    private fun open(transport: String,address: String,port: Int): Elm {
        if(!alive())throw IOException("Ligação cancelada")
        if(transport=="bluetooth"){
            val adapter=getSystemService(BluetoothManager::class.java)?.adapter?:throw IOException("Bluetooth indisponível")
            if(!adapter.isEnabled)throw IOException("Ativa o Bluetooth no smartphone")
            val device=adapter.bondedDevices.firstOrNull { it.address.equals(address,true) }?:throw IOException("Emparelha o adaptador Bluetooth Classic nas definições Android")
            val socket=device.createRfcommSocketToServiceRecord(spp)
            connection=socket
            val alarm=watchdog.schedule({runCatching { socket.close() }},12000,TimeUnit.MILLISECONDS)
            try{socket.connect()}finally{alarm.cancel(false)}
            if(!alive())throw IOException("Ligação cancelada")
            return Elm(socket.inputStream,socket.outputStream,socket)
        }
        if(transport=="wifi"){
            if(!localIpv4(address)||port !in 1..65535)throw IOException("Usa o IP local e a porta do adaptador")
            val cm=getSystemService(ConnectivityManager::class.java) ?: throw IOException("Rede indisponível")
            val network=cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true }
                ?:throw IOException("Liga o smartphone à rede Wi-Fi do adaptador")
            val socket=network.socketFactory.createSocket() as Socket
            connection=socket
            socket.connect(InetSocketAddress(address,port),6000)
            socket.soTimeout=8000
            return Elm(socket.getInputStream(),socket.getOutputStream(),socket)
        }
        throw IOException("Transporte ainda não suportado")
    }

    private data class Reading(val value: Double,val at: Long)
    private class ControlSamples {
        private var min: Double?=null
        private var max: Double?=null
        private var last: Double?=null
        private var attempts=0L
        private var valid=0L
        private var firstAt=0L
        private var lastAt=0L
        private var largestGap=0L
        fun record(value: Double?,at: Long) {
            attempts++
            if(value==null||!value.isFinite())return
            if(valid==0L)firstAt=at else largestGap=maxOf(largestGap,at-lastAt)
            lastAt=at;valid++
            min=min?.let { minOf(it,value) }?:value
            max=max?.let { maxOf(it,value) }?:value
            last=value
        }
        fun span(): Double=(max?:0.0)-(min?:0.0)
        fun json(): JSONObject=JSONObject().put("attempts",attempts).put("valid",valid)
            .put("min",min?:JSONObject.NULL).put("max",max?:JSONObject.NULL).put("last",last?:JSONObject.NULL)
            .put("meanIntervalMs",if(valid>1)(lastAt-firstAt)/(valid-1) else JSONObject.NULL)
            .put("maxIntervalMs",if(valid>1)largestGap else JSONObject.NULL)
    }

    private fun runSession(transport: String,address: String,port: Int,powertrain: String) {
        var trip: ObdTrip?=null
        var locationPolicy: TripLocationPolicy?=null
        var error: String?=null
        var protection: String?=null
        var parkedSince: Long?=null
        var checkpointAt=0L
        var sensorScan: ObdSensorScan?=null
        var lastScanPublish=0L
        var lastScanState=""
        var lastScanProbe=0L
        var autoScanStarted=false
        var scanStationarySince: Long?=null
        var lastGood=0L
        var lastTick=SystemClock.elapsedRealtime()
        val sessionStart=lastTick
        try {
            if(!alive())return
            if(!ObdTripJournal.canStart(this))throw IOException("Histórico pendente cheio ou armazenamento indisponível. Abre Statistics no smartphone.")
            val elm=open(transport,address,port)
            elm.configure()
            val supported=linkedSetOf<Int>()
            for(base in listOf(0,0x20,0x40,0x60,0x80,0xA0,0xC0,0xE0)){
                if(!alive())return
                if(base!=0&&!supported.contains(base))break
                val result=ObdProtocol.supported(elm.ask(ObdProtocol.command(base),if(base==0)12000 else 5000),base)
                if(base==0&&result.isEmpty()){protection="Proteção OBD: ECU sem resposta. Confirma a ignição antes de ligar novamente.";return}
                supported.addAll(result)
            }
            val pedalPids=listOf(0x5A,0x49,0x4A,0x4B).filter { it in supported }
            val candidates=ObdProtocol.PIDS.filter { it.id in supported }
            if(candidates.isEmpty())throw IOException("Nenhum dos PIDs disponíveis está implementado")
            val priority=mutableSetOf("speed","rpm","fuelRate")
            // Read every advertised pedal channel and the actual gear at dashboard cadence.
            // A4 is the engaged gear. PID 65 is only a recommendation / auxiliary status.
            candidates.filter { it.id in pedalPids || it.id==0xA4 }.forEach { priority.add(it.key) }
            // Keep the torque pair close to the RPM sample so derived kW/HP/CV
            // do not routinely expire while rotating slower PIDs.
            if(supported.contains(0x0C)&&supported.contains(0x62)&&supported.contains(0x63)){
                priority.add("torquePercent");priority.add("torqueReference")
            }
            val fastOrder=listOf("speed","gear","acceleratorRelative","acceleratorD","acceleratorE","acceleratorF","rpm","fuelRate","torquePercent","torqueReference")
            val fast=candidates.filter { it.key in priority }.sortedBy { fastOrder.indexOf(it.key) }
            val fuelLevelPid=candidates.firstOrNull { it.key=="fuelLevel" }
            // Sample actual/recommended gear independently at a bounded cadence.
            // Neither gear, clutch status nor any auxiliary input is used for parking safety.
            val driveInfoCandidates=candidates.filter { it.id==0x65 }
            val driveInfoKeys=driveInfoCandidates.flatMap { ObdProtocol.sensorFields(it) }.toSet()
            val fastGearKeys=candidates.filter { it.id==0xA4 }.flatMap { ObdProtocol.sensorFields(it) }.toSet()
            val pedalKeys=candidates.filter { it.id in pedalPids }.map { it.key }.toSet()
            var activePedal: String?=null
            // Aggregate controls across the connected session, not only the stationary scan.
            // No location, VIN, adapter address, or individual trip samples are retained here.
            val trackedKeys=pedalKeys+setOf("gear","recommendedGear","driverDemandTorque","throttle","relativeThrottle","commandedThrottle","speed","rpm")
            val controlSamples=linkedMapOf<String,ControlSamples>()
            var lastDriveInfo=0L
            val rest=candidates.filterNot { it in fast || it.key=="fuelLevel" || it in driveInfoCandidates }
            val boostReference=rest.firstOrNull { it.key=="baro" }?.takeIf { rest.any { it.key=="map" } }
            val slowCandidates=rest.filterNot { it==boostReference || ObdProtocol.extended(it) || it.key.startsWith("accelerator") }
            val extendedCandidates=rest.filter { ObdProtocol.extended(it) || it.key.startsWith("accelerator") }
            val extendedKeys=extendedCandidates.flatMap { ObdProtocol.sensorFields(it) }.toSet()
            var extendedIndex=0
            var lastExtended=0L
            var lastFuelLevelAttempt: Long?=null
            var fuelLevelDetail="not-requested"
            val advertised=ObdProtocol.sensorKeys(supported)
            val readings=linkedMapOf<String,Reading>()
            val pidList=JSONArray(supported.sorted().map { "%02X".format(it) })
            var index=0
            lastGood=SystemClock.elapsedRealtime();lastTick=lastGood
            var frameCount=0L
            var previousSpeed: Reading?=null
            val info=JSONObject().put("identity",identity).put("state","waiting")
            val infoRequests=ArrayDeque<Int>().apply { add(0); if(0x51 in supported)add(0x51) }
            ObdRuntime.publishVehicleInfo(token,info)
            var acceleration: Reading?=null
            while(alive()){
                val now=SystemClock.elapsedRealtime()
                if(now-sessionStart>=6*60*60*1000L)throw IOException("Limite de 6 horas da sessão atingido. Volta a ligar.")
                // Interleave slow sensors with speed/RPM to preserve useful motion sampling.
                val levelDue=fuelLevelPid!=null && (lastFuelLevelAttempt?.let { now-it>=8000L } ?: true)
                val slow=if(levelDue)listOfNotNull(fuelLevelPid) else if(slowCandidates.isNotEmpty())listOf(slowCandidates[index++%slowCandidates.size]) else emptyList()
                // Pair boost pressure with its barometric reference; both previously rotated independently.
                val boostPair=if(slow.any { it.key=="map" })listOfNotNull(boostReference) else emptyList()
                // Do not starve the original dashboard signals. Rotate an additional
                // extended PID at most once per 750 ms, even on a very fast adapter.
                val extended=if(extendedCandidates.isNotEmpty()&&now-lastExtended>=750L){
                    lastExtended=now
                    listOf(extendedCandidates[extendedIndex++%extendedCandidates.size])
                }else emptyList()
                val driveInfo=if(driveInfoCandidates.isNotEmpty()&&now-lastDriveInfo>=2000L){
                    lastDriveInfo=now
                    driveInfoCandidates
                }else emptyList()
                val cycle=fast+slow+boostPair+extended+driveInfo
                for(pid in cycle){
                    if(!alive())break
                    if(pid.key=="fuelLevel")lastFuelLevelAttempt=SystemClock.elapsedRealtime()
                    val response=elm.ask(ObdProtocol.command(pid.id))
                    val decoded=ObdProtocol.decodeSensors(pid,response)
                    val value=decoded[pid.key]
                    sensorScan?.takeIf { it.running() }?.record(pid.id,response)
                    if(pid.key=="fuelLevel")fuelLevelDetail=if(value!=null)"valid" else if(ObdProtocol.frames(response,pid.id,pid.bytes).size>1)"conflicting-replies" else "no-valid-reply"
                    val at=SystemClock.elapsedRealtime()
                    for(key in ObdProtocol.sensorFields(pid)){
                        val v=decoded[key]
                        if(v==null)readings.remove(key)else readings[key]=Reading(v,at)
                        if(key in trackedKeys)controlSamples.getOrPut(key){ControlSamples()}.record(v,at)
                    }
                    if(decoded.isNotEmpty())lastGood=at
                    if(pid.key=="speed"&&value!=null){
                        val sample=Reading(value,at)
                        val p=previousSpeed
                        acceleration=if(p!=null&&at-p.at in 200..3000)Reading((value-p.value)/3.6/((at-p.at)/1000.0),at)else null
                        previousSpeed=sample
                    }
                    if(at-lastGood>10000){protection="Proteção OBD: ECU deixou de responder.";return}
                    val raw=readings.filter { (k,v)->at-v.at<=when(k){"speed","rpm","fuelRate"->3000L;"fuelLevel"->30000L;else->if(k in fastGearKeys || k in pedalKeys)2000L else if(k in driveInfoKeys)4000L else if(k in extendedKeys)30000L else 12000L} }.mapValues { it.value.value }
                    val values=ObdProtocol.derived(raw).toMutableMap()
                    val freshPedals=raw.filterKeys { it in pedalKeys }
                    val pedalSpans=controlSamples.filterKeys { it in pedalKeys }.mapValues { it.value.span() }
                    activePedal=ObdProtocol.selectPedalChannel(activePedal,freshPedals,pedalSpans)
                    values.remove("accelerator")
                    activePedal?.let { key -> freshPedals[key]?.let { values["accelerator"]=it } }
                    val activePedalPid=candidates.firstOrNull { it.key==activePedal && it.id in pedalPids }?.id
                    val pedalStatus=when {
                        activePedal==null -> "no-reading"
                        activePedalPid==0x5A -> "relative"
                        (activePedal?.let { pedalSpans[it] }?:0.0)>=2.0 -> "absolute-varying"
                        else -> "absolute-unverified"
                    }
                    // Conservative ICE-only heuristic, not ignition detection. Never stop solely for zero RPM.
                    val stationary=raw["speed"]==0.0 && raw["rpm"]==0.0
                    val voltage=readings["voltage"]?.takeIf { at-it.at<=12000 }?.value
                    val parked=powertrain=="ice" && stationary && voltage!=null && voltage in 9.0..12.6
                    if(parked){
                        val since=parkedSince?:at.also { parkedSince=it }
                        if(at-since>=5*60*1000L){
                            protection="Proteção OBD: veículo parado, RPM zero e tensão sem carga durante 5 minutos."
                            return
                        }
                    }else parkedSince=null
                    // Derived values involving multiple PIDs need close timestamps, not old sensor readings.
                    fun coherent(vararg keys:String):Boolean {
                        val stamps=keys.map { readings[it]?.at?:return false }
                        return stamps.maxOrNull()!!-stamps.minOrNull()!!<=3000
                    }
                    if(!coherent("map","baro"))values.remove("boost")
                    if(!coherent("torquePercent","torqueReference")){values.remove("torque");values.remove("power")}
                    if(!coherent("torquePercent","rpm")||!coherent("torqueReference","rpm"))values.remove("power")
                    if(!values.containsKey("power")){values.remove("engineHp");values.remove("engineCv")}
                    if(!coherent("speed","fuelRate"))values.remove("fuelNow")
                    if(raw.containsKey("speed"))acceleration?.takeIf { at-it.at<=3000 }?.let { values["acceleration"]=it.value }
                    val dt=((at-lastTick)/1000.0).coerceIn(0.0,2.0);lastTick=at
                    var justStarted=false
                    if(trip==null&&(values["speed"]?:0.0)>1){
                        justStarted=true
                        trip=ObdTrip(identity,powertrain,System.currentTimeMillis());checkpointAt=at
                        if(locationTracker!=null&&ObdRuntime.tripLocationEnabled(this)) {
                            locationPolicy=TripLocationPolicy(at)
                            locationPolicy?.observe(locationTracker?.recent(at),at,values["speed"]?:0.0)
                            trip?.startLocation=TripLocationTracker.json(locationPolicy?.start())
                            trip?.endLocation=TripLocationTracker.json(locationPolicy?.end(),false)
                        }
                        trip?.let { if(!ObdTripJournal.checkpoint(this,it.envelope()))throw IOException("Não foi possível guardar a viagem") }
                    }
                    trip?.let {
                        if(pid.key=="speed"&&value!=null&&locationPolicy!=null) {
                            val policy=locationPolicy!!
                            policy.observe(locationTracker?.recent(at),at,value)
                            it.startLocation=TripLocationTracker.json(policy.start())
                            it.endLocation=TripLocationTracker.json(policy.end(),policy.confirmed())
                        }
                        it.sample(System.currentTimeMillis(),if(justStarted)0.0 else dt,values)
                        values.putAll(it.metrics())
                        if(at-checkpointAt>=5000){if(!ObdTripJournal.checkpoint(this,it.envelope()))throw IOException("Não foi possível guardar a viagem");checkpointAt=at}
                    }
                    if(!alive())break
                    val frame=ObdRuntime.status("connected",identity,if(values.isEmpty())"Ligado · à espera de dados" else "Ligado · leituras OBD-II")
                        .put("values",JSONObject().apply { for ((key, value) in values) put(key, value) }).put("supported",JSONArray((advertised+if(supported.contains(0x0D))setOf("acceleration","gLongitudinal")else emptySet()).toList()))
                        .put("pids",pidList).put("sequence",++frameCount).put("timestamp",System.currentTimeMillis())
                        .put("recording",trip!=null).put("acceleratorPid",activePedalPid?.let { "%02X".format(it) } ?: "")
                        .put("acceleratorStatus",pedalStatus)
                        .put("controlSamples",JSONObject().apply { for((key,stats) in controlSamples)put(key,stats.json()) })
                        .put("brakePedalStatus","no-standard-reading")
                        .put("fuelLevelStatus",if(fuelLevelPid==null)"unsupported" else if(raw.containsKey("fuelLevel"))"available" else if(lastFuelLevelAttempt==null)"waiting" else "no-reading")
                        .put("fuelLevelDetail",fuelLevelDetail)
                    ObdRuntime.publish(token,frame)
                }
                // Optional, read-only identification: one request between telemetry cycles,
                // only with a fresh zero-speed reading. Never issue diagnostic writes.
                val speedReading=readings["speed"]
                val scanNow=SystemClock.elapsedRealtime()
                val freshParked=speedReading!=null&&speedReading.value==0.0&&scanNow-speedReading.at<=1500L
                if(freshParked){if(scanStationarySince==null)scanStationarySince=scanNow}else scanStationarySince=null
                val manualScan=ObdRuntime.takeSensorScan(token)
                val automaticScan=!manualScan&&!autoScanStarted&&scanStationarySince?.let { scanNow-it>=5000L }==true&&ObdRuntime.beginAutomaticSensorScan(token)
                if(manualScan||automaticScan){
                    autoScanStarted=true
                    sensorScan=ObdSensorScan(supported,System.currentTimeMillis(),true)
                    lastScanPublish=0L;lastScanProbe=0L;lastScanState=""
                }
                sensorScan?.let { scan ->
                    val wasRunning=scan.running()
                    if(wasRunning){
                        if(ObdRuntime.sensorScanStopped(token))scan.finish("cancelled")
                        else if(speedReading==null||speedReading.value!=0.0||scanNow-speedReading.at>1500L)scan.finish("interrupted-motion")
                        else if(scanNow-lastScanProbe>=750L&&alive()){
                            val pid=scan.nextPid()
                            if(pid==null)scan.finish("complete")
                            else {
                                lastScanProbe=scanNow
                                // No writes, no undiscovered PIDs, no additional requests while moving.
                                val response=try { elm.ask(ObdProtocol.command(pid)) } catch(e: Exception) {
                                    scan.finish("transport-error")
                                    throw e
                                }
                                scan.record(pid,response)
                                val known=candidates.firstOrNull { it.id==pid }
                                if(known!=null){
                                    val decoded=ObdProtocol.decodeSensors(known,response)
                                    val at=SystemClock.elapsedRealtime()
                                    for(key in ObdProtocol.sensorFields(known)){
                                        val v=decoded[key]
                                        if(v==null)readings.remove(key)else readings[key]=Reading(v,at)
                                        if(key in trackedKeys)controlSamples.getOrPut(key){ControlSamples()}.record(v,at)
                                    }
                                    if(decoded.isNotEmpty())lastGood=at
                                }
                            }
                        }
                    }
                    if(scan.state()!=lastScanState||(scan.running()&&scanNow-lastScanPublish>=2000L)){
                        ObdRuntime.publishSensorScan(this,token,JSONObject(scan.snapshot(System.currentTimeMillis())),true)
                        lastScanPublish=scanNow;lastScanState=scan.state()
                    }
                }
                if(alive()&&sensorScan?.running()!=true&&infoRequests.isNotEmpty()&&speedReading!=null&&speedReading.value==0.0&&SystemClock.elapsedRealtime()-speedReading.at<=1500){
                    val request=infoRequests.removeFirst()
                    info.put("state","reading")
                    ObdRuntime.publishVehicleInfo(token,info)
                    val response=elm.ask(if(request==0x51)"0151" else "09%02X".format(request),3500)
                    when(request){
                        0 -> { val types=ObdProtocol.vehicleInfoSupported(response); for(pid in listOf(2,4,10))if(pid in types)infoRequests.add(pid) }
                        0x51 -> ObdProtocol.vehicleFuel(response)?.let { info.put("fuel",it) }
                        2 -> ObdProtocol.vehicleInfoText(response,2)?.let { info.put("vin",it) }
                        4 -> ObdProtocol.vehicleInfoText(response,4)?.let { info.put("calibration",it) }
                        10 -> ObdProtocol.vehicleInfoText(response,10)?.let { info.put("ecu",it) }
                    }
                    info.put("state",if(infoRequests.isEmpty())"done" else "reading")
                    ObdRuntime.publishVehicleInfo(token,info)
                }
                Thread.sleep(60)
            }
        } catch(e:Exception) {
            if(alive()){if(lastGood>0L && e is IOException)protection="Proteção OBD: ligação interrompida. "+(e.message?.take(100)?:"") else error=e.message?.take(180)?:e.javaClass.simpleName}
        } finally {
            sensorScan?.let { scan ->
                scan.finish("interrupted")
                ObdRuntime.publishSensorScan(this,token,JSONObject(scan.snapshot(System.currentTimeMillis())),true)
            }
            locationTracker?.close()
            // Persist first, so even a failed or slow geocoder cannot lose the GPS points.
            // Resolution is bounded and happens only after OBD sampling has ended.
            if(trip!=null&&locationPolicy!=null) {
                val policy=locationPolicy!!
                trip!!.startLocation=TripLocationTracker.json(policy.start())
                trip!!.endLocation=TripLocationTracker.json(policy.end(),policy.confirmed())
                ObdTripJournal.checkpoint(this,trip!!.envelope())
                if(ObdRuntime.tripLocationEnabled(this)&&(policy.start()!=null||policy.end()!=null))runCatching {
                    val resolved=TripLocationTracker.resolve(this,policy)
                    trip!!.startLocation=resolved.first;trip!!.endLocation=resolved.second
                }
            }
            ObdRuntime.persistSessionDiagnostic(this,token)
            val reason=if(error!=null)"connection-lost" else if(protection!=null)"protected" else "session-ended"
            if(trip!=null&&!ObdTripJournal.complete(this,trip!!.envelope(reason)))error="Não foi possível finalizar a viagem; checkpoint mantido"
            if(ObdRuntime.valid(token))ObdRuntime.publish(token,ObdRuntime.status(if(error!=null)"error" else if(protection!=null)"protected" else "idle",identity,error?:protection?:"Ligação terminada"))
        }
    }
}
