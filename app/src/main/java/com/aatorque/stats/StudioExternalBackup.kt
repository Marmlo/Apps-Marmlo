package com.aatorque.stats

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Opt-in copies in a user-selected SAF folder. Never the canonical save store. */
object StudioExternalBackup {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val KEEP = 5
    private val worker = Executors.newSingleThreadScheduledExecutor()
    // All pending state is confined to the single worker.
    private var pending: String? = null
    private var timer: ScheduledFuture<*>? = null

    private fun prefs(c: Context) = c.getSharedPreferences("revline_external_backup_v1", Context.MODE_PRIVATE)
    private fun grant(c: Context, uri: Uri): Boolean =
        c.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }

    fun status(context: Context): String {
        val c = context.applicationContext
        val p = prefs(c)
        val raw = p.getString("folder", "") ?: ""
        val accessible = raw.isNotBlank() && runCatching { grant(c, Uri.parse(raw)) }.getOrDefault(false)
        return JSONObject().put("selected", raw.isNotBlank()).put("accessible", accessible)
            .put("enabled", p.getBoolean("enabled", false) && accessible)
            .put("folder", if (raw.isBlank()) "" else runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(raw)) }.getOrDefault("Pasta selecionada"))
            .put("message", if (raw.isNotBlank() && !accessible) "Acesso perdido. Seleciona novamente a pasta." else p.getString("message", "Sem pasta de backup"))
            .put("last", p.getLong("last", 0L)).toString()
    }

    fun select(context: Context, uri: Uri) {
        val c = context.applicationContext
        worker.execute {
            timer?.cancel(false); timer = null; pending = null
            val p = prefs(c)
            if (!grant(c, uri)) {
                p.edit().putString("message", "Sem acesso de leitura e escrita à pasta.").apply()
                return@execute
            }
            // Never enable or overwrite anything merely by selecting a folder.
            val same = p.getString("folder", "") == uri.toString()
            val edit = p.edit().putString("folder", uri.toString()).putBoolean("enabled", false)
                .putString("message", "Pasta selecionada. Recupera um backup antigo antes de ativar, se necessário.")
            if (!same) edit.remove("hash").remove("owned").remove("last")
            edit.apply()
        }
    }

    fun enable(context: Context, enabled: Boolean) {
        val c = context.applicationContext
        worker.execute {
            val p = prefs(c)
            val raw = p.getString("folder", "") ?: ""
            val ok = enabled && raw.isNotBlank() && grant(c, Uri.parse(raw))
            if (!ok) { timer?.cancel(false); timer = null; pending = null }
            p.edit().putBoolean("enabled", ok)
                .putString("message", if (ok) "Backup automático ativo" else if (enabled) "Seleciona uma pasta acessível primeiro" else "Backup automático pausado; ficheiros mantidos").apply()
        }
    }

    fun offer(context: Context, json: String, force: Boolean = false) {
        val c = context.applicationContext
        // Bound bridge input before enqueueing. The UTF-8 limit is checked again on the worker.
        if (json.length > MAX_BYTES) return
        worker.execute {
            val p = prefs(c)
            if (!p.getBoolean("enabled", false)) return@execute
            pending = json
            timer?.cancel(false)
            timer = worker.schedule({ drain(c, force) }, if (force) 0L else 2L, TimeUnit.SECONDS)
        }
    }

    fun flush(context: Context) {
        val c = context.applicationContext
        worker.execute { timer?.cancel(false); timer = null; drain(c, false) }
    }

    private fun drain(c: Context, force: Boolean) {
        val json = pending ?: return
        pending = null; timer = null
        val p = prefs(c)
        if (!p.getBoolean("enabled", false)) return
        val tree = Uri.parse(p.getString("folder", "") ?: "")
        if (!grant(c, tree)) {
            p.edit().putBoolean("enabled", false).putString("message", "Acesso à pasta perdido. Seleciona novamente.").apply()
            return
        }
        var file: Uri? = null
        try {
            val bytes = json.toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_BYTES)
            val data = JSONObject(json)
            require(data.optInt("version") == 1 && (data.optJSONArray("slots")?.length() ?: 0) in 1..20)
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
            if (!force && digest == p.getString("hash", "")) return
            val fmt = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val name = "revline-backup-" + fmt.format(Date()) + "-" + UUID.randomUUID().toString().take(8) + ".json"
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val created = DocumentsContract.createDocument(c.contentResolver, parent, "application/json", name)
                ?: error("No document")
            file = created
            c.contentResolver.openOutputStream(created, "w")?.use { it.write(bytes) } ?: error("No output")
            // Re-read and verify the actual provider contents before recording success or pruning.
            val verified = MessageDigest.getInstance("SHA-256")
            var count = 0
            c.contentResolver.openInputStream(created)?.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    count += n
                    require(count <= bytes.size)
                    verified.update(buf, 0, n)
                }
            } ?: error("No input")
            require(count == bytes.size && verified.digest().contentEquals(MessageDigest.getInstance("SHA-256").digest(bytes)))
            val old = runCatching { JSONArray(p.getString("owned", "[]") ?: "[]") }.getOrDefault(JSONArray())
            val owned = mutableListOf<String>()
            for (i in 0 until old.length()) old.optString(i).takeIf { it.isNotBlank() }?.let { owned.add(it) }
            owned.add(created.toString())
            // Persist the verified new file before attempting any retention cleanup.
            check(p.edit().putString("owned", JSONArray(owned).toString()).putString("hash", digest)
                .putLong("last", System.currentTimeMillis()).putString("message", "Backup externo verificado").commit())
            file = null
            // Only delete files created by this installation in this selected folder.
            var cleanupFailed = false
            while (owned.size > KEEP) {
                val oldest = Uri.parse(owned.first())
                if (oldest == created || !runCatching { DocumentsContract.deleteDocument(c.contentResolver, oldest) }.getOrDefault(false)) {
                    cleanupFailed = true; break
                }
                owned.removeAt(0)
            }
            p.edit().putString("owned", JSONArray(owned).toString()).apply()
            if (cleanupFailed) p.edit().putString("message", "Backup verificado; não foi possível limpar cópias antigas.").apply()
        } catch (_: Exception) {
            file?.let { runCatching { DocumentsContract.deleteDocument(c.contentResolver, it) } }
            p.edit().putString("message", "Falha no backup externo. A save local foi mantida; tenta novamente.").apply()
        }
    }
}
