package com.aatorque.stats

import android.content.Context
import android.util.AtomicFile
import com.aatorque.stats.obd.ObdRuntime
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Durable, bounded car-to-phone edits. Only the phone commits the canonical saves.
 * Entries are compare-and-set patches, acknowledged in order after the phone persists.
 */
object StudioEditQueue {
    private const val MAX_BYTES = 8_000_000
    private const val MAX_ENTRIES = 64
    private fun file(c: Context) = AtomicFile(File(c.applicationContext.filesDir,"studio_edits_v1.json"))
    private fun read(c: Context): JSONObject {
        val f=file(c)
        return try { JSONObject(f.readFully().toString(Charsets.UTF_8)) }
        catch(e: java.io.FileNotFoundException) {
            if(f.baseFile.exists() || File(f.baseFile.path+".bak").exists()) throw e
            JSONObject().put("pending",JSONArray()).put("receipt",JSONObject.NULL)
        }
    }
    private fun write(c: Context,state: JSONObject): Boolean {
        val bytes=state.toString().toByteArray(Charsets.UTF_8)
        if(bytes.size>MAX_BYTES)return false
        val f=file(c)
        val out=try{f.startWrite()}catch(_:Exception){return false}
        return try{out.write(bytes);f.finishWrite(out);true}catch(_:Exception){f.failWrite(out);false}
    }
    @Synchronized fun state(c: Context): String = runCatching { read(c).toString() }
        .getOrElse { JSONObject().put("error","Fila de sincronização indisponível").toString() }
    @Synchronized fun status(c: Context): String = runCatching {
        val s=read(c)
        JSONObject().put("count",s.getJSONArray("pending").length()).put("receipt",s.opt("receipt")?:JSONObject.NULL).put("conflict",s.optString("conflict")).toString()
    }.getOrElse { JSONObject().put("error","Fila de sincronização indisponível").toString() }

    @Synchronized fun enqueue(c: Context,json: String, parked: Boolean = false): String = runCatching {
        require(json.length<=MAX_BYTES)
        val edit=JSONObject(json)
        val id=edit.getString("id")
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,100}")))
        val identity=edit.getString("identity")
        val snapshot=JSONObject(StudioProjection.read(c))
        require(identity.length<=300 && identity==snapshot.getString("identity"))
        val changes=edit.getJSONArray("changes")
        require(changes.length() in 1..96)
        val full=StudioProjection.fullUiEnabled(c)&&parked
        for(i in 0 until changes.length()){
            val change=changes.getJSONObject(i)
            val field=change.getString("field")
            require(change.has("before")&&change.has("after"))
            require(field=="active" || full && field in setOf("pages","ui","layout","garageView"))
            if(field=="active"){
                require(change.get("before") is String && change.get("after") is String)
            }else if(field=="pages"){
                require(change.get("before") is JSONArray && change.get("after") is JSONArray)
            }else{
                require(change.get("before") is JSONObject && change.get("after") is JSONObject)
                if(field=="garageView"){
                    val before=change.getJSONObject("before")
                    val after=change.getJSONObject("after")
                    val modelId=before.getString("id")
                    require(modelId.matches(Regex("[a-f0-9]{32}")) && modelId==after.getString("id"))
                    require(before.getInt("yaw") in setOf(0,90,180,270) && after.getInt("yaw") in setOf(0,90,180,270))
                    // Only the camera pose of the existing model, never a new file or vehicle fields.
                }
                if(field=="layout"){
                    require(change.getString("page").matches(Regex("[a-zA-Z0-9_-]{1,81}")))
                    require(change.getString("format") in setOf("standard","wide","portrait"))
                }
            }
        }
        val s=read(c)
        val pending=s.getJSONArray("pending")
        for(i in 0 until pending.length())if(pending.getJSONObject(i).optString("id")==id)return "ok"
        require(pending.length()<MAX_ENTRIES)
        pending.put(edit)
        if(write(c,s))"ok" else "storage"
    }.getOrElse { "rejected" }

    @Synchronized fun resolve(c: Context,id: String,accepted: Boolean): Boolean = runCatching {
        val s=read(c)
        val pending=s.getJSONArray("pending")
        if(pending.length()==0 || pending.getJSONObject(0).optString("id")!=id)return false
        pending.remove(0)
        s.put("receipt",JSONObject().put("id",id).put("accepted",accepted).put("at",System.currentTimeMillis()))
        // Remember the latest conflict even if later independent changes succeed.
        if(!accepted)s.put("conflict",id)
        write(c,s)
    }.getOrDefault(false)
}
