package com.aatorque.stats

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/** Private, bounded GLB store. Save JSON contains only the model reference. */
object StudioCarModels {
    const val MAX_BYTES = 100L * 1024 * 1024
    private const val MAX_TOTAL = 500L * 1024 * 1024
    private val idPattern = Regex("[a-f0-9]{32}")
    private fun directory(context: Context) = File(context.filesDir, "garage-models")
    fun modelFile(context: Context, id: String): File? {
        if (!idPattern.matches(id)) return null
        return File(directory(context), "$id.glb").takeIf { it.isFile && it.length() in 20..MAX_BYTES }
    }
    private fun validate(file: File) {
        RandomAccessFile(file, "r").use { input ->
            fun le() = Integer.reverseBytes(input.readInt()).toLong() and 0xffffffffL
            require(input.length() in 20..MAX_BYTES && le() == 0x46546c67L && le() == 2L)
            require(le() == input.length())
            val jsonSize = le()
            require(jsonSize in 2..minOf(8L * 1024 * 1024, input.length() - 20) && le() == 0x4e4f534aL)
            val bytes = ByteArray(jsonSize.toInt())
            input.readFully(bytes)
            val gltf = JSONObject(bytes.toString(Charsets.UTF_8).trim())
            require(gltf.optJSONObject("asset")?.optString("version") == "2.0")
            for (key in listOf("buffers", "images")) {
                val list = gltf.optJSONArray(key) ?: continue
                for (i in 0 until list.length()) {
                    val uri = list.optJSONObject(i)?.optString("uri", "").orEmpty()
                    require(uri.isEmpty() || uri.startsWith("data:"))
                }
            }
            val extensions = gltf.optJSONArray("extensionsRequired")
            if (extensions != null) {
                for (i in 0 until extensions.length()) {
                    require(extensions.optString(i) !in setOf("KHR_draco_mesh_compression", "EXT_meshopt_compression", "KHR_texture_basisu"))
                }
            }
        }
    }

    @Synchronized
    fun importModel(context: Context, uri: Uri): JSONObject {
        require(uri.scheme == "content")
        val dir = directory(context)
        check(dir.isDirectory || dir.mkdirs())
        val total = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".glb") }?.sumOf { it.length() } ?: 0L
        val id = UUID.randomUUID().toString().replace("-", "")
        val temp = File(dir, "$id.tmp")
        try {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()?.take(100)?.replace(Regex("[\\p{Cntrl}]"), "") ?: "Vehicle.glb"
            val source = context.contentResolver.openInputStream(uri) ?: error("No stream")
            source.use { input -> temp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var size = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    size += count
                    require(size <= MAX_BYTES && total + size <= MAX_TOTAL)
                    output.write(buffer, 0, count)
                }
            } }
            validate(temp)
            val destination = File(dir, "$id.glb")
            check(temp.renameTo(destination))
            return JSONObject().put("id", id).put("name", name).put("size", destination.length()).put("yaw", 0)
        } finally {
            temp.delete()
        }
    }
}
