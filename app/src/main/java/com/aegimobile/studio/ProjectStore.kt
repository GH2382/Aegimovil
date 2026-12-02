package com.aegimobile.studio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.UUID

data class ProjectMeta(
    val id: String,
    val name: String,
    val localFile: String,
    val lastOpened: Long,
    val mediaUri: String? = null,
    val sourceFolderUri: String? = null,
    val eventCount: Int = 0,
    val playResX: Int = 1920,
    val playResY: Int = 1080
)

class ProjectStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("aegi_projects_v1", Context.MODE_PRIVATE)
    private val projectsRoot = File(context.filesDir, "projects").apply { mkdirs() }
    private val scriptsRoot = File(context.filesDir, "automation/autoload").apply { mkdirs() }
    private val fontsRoot = File(context.filesDir, "fonts").apply { mkdirs() }

    init {
        seedBundledAutomationFiles()
    }

    private fun seedBundledAutomationFiles() {
        val names: Array<String> = runCatching { context.assets.list("automation/autoload") ?: emptyArray() }.getOrDefault(emptyArray())
        names.filter { it.endsWith(".lua", true) }.forEach { name ->
            val target = File(scriptsRoot, name)
            if (!target.exists()) {
                runCatching {
                    context.assets.open("automation/autoload/$name").use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }
    }

    fun recentProjects(): List<ProjectMeta> {
        val array = runCatching { JSONArray(prefs.getString("recent", "[]")) }.getOrDefault(JSONArray())
        val result = ArrayList<ProjectMeta>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val project = item.toMeta() ?: continue
            if (File(project.localFile).isFile) result += project
        }
        return result.sortedByDescending { it.lastOpened }
    }

    fun createEmpty(): ProjectMeta {
        val id = UUID.randomUUID().toString()
        val dir = File(projectsRoot, id).apply { mkdirs() }
        val file = File(dir, "untitled.ass")
        writeAtomic(file, AssDocument.blank().serialize())
        val meta = ProjectMeta(id, "untitled.ass", file.absolutePath, System.currentTimeMillis(), eventCount = 0)
        remember(meta)
        return meta
    }

    fun importSubtitle(uri: Uri): ProjectMeta {
        val displayName = displayName(uri) ?: "imported.ass"
        val lower = displayName.lowercase()
        require(lower.endsWith(".ass") || lower.endsWith(".ssa") || lower.endsWith(".srt")) {
            "Selecciona un archivo ASS, SSA o SRT"
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("No se pudo leer el archivo seleccionado")
        require(bytes.isNotEmpty()) { "El archivo está vacío" }
        val decoded = decodeText(bytes)
        val doc = if (lower.endsWith(".srt")) AssDocument.fromSrt(decoded) else AssDocument.parse(decoded)
        val id = UUID.randomUUID().toString()
        val dir = File(projectsRoot, id).apply { mkdirs() }
        val file = File(dir, "project.ass")
        writeAtomic(file, doc.serialize())
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val meta = ProjectMeta(id, displayName, file.absolutePath, System.currentTimeMillis(), eventCount = doc.eventCount, playResX = doc.playResX, playResY = doc.playResY)
        remember(meta)
        return meta
    }

    fun load(meta: ProjectMeta): AssDocument {
        val file = File(meta.localFile)
        require(file.isFile) { "El archivo del proyecto ya no existe" }
        return AssDocument.parse(decodeText(file.readBytes()))
    }

    fun save(meta: ProjectMeta, document: AssDocument): ProjectMeta {
        val file = File(meta.localFile)
        writeAtomic(file, document.serialize())
        val updated = meta.copy(
            lastOpened = System.currentTimeMillis(),
            eventCount = document.eventCount,
            playResX = document.playResX,
            playResY = document.playResY
        )
        remember(updated)
        return updated
    }

    fun updateStats(meta: ProjectMeta, document: AssDocument): ProjectMeta {
        val updated = meta.copy(
            lastOpened = System.currentTimeMillis(),
            eventCount = document.eventCount,
            playResX = document.playResX,
            playResY = document.playResY
        )
        remember(updated)
        return updated
    }

    fun attachMedia(meta: ProjectMeta, uri: Uri): ProjectMeta {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val updated = meta.copy(mediaUri = uri.toString(), lastOpened = System.currentTimeMillis())
        remember(updated)
        return updated
    }

    /** Searches one user-authorized SAF folder for a media file whose basename matches the subtitle. */
    fun autoAssociateMedia(meta: ProjectMeta, treeUri: Uri): ProjectMeta? {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val subtitleBase = meta.name.substringBeforeLast('.', meta.name).trim().lowercase()
        if (subtitleBase.isBlank()) return null
        val candidates = root.listFiles().filter { file ->
            if (!file.isFile) return@filter false
            val name = file.name ?: return@filter false
            val ext = name.substringAfterLast('.', "").lowercase()
            val base = name.substringBeforeLast('.', name).trim().lowercase()
            base == subtitleBase && ext in MEDIA_EXTENSIONS
        }
        val selected = candidates.sortedBy { file ->
            val ext = file.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
            if (ext in VIDEO_EXTENSIONS) 0 else 1
        }.firstOrNull() ?: return null
        val withFolder = meta.copy(sourceFolderUri = treeUri.toString())
        return attachMedia(withFolder, selected.uri)
    }

    fun forget(meta: ProjectMeta) {
        val keep = recentProjects().filterNot { it.id == meta.id }
        persist(keep)
        File(projectsRoot, meta.id).deleteRecursively()
    }

    fun saveImportedLua(uri: Uri): String {
        val name = displayName(uri) ?: "script.lua"
        require(name.lowercase().endsWith(".lua")) { "El archivo debe tener extensión .lua" }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("No se pudo leer el script")
        require(bytes.isNotEmpty()) { "El script está vacío" }
        val safeBase = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        var target = File(scriptsRoot, safeBase)
        var suffix = 2
        while (target.exists()) {
            val stem = safeBase.substringBeforeLast('.', safeBase)
            target = File(scriptsRoot, "${stem}_$suffix.lua")
            suffix++
        }
        target.writeBytes(bytes)
        return target.name
    }

    /** Stores user-selected TTF/OTF files privately; libass font-provider wiring is a separate native task. */
    fun saveImportedFont(uri: Uri): String {
        val name = displayName(uri) ?: "font.ttf"
        val extension = name.substringAfterLast('.', "").lowercase()
        require(extension == "ttf" || extension == "otf") { "Selecciona una fuente .ttf o .otf" }
        val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "font.ttf" }
        var target = File(fontsRoot, safeName)
        if (target.exists()) target = File(fontsRoot, "${System.currentTimeMillis()}_$safeName")
        val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("No se pudo leer la fuente")
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= 40L * 1024L * 1024L) { "La fuente supera el límite de 40 MB" }
                    output.write(buffer, 0, read)
                }
            }
        }
        require(target.length() > 0L) { target.delete(); "El archivo de fuente está vacío" }
        return target.name
    }

    fun installedFonts(): List<File> = fontsRoot.listFiles()
        ?.filter { it.isFile && (it.extension.equals("ttf", true) || it.extension.equals("otf", true)) }
        ?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun removeFont(name: String) {
        val target = File(fontsRoot, name)
        if (target.parentFile == fontsRoot) target.delete()
    }

    fun fontsDirectory(): File = fontsRoot

    fun installedScripts(): List<String> = scriptsRoot.listFiles()
        ?.filter { it.isFile && it.extension.equals("lua", true) }
        ?.map { it.name }
        ?.sortedBy { it.lowercase() }
        ?: emptyList()

    fun removeScript(name: String) {
        val target = File(scriptsRoot, name)
        if (target.parentFile == scriptsRoot) target.delete()
    }

    fun writeExport(uri: Uri, content: String) {
        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
            it.write(content)
        } ?: throw IllegalStateException("No se pudo escribir el archivo de destino")
    }

    private fun remember(meta: ProjectMeta) {
        val list = recentProjects().filterNot { it.id == meta.id }.toMutableList()
        list.add(0, meta)
        persist(list.take(50))
    }

    private fun persist(items: List<ProjectMeta>) {
        val json = JSONArray()
        items.forEach { meta ->
            json.put(JSONObject().apply {
                put("id", meta.id)
                put("name", meta.name)
                put("localFile", meta.localFile)
                put("lastOpened", meta.lastOpened)
                put("mediaUri", meta.mediaUri)
                put("sourceFolderUri", meta.sourceFolderUri)
                put("eventCount", meta.eventCount)
                put("playResX", meta.playResX)
                put("playResY", meta.playResY)
            })
        }
        prefs.edit().putString("recent", json.toString()).apply()
    }

    private fun displayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun writeAtomic(target: File, content: String) {
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, target.name + ".tmp")
        temporary.writeText(content, Charsets.UTF_8)
        if (target.exists()) {
            val backup = File(target.parentFile, target.name + ".bak")
            if (backup.exists()) backup.delete()
            if (!target.renameTo(backup)) throw IllegalStateException("No se pudo crear una copia de seguridad")
            if (!temporary.renameTo(target)) {
                backup.renameTo(target)
                throw IllegalStateException("No se pudo completar el guardado")
            }
            backup.delete()
        } else if (!temporary.renameTo(target)) {
            throw IllegalStateException("No se pudo finalizar el guardado")
        }
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte())
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        val start = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        val utf8 = String(bytes, start, bytes.size - start, StandardCharsets.UTF_8)
        if (!utf8.contains('\uFFFD')) return utf8
        return String(bytes, Charset.forName("windows-1252"))
    }

    private companion object {
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "3gp", "ts", "mpeg", "mpg")
        val MEDIA_EXTENSIONS = VIDEO_EXTENSIONS + setOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "opus", "wma")
    }

    private fun JSONObject.toMeta(): ProjectMeta? = runCatching {
        ProjectMeta(
            id = getString("id"),
            name = getString("name"),
            localFile = getString("localFile"),
            lastOpened = optLong("lastOpened", 0),
            mediaUri = optString("mediaUri").takeIf { it.isNotBlank() && it != "null" },
            sourceFolderUri = optString("sourceFolderUri").takeIf { it.isNotBlank() && it != "null" },
            eventCount = optInt("eventCount", 0),
            playResX = optInt("playResX", 1920),
            playResY = optInt("playResY", 1080)
        )
    }.getOrNull()
}
