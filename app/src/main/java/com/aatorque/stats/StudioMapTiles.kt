package com.aatorque.stats

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Semaphore

/** Explicit per-view opt-in, fixed public tile host, no arbitrary external WebView requests. */
internal object StudioMapTiles {
    private const val MAX_TILE_BYTES = 1_000_000
    private const val MAX_CACHE_BYTES = 32_000_000L
    private const val WEEK_MS = 7L*24*60*60*1000
    private val slots = Semaphore(4)
    private val pattern = Regex("^/studio/maptiles/([0-9]{1,2})/([0-9]{1,7})/([0-9]{1,7})[.]png$")
    @Volatile private var token = ""
    @Volatile private var expires = 0L
    @Synchronized fun authorize(): String {
        token = UUID.randomUUID().toString().replace("-","")
        expires = SystemClock.elapsedRealtime()+30*60*1000
        return token
    }
    private fun permitted(value: String?) = !value.isNullOrEmpty() && value==token && SystemClock.elapsedRealtime()<expires
    fun response(context: Context, url: Uri): WebResourceResponse? {
        val match=pattern.matchEntire(url.path.orEmpty())?:return null
        if(!permitted(url.getQueryParameter("token")))return null
        val z=match.groupValues[1].toIntOrNull()?:return null
        val x=match.groupValues[2].toIntOrNull()?:return null
        val y=match.groupValues[3].toIntOrNull()?:return null
        if(z !in 0..19||x !in 0 until (1 shl z)||y !in 0 until (1 shl z))return null
        val bytes=load(context,z,x,y)?:return null
        return WebResourceResponse("image/png",null,200,"OK",mapOf("Cache-Control" to "no-store","X-Content-Type-Options" to "nosniff"),ByteArrayInputStream(bytes))
    }
    private fun load(context: Context,z: Int,x: Int,y: Int): ByteArray? {
        val folder=File(context.cacheDir,"revline_map_tiles").apply { mkdirs() }
        val file=File(folder,"${z}_${x}_${y}.png")
        fun cached(): ByteArray? = runCatching { if(file.isFile&&file.length() in 8..MAX_TILE_BYTES.toLong())file.readBytes() else null }.getOrNull()
        val now=System.currentTimeMillis()
        if(file.lastModified()>now)cached()?.let { return it }
        if(!runCatching { slots.tryAcquire(4,java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false))return cached()
        try {
            val connection=URL("https://tile.openstreetmap.org/$z/$x/$y.png").openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects=false
                connection.connectTimeout=6000;connection.readTimeout=6000
                connection.setRequestProperty("User-Agent","Revline/0.20.4 (+https://github.com/Marmlo/Apps-Marmlo)")
                if(connection.responseCode!=200||connection.contentType?.substringBefore(';')!="image/png")return cached()
                val out=java.io.ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer=ByteArray(8192)
                    while(true){val n=input.read(buffer);if(n<0)break;if(out.size()+n>MAX_TILE_BYTES)return null;out.write(buffer,0,n)}
                }
                val bytes=out.toByteArray()
                if(bytes.size<8||!bytes.take(8).map { it.toInt() and 255 }.equals(listOf(137,80,78,71,13,10,26,10)))return null
                val cache=(connection.getHeaderField("Cache-Control")?:"").lowercase()
                val age=Regex("(?:^|,)\\s*max-age=(\\d+)").find(cache)?.groupValues?.get(1)?.toLongOrNull()
                val deadline=if(age!=null)now+age.coerceAtMost(365L*24*3600)*1000 else connection.expiration.takeIf { it>0 }?:now+WEEK_MS
                if(!cache.contains("no-store")&&!cache.contains("no-cache"))runCatching {
                    val tmp=File.createTempFile("tile",".tmp",folder)
                    try{tmp.writeBytes(bytes);if(tmp.renameTo(file))file.setLastModified(deadline)}finally{tmp.delete()}
                    prune(folder)
                }
                return bytes
            }finally{connection.disconnect()}
        }catch(_:Exception){return cached()}finally{slots.release()}
    }
    @Synchronized private fun prune(folder: File) {
        val items=folder.listFiles()?.filter { it.isFile&&it.name.endsWith(".png") }?.sortedBy { it.lastModified() }.orEmpty()
        var bytes=items.sumOf { it.length() }
        for(file in items){if(bytes<=MAX_CACHE_BYTES)break;val size=file.length();if(file.delete())bytes-=size}
    }
}
