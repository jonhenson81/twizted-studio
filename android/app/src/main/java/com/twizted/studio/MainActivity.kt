package com.twizted.studio

import android.os.Bundle
import android.content.Intent
import androidx.core.content.FileProvider
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.provider.OpenableColumns
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import androidx.activity.ComponentActivity
import com.jonhenson81.coreai.CoreAIClient
import com.jonhenson81.coreai.CoreAIContracts.InferenceRequest
import com.jonhenson81.coreai.CoreAIContracts.Message as CoreAIMessage
import java.util.UUID
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.NavigateBefore
import androidx.compose.material.icons.filled.NavigateNext
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private val Ink = Color(0xFF0B0915)
private val Panel = Color(0xFF171326)
private val Purple = Color(0xFFC4A7FF)
private val Muted = Color(0xFFB8B1CA)
private val Paper = Color(0xFFF7F2FF)
private val Nebula = Color(0xFF25183D)
private val Starlight = Color(0xFFE5D7FF)
private val AccentGlow = Color(0xFF8B63D9)

private data class ChapterRevision(val id: String, val createdAt: Long, val edited: Boolean, val content: String)
private data class ChapterData(val id: String, val title: String, val body: String = "", val editedBody: String = "", val revisions: List<ChapterRevision> = emptyList(), val targetWordCount: Int = 0, val pov: String = "", val writingStyle: String = "", val tone: String = "", val tense: String = "", val pacing: String = "", val instructions: String = "")
private data class BibleEntry(val id: String, val title: String, val details: String)
private data class ProjectAsset(val id: String, val name: String, val relativePath: String, val mimeType: String, val sizeBytes: Long, val sourcePath: String)
private data class GlobalCharacter(val id: String, val title: String, val details: String, val createdAt: Long = System.currentTimeMillis())
private data class LocalModelCandidate(val uri: Uri, val name: String, val sizeBytes: Long, val modifiedAt: Long)
private fun scanLocalGgufModels(context: android.content.Context, treeUri: Uri): List<LocalModelCandidate> {
    val root = DocumentFile.fromTreeUri(context, treeUri) ?: error("Could not open the selected folder.")
    val found = mutableListOf<LocalModelCandidate>()
    var visited = 0
    fun walk(directory: DocumentFile, depth: Int) {
        if (depth > 6 || visited >= 10000 || found.size >= 250) return
        directory.listFiles().forEach { child ->
            if (visited >= 10000 || found.size >= 250) return
            visited++
            if (child.isDirectory) walk(child, depth + 1)
            else if (child.isFile && child.name?.endsWith(".gguf", ignoreCase = true) == true) {
                found.add(LocalModelCandidate(child.uri, child.name ?: "Unnamed GGUF model", child.length(), child.lastModified()))
            }
        }
    }
    walk(root, 0)
    return found.sortedWith(compareByDescending<LocalModelCandidate> { it.sizeBytes }.thenBy { it.name.lowercase() })
}
private data class RemoteModelCandidate(val repository: String, val description: String, val downloads: Long, val ggufFiles: List<String>, val source: String = "Hugging Face", val url: String = "")
private fun uniqueModelDestination(folder: File, requestedName: String): File {
    val safeName = requestedName.substringAfterLast('/').substringAfterLast(92.toChar())
        .replace(Regex("[^A-Za-z0-9._ -]"), "_")
        .trim().trim('.').take(140).ifBlank { "imported-model.gguf" }
    val stem = safeName.substringBeforeLast('.', safeName).ifBlank { "model" }
    val extension = safeName.substringAfterLast('.', "gguf").let { ".$it" }
    var candidate = File(folder, safeName)
    var suffix = 2
    while (candidate.exists()) {
        candidate = File(folder, "$stem ($suffix)$extension")
        suffix++
    }
    return candidate
}

private fun modelQuantization(fileName: String): String {
    val token = Regex("(?i)(?:^|[-_.])(IQ\\d+_[A-Z0-9]+|TQ\\d+_[01]|Q\\d+_[01]|Q\\d+(?:_K)?(?:_[SML])?|F16|F32|BF16|FP16|FP32)(?=[-_.]|$)")
        .find(fileName.substringBeforeLast('.', fileName))?.groupValues?.getOrNull(1)
    return token?.uppercase() ?: "Unknown"
}

private fun modelFamilyKey(fileName: String): String {
    val stem = fileName.substringAfterLast('/').substringBeforeLast('.', fileName)
    val withoutQuant = Regex("(?i)(?:[-_.])(IQ\\d+_[A-Z0-9]+|TQ\\d+_[01]|Q\\d+_[01]|Q\\d+(?:_K)?(?:_[SML])?|F16|F32|BF16|FP16|FP32)(?=[-_.]|$)")
        .replace(stem, "")
    return withoutQuant.lowercase().replace(Regex("[^a-z0-9]"), "")
}

private fun localModelDuplicateLabel(fileName: String, localModels: List<LocalModelCandidate>): String {
    val key = modelFamilyKey(fileName)
    if (key.isBlank()) return "Duplicate status unknown"
    val matches = localModels.filter { modelFamilyKey(it.name) == key }
    if (matches.isEmpty()) return "No matching local model detected"
    val quant = modelQuantization(fileName)
    return if (matches.any { modelQuantization(it.name) == quant && quant != "Unknown" }) {
        "Same model and quantization already on device"
    } else {
        "Same model family on device in a different or unknown quantization"
    }
}
private data class StudioMessage(val role: String, val content: String, val createdAt: Long = System.currentTimeMillis())
private fun decodeStudioMessages(raw: String?): List<StudioMessage> = runCatching {
    val array = JSONArray(raw ?: "[]")
    (0 until array.length()).map { i -> val item = array.getJSONObject(i); StudioMessage(item.optString("role", "assistant"), item.optString("content"), item.optLong("createdAt")) }
}.getOrDefault(emptyList())
private fun encodeStudioMessages(items: List<StudioMessage>): String {
    val array = JSONArray()
    items.forEach { array.put(JSONObject().put("role", it.role).put("content", it.content).put("createdAt", it.createdAt)) }
    return array.toString()
}

private data class GlobalCharacterLoadResult(val characters: List<GlobalCharacter>, val canAutosave: Boolean, val error: String = "")

private fun decodeGlobalCharacters(raw: String?): List<GlobalCharacter> {
    val array = JSONArray(raw ?: "[]")
    val ids = mutableSetOf<String>()
    return (0 until array.length()).map { i ->
        val item = array.getJSONObject(i)
        val id = item.optString("id").trim()
        val title = item.optString("title").trim()
        require(id.isNotBlank()) { "Global character ${i + 1} is missing its ID." }
        require(title.isNotBlank()) { "Global character ${i + 1} is missing its name." }
        require(ids.add(id)) { "Duplicate global character ID: $id." }
        GlobalCharacter(id, title, item.optString("details"), item.optLong("createdAt"))
    }
}

private fun loadGlobalCharactersSafely(raw: String?): GlobalCharacterLoadResult {
    if (raw.isNullOrBlank()) return GlobalCharacterLoadResult(emptyList(), true)
    return runCatching { decodeGlobalCharacters(raw) }.fold(
        onSuccess = { GlobalCharacterLoadResult(it, true) },
        onFailure = { error -> GlobalCharacterLoadResult(emptyList(), false,
            "The global character collection could not be read. Its original data is preserved. Import a valid full-workspace backup to recover it. Details: ${error.localizedMessage ?: "invalid saved data"}") }
    )
}

private fun encodeGlobalCharacters(items: List<GlobalCharacter>): String {
    val array = JSONArray()
    items.forEach { array.put(JSONObject().put("id", it.id).put("title", it.title).put("details", it.details).put("createdAt", it.createdAt)) }
    return array.toString()
}

private data class WorkspaceBackup(
    val projects: List<ProjectData>,
    val globalCharacters: List<GlobalCharacter>,
    val studioChats: Map<String, String>,
    val editorFontSize: Int,
    val isLegacy: Boolean,
    val assetContents: Map<String, String> = emptyMap()
)

private fun encodeWorkspaceBackup(
    projects: List<ProjectData>,
    globalCharacters: List<GlobalCharacter>,
    prefs: android.content.SharedPreferences,
    editorFontSize: Int,
    filesDir: File
): String {
    val chats = JSONObject()
    prefs.all.forEach { (key, value) ->
        if (key.startsWith("studio_chat_") && value is String) {
            chats.put(key.removePrefix("studio_chat_"), JSONArray(value))
        }
    }
    val assetContents = JSONObject()
    var totalAssetBytes = 0L
    projects.forEach { project ->
        project.assets.forEach { asset ->
            val canonicalRoot = File(filesDir, "imported-assets").canonicalFile
            val assetFile = File(filesDir, asset.relativePath).canonicalFile
            require(assetFile.path.startsWith(canonicalRoot.path + File.separator) && assetFile.isFile) {
                "Attachment ${asset.name} is missing or outside its book storage folder."
            }
            totalAssetBytes += assetFile.length()
            require(totalAssetBytes <= 40L * 1024L * 1024L) { "Attachments exceed the 40 MB complete-backup limit." }
            val key = "${project.id}/${asset.relativePath}"
            assetContents.put(key, android.util.Base64.encodeToString(assetFile.readBytes(), android.util.Base64.NO_WRAP))
        }
    }
    return JSONObject()
        .put("format", "twizted-studio-workspace")
        .put("version", 3)
        .put("assetContents", assetContents)
        .put("projects", JSONArray(encodeProjects(projects)))
        .put("globalCharacters", JSONArray(encodeGlobalCharacters(globalCharacters)))
        .put("studioChats", chats)
        .put("editorFontSize", editorFontSize.coerceIn(14, 22))
        .toString(2)
}

private fun decodeWorkspaceBackup(raw: String, prefs: android.content.SharedPreferences): WorkspaceBackup {
    val trimmed = raw.trimStart()
    if (trimmed.startsWith("[")) {
        val projects = decodeProjects(raw, prefs)
        val existingChats = prefs.all.filter { it.key.startsWith("studio_chat_") && it.value is String }
            .mapKeys { it.key.removePrefix("studio_chat_") }.mapValues { it.value as String }
        return WorkspaceBackup(
            projects,
            emptyList(),
            existingChats,
            prefs.getInt("editor_font_size", 16).coerceIn(14, 22),
            true
        )
    }
    val root = JSONObject(raw)
    require(root.optString("format") == "twizted-studio-workspace") { "This is not a Twizted Studio workspace backup." }
    require(root.optInt("version") in 2..3) { "This workspace backup version is not supported." }
    val projectsJson = root.optJSONArray("projects") ?: error("Workspace backup has no project list.")
    val restoredProjects = decodeProjects(projectsJson.toString(), prefs)
    val charactersJson = root.optJSONArray("globalCharacters") ?: error("Workspace backup has no global character collection.")
    val restoredCharacters = decodeGlobalCharacters(charactersJson.toString())
    val chatsJson = root.optJSONObject("studioChats") ?: error("Workspace backup has no Ideas Studio conversations section.")
    val chats = mutableMapOf<String, String>()
    val keys = chatsJson.keys()
    while (keys.hasNext()) {
        val projectId = keys.next()
        require(projectId.isNotBlank()) { "Workspace backup contains a conversation with an empty book ID." }
        val messages = chatsJson.optJSONArray(projectId) ?: error("Ideas Studio conversation for $projectId is invalid.")
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index) ?: error("Message ${index + 1} in conversation $projectId is invalid.")
            require(message.optString("role").isNotBlank() && message.optString("content").isNotBlank()) {
                "Message ${index + 1} in conversation $projectId is incomplete."
            }
        }
        chats[projectId] = messages.toString()
    }
    val assetContents = mutableMapOf<String, String>()
    val assetsJson = root.optJSONObject("assetContents") ?: JSONObject()
    val assetKeys = assetsJson.keys()
    var totalAssetBytes = 0L
    while (assetKeys.hasNext()) {
        val key = assetKeys.next()
        val encoded = assetsJson.optString(key)
        val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
        totalAssetBytes += bytes.size
        require(bytes.isNotEmpty() && totalAssetBytes <= 40L * 1024L * 1024L) { "Backup attachments are empty or exceed the 40 MB limit." }
        assetContents[key] = encoded
    }
    return WorkspaceBackup(restoredProjects, restoredCharacters, chats,
        root.optInt("editorFontSize", 16).coerceIn(14, 22), false, assetContents)
}
private data class ProjectData(
    val id: String,
    val title: String,
    val chapters: List<ChapterData>,
    val characters: String = "",
    val locations: String = "",
    val lore: String = "",
    val characterEntries: List<BibleEntry> = emptyList(),
    val locationEntries: List<BibleEntry> = emptyList(),
    val loreEntries: List<BibleEntry> = emptyList(),
    val author: String = "",
    val series: String = "",
    val genre: String = "",
    val synopsis: String = "",
    val status: String = "Draft",
    val researchEntries: List<BibleEntry> = emptyList(),
    val notes: String = "",
    val dedication: String = "",
    val copyright: String = "",
    val acknowledgements: String = "",
    val targetChapterCount: Int = 0,
    val targetWordCount: Int = 0,
    val writingStyle: String = "",
    val tone: String = "",
    val pov: String = "",
    val tense: String = "",
    val pacing: String = "",
    val narrativeVoice: String = "",
    val descriptionLevel: String = "",
    val dialogueStyle: String = "",
    val automationInstructions: String = "",
    val assets: List<ProjectAsset> = emptyList(),
    val planningEntries: List<BibleEntry> = emptyList(),
    val draftEntries: List<BibleEntry> = emptyList()
)

private fun validateProjectBackup(raw: String) {
    val array = JSONArray(raw)
    require(array.length() > 0) { "Backup contains no book projects." }
    for (index in 0 until array.length()) {
        val project = array.optJSONObject(index) ?: error("Backup project ${index + 1} is not a valid object.")
        require(project.optString("id").isNotBlank()) { "Backup project ${index + 1} is missing its ID." }
        require(project.optString("title").isNotBlank()) { "Backup project ${index + 1} is missing its title." }
        val chapters = project.optJSONArray("chapters")
            ?: error("Backup project ${index + 1} has no chapter list.")
        for (chapterIndex in 0 until chapters.length()) {
            val chapter = chapters.optJSONObject(chapterIndex)
                ?: error("Chapter ${chapterIndex + 1} in project ${index + 1} is invalid.")
            require(chapter.optString("title").isNotBlank()) {
                "Chapter ${chapterIndex + 1} in project ${index + 1} is missing its title."
            }
        }
    }
}

private data class ProjectLoadResult(
    val projects: List<ProjectData>,
    val canAutosave: Boolean,
    val error: String = ""
)

private fun loadProjectsSafely(raw: String?, prefs: android.content.SharedPreferences): ProjectLoadResult {
    if (raw.isNullOrBlank()) return ProjectLoadResult(decodeProjects(raw, prefs), true)
    return runCatching { decodeProjects(raw, prefs) }.fold(
        onSuccess = { ProjectLoadResult(it, true) },
        onFailure = { error ->
            ProjectLoadResult(
                listOf(ProjectData("recovery-required", "Recovery required",
                    listOf(ChapterData("recovery-required-chapter", "Saved data could not be opened")))),
                false,
                "Saved book data could not be read. Your original data has been preserved. Import a valid backup or restore a recovery snapshot before editing. Details: ${error.localizedMessage ?: "invalid saved data"}"
            )
        }
    )
}

private fun decodeProjects(raw: String?, prefs: android.content.SharedPreferences): List<ProjectData> {
    if (raw.isNullOrBlank()) {
        val oldTitle = prefs.getString("project", "My first book") ?: "My first book"
        val oldChapter = prefs.getString("chapter", "Chapter One") ?: "Chapter One"
        val oldCharacters = prefs.getString("characters", "") ?: ""
        val oldLocations = prefs.getString("locations", "") ?: ""
        val oldLore = prefs.getString("lore", "") ?: ""
        return listOf(ProjectData(
            "project-1", oldTitle,
            listOf(ChapterData("chapter-1", oldChapter, prefs.getString("manuscript", "") ?: "")),
            oldCharacters, oldLocations, oldLore,
            if (oldCharacters.isNotBlank()) listOf(BibleEntry("legacy-characters", "Imported notes", oldCharacters)) else emptyList(),
            if (oldLocations.isNotBlank()) listOf(BibleEntry("legacy-locations", "Imported notes", oldLocations)) else emptyList(),
            if (oldLore.isNotBlank()) listOf(BibleEntry("legacy-lore", "Imported notes", oldLore)) else emptyList()
        ))
    }

    val array = JSONArray(raw)
    require(array.length() > 0) { "Saved project list is empty." }
    val projectIds = mutableSetOf<String>()
    return (0 until array.length()).map { i ->
        val p = array.getJSONObject(i)
        val projectId = p.optString("id").trim()
        val projectTitle = p.optString("title").trim()
        require(projectId.isNotBlank()) { "Project ${i + 1} is missing its ID." }
        require(projectTitle.isNotBlank()) { "Project ${i + 1} is missing its title." }
        require(projectIds.add(projectId)) { "Duplicate project ID: $projectId." }
        val chaptersJson = p.optJSONArray("chapters") ?: error("Project ${i + 1} has no valid chapter list.")
        val chapterIds = mutableSetOf<String>()
        val chapters = (0 until chaptersJson.length()).map { j ->
            val chapter = chaptersJson.getJSONObject(j)
            val chapterId = chapter.optString("id").trim()
            val chapterTitle = chapter.optString("title").trim()
            require(chapterId.isNotBlank()) { "Chapter ${j + 1} in project ${i + 1} is missing its ID." }
            require(chapterTitle.isNotBlank()) { "Chapter ${j + 1} in project ${i + 1} is missing its title." }
            require(chapterIds.add(chapterId)) { "Duplicate chapter ID in project $projectTitle: $chapterId." }
            val revisionsJson = chapter.optJSONArray("revisions") ?: JSONArray()
            val revisions = (0 until revisionsJson.length()).map { k ->
                val revision = revisionsJson.getJSONObject(k)
                ChapterRevision(revision.optString("id", "revision-$k"), revision.optLong("createdAt"), revision.optBoolean("edited"), revision.optString("content"))
            }
            ChapterData(chapterId, chapterTitle, chapter.optString("body"), chapter.optString("editedBody"), revisions, chapter.optInt("targetWordCount"), chapter.optString("pov"), chapter.optString("writingStyle"), chapter.optString("tone"), chapter.optString("tense"), chapter.optString("pacing"), chapter.optString("instructions"))
        }
        fun readEntries(key: String, legacy: String): List<BibleEntry> {
            val stored = p.optJSONArray(key)
            if (stored != null) return (0 until stored.length()).map { index ->
                val entry = stored.getJSONObject(index)
                val entryId = entry.optString("id", "$key-$index").trim()
                val entryTitle = entry.optString("title", "Untitled entry").trim()
                require(entryId.isNotBlank() && entryTitle.isNotBlank()) { "Invalid $key entry in $projectTitle." }
                BibleEntry(entryId, entryTitle, entry.optString("details"))
            }
            require(!p.has(key)) { "Project $projectTitle contains an invalid $key list." }
            return if (legacy.isNotBlank()) listOf(BibleEntry("legacy-$key", "Imported notes", legacy)) else emptyList()
        }
        val characters = p.optString("characters")
        val locations = p.optString("locations")
        val lore = p.optString("lore")
        ProjectData(projectId, projectTitle, chapters,
            characters, locations, lore,
            readEntries("characterEntries", characters),
            readEntries("locationEntries", locations),
            readEntries("loreEntries", lore),
            p.optString("author"), p.optString("series"), p.optString("genre"), p.optString("synopsis"), p.optString("status", "Draft"),
            readEntries("researchEntries", p.optString("research")), p.optString("notes"),
            p.optString("dedication"), p.optString("copyright"), p.optString("acknowledgements"),
            p.optInt("targetChapterCount"), p.optInt("targetWordCount"), p.optString("writingStyle"), p.optString("tone"),
            p.optString("pov"), p.optString("tense"), p.optString("pacing"), p.optString("narrativeVoice"),
            p.optString("descriptionLevel"), p.optString("dialogueStyle"), p.optString("automationInstructions"),
            (0 until (p.optJSONArray("assets")?.length() ?: 0)).map { index ->
                val asset = p.getJSONArray("assets").getJSONObject(index)
                ProjectAsset(asset.optString("id"), asset.optString("name"), asset.optString("relativePath"),
                    asset.optString("mimeType"), asset.optLong("sizeBytes"), asset.optString("sourcePath"))
            }).copy(
                planningEntries = readEntries("planningEntries", ""),
                draftEntries = readEntries("draftEntries", "")
            )
    }
}

private fun encodeProjects(projects: List<ProjectData>): String {
    val array = JSONArray()
    projects.forEach { p ->
        val chapters = JSONArray()
        p.chapters.forEach { c ->
            val revisions = JSONArray()
            c.revisions.forEach { revision ->
                revisions.put(JSONObject().put("id", revision.id).put("createdAt", revision.createdAt).put("edited", revision.edited).put("content", revision.content))
            }
            chapters.put(JSONObject().put("id", c.id).put("title", c.title).put("body", c.body).put("editedBody", c.editedBody).put("revisions", revisions)
                .put("targetWordCount", c.targetWordCount).put("pov", c.pov).put("writingStyle", c.writingStyle)
                .put("tone", c.tone).put("tense", c.tense).put("pacing", c.pacing).put("instructions", c.instructions))
        }
        fun entriesJson(entries: List<BibleEntry>): JSONArray {
            val result = JSONArray()
            entries.forEach { entry -> result.put(JSONObject().put("id", entry.id).put("title", entry.title).put("details", entry.details)) }
            return result
        }
        val assets = JSONArray()
        p.assets.forEach { asset ->
            assets.put(JSONObject().put("id", asset.id).put("name", asset.name).put("relativePath", asset.relativePath)
                .put("mimeType", asset.mimeType).put("sizeBytes", asset.sizeBytes).put("sourcePath", asset.sourcePath))
        }
        array.put(JSONObject().put("id", p.id).put("title", p.title).put("chapters", chapters).put("assets", assets)
            .put("characters", p.characters).put("locations", p.locations).put("lore", p.lore)
            .put("characterEntries", entriesJson(p.characterEntries))
            .put("locationEntries", entriesJson(p.locationEntries))
            .put("loreEntries", entriesJson(p.loreEntries))
            .put("researchEntries", entriesJson(p.researchEntries))
            .put("planningEntries", entriesJson(p.planningEntries))
            .put("draftEntries", entriesJson(p.draftEntries)).put("notes", p.notes)
            .put("dedication", p.dedication).put("copyright", p.copyright).put("acknowledgements", p.acknowledgements)
            .put("author", p.author).put("series", p.series).put("genre", p.genre)
            .put("synopsis", p.synopsis).put("status", p.status)
            .put("targetChapterCount", p.targetChapterCount).put("targetWordCount", p.targetWordCount)
            .put("writingStyle", p.writingStyle).put("tone", p.tone).put("pov", p.pov).put("tense", p.tense)
            .put("pacing", p.pacing).put("narrativeVoice", p.narrativeVoice).put("descriptionLevel", p.descriptionLevel)
            .put("dialogueStyle", p.dialogueStyle).put("automationInstructions", p.automationInstructions))
    }
    return array.toString()
}

class MainActivity : ComponentActivity() {
    companion object { init { System.loadLibrary("twizted_llama") } }
    external fun nativeEngineVersion(): String
    external fun nativeGenerate(modelPath: String, prompt: String, maxTokens: Int, threads: Int): String
    external fun nativeReleaseModel()

    private val coreAiInferenceProvider by lazy {
        TwiztedCoreAIInferenceProvider(::nativeGenerate)
    }
    private val coreAiClient by lazy {
        CoreAIClient(
            "com.twizted.studio",
            "0.1.156",
            CoreAIClient.Services(coreAiInferenceProvider, null, null, null, null, null, null)
        )
    }

    private fun generateWithCoreAI(modelPath: String, prompt: String, maxTokens: Int): String {
        val request = InferenceRequest(
            modelPath,
            listOf(CoreAIMessage("user", prompt)),
            maxTokens,
            0.65,
            UUID.randomUUID().toString()
        )
        return coreAiClient.generate(request).toCompletableFuture().get().text
    }

    private var incomingSharedModelUri by mutableStateOf<Uri?>(null)

    private fun extractSharedModelUri(source: android.content.Intent?): Uri? {
        if (source == null) return null
        if (source.action != android.content.Intent.ACTION_SEND &&
            source.action != android.content.Intent.ACTION_VIEW) return null
        @Suppress("DEPRECATION")
        val streamUri = if (android.os.Build.VERSION.SDK_INT >= 33) {
            source.getParcelableExtra(android.content.Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            source.getParcelableExtra<Uri>(android.content.Intent.EXTRA_STREAM)
        }
        // Accept all standard Android handoff locations. Some OEM/share
        // implementations preserve data/ClipData but drop EXTRA_STREAM.
        return streamUri
            ?: source.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: source.data
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingSharedModelUri = extractSharedModelUri(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incomingSharedModelUri = extractSharedModelUri(intent)
        val prefs = getSharedPreferences("twizted_writer_local", MODE_PRIVATE)
        val engineVer = runCatching { nativeEngineVersion() }.getOrDefault("Native engine unavailable")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel, primary = Purple, onBackground = Paper, onSurface = Paper)) {
                val initialProjectLoad = remember { loadProjectsSafely(prefs.getString("projects_json", null), prefs) }
                var projects by remember { mutableStateOf(initialProjectLoad.projects) }
                var projectDataSafeToSave by remember { mutableStateOf(initialProjectLoad.canAutosave) }
                val initialGlobalCharacterLoad = remember { loadGlobalCharactersSafely(prefs.getString("global_characters_json", null)) }
                var globalCharacters by remember { mutableStateOf(initialGlobalCharacterLoad.characters) }
                var globalCharactersSafeToSave by remember { mutableStateOf(initialGlobalCharacterLoad.canAutosave) }
                var showGlobalCharacters by remember { mutableStateOf(false) }
                var showGlobalCharacterEditor by remember { mutableStateOf(false) }
                var editingGlobalCharacterId by remember { mutableStateOf<String?>(null) }
                var draftGlobalCharacterTitle by remember { mutableStateOf("") }
                var draftGlobalCharacterDetails by remember { mutableStateOf("") }
                var globalCharacterError by remember { mutableStateOf("") }
                var pendingDeleteGlobalCharacterId by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(globalCharacters, globalCharactersSafeToSave) {
                    if (globalCharactersSafeToSave) withContext(Dispatchers.IO) {
                        prefs.edit().putString("global_characters_json", encodeGlobalCharacters(globalCharacters)).commit()
                    }
                }
                var selectedProjectId by remember { mutableStateOf(projects.first().id) }
                var selectedChapterId by remember { mutableStateOf(projects.first().chapters.firstOrNull()?.id.orEmpty()) }
                var showChapterPicker by remember { mutableStateOf(false) }
                var chapterSearchQuery by remember { mutableStateOf("") }
                var pendingDeleteProjectId by remember { mutableStateOf<String?>(null) }
                var pendingDeleteChapterId by remember { mutableStateOf<String?>(null) }
                var activeTab by remember { mutableStateOf("Library") }
                var activeWritingView by remember { mutableStateOf("Manuscript") }
                var librarySearchQuery by remember { mutableStateOf("") }
                var saved by remember { mutableStateOf(true) }
                var ioMessage by remember { mutableStateOf(listOf(initialProjectLoad.error, initialGlobalCharacterLoad.error).filter { it.isNotBlank() }.joinToString(" ")) }
                var modelPath by remember { mutableStateOf(prefs.getString("model_path", "") ?: "") }
                var privateModelFiles by remember {
                    mutableStateOf(
                        File(filesDir, "models").listFiles()
                            ?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
                            ?.sortedBy { it.name.lowercase() } ?: emptyList()
                    )
                }
                var savedModelFolderUri by remember { mutableStateOf(prefs.getString("model_folder_uri", "") ?: "") }
                var localModelCandidates by remember { mutableStateOf<List<LocalModelCandidate>>(emptyList()) }
                var localModelSearchQuery by remember { mutableStateOf("") }
                var modelScanMessage by remember { mutableStateOf("") }
                var modelCatalogQuery by remember { mutableStateOf("") }
                var remoteModelResults by remember { mutableStateOf<List<RemoteModelCandidate>>(emptyList()) }
                var modelCatalogMessage by remember { mutableStateOf("") }
                var modelCatalogBusy by remember { mutableStateOf(false) }
                var directModelUrl by remember { mutableStateOf("") }
                var directDownloadMessage by remember { mutableStateOf("") }
                var directDownloadBusy by remember { mutableStateOf(false) }
                var directDownloadReceivedBytes by remember { mutableLongStateOf(0L) }
                var directDownloadTotalBytes by remember { mutableLongStateOf(-1L) }
                var pendingDeleteModelPath by remember { mutableStateOf<String?>(null) }
                var showGitHubImport by remember { mutableStateOf(false) }
                var githubRepositoryUrl by remember { mutableStateOf("") }
                var githubBranch by remember { mutableStateOf("") }
                var githubFolder by remember { mutableStateOf("") }
                var githubToken by remember { mutableStateOf("") }
                var githubImportBusy by remember { mutableStateOf(false) }
                var githubImportError by remember { mutableStateOf("") }
                var githubScan by remember { mutableStateOf<GitHubBookScan?>(null) }
                var githubLoadedFiles by remember { mutableStateOf<List<GitHubBookFile>>(emptyList()) }
                var aiPrompt by remember { mutableStateOf("") }
                var aiResult by remember { mutableStateOf("") }
                var aiResultContext by remember { mutableStateOf("") }
                var aiBusy by remember { mutableStateOf(false) }
                var aiMaxTokens by remember { mutableStateOf(180) }
                var showAiReplaceConfirm by remember { mutableStateOf(false) }
                var pendingBookExport by remember { mutableStateOf<String?>(null) }
                var pendingBookPdf by remember { mutableStateOf<Pair<ProjectData, Boolean>?>(null) }
                var pendingBookEpub by remember { mutableStateOf<Pair<ProjectData, Boolean>?>(null) }
                val coroutineScope = rememberCoroutineScope()
                val clipboardManager = LocalClipboardManager.current
                var showNewProject by remember { mutableStateOf(false) }
                var showNewChapter by remember { mutableStateOf(false) }
                var draftName by remember { mutableStateOf("") }
                var selectedBibleCategory by remember { mutableStateOf("Characters") }
                var bibleSearchQuery by remember { mutableStateOf("") }
                var bibleSortAlphabetically by remember { mutableStateOf(false) }
                var bibleEntryError by remember { mutableStateOf("") }
                var pendingDeleteBibleEntryId by remember { mutableStateOf<String?>(null) }
                var showBibleEntryDialog by remember { mutableStateOf(false) }
                var editingBibleEntryId by remember { mutableStateOf<String?>(null) }
                var draftBibleTitle by remember { mutableStateOf("") }
                var draftBibleDetails by remember { mutableStateOf("") }
                var showProjectDetails by remember { mutableStateOf(false) }
                var showRecoveryDialog by remember { mutableStateOf(false) }
                var recoveryChoices by remember { mutableStateOf<List<File>>(emptyList()) }
                var showRevisionDialog by remember { mutableStateOf(false) }
                var showFindReplace by remember { mutableStateOf(false) }
                var showExportMenu by remember { mutableStateOf(false) }
                var showAppMenu by remember { mutableStateOf(false) }
                var showAboutDialog by remember { mutableStateOf(false) }
                var showWritingPreferences by remember { mutableStateOf(false) }
                var focusWritingMode by remember { mutableStateOf(false) }
                var showWritingReferences by remember { mutableStateOf(false) }
                var showAiContextPreview by remember { mutableStateOf(false) }
                var selectedAiReferenceCategories by remember { mutableStateOf(setOf("Characters", "Locations", "Lore", "Research", "Planning")) }
                var aiTaskMode by remember { mutableStateOf("Writing") }
                var studioPrompt by remember { mutableStateOf("") }
                var studioMessages by remember { mutableStateOf(decodeStudioMessages(prefs.getString("studio_chat_${projects.first().id}", "[]"))) }
                var studioChatLoadedForProject by remember { mutableStateOf(projects.first().id) }
                var pendingWorkspaceBackup by remember { mutableStateOf<WorkspaceBackup?>(null) }
                var writingReferenceCategory by remember { mutableStateOf("Characters") }
                var editorFontSize by remember { mutableIntStateOf(prefs.getInt("editor_font_size", 16).coerceIn(14, 22)) }
                LaunchedEffect(editorFontSize) { prefs.edit().putInt("editor_font_size", editorFontSize).apply() }
                var findText by remember { mutableStateOf("") }
                var replaceText by remember { mutableStateOf("") }
                var revisionChoices by remember { mutableStateOf<List<ChapterRevision>>(emptyList()) }
                var editingProjectId by remember { mutableStateOf<String?>(null) }
                var draftAuthor by remember { mutableStateOf("") }
                var draftSeries by remember { mutableStateOf("") }
                var draftGenre by remember { mutableStateOf("") }
                var draftSynopsis by remember { mutableStateOf("") }
                var draftDedication by remember { mutableStateOf("") }
                var draftCopyright by remember { mutableStateOf("") }
                var draftAcknowledgements by remember { mutableStateOf("") }
                var draftStatus by remember { mutableStateOf("Draft") }
                var draftTargetChapters by remember { mutableStateOf("") }
                var draftTargetWords by remember { mutableStateOf("") }
                var draftWritingStyle by remember { mutableStateOf("") }
                var draftTone by remember { mutableStateOf("") }
                var draftPov by remember { mutableStateOf("") }
                var draftTense by remember { mutableStateOf("") }
                var draftPacing by remember { mutableStateOf("") }
                var draftNarrativeVoice by remember { mutableStateOf("") }
                var draftDescriptionLevel by remember { mutableStateOf("") }
                var draftDialogueStyle by remember { mutableStateOf("") }
                var draftAutomationInstructions by remember { mutableStateOf("") }
                var showChapterDirection by remember { mutableStateOf(false) }
                var draftChapterTargetWords by remember { mutableStateOf("") }
                var draftChapterPov by remember { mutableStateOf("") }
                var draftChapterStyle by remember { mutableStateOf("") }
                var draftChapterTone by remember { mutableStateOf("") }
                var draftChapterTense by remember { mutableStateOf("") }
                var draftChapterPacing by remember { mutableStateOf("") }
                var draftChapterInstructions by remember { mutableStateOf("") }
                val screenWidthDp = LocalConfiguration.current.screenWidthDp
                val wideLayout = screenWidthDp >= 600
                LaunchedEffect(selectedProjectId) {
                    studioMessages = decodeStudioMessages(prefs.getString("studio_chat_$selectedProjectId", "[]"))
                    studioChatLoadedForProject = selectedProjectId
                }
                LaunchedEffect(selectedProjectId, studioMessages, studioChatLoadedForProject) {
                    if (studioChatLoadedForProject == selectedProjectId) {
                        prefs.edit().putString("studio_chat_$selectedProjectId", encodeStudioMessages(studioMessages.takeLast(40))).apply()
                    }
                }
                LaunchedEffect(selectedProjectId, selectedChapterId, activeWritingView) {
                    showFindReplace = false
                    findText = ""
                    replaceText = ""
                }
                LaunchedEffect(selectedProjectId, selectedChapterId, activeWritingView) {
                    aiResult = ""
                    aiResultContext = ""
                    showAiReplaceConfirm = false
                }
                val project = projects.firstOrNull { it.id == selectedProjectId } ?: projects.first()
                val chapter = project.chapters.firstOrNull { it.id == selectedChapterId } ?: project.chapters.firstOrNull()

                fun updateProject(transform: (ProjectData) -> ProjectData) {
                    projects = projects.map { if (it.id == project.id) transform(it) else it }
                }
                fun updateChapter(transform: (ChapterData) -> ChapterData) {
                    updateProject { p -> p.copy(chapters = p.chapters.map { if (it.id == chapter?.id) transform(it) else it }) }
                }
                fun bibleEntries(category: String): List<BibleEntry> = when (category) {
                    "Characters" -> project.characterEntries
                    "Locations" -> project.locationEntries
                    "Lore" -> project.loreEntries
                    "Planning" -> project.planningEntries
                    "Drafts" -> project.draftEntries
                    else -> project.researchEntries
                }
                fun updateBibleEntries(category: String, transform: (List<BibleEntry>) -> List<BibleEntry>) {
                    updateProject { p ->
                        when (category) {
                            "Characters" -> p.copy(characterEntries = transform(p.characterEntries), characters = "")
                            "Locations" -> p.copy(locationEntries = transform(p.locationEntries), locations = "")
                            "Lore" -> p.copy(loreEntries = transform(p.loreEntries), lore = "")
                            "Planning" -> p.copy(planningEntries = transform(p.planningEntries))
                            "Drafts" -> p.copy(draftEntries = transform(p.draftEntries))
                            else -> p.copy(researchEntries = transform(p.researchEntries))
                        }
                    }
                }

                val backupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                    if (uri != null) {
                        runCatching {
                            require(projectDataSafeToSave) { "Book data needs recovery before a complete backup can be created." }
                            require(globalCharactersSafeToSave) { "The global character collection needs recovery before a complete backup can be created." }
                            val backup = encodeWorkspaceBackup(projects, globalCharacters, prefs, editorFontSize, filesDir)
                            contentResolver.openOutputStream(uri)?.use { it.write(backup.toByteArray(Charsets.UTF_8)) }
                                ?: error("Could not open the backup destination")
                        }.onSuccess { ioMessage = "Complete workspace backup exported, including books, Story Bible data, chats, settings, and ${projects.sumOf { it.assets.size }} attachments." }
                            .onFailure { ioMessage = "Backup export failed: ${it.localizedMessage ?: "unknown error"}" }
                    }
                }
                val backupImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        runCatching {
                            val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                ?: error("Could not read the selected backup")
                            decodeWorkspaceBackup(raw, prefs)
                        }.onSuccess { pendingWorkspaceBackup = it }
                            .onFailure { ioMessage = "Backup import failed: ${it.localizedMessage ?: "invalid backup"}" }
                    }
                }
                val manuscriptExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                    if (uri != null && chapter != null) {
                        runCatching {
                            contentResolver.openOutputStream(uri)?.use { output -> output.write((if (activeWritingView == "Edited") chapter.editedBody else chapter.body).toByteArray(Charsets.UTF_8)) }
                                ?: error("Could not open the export destination")
                        }.onSuccess { ioMessage = "${activeWritingView} exported successfully." }
                            .onFailure { ioMessage = "Text export failed: ${it.localizedMessage ?: "unknown error"}" }
                    }
                }
                val bookExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                    if (uri != null) {
                        runCatching {
                            val content = pendingBookExport ?: error("No book content was prepared")
                            contentResolver.openOutputStream(uri)?.use { output -> output.write(content.toByteArray(Charsets.UTF_8)) }
                                ?: error("Could not open the book export destination")
                        }.onSuccess { ioMessage = "Complete book exported successfully." }
                            .onFailure { ioMessage = "Book export failed: ${it.localizedMessage ?: "unknown error"}" }
                    }
                    pendingBookExport = null
                }
                val bookEpubExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/epub+zip")) { uri ->
                    if (uri != null) {
                        runCatching {
                            val pending = pendingBookEpub ?: error("No book was prepared")
                            contentResolver.openOutputStream(uri)?.use { output -> writeBookEpub(output, pending.first, pending.second) }
                                ?: error("Could not open the EPUB destination")
                        }.onSuccess { ioMessage = "EPUB book exported successfully." }
                            .onFailure { ioMessage = "EPUB export failed: ${it.localizedMessage ?: "unknown error"}" }
                    }
                    pendingBookEpub = null
                }
                val bookPdfExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
                    if (uri != null) {
                        runCatching {
                            val pending = pendingBookPdf ?: error("No book content was prepared")
                            contentResolver.openOutputStream(uri)?.use { output -> writeBookPdf(output, pending.first, pending.second) }
                                ?: error("Could not open the PDF destination")
                        }.onSuccess { ioMessage = "Print-ready book PDF exported successfully." }
                            .onFailure { ioMessage = "PDF export failed: ${it.localizedMessage ?: "unknown error"}" }
                    }
                    pendingBookPdf = null
                }
                val searchOnlineModels: () -> Unit = {
                    val query = modelCatalogQuery.trim()
                    if (query.isBlank()) {
                        modelCatalogMessage = "Enter a model name or capability to search."
                    } else {
                        modelCatalogBusy = true
                        modelCatalogMessage = "Searching the saved device folder, Hugging Face, and GitHub independently…"
                        coroutineScope.launch {
                            val (found, failures, localScan) = withContext(Dispatchers.IO) {
                                val found = mutableListOf<RemoteModelCandidate>()
                                val failures = mutableListOf<String>()
                                val localScan = if (savedModelFolderUri.isNotBlank()) {
                                    runCatching { scanLocalGgufModels(this@MainActivity, Uri.parse(savedModelFolderUri)) }
                                        .fold({ it to "" }, { emptyList<LocalModelCandidate>() to (it.localizedMessage ?: "saved folder unavailable") })
                                } else emptyList<LocalModelCandidate>() to "No folder access saved yet. Use Find on device once to include a folder."
                                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                                runCatching {
                                    val request = okhttp3.Request.Builder()
                                        .url("https://huggingface.co/api/models?search=$encoded&sort=downloads&direction=-1&limit=100&expand%5B%5D=siblings&expand%5B%5D=downloads&expand%5B%5D=pipeline_tag")
                                        .header("User-Agent", "TwiztedStudio/0.1").build()
                                    okhttp3.OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(25)).build()
                                        .newCall(request).execute().use { response ->
                                            if (!response.isSuccessful) error("HTTP ${response.code}")
                                            val array = JSONArray(response.body?.string() ?: error("empty response"))
                                            (0 until array.length()).mapNotNull { index ->
                                                val item = array.optJSONObject(index) ?: return@mapNotNull null
                                                val id = item.optString("id").ifBlank { item.optString("modelId") }
                                                if (id.isBlank()) return@mapNotNull null
                                                val siblings = item.optJSONArray("siblings") ?: JSONArray()
                                                val gguf = (0 until siblings.length()).mapNotNull { i ->
                                                    siblings.optJSONObject(i)?.optString("rfilename").orEmpty()
                                                        .takeIf { it.endsWith(".gguf", ignoreCase = true) }
                                                }
                                                if (gguf.isEmpty()) return@mapNotNull null
                                                RemoteModelCandidate(id, item.optString("pipeline_tag", "GGUF model"),
                                                    item.optLong("downloads", 0L), gguf, "Hugging Face", "https://huggingface.co/$id")
                                            }
                                        }
                                }.onSuccess { found.addAll(it) }
                                    .onFailure { failures.add("Hugging Face popular search: ${it.localizedMessage ?: "unavailable"}") }
                                runCatching {
                                    val request = okhttp3.Request.Builder()
                                        .url("https://huggingface.co/api/models?search=$encoded&sort=lastModified&direction=-1&limit=100&expand%5B%5D=siblings&expand%5B%5D=downloads&expand%5B%5D=pipeline_tag")
                                        .header("User-Agent", "TwiztedStudio/0.1").build()
                                    okhttp3.OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(25)).build()
                                        .newCall(request).execute().use { response ->
                                            if (!response.isSuccessful) error("HTTP ${response.code}")
                                            val array = JSONArray(response.body?.string() ?: error("empty response"))
                                            (0 until array.length()).mapNotNull { index ->
                                                val item = array.optJSONObject(index) ?: return@mapNotNull null
                                                val id = item.optString("id").ifBlank { item.optString("modelId") }
                                                if (id.isBlank()) return@mapNotNull null
                                                val siblings = item.optJSONArray("siblings") ?: JSONArray()
                                                val gguf = (0 until siblings.length()).mapNotNull { i ->
                                                    siblings.optJSONObject(i)?.optString("rfilename").orEmpty()
                                                        .takeIf { it.endsWith(".gguf", ignoreCase = true) }
                                                }
                                                if (gguf.isEmpty()) return@mapNotNull null
                                                RemoteModelCandidate(id, item.optString("pipeline_tag", "GGUF model"),
                                                    item.optLong("downloads", 0L), gguf, "Hugging Face", "https://huggingface.co/$id")
                                            }
                                        }
                                }.onSuccess { recent ->
                                    val popularIds = found.filter { it.source == "Hugging Face" }.map { it.repository }.toSet()
                                    found.addAll(0, recent.filterNot { it.repository in popularIds })
                                }.onFailure { failures.add("Hugging Face recent search: ${it.localizedMessage ?: "unavailable"}") }
                                runCatching {
                                    val request = okhttp3.Request.Builder()
                                        .url("https://api.github.com/search/repositories?q=$encoded+GGUF&sort=stars&order=desc&per_page=20")
                                        .header("Accept", "application/vnd.github+json")
                                        .header("User-Agent", "TwiztedStudio").build()
                                    okhttp3.OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(20)).build()
                                        .newCall(request).execute().use { response ->
                                            if (!response.isSuccessful) error("HTTP ${response.code}")
                                            val items = JSONObject(response.body?.string() ?: error("empty response"))
                                                .optJSONArray("items") ?: JSONArray()
                                            (0 until items.length()).mapNotNull { i ->
                                                val item = items.optJSONObject(i) ?: return@mapNotNull null
                                                val name = item.optString("full_name")
                                                if (name.isBlank()) return@mapNotNull null
                                                RemoteModelCandidate(name, item.optString("description", "Community GGUF repository"),
                                                    item.optLong("stargazers_count", 0L), listOf("Open repository to inspect model files"),
                                                    "GitHub", item.optString("html_url"))
                                            }
                                        }
                                }.onSuccess { found.addAll(it) }
                                    .onFailure { failures.add("GitHub: ${it.localizedMessage ?: "unavailable"}") }
                                Triple(found.distinctBy { it.source + ":" + it.repository }, failures, localScan)
                            }
                            remoteModelResults = found
                            localModelCandidates = localScan.first
                            localModelSearchQuery = query
                            modelScanMessage = if (localScan.first.isNotEmpty()) {
                                "Found ${localScan.first.size} local GGUF file(s) in the saved folder."
                            } else if (localScan.second.isNotBlank()) {
                                localScan.second
                            } else {
                                "No local GGUF files found in the saved folder."
                            }
                            modelCatalogMessage = buildString {
                                append("Selected folder: ${localScan.first.count { it.name.contains(query, ignoreCase = true) }} matching GGUF file(s); private library: ${privateModelFiles.count { it.name.contains(query, ignoreCase = true) }} matching file(s). ")
                                val huggingFaceCount = found.count { it.source == "Hugging Face" }
                                val githubCount = found.count { it.source == "GitHub" }
                                append("Hugging Face: $huggingFaceCount GGUF repository match(es); ")
                                append("GitHub: $githubCount repository lead(s). ")
                                if (huggingFaceCount == 0 && failures.none { it.startsWith("Hugging Face:") }) {
                                    append("No matching GGUF files were found in the first 100 Hugging Face model matches. ")
                                }
                                if (found.any { it.source == "GitHub" }) append("GitHub entries are repository leads; inspect their files and licenses. ")
                                if (failures.isNotEmpty()) append("Online source errors: ").append(failures.joinToString("; ")).append(". ")
                                if (localScan.second.isNotBlank()) append("Local scan: ").append(localScan.second).append(". ")
                                append("Local files stay on-device.")
                            }
                            modelCatalogBusy = false
                        }
                    }
                }
                val refreshPrivateModels: () -> Unit = {
                    privateModelFiles = File(filesDir, "models").listFiles()
                        ?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
                        ?.sortedBy { it.name.lowercase() } ?: emptyList()
                }
                val downloadModelFromUrl: () -> Unit = {
                    val rawUrl = directModelUrl.trim()
                    coroutineScope.launch {
                        directDownloadBusy = true
                        directDownloadReceivedBytes = 0L
                        directDownloadTotalBytes = -1L
                        directDownloadMessage = "Checking download address…"
                        val result = withContext(Dispatchers.IO) {
                            runCatchingNonCancellation {
                                val parsed = Uri.parse(rawUrl)
                                require(parsed.scheme.equals("https", true) && !parsed.host.isNullOrBlank()) {
                                    "Use a complete HTTPS download address. Insecure HTTP links are not accepted."
                                }
                                require(Uri.decode(parsed.lastPathSegment.orEmpty()).endsWith(".gguf", ignoreCase = true)) {
                                    "The address must point directly to a .gguf file, not a repository page."
                                }
                                val request = okhttp3.Request.Builder().url(rawUrl).header("User-Agent", "TwiztedStudio/0.1").build()
                                val client = okhttp3.OkHttpClient.Builder()
                                    .callTimeout(java.time.Duration.ofHours(3))
                                    .connectTimeout(java.time.Duration.ofSeconds(30))
                                    .readTimeout(java.time.Duration.ofMinutes(5)).build()
                                client.newCall(request).execute().use { response ->
                                    require(response.isSuccessful) { "Download server returned HTTP ${response.code}." }
                                    require(response.request.url.isHttps) { "The download redirected to an insecure address; it was blocked." }
                                    val body = response.body ?: error("The download server returned an empty response.")
                                    val contentLength = body.contentLength()
                                    require(contentLength <= 32L * 1024L * 1024L * 1024L || contentLength < 0L) {
                                        "This model exceeds the 32 GB safety limit."
                                    }
                                    withContext(Dispatchers.Main) { directDownloadTotalBytes = contentLength }
                                    val folder = File(filesDir, "models")
                                    if (!folder.exists() && !folder.mkdirs()) error("Could not create the model folder.")
                                    val incoming = File(folder, "incoming-download.gguf")
                                    try {
                                        body.byteStream().use { input ->
                                            FileOutputStream(incoming).use { output ->
                                                copyModelStreamBounded(input, output) { received ->
                                                    withContext(Dispatchers.Main) {
                                                        directDownloadReceivedBytes = received
                                                    }
                                                }
                                                output.fd.sync()
                                            }
                                        }
                                        require(hasValidGgufHeader(incoming)) {
                                            "The downloaded file does not contain a valid GGUF header."
                                        }
                                        val requestedName = Uri.decode(parsed.lastPathSegment.orEmpty())
                                        val destination = uniqueModelDestination(folder, requestedName)
                                        Files.move(incoming.toPath(), destination.toPath())
                                        nativeReleaseModel()
                                        destination.absolutePath
                                    } catch (error: Throwable) {
                                        incoming.delete()
                                        throw error
                                    }
                                }
                            }
                        }
                        result.onSuccess { path ->
                            modelPath = path
                            prefs.edit().putString("model_path", path).apply()
                            refreshPrivateModels()
                            aiResult = ""
                            directDownloadReceivedBytes = File(path).length()
                            directDownloadMessage = "Download verified. Model is now active in private storage."
                            ioMessage = "Online GGUF downloaded and validated."
                        }.onFailure { error ->
                            directDownloadReceivedBytes = 0L
                            directDownloadTotalBytes = -1L
                            directDownloadMessage = "Download failed: ${error.localizedMessage ?: "unknown error"}"
                        }
                        directDownloadBusy = false
                    }
                }
                val importModelUri: (Uri, String?) -> Unit = { uri, suppliedName ->
                    coroutineScope.launch {
                        aiBusy = true
                        val result = withContext(Dispatchers.IO) {
                            runCatchingNonCancellation {
                                val modelDirectory = File(filesDir, "models")
                                if (!modelDirectory.exists() && !modelDirectory.mkdirs()) error("Could not create the model folder")
                                val displayName = suppliedName ?: contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                                    if (cursor.moveToFirst()) cursor.getString(0) else null
                                } ?: "selected-model.gguf"
                                require(displayName.endsWith(".gguf", ignoreCase = true)) { "Choose a GGUF model file." }
                                val incoming = File(modelDirectory, "incoming-model.gguf")
                                try {
                                    contentResolver.openInputStream(uri)?.use { input ->
                                        FileOutputStream(incoming).use { output ->
                                            copyModelStreamBounded(input, output)
                                            output.fd.sync()
                                        }
                                    } ?: error("Could not open the selected model")
                                    require(hasValidGgufHeader(incoming)) {
                                        "The selected file does not contain a valid GGUF header."
                                    }
                                    val destination = uniqueModelDestination(modelDirectory, displayName)
                                    Files.move(incoming.toPath(), destination.toPath())
                                    nativeReleaseModel()
                                    destination.absolutePath
                                } catch (error: Throwable) {
                                    incoming.delete()
                                    throw error
                                }
                            }
                        }
                        result.onSuccess { path ->
                            modelPath = path
                            prefs.edit().putString("model_path", path).apply()
                            refreshPrivateModels()
                            aiResult = ""
                            ioMessage = "Local model ready. It will load when you generate your first response."
                            modelScanMessage = "Selected model copied into Twizted's private model storage."
                            android.widget.Toast.makeText(
                                this@MainActivity,
                                "Model imported: ${File(path).name}",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }.onFailure {
                            val reason = it.localizedMessage ?: it.javaClass.simpleName
                            ioMessage = "Model import failed: $reason"
                            modelScanMessage = "Import failed: $reason"
                            android.widget.Toast.makeText(
                                this@MainActivity,
                                "Model import failed: $reason",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                        aiBusy = false
                    }
                }
                LaunchedEffect(incomingSharedModelUri) {
                    val sharedUri = incomingSharedModelUri ?: return@LaunchedEffect
                    incomingSharedModelUri = null
                    importModelUri(sharedUri, null)
                }
                val modelImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) importModelUri(uri, null)
                }
                val modelFolderScanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
                    if (treeUri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(treeUri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }.onSuccess {
                            savedModelFolderUri = treeUri.toString()
                            prefs.edit().putString("model_folder_uri", savedModelFolderUri).apply()
                        }.onFailure {
                            modelScanMessage = "Folder access was granted for this scan, but Android could not save it for next time."
                        }
                        coroutineScope.launch {
                            aiBusy = true
                            modelScanMessage = "Scanning the selected folder for GGUF models…"
                            val scan = withContext(Dispatchers.IO) {
                                runCatching { scanLocalGgufModels(this@MainActivity, treeUri) }
                            }
                            scan.onSuccess { candidates ->
                                localModelCandidates = candidates
                                localModelSearchQuery = ""
                                modelScanMessage = if (candidates.isEmpty()) {
                                    "No GGUF models found in that folder. Try selecting Downloads or the folder where your models are stored."
                                } else {
                                    "Found ${candidates.size} GGUF model file(s). Select one to copy it into Twizted."
                                }
                            }.onFailure { error ->
                                modelScanMessage = "Device scan failed: ${error.localizedMessage ?: "could not read folder"}"
                            }
                            aiBusy = false
                        }
                    }
                }
                val manuscriptImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        runCatching {
                            val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                ?: error("Could not read the selected manuscript")
                            require(text.isNotBlank()) { "The selected manuscript is empty." }
                            updateChapter { current ->
                                val previousDraft = current.body
                                val snapshot = if (previousDraft.isNotBlank()) {
                                    ChapterRevision(
                                        "revision-${System.currentTimeMillis()}",
                                        System.currentTimeMillis(),
                                        false,
                                        previousDraft
                                    )
                                } else null
                                current.copy(
                                    body = text,
                                    revisions = if (snapshot != null) (current.revisions + snapshot).takeLast(30) else current.revisions
                                )
                            }
                        }.onSuccess { ioMessage = "Manuscript imported. The previous draft was saved to chapter history." }
                            .onFailure { ioMessage = "Manuscript import failed: ${it.localizedMessage ?: "unknown error"}" }
                    }
                }

                LaunchedEffect(projects, projectDataSafeToSave) {
                    if (!projectDataSafeToSave) {
                        saved = false
                        return@LaunchedEffect
                    }
                    saved = false
                    delay(650)
                    val nextJson = encodeProjects(projects)
                    val saveOutcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val previousJson = prefs.getString("projects_json", null)
                            if (!previousJson.isNullOrBlank() && previousJson != nextJson) {
                                // Recovery snapshots are best-effort; a snapshot failure must never block the primary save.
                                runCatching {
                                    val snapshotDirectory = File(filesDir, "recovery")
                                    check(snapshotDirectory.exists() || snapshotDirectory.mkdirs()) {
                                        "Could not create the recovery folder"
                                    }
                                    val snapshot = File(snapshotDirectory, "snapshot-${System.currentTimeMillis()}.json")
                                    val temporary = File(snapshotDirectory, "${snapshot.name}.tmp")
                                    FileOutputStream(temporary).use { stream ->
                                        stream.write(previousJson.toByteArray(Charsets.UTF_8))
                                        stream.fd.sync()
                                    }
                                    check(temporary.renameTo(snapshot)) { "Could not finalize the recovery snapshot" }
                                    snapshotDirectory.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }
                                        ?.sortedByDescending { it.lastModified() }
                                        ?.drop(10)?.forEach { it.delete() }
                                }
                            }
                            check(prefs.edit().putString("projects_json", nextJson).commit()) {
                                "Android could not confirm that the project data was saved"
                            }
                        }
                    }
                    if (saveOutcome.isSuccess) {
                        saved = true
                        if (ioMessage.startsWith("Save failed:", ignoreCase = true)) ioMessage = ""
                    } else {
                        saved = false
                        ioMessage = "Save failed: ${saveOutcome.exceptionOrNull()?.localizedMessage ?: "storage error"}. Keep the app open and export a backup."
                    }
                }

                Column(
                    Modifier.fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFF171027), Ink, Color(0xFF090811))))
                        .statusBarsPadding().navigationBarsPadding()
                        .padding(horizontal = if (wideLayout) 28.dp else 16.dp)
                ) {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            color = Nebula,
                            shape = RoundedCornerShape(15.dp),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("✦", color = Starlight, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("TWIZTED STUDIO", color = Paper, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.35.sp)
                            Text("THE AUTHOR'S COSMIC ARCHIVE", color = Muted, fontSize = 9.sp, letterSpacing = 1.55.sp)
                        }
                        Surface(color = Color(0xFF2B2140), shape = RoundedCornerShape(20.dp)) {
                            Row(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(if (saved) Icons.Filled.Book else Icons.Filled.AutoAwesome, null,
                                    tint = Purple, modifier = Modifier.size(13.dp))
                                Text(if (saved) "SAVED" else "SAVING", color = Purple, fontSize = 10.sp)
                            }
                        }
                        IconButton(onClick = { showWritingPreferences = true }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Writing preferences", tint = Starlight)
                        }
                        Box {
                            IconButton(onClick = { showAppMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Open studio menu", tint = Starlight)
                            }
                            DropdownMenu(expanded = showAppMenu, onDismissRequest = { showAppMenu = false }) {
                                DropdownMenuItem(text = { Text("Writing preferences") },
                                    leadingIcon = { Icon(Icons.Filled.Settings, null) },
                                    onClick = { showAppMenu = false; showWritingPreferences = true })
                                DropdownMenuItem(text = { Text("Book details") },
                                    leadingIcon = { Icon(Icons.Filled.MenuBook, null) },
                                    onClick = { showAppMenu = false; showProjectDetails = true })
                                DropdownMenuItem(text = { Text("Export backup") },
                                    leadingIcon = { Icon(Icons.Filled.CloudUpload, null) },
                                    onClick = { showAppMenu = false; backupExportLauncher.launch("TwiztedStudio-Backup.json") })
                                DropdownMenuItem(text = { Text("Import backup") },
                                    leadingIcon = { Icon(Icons.Filled.CloudDownload, null) },
                                    onClick = { showAppMenu = false; backupImportLauncher.launch(arrayOf("application/json", "text/json")) })
                                DropdownMenuItem(text = { Text("Project recovery") },
                                    leadingIcon = { Icon(Icons.Filled.Restore, null) },
                                    onClick = { showAppMenu = false; showRecoveryDialog = true })
                                DropdownMenuItem(text = { Text("About Twizted Studio") },
                                    leadingIcon = { Icon(Icons.Filled.Info, null) },
                                    onClick = { showAppMenu = false; showAboutDialog = true })
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    if (ioMessage.isNotBlank()) {
                        TextButton(onClick = { ioMessage = "" }, modifier = Modifier.fillMaxWidth()) {
                            Text(ioMessage, color = if (ioMessage.contains("failed", ignoreCase = true)) Color(0xFFE39AAB) else Purple,
                                fontSize = 11.sp, maxLines = 2)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("Library", "Write", "Drafts", "Story Bible", "AI Core", "Ideas").forEach { tab ->
                            val chosen = activeTab == tab
                            Surface(
                                onClick = { activeTab = tab },
                                color = if (chosen) Color(0xFF493466) else Color(0xAA171326),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(vertical = 10.dp)
                                ) {
                                    Icon(
                                        when (tab) {
                                            "Library" -> Icons.Filled.Book
                                            "Write" -> Icons.Filled.Edit
                                            "Story Bible" -> Icons.Filled.AutoAwesomeMosaic
                                            "Drafts" -> Icons.Filled.MenuBook
                                            "Ideas" -> Icons.Filled.AutoAwesome
                                            else -> Icons.Filled.AutoAwesome
                                        },
                                        contentDescription = "$tab tab",
                                        tint = if (chosen) Starlight else Muted,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    Text(tab, color = if (chosen) Paper else Muted, fontSize = 10.sp,
                                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center, maxLines = 1)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    when (activeTab) {
                        "Library" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("THE ARCHIVE", color = Starlight, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.7.sp)
                                    Text("${projects.size} stories held in your private library", color = Muted, fontSize = 11.sp)
                                }
                                Button(onClick = { draftName = ""; showNewProject = true }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("New book")
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                color = Color(0xFF211833),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("COLLECTION", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                                        Text("${projects.sumOf { it.chapters.size }} chapters", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("WORDS IN MANUSCRIPTS", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
                                        Text("${projects.sumOf { book -> book.chapters.sumOf { wordCount(it.body) } }}", color = Starlight, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = librarySearchQuery,
                                onValueChange = { librarySearchQuery = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                placeholder = { Text("Search your books, authors, genres…", color = Muted) },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Purple) },
                                trailingIcon = {
                                    if (librarySearchQuery.isNotBlank()) {
                                        TextButton(onClick = { librarySearchQuery = "" }) { Text("Clear") }
                                    }
                                },
                                colors = fieldColors()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { backupExportLauncher.launch("TwiztedStudio-Backup.json") }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.CloudUpload, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("Export backup")
                                }
                                OutlinedButton(onClick = { backupImportLauncher.launch(arrayOf("application/json", "text/json")) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.CloudDownload, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("Import backup")
                                }
                            }
                            OutlinedButton(onClick = {
                                showGitHubImport = true
                                githubImportError = ""
                                githubScan = null
                                githubLoadedFiles = emptyList()
                            }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.CloudDownload, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp)); Text("Import book from GitHub")
                            }
                            OutlinedButton(onClick = {
                                recoveryChoices = File(filesDir, "recovery").listFiles()
                                    ?.filter { it.isFile && it.name.endsWith(".json") }
                                    ?.sortedByDescending { it.lastModified() } ?: emptyList()
                                showRecoveryDialog = true
                            }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.Restore, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp)); Text("Project recovery • ${recoveryChoices.size} snapshots")
                            }
                            Spacer(Modifier.height(8.dp))
                            val visibleProjects = projects.filter { item ->
                                val query = librarySearchQuery.trim()
                                query.isBlank() || listOf(item.title, item.author, item.genre, item.series, item.synopsis)
                                    .any { it.contains(query, ignoreCase = true) }
                            }
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (visibleProjects.isEmpty()) {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 34.dp), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Text("✧", color = AccentGlow, fontSize = 30.sp)
                                            Text("No books found", color = Paper, fontWeight = FontWeight.SemiBold)
                                            Text("Try another title, author, series, or genre.", color = Muted, fontSize = 11.sp)
                                        }
                                    }
                                }
                                visibleProjects.forEach { item ->
                                    Surface(
                                        color = if (item.id == selectedProjectId) Color(0xFF302044) else Color(0xE6171326),
                                        shape = RoundedCornerShape(19.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(if (wideLayout) 20.dp else 15.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("✧", color = AccentGlow, fontSize = 18.sp)
                                                Spacer(Modifier.width(8.dp))
                                                Text(item.title, color = Paper, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            val metaLine = listOf(item.author, item.genre, item.series).filter { it.isNotBlank() }.joinToString(" • ")
                                            if (metaLine.isNotBlank()) Text(metaLine, color = Muted, fontSize = 11.sp)
                                            if (item.synopsis.isNotBlank()) Text(item.synopsis, color = Muted, fontSize = 12.sp, maxLines = 2)
                                            Text("${item.chapters.size} chapters  •  ${item.chapters.sumOf { wordCount(it.body) }} words", color = Muted, fontSize = 11.sp)
                                            Spacer(Modifier.height(8.dp))
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                OutlinedButton(onClick = {
                                                    editingProjectId = item.id
                                                    draftAuthor = item.author
                                                    draftSeries = item.series
                                                    draftGenre = item.genre
                                                    draftSynopsis = item.synopsis
                                                    draftDedication = item.dedication
                                                    draftCopyright = item.copyright
                                                    draftAcknowledgements = item.acknowledgements
                                                    draftStatus = item.status
                                                    draftTargetChapters = item.targetChapterCount.takeIf { it > 0 }?.toString().orEmpty()
                                                    draftTargetWords = item.targetWordCount.takeIf { it > 0 }?.toString().orEmpty()
                                                    draftWritingStyle = item.writingStyle
                                                    draftTone = item.tone
                                                    draftPov = item.pov
                                                    draftTense = item.tense
                                                    draftPacing = item.pacing
                                                    draftNarrativeVoice = item.narrativeVoice
                                                    draftDescriptionLevel = item.descriptionLevel
                                                    draftDialogueStyle = item.dialogueStyle
                                                    draftAutomationInstructions = item.automationInstructions
                                                    showProjectDetails = true
                                                }, modifier = Modifier.weight(1f)) {
                                                    Icon(Icons.Filled.Info, null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp)); Text("Details", maxLines = 1)
                                                }
                                                Button(onClick = {
                                                    selectedProjectId = item.id
                                                    selectedChapterId = item.chapters.firstOrNull()?.id.orEmpty()
                                                    activeTab = "Write"
                                                }, modifier = Modifier.weight(1f),
                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))) {
                                                    Icon(Icons.Filled.MenuBook, null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp)); Text("Open book", maxLines = 1)
                                                }
                                                if (projects.size > 1) {
                                                    TextButton(onClick = {
                                                        pendingDeleteProjectId = item.id
                                                    }) {
                                                        Icon(Icons.Filled.Delete, contentDescription = "Delete book", tint = Color(0xFFE39AAB), modifier = Modifier.size(17.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "Write" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (focusWritingMode) "FOCUS WRITING" else "WRITING SPACE", color = Starlight,
                                        fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                    if (focusWritingMode) Text("${project.title}  •  ${chapter?.title ?: "No chapter selected"}",
                                        color = Muted, fontSize = 11.sp, maxLines = 1)
                                }
                                TextButton(onClick = { focusWritingMode = !focusWritingMode }) {
                                    Icon(if (focusWritingMode) Icons.Filled.MenuBook else Icons.Filled.AutoAwesome,
                                        contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (focusWritingMode) "Exit focus" else "Focus mode")
                                }
                            }
                            if (!focusWritingMode) {
                            OutlinedTextField(value = project.title, onValueChange = { v -> updateProject { it.copy(title = v) } },
                                label = { Text("BOOK TITLE") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("CHAPTERS", color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { draftName = ""; showNewChapter = true }) {
                                     Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                                     Spacer(Modifier.width(3.dp)); Text("Add chapter")
                                 }
                            }
                            val currentChapterIndex = project.chapters.indexOfFirst { it.id == selectedChapterId }
                            OutlinedButton(
                                onClick = {
                                    chapterSearchQuery = ""
                                    showChapterPicker = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (chapter != null) "Chapter ${currentChapterIndex + 1} of ${project.chapters.size}  •  ${chapter.title}"
                                    else "Choose a chapter",
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp)); Text("Browse")
                            }
                            val manuscriptWords = project.chapters.sumOf { wordCount(it.body) }
                            val editedWords = project.chapters.sumOf { wordCount(it.editedBody) }
                            val chaptersWithText = project.chapters.count { it.body.isNotBlank() || it.editedBody.isNotBlank() }
                            Row(
                                Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("MANUSCRIPT", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                                    Text("${manuscriptWords} words", color = Paper, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Column {
                                    Text("EDITED", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                                    Text("${editedWords} words", color = Paper, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("CHAPTERS", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                                    Text("${chaptersWithText}/${project.chapters.size} active", color = Paper, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            }
                            if (chapter == null) {
                                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text("Add a chapter to begin writing.", color = Muted)
                                }
                            } else {
                                OutlinedTextField(value = chapter.title, onValueChange = { v -> updateChapter { it.copy(title = v) } },
                                    label = { Text("CHAPTER TITLE") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = {
                                    draftChapterTargetWords = chapter.targetWordCount.takeIf { it > 0 }?.toString().orEmpty()
                                    draftChapterPov = chapter.pov
                                    draftChapterStyle = chapter.writingStyle
                                    draftChapterTone = chapter.tone
                                    draftChapterTense = chapter.tense
                                    draftChapterPacing = chapter.pacing
                                    draftChapterInstructions = chapter.instructions
                                    showChapterDirection = true
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp)); Text("Chapter AI direction  ·  ${if (chapter.pov.isBlank() && chapter.writingStyle.isBlank() && chapter.targetWordCount == 0) "Using book defaults" else "Custom overrides"}")
                                }
                                Surface(
                                    color = Color(0xFF171326),
                                    shape = RoundedCornerShape(15.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        listOf("Manuscript", "Edited", "Preview").forEach { view ->
                                            FilterChip(
                                                selected = activeWritingView == view,
                                                onClick = { activeWritingView = view },
                                                label = { Text(view) }
                                            )
                                        }
                                    }
                                }
                                val displayedText = if (activeWritingView == "Edited") chapter.editedBody else chapter.body
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("✦  ${activeWritingView.uppercase()}", color = Starlight, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp)
                                    Spacer(Modifier.weight(1f))
                                    Text("${wordCount(displayedText)} words", color = Muted, fontSize = 11.sp)
                                    if (activeWritingView != "Preview") {
                                        TextButton(onClick = { showFindReplace = !showFindReplace },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                            Icon(Icons.Filled.FindReplace, contentDescription = null,
                                                tint = Purple, modifier = Modifier.size(17.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (showFindReplace) "Close tools" else "Find & Replace",
                                                color = Starlight, fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }
                                if (showFindReplace && activeWritingView != "Preview") {
                                    Column(
                                        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedTextField(value = findText, onValueChange = { findText = it },
                                            label = { Text("Find in this chapter") }, singleLine = true,
                                            modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                                        OutlinedTextField(value = replaceText, onValueChange = { replaceText = it },
                                            label = { Text("Replace with") }, singleLine = true,
                                            modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            val matches = if (findText.isBlank()) 0 else Regex(Regex.escape(findText), RegexOption.IGNORE_CASE).findAll(displayedText).count()
                                            Text("$matches matches", color = Muted, fontSize = 11.sp)
                                            Spacer(Modifier.weight(1f))
                                            TextButton(onClick = {
                                                if (findText.isBlank()) {
                                                    ioMessage = "Enter text to find."
                                                } else {
                                                    val pattern = Regex(Regex.escape(findText), RegexOption.IGNORE_CASE)
                                                    val match = pattern.find(displayedText)
                                                    if (match == null) {
                                                        ioMessage = "No matches found in this chapter."
                                                    } else {
                                                        val updated = displayedText.replaceRange(match.range, replaceText)
                                                        if (activeWritingView == "Edited") updateChapter { it.copy(editedBody = updated) }
                                                        else updateChapter { it.copy(body = updated) }
                                                        ioMessage = "Replaced the first matching occurrence."
                                                    }
                                                }
                                            }) { Text("Replace first") }
                                            TextButton(onClick = {
                                                if (findText.isBlank()) {
                                                    ioMessage = "Enter text to find."
                                                } else {
                                                    val pattern = Regex(Regex.escape(findText), RegexOption.IGNORE_CASE)
                                                    val count = pattern.findAll(displayedText).count()
                                                    if (count == 0) {
                                                        ioMessage = "No matches found in this chapter."
                                                    } else {
                                                        val updated = pattern.replace(displayedText) { replaceText }
                                                        if (activeWritingView == "Edited") updateChapter { it.copy(editedBody = updated) }
                                                        else updateChapter { it.copy(body = updated) }
                                                        ioMessage = "Replaced $count occurrence${if (count == 1) "" else "s"} in this chapter."
                                                    }
                                                }
                                            }) { Text("Replace all") }
                                        }
                                    }
                                }
                                if (activeWritingView != "Preview") {
                                    Row(
                                        Modifier.fillMaxWidth().background(Panel.copy(alpha = 0.72f), RoundedCornerShape(12.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        TextButton(onClick = {
                                            val current = if (activeWritingView == "Edited") chapter.editedBody else chapter.body
                                            if (current.isNotBlank()) {
                                                val revision = ChapterRevision("revision-${System.currentTimeMillis()}", System.currentTimeMillis(), activeWritingView == "Edited", current)
                                                updateChapter { it.copy(revisions = (it.revisions + revision).takeLast(30)) }
                                                ioMessage = "Chapter version saved."
                                            } else ioMessage = "Write some text before saving a version."
                                        }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 5.dp)) {
                                            Icon(Icons.Filled.Save, contentDescription = null, tint = Purple, modifier = Modifier.size(17.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Save version", fontSize = 11.sp, color = Starlight, maxLines = 1)
                                        }
                                        TextButton(onClick = {
                                            revisionChoices = chapter.revisions.filter { it.edited == (activeWritingView == "Edited") }.sortedByDescending { it.createdAt }
                                            showRevisionDialog = true
                                        }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 5.dp)) {
                                            Icon(Icons.Filled.History, contentDescription = null, tint = Purple, modifier = Modifier.size(17.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("History", fontSize = 11.sp, color = Starlight, maxLines = 1)
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Text("${chapter.revisions.count { it.edited == (activeWritingView == "Edited") }} saved",
                                            color = Muted, fontSize = 10.sp, maxLines = 1)
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        if (activeWritingView == "Manuscript") {
                                            TextButton(onClick = { manuscriptImportLauncher.launch(arrayOf("text/plain", "text/*")) }) {
                                                Icon(Icons.Filled.FileOpen, null, modifier = Modifier.size(17.dp))
                                                Spacer(Modifier.width(4.dp)); Text("Import .txt")
                                            }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Box {
                                            OutlinedButton(onClick = { showExportMenu = true }) {
                                                Icon(Icons.Filled.FileDownload, null, modifier = Modifier.size(17.dp))
                                                Spacer(Modifier.width(5.dp)); Text("Export")
                                            }
                                            DropdownMenu(
                                                expanded = showExportMenu,
                                                onDismissRequest = { showExportMenu = false }
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("Export chapter (.txt)") },
                                                    onClick = {
                                                        showExportMenu = false
                                                        val safeName = chapter.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "chapter" }
                                                        manuscriptExportLauncher.launch("$safeName-${activeWritingView.lowercase()}.txt")
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Export full book (.txt)") },
                                                    onClick = {
                                                        showExportMenu = false
                                                        val edited = activeWritingView == "Edited"
                                                        pendingBookExport = buildBookText(project, edited)
                                                        val safeBookName = project.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "book" }
                                                        bookExportLauncher.launch("$safeBookName-${if (edited) "edited" else "manuscript"}.txt")
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Export as EPUB") },
                                                    onClick = {
                                                        showExportMenu = false
                                                        pendingBookEpub = project to (activeWritingView == "Edited")
                                                        val safeEpubName = project.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "book" }
                                                        bookEpubExportLauncher.launch("$safeEpubName-${if (activeWritingView == "Edited") "edited" else "manuscript"}.epub")
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Export as PDF") },
                                                    onClick = {
                                                        showExportMenu = false
                                                        val edited = activeWritingView == "Edited"
                                                        pendingBookPdf = project to edited
                                                        val safePdfName = project.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "book" }
                                                        bookPdfExportLauncher.launch("$safePdfName-${if (edited) "edited" else "manuscript"}.pdf")
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                if (activeWritingView == "Preview") {
                                    Surface(color = Color(0xFFF5F0E8), shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().weight(1f)) {
                                        Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState())) {
                                            Text(project.title, color = Color(0xFF71627B), fontSize = 11.sp, letterSpacing = 1.sp)
                                            Spacer(Modifier.height(16.dp))
                                            Text(chapter.title, color = Color(0xFF211D25), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                            Spacer(Modifier.height(18.dp))
                                            Text(displayedText.ifBlank { "Your chapter preview will appear here." },
                                                color = Color(0xFF29242D), fontSize = 16.sp, lineHeight = 27.sp)
                                        }
                                    }
                                } else {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.End) {
                                        Text("TEXT SIZE", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                                        Spacer(Modifier.width(10.dp))
                                        IconButton(onClick = { editorFontSize = (editorFontSize - 1).coerceAtLeast(14) },
                                            enabled = editorFontSize > 14) {
                                            Icon(Icons.Filled.TextDecrease, contentDescription = "Decrease writing text size", tint = Purple)
                                        }
                                        Text("$editorFontSize sp", color = Starlight, fontSize = 11.sp)
                                        IconButton(onClick = { editorFontSize = (editorFontSize + 1).coerceAtMost(22) },
                                            enabled = editorFontSize < 22) {
                                            Icon(Icons.Filled.TextIncrease, contentDescription = "Increase writing text size", tint = Purple)
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { showWritingReferences = !showWritingReferences }) {
                                            Icon(Icons.Filled.AutoAwesomeMosaic, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(if (showWritingReferences) "Hide Story Bible references" else "Story Bible references")
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Text("${bibleEntries(writingReferenceCategory).size} entries", color = Muted, fontSize = 10.sp)
                                    }
                                    if (showWritingReferences) {
                                        Surface(color = Nebula.copy(alpha = 0.72f), shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    listOf("Characters", "Locations", "Lore", "Research", "Planning").forEach { category ->
                                                        FilterChip(selected = writingReferenceCategory == category,
                                                            onClick = { writingReferenceCategory = category },
                                                            label = { Text(category) })
                                                    }
                                                }
                                                val writingReferences = bibleEntries(writingReferenceCategory).take(4)
                                                if (writingReferences.isEmpty()) {
                                                    Text("No ${writingReferenceCategory.lowercase()} references yet. Add entries in the Lore Archive.",
                                                        color = Muted, fontSize = 12.sp)
                                                } else {
                                                    writingReferences.forEach { reference ->
                                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                                Text(reference.title, color = Starlight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                                Text(reference.details, color = Muted, fontSize = 11.sp, maxLines = 2,
                                                                    overflow = TextOverflow.Ellipsis)
                                                            }
                                                            TextButton(onClick = {
                                                                clipboardManager.setText(AnnotatedString("${writingReferenceCategory}: ${reference.title}\\n${reference.details}"))
                                                                ioMessage = "${reference.title} copied. Your manuscript was not changed."
                                                            }) { Text("Copy") }
                                                        }
                                                    }
                                                    if (bibleEntries(writingReferenceCategory).size > 4) {
                                                        Text("Showing the first 4 entries. Open the Lore Archive to browse the full category.",
                                                            color = Muted, fontSize = 10.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    OutlinedTextField(value = displayedText, onValueChange = { v ->
                                        if (activeWritingView == "Edited") updateChapter { it.copy(editedBody = v) }
                                        else updateChapter { it.copy(body = v) }
                                    }, placeholder = { Text(if (activeWritingView == "Edited") "Your edited version…" else "Your story begins here…", color = Muted) },
                                        modifier = Modifier.fillMaxWidth(if (wideLayout) 0.82f else 1f)
                                        .weight(1f).align(Alignment.CenterHorizontally),
                                    colors = fieldColors(),
                                    textStyle = LocalTextStyle.current.copy(
                                        color = Paper,
                                        fontSize = editorFontSize.sp,
                                        lineHeight = (editorFontSize * 1.65f).sp
                                    ))
                                }
                                val chapterIndex = project.chapters.indexOfFirst { it.id == chapter.id }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        if (chapterIndex > 0) selectedChapterId = project.chapters[chapterIndex - 1].id
                                    }, enabled = chapterIndex > 0, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Filled.NavigateBefore, null, modifier = Modifier.size(18.dp))
                                        Text("Previous", maxLines = 1)
                                    }
                                    OutlinedButton(onClick = {
                                        if (chapterIndex < project.chapters.lastIndex) selectedChapterId = project.chapters[chapterIndex + 1].id
                                    }, enabled = chapterIndex in 0 until project.chapters.lastIndex, modifier = Modifier.weight(1f)) {
                                        Text("Next", maxLines = 1)
                                        Icon(Icons.Filled.NavigateNext, null, modifier = Modifier.size(18.dp))
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("CHAPTER ${chapterIndex + 1} OF ${project.chapters.size}", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = {
                                        if (chapterIndex > 0) {
                                            val reordered = project.chapters.toMutableList()
                                            val previous = reordered[chapterIndex - 1]
                                            reordered[chapterIndex - 1] = reordered[chapterIndex]
                                            reordered[chapterIndex] = previous
                                            updateProject { it.copy(chapters = reordered) }
                                        }
                                    }, enabled = chapterIndex > 0) { Text("Move up") }
                                    TextButton(onClick = {
                                        if (chapterIndex >= 0 && chapterIndex < project.chapters.lastIndex) {
                                            val reordered = project.chapters.toMutableList()
                                            val next = reordered[chapterIndex + 1]
                                            reordered[chapterIndex + 1] = reordered[chapterIndex]
                                            reordered[chapterIndex] = next
                                            updateProject { it.copy(chapters = reordered) }
                                        }
                                    }, enabled = chapterIndex >= 0 && chapterIndex < project.chapters.lastIndex) { Text("Move down") }
                                    if (project.chapters.size > 1) TextButton(onClick = {
                                        pendingDeleteChapterId = chapter.id
                                    }) { Text("Delete", color = Color(0xFFE39AAB)) }
                                }
                            }
                        }
                        "Drafts" -> {
                            Text("✧  THE DRAFT VAULT", color = Starlight, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.25.sp)
                            Text("Browse, compare, restore, and transfer the different versions of your books.", color = Muted, fontSize = 11.sp)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                projects.forEach { item ->
                                    FilterChip(selected = item.id == selectedProjectId, onClick = {
                                        selectedProjectId = item.id
                                        selectedChapterId = item.chapters.firstOrNull()?.id.orEmpty()
                                    }, label = { Text(item.title, maxLines = 1) })
                                }
                            }
                            val draftBook = projects.firstOrNull { it.id == selectedProjectId } ?: projects.first()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = {
                                    pendingBookExport = buildBookText(draftBook, false)
                                    val safe = draftBook.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "book" }
                                    bookExportLauncher.launch("$safe-manuscript.txt")
                                }, modifier = Modifier.weight(1f)) { Text("Export manuscript", fontSize = 10.sp) }
                                OutlinedButton(onClick = {
                                    pendingBookExport = buildBookText(draftBook, true)
                                    val safe = draftBook.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "book" }
                                    bookExportLauncher.launch("$safe-edited.txt")
                                }, modifier = Modifier.weight(1f)) { Text("Export edited", fontSize = 10.sp) }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = {
                                    pendingBookEpub = draftBook to false
                                    val safe = draftBook.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "book" }
                                    bookEpubExportLauncher.launch("$safe-manuscript.epub")
                                }, modifier = Modifier.weight(1f)) { Text("EPUB", fontSize = 11.sp) }
                                OutlinedButton(onClick = {
                                    pendingBookPdf = draftBook to false
                                    val safe = draftBook.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "book" }
                                    bookPdfExportLauncher.launch("$safe-manuscript.pdf")
                                }, modifier = Modifier.weight(1f)) { Text("PDF", fontSize = 11.sp) }
                                OutlinedButton(onClick = { backupExportLauncher.launch("TwiztedStudio-Backup.json") }, modifier = Modifier.weight(1f)) { Text("Transfer backup", fontSize = 10.sp) }
                            }
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("${draftBook.title}  ·  ${draftBook.chapters.size} chapters  ·  ${draftBook.draftEntries.size} imported drafts", color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                draftBook.chapters.forEachIndexed { index, item ->
                                    Surface(color = Color(0xE6191428), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text("${index + 1}. ${item.title}", color = Paper, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                            Text("Manuscript: ${wordCount(item.body)} words  ·  Edited: ${wordCount(item.editedBody)} words  ·  History: ${item.revisions.size}", color = Muted, fontSize = 10.sp)
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                TextButton(onClick = { selectedChapterId = item.id; activeWritingView = "Manuscript"; activeTab = "Write" }, modifier = Modifier.weight(1f)) { Text("Original") }
                                                TextButton(onClick = { selectedChapterId = item.id; activeWritingView = "Edited"; activeTab = "Write" }, modifier = Modifier.weight(1f)) { Text("Edited") }
                                                TextButton(onClick = {
                                                    selectedChapterId = item.id
                                                    revisionChoices = item.revisions.sortedByDescending { it.createdAt }
                                                    showRevisionDialog = true
                                                }, modifier = Modifier.weight(1f)) { Text("History (${item.revisions.size})") }
                                            }
                                        }
                                    }
                                }
                                if (draftBook.draftEntries.isNotEmpty()) {
                                    Text("IMPORTED DRAFT DOCUMENTS  ·  ${draftBook.draftEntries.size}",
                                        color = Starlight, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                    draftBook.draftEntries.forEach { draft ->
                                        Surface(color = Color(0xE6191428), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(draft.title, color = Paper, fontWeight = FontWeight.SemiBold)
                                                Text("${wordCount(draft.details)} words  ·  Preserved from the imported source repository",
                                                    color = Muted, fontSize = 10.sp)
                                                Text(draft.details, color = Muted, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 5)
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                                    TextButton(onClick = {
                                                        selectedBibleCategory = "Drafts"
                                                        bibleSearchQuery = draft.title
                                                        activeTab = "Story Bible"
                                                    }) { Text("Open in archive") }
                                                    TextButton(onClick = {
                                                        pendingBookExport = draft.details
                                                        val safe = draft.title.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').ifBlank { "draft" }
                                                        bookExportLauncher.launch("$safe-draft.txt")
                                                    }) { Text("Export draft") }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "AI Core" -> {
                            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                color = Color(0xFF211833),
                                shape = RoundedCornerShape(19.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(if (wideLayout) 19.dp else 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text("✦  THE WRITING ORACLE", color = Starlight, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.25.sp)
                                    Text("Private, on-device writing assistance. Your manuscript stays on this device.", color = Muted, fontSize = 11.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { modelImportLauncher.launch(arrayOf("application/octet-stream", "*/*")) }, enabled = !aiBusy && !directDownloadBusy) { Text("Import GGUF") }
                                        OutlinedButton(
                                            onClick = {
                                                val initialFolder = savedModelFolderUri.takeIf { it.isNotBlank() }?.let(Uri::parse)
                                                modelFolderScanLauncher.launch(initialFolder)
                                            },
                                            enabled = !aiBusy && !directDownloadBusy
                                        ) { Text(if (savedModelFolderUri.isBlank()) "Choose model folder" else "Rescan selected folder") }
                                    }
                                    Text(if (modelPath.isBlank()) "No model selected" else "Active: ${File(modelPath).name}",
                                        color = if (modelPath.isBlank()) Muted else Purple, fontSize = 10.sp, maxLines = 1)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("PRIVATE MODEL LIBRARY (${privateModelFiles.size})",
                                            color = Starlight, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                                            modifier = Modifier.weight(1f))
                                        TextButton(onClick = refreshPrivateModels, enabled = !aiBusy && !directDownloadBusy) {
                                            Icon(Icons.Filled.Restore, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text("Refresh", fontSize = 9.sp)
                                        }
                                    }
                                    if (privateModelFiles.isEmpty()) {
                                        Text("Imported and downloaded GGUF files will appear here. Your existing active model is kept until you choose another one.",
                                            color = Muted, fontSize = 9.sp, lineHeight = 13.sp)
                                    } else {
                                        privateModelFiles.forEach { modelFile ->
                                            val isActiveModel = runCatching {
                                                modelPath.isNotBlank() && File(modelPath).canonicalFile == modelFile.canonicalFile
                                            }.getOrDefault(false)
                                            Row(
                                                modifier = Modifier.fillMaxWidth().background(Color(0xFF171326), RoundedCornerShape(9.dp)).padding(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(modelFile.name, color = if (isActiveModel) Purple else Paper,
                                                        fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    Text("${"%.2f".format(modelFile.length() / 1073741824.0)} GB · ${modelQuantization(modelFile.name)}",
                                                        color = Muted, fontSize = 8.sp)
                                                    if (isActiveModel) Text("ACTIVE", color = Purple, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                                }
                                                TextButton(
                                                    onClick = {
                                                        val validGguf = runCatching {
                                                            hasValidGgufHeader(modelFile)
                                                        }.getOrDefault(false)
                                                        if (validGguf) {
                                                            nativeReleaseModel()
                                                            modelPath = modelFile.absolutePath
                                                            prefs.edit().putString("model_path", modelPath).apply()
                                                            aiResult = ""
                                                            directDownloadMessage = "Selected ${modelFile.name}. It will load when you generate your next response."
                                                        } else {
                                                            directDownloadMessage = "Cannot select ${modelFile.name}: the file is missing or its GGUF header is invalid. Your current model selection was kept."
                                                            refreshPrivateModels()
                                                        }
                                                    },
                                                    enabled = !isActiveModel && !aiBusy && !directDownloadBusy
                                                ) { Text(if (isActiveModel) "In use" else "Use model", color = Purple, fontSize = 9.sp) }
                                                TextButton(
                                                    onClick = { pendingDeleteModelPath = modelFile.absolutePath },
                                                    enabled = !isActiveModel && !aiBusy && !directDownloadBusy
                                                ) { Text("Remove", color = Color(0xFFE39AAB), fontSize = 9.sp) }
                                            }
                                        }
                                    }

                                    Divider(color = Color(0xFF403452))
                                    Text("UNIFIED MODEL DISCOVERY", color = Starlight, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                    Text("Search your Twizted library and a folder you choose, plus online model publishers. Android requires folder permission; other apps’ private folders cannot be scanned. Local files are never uploaded.", color = Muted, fontSize = 10.sp)
                                    OutlinedTextField(
                                        value = modelCatalogQuery,
                                        onValueChange = { modelCatalogQuery = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        placeholder = { Text("Search models: Qwen, Llama, Gemma…") },
                                        colors = fieldColors()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Button(onClick = searchOnlineModels, enabled = !modelCatalogBusy && modelCatalogQuery.isNotBlank(),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))) {
                                            Icon(Icons.Filled.Search, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(if (modelCatalogBusy) "Searching…" else "Search all sources")
                                        }
                                        Text("Hugging Face · GGUF", color = Muted, fontSize = 9.sp)
                                    }
                                    if (modelCatalogMessage.isNotBlank()) Text(modelCatalogMessage, color = Muted, fontSize = 10.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        listOf("Hugging Face", "GitHub").forEach { provider ->
                                            AssistChip(onClick = { modelCatalogMessage = "Included in online search: $provider" },
                                                label = { Text(provider, fontSize = 9.sp) })
                                        }
                                        AssistChip(onClick = {
                                            val url = "https://modelscope.cn/search?search=" + java.net.URLEncoder.encode(modelCatalogQuery, "UTF-8")
                                            runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
                                        }, label = { Text("ModelScope", fontSize = 9.sp) })
                                        AssistChip(onClick = {
                                            val url = "https://civitai.com/search/models?query=" + java.net.URLEncoder.encode(modelCatalogQuery, "UTF-8")
                                            runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
                                        }, label = { Text("Civitai", fontSize = 9.sp) })
                                    }
                                    Text("Other catalogs open their own search pages; verify that a result offers a compatible GGUF file.", color = Muted, fontSize = 9.sp)
                                    Text("DIRECT GGUF DOWNLOAD", color = Starlight, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                    OutlinedTextField(
                                        value = directModelUrl,
                                        onValueChange = { directModelUrl = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = false,
                                        minLines = 1,
                                        maxLines = 3,
                                        placeholder = { Text("Paste a direct HTTPS .gguf file URL") },
                                        colors = fieldColors()
                                    )
                                    Button(onClick = downloadModelFromUrl,
                                        enabled = !directDownloadBusy && !aiBusy && directModelUrl.isNotBlank(),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))) {
                                        Icon(Icons.Filled.CloudDownload, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(if (directDownloadBusy) "Downloading…" else "Download from URL")
                                    }
                                    if (directDownloadBusy) {
                                        val hasKnownSize = directDownloadTotalBytes > 0L
                                        val progress = if (hasKnownSize) {
                                            (directDownloadReceivedBytes.toFloat() / directDownloadTotalBytes.toFloat()).coerceIn(0f, 1f)
                                        } else 0f
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (hasKnownSize) {
                                                LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth(), color = Purple)
                                                Text("${(progress * 100).toInt()}% · ${"%.1f".format(directDownloadReceivedBytes / 1048576.0)} MB of ${"%.1f".format(directDownloadTotalBytes / 1048576.0)} MB", color = Muted, fontSize = 9.sp)
                                            } else {
                                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Purple)
                                                Text("${"%.1f".format(directDownloadReceivedBytes / 1048576.0)} MB downloaded · total size unavailable", color = Muted, fontSize = 9.sp)
                                            }
                                        }
                                    }
                                    if (directDownloadMessage.isNotBlank()) Text(directDownloadMessage, color = Muted, fontSize = 10.sp)
                                    remoteModelResults.take(12).forEach { remote ->
                                        Column(
                                            modifier = Modifier.fillMaxWidth().background(Color(0xFF171326), RoundedCornerShape(9.dp)).padding(9.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text("${remote.source} · ${remote.repository}", color = Paper, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                            Text("${remote.ggufFiles.size} GGUF file(s) · ${remote.downloads} downloads", color = Muted, fontSize = 9.sp)
                                            Text(
                                                if (remote.source == "GitHub") "Repository search result; inspect its contents and license before treating it as a model."
                                                else "Compatibility is not verified by the filename. Check architecture, context needs, quantization, file size, and available RAM.",
                                                color = Muted, fontSize = 8.sp, lineHeight = 11.sp
                                            )
                                            remote.ggufFiles.take(3).forEach { fileName ->
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(fileName, color = Starlight, fontSize = 9.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        TextButton(onClick = {
                                                            val url = remote.url.ifBlank { "https://huggingface.co/${remote.repository}/tree/main" }
                                                            runCatching {
                                                                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
                                                            }.onFailure { modelCatalogMessage = "Could not open the repository: ${it.localizedMessage}" }
                                                        }) { Text("View", color = Purple, fontSize = 10.sp) }
                                                    }
                                                    Text(
                                                        if (remote.source == "GitHub") "Repository lead only · GGUF files not verified"
                                                        else "Quantization: ${modelQuantization(fileName)} · ${localModelDuplicateLabel(fileName, localModelCandidates)}",
                                                        color = Muted, fontSize = 8.sp, lineHeight = 11.sp
                                                    )
                                                }
                                            }
                                            if (remote.ggufFiles.size > 3) Text("+ ${remote.ggufFiles.size - 3} more GGUF files in repository", color = Muted, fontSize = 9.sp)
                                        }
                                    }
                                    if (modelScanMessage.isNotBlank()) {
                                        Text(modelScanMessage, color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                    }
                                    if (localModelCandidates.isNotEmpty()) {
                                        Text("ON-DEVICE MODEL MATCHES (${localModelCandidates.size})",
                                            color = Starlight, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                        OutlinedTextField(
                                            value = localModelSearchQuery,
                                            onValueChange = { localModelSearchQuery = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            placeholder = { Text("Filter found models…") },
                                            colors = fieldColors()
                                        )
                                        val matchingModels = localModelCandidates.filter {
                                            it.name.contains(localModelSearchQuery, ignoreCase = true)
                                        }
                                        matchingModels.take(8).forEach { candidate ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().background(Color(0xFF171326), RoundedCornerShape(9.dp)).padding(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(candidate.name, color = Paper, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    Text("${if (candidate.sizeBytes > 0L) "${"%.2f".format(candidate.sizeBytes / 1073741824.0)} GB" else "Size unavailable"} · ${modelQuantization(candidate.name)}",
                                                        color = Muted, fontSize = 9.sp)
                                                }
                                                TextButton(onClick = { importModelUri(candidate.uri, candidate.name) }, enabled = !aiBusy && !directDownloadBusy) {
                                                    Text("Use model", color = Purple, fontSize = 10.sp)
                                                }
                                            }
                                        }
                                        if (matchingModels.size > 8) Text("Showing 8 of ${matchingModels.size} matches. Refine your search to find another model.",
                                            color = Muted, fontSize = 9.sp)
                                        if (matchingModels.isEmpty()) Text("No local model matches that filter.", color = Muted, fontSize = 10.sp)
                                    }
                                }
                            }
                            Text("TASK MODE", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Writing", "Continuity check").forEach { mode ->
                                    FilterChip(
                                        selected = aiTaskMode == mode,
                                        onClick = { aiTaskMode = mode; aiResult = ""; aiResultContext = ""; showAiReplaceConfirm = false },
                                        enabled = !aiBusy,
                                        leadingIcon = {
                                            Icon(if (mode == "Writing") Icons.Filled.EditNote else Icons.Filled.FactCheck,
                                                contentDescription = null, modifier = Modifier.size(17.dp))
                                        },
                                        label = { Text(mode) }
                                    )
                                }
                            }
                            if (aiTaskMode == "Writing") {
                            Text("QUICK WRITING ACTIONS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    "Continue" to "Continue the selected chapter from the exact end of the active draft. Write only new story prose; do not repeat or summarize existing text. Preserve the established POV, tense, voice, character knowledge, continuity, and scene momentum. Do not resolve major mysteries or introduce unsupported canon.",
                                    "Expand" to "Expand the selected passage with meaningful sensory detail, action, character thought, and atmosphere. Preserve all established facts and avoid padding.",
                                    "Rewrite" to "Rewrite the current passage for clarity, flow, stronger prose, and natural rhythm while preserving its meaning, events, and voice.",
                                    "Dialogue" to "Strengthen the dialogue. Give each speaker a distinct voice, use subtext, natural interruptions, and purposeful action beats. Avoid exposition dumps."
                                ).forEach { (label, prompt) ->
                                    val actionIcon = when (label) {
                                        "Continue" -> Icons.Filled.PlayArrow
                                        "Expand" -> Icons.Filled.AutoFixHigh
                                        "Rewrite" -> Icons.Filled.EditNote
                                        else -> Icons.Filled.Forum
                                    }
                                    FilterChip(
                                        selected = false,
                                        onClick = { aiPrompt = prompt },
                                        leadingIcon = { Icon(actionIcon, contentDescription = null, modifier = Modifier.size(17.dp)) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            }
                            OutlinedTextField(value = aiPrompt, onValueChange = { aiPrompt = it }, label = { Text(if (aiTaskMode == "Writing") "Writing prompt" else "Optional focus for the continuity check") }, minLines = 4, modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                            val promptTokenEstimate = (aiPrompt.trim().length + 3) / 4
                            Text(
                                "${aiPrompt.length} characters • about ${promptTokenEstimate} tokens before book context",
                                color = if (promptTokenEstimate > 1200) Color(0xFFE3B6C2) else Muted,
                                fontSize = 10.sp
                            )
                            Text("CANON CONTEXT", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                            Text("Choose which Story Bible categories the Writing Oracle can use. Your saved references are never changed.",
                                color = Muted, fontSize = 10.sp)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Characters", "Locations", "Lore", "Research", "Planning").forEach { category ->
                                    val categoryIcon = when (category) {
                                        "Characters" -> Icons.Filled.Person
                                        "Locations" -> Icons.Filled.Place
                                        "Lore" -> Icons.Filled.MenuBook
                                        "Planning", "Drafts" -> Icons.Filled.EditNote
                                        else -> Icons.Filled.Science
                                    }
                                    FilterChip(
                                        selected = selectedAiReferenceCategories.contains(category),
                                        onClick = {
                                            selectedAiReferenceCategories = if (selectedAiReferenceCategories.contains(category))
                                                selectedAiReferenceCategories - category
                                            else selectedAiReferenceCategories + category
                                        },
                                        enabled = !aiBusy,
                                        leadingIcon = { Icon(categoryIcon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text(category) }
                                    )
                                }
                            }
                            Text("The book details, selected Story Bible categories, and chapter excerpts use the model's context window.",
                                color = Muted, fontSize = 10.sp)
                            val previewChapterIndex = project.chapters.indexOfFirst { it.id == chapter?.id }
                            val previewPreviousChapters = if (previewChapterIndex > 0) {
                                project.chapters.take(previewChapterIndex).takeLast(2).mapIndexed { offset, previous ->
                                    val number = previewChapterIndex - minOf(2, previewChapterIndex) + offset + 1
                                    val body = if (activeWritingView == "Edited") previous.editedBody else previous.body
                                    Triple(number, previous.title, body.takeLast(if (aiTaskMode == "Continuity check") 900 else 650))
                                }.filter { it.third.isNotBlank() }
                            } else emptyList()
                            val previewReferences = listOf(
                                "Characters" to project.characterEntries,
                                "Locations" to project.locationEntries,
                                "Lore" to project.loreEntries,
                                "Research" to project.researchEntries
                            ).filter { (category, _) -> selectedAiReferenceCategories.contains(category) }
                                .flatMap { (category, entries) -> entries.map { category to it } }.take(8)
                            val previewActiveDraft = if (activeWritingView == "Edited") chapter?.editedBody.orEmpty() else chapter?.body.orEmpty()
                            val previewAlternateDraft = if (activeWritingView == "Edited") chapter?.body.orEmpty() else chapter?.editedBody.orEmpty()
                            TextButton(onClick = { showAiContextPreview = !showAiContextPreview }) {
                                Text(if (showAiContextPreview) "Hide context preview" else "Preview context sent to AI")
                            }
                            if (showAiContextPreview) {
                                Surface(color = Color(0xAA171326), shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("CONTEXT PREVIEW", color = Starlight, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                        Text("Book details: synopsis ${minOf(project.synopsis.length, 500)}/500 chars • notes ${minOf(project.notes.length, 600)}/600 chars",
                                            color = Muted, fontSize = 10.sp)
                                        if (project.synopsis.isNotBlank()) Text("Synopsis sample: ${project.synopsis.take(180)}${if (project.synopsis.length > 180) "…" else ""}",
                                            color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        if (project.notes.isNotBlank()) Text("Notes sample: ${project.notes.take(180)}${if (project.notes.length > 180) "…" else ""}",
                                            color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        val activePreviewLimit = if (aiTaskMode == "Continuity check") 5000 else 2200
                                        val activePreviewExcerpt = previewActiveDraft.takeLast(activePreviewLimit)
                                        Text("Active chapter: ${if (previewChapterIndex >= 0) "Chapter ${previewChapterIndex + 1}" else "not selected"} • $activeWritingView • ${activePreviewExcerpt.length} chars included${if (previewActiveDraft.length > activePreviewLimit) " (ending excerpt only)" else ""}",
                                            color = Paper, fontSize = 11.sp)
                                        if (activePreviewExcerpt.isNotBlank()) Text("Included ending sample: …${activePreviewExcerpt.takeLast(240)}",
                                            color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        Text("Earlier chapters: ${previewPreviousChapters.size} excerpt(s) • ${previewPreviousChapters.sumOf { it.third.length }} chars",
                                            color = Paper, fontSize = 11.sp)
                                        previewPreviousChapters.forEach { (number, title, excerpt) ->
                                            Text("• Chapter $number — $title (${excerpt.length} chars)", color = Muted, fontSize = 10.sp)
                                            Text("  Included ending sample: …${excerpt.takeLast(180)}", color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        }
                                        Text("Story Bible: ${previewReferences.size}/8 selected entries", color = Paper, fontSize = 11.sp)
                                        previewReferences.forEach { (category, entry) ->
                                            val includedDetails = entry.details.take(if (aiTaskMode == "Continuity check") 260 else 180)
                                            Text("• $category / ${entry.title} (${includedDetails.length} chars)",
                                                color = Muted, fontSize = 10.sp)
                                            if (includedDetails.isNotBlank()) Text("  Included sample: ${includedDetails.take(180)}${if (includedDetails.length > 180) "…" else ""}",
                                                color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        }
                                        val alternatePreviewExcerpt = previewAlternateDraft.takeLast(700)
                                        Text("Alternate version: ${alternatePreviewExcerpt.length} chars${if (previewAlternateDraft.length > 700) " (ending excerpt only)" else ""}",
                                            color = Paper, fontSize = 11.sp)
                                        if (alternatePreviewExcerpt.isNotBlank()) Text("Included ending sample: …${alternatePreviewExcerpt.takeLast(180)}",
                                            color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        Text("Your ${if (aiTaskMode == "Continuity check") "analysis focus" else "writing prompt"} (${aiPrompt.trim().length} chars):",
                                            color = Paper, fontSize = 11.sp)
                                        if (aiPrompt.isNotBlank()) Text(aiPrompt.trim().take(400) + if (aiPrompt.trim().length > 400) "…" else "",
                                            color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        else Text("No additional author instruction entered.", color = Muted, fontSize = 10.sp)
                                        Text("Samples are shortened for display; source counts show the full amount sent to AI.",
                                            color = Muted, fontSize = 10.sp)
                                    }
                                }
                            }
                            Text("RESPONSE LENGTH", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Quick" to 96, "Standard" to 180, "Extended" to 256).forEach { (label, tokens) ->
                                    FilterChip(
                                        selected = aiMaxTokens == tokens,
                                        onClick = { aiMaxTokens = tokens },
                                        enabled = !aiBusy,
                                        label = { Text(label) }
                                    )
                                }
                            }
                            Text("Maximum generated tokens: $aiMaxTokens", color = Muted, fontSize = 10.sp)
                            Button(onClick = {
                                if (modelPath.isBlank()) ioMessage = "Import a GGUF model first."
                                else if (aiTaskMode == "Writing" && aiPrompt.isBlank()) ioMessage = "Enter a prompt first."
                                else coroutineScope.launch {
                                    val requestProjectId = project.id
                                    val requestChapterId = chapter?.id
                                    val requestTaskMode = aiTaskMode
                                    val requestWritingView = activeWritingView
                                    val requestChapterLabel = if (chapter == null) "No chapter selected" else "Chapter ${project.chapters.indexOfFirst { it.id == chapter.id } + 1}: ${chapter.title}"
                                    val request = buildString {
                                        if (aiTaskMode == "Continuity check") {
                                            appendLine("TASK: READ-ONLY CONTINUITY ANALYSIS. Do not write story prose, continue the chapter, rewrite text, or propose replacement passages.")
                                            appendLine("Compare the active chapter and supplied earlier excerpts against the selected Story Bible references and book details. Report only evidence-based findings.")
                                            appendLine("Use exactly these finding labels: CONFIRMED CONFLICT, POSSIBLE CONFLICT, UNRESOLVED / NEEDS AUTHOR DECISION, and NO ISSUE FOUND. For every finding, include an Evidence line that cites the exact supplied SOURCE label, such as [Chapter 2 — Title / Manuscript], [Story Bible / Characters / Name], [Book Synopsis], or [Project Notes]. Cite both sides when comparing sources. Include a short exact quotation when the supplied excerpt supports one; never fabricate or silently alter a quotation. Explain the conflict in plain language and distinguish explicit canon from inference. Do not invent missing facts or treat an omitted excerpt as proof that an event did not happen. If context is insufficient, say what source or detail is missing. Treat alternate-version differences as questions for the author unless another source establishes which version is canon. If no issue is found, state which sources were actually checked. End with a concise overall assessment.")
                                        } else appendLine("TASK: WRITING ASSISTANCE. Preserve established canon and continuity.")
                                        append("Book: ").append(project.title).append(". ")
                                        if (project.author.isNotBlank()) append("Author: ").append(project.author).append(". ")
                                        if (project.genre.isNotBlank()) append("Genre: ").append(project.genre).append(". ")
                                        appendLine()
                                        appendLine("BOOK WRITING DIRECTION — follow unless a chapter override or immediate author instruction takes precedence.")
                                        if (project.writingStyle.isNotBlank()) appendLine("Writing style: ${project.writingStyle}")
                                        if (project.tone.isNotBlank()) appendLine("Tone: ${project.tone}")
                                        if (project.pov.isNotBlank()) appendLine("Default POV: ${project.pov}")
                                        if (project.tense.isNotBlank()) appendLine("Default tense: ${project.tense}")
                                        if (project.pacing.isNotBlank()) appendLine("Pacing: ${project.pacing}")
                                        if (project.narrativeVoice.isNotBlank()) appendLine("Narrative voice: ${project.narrativeVoice}")
                                        if (project.descriptionLevel.isNotBlank()) appendLine("Description level: ${project.descriptionLevel}")
                                        if (project.dialogueStyle.isNotBlank()) appendLine("Dialogue style: ${project.dialogueStyle}")
                                        if (project.targetChapterCount > 0) appendLine("Target total chapters: ${project.targetChapterCount}")
                                        if (project.targetWordCount > 0) appendLine("Target total words: ${project.targetWordCount}")
                                        if (project.automationInstructions.isNotBlank()) appendLine("Author automation instructions: ${project.automationInstructions}")
                                        if (chapter != null) {
                                            appendLine("CHAPTER-SPECIFIC OVERRIDES — only apply to this chapter:")
                                            if (chapter.targetWordCount > 0) appendLine("Target chapter word count: ${chapter.targetWordCount}")
                                            if (chapter.pov.isNotBlank()) appendLine("POV override: ${chapter.pov}")
                                            if (chapter.writingStyle.isNotBlank()) appendLine("Writing style override: ${chapter.writingStyle}")
                                            if (chapter.tone.isNotBlank()) appendLine("Tone override: ${chapter.tone}")
                                            if (chapter.tense.isNotBlank()) appendLine("Tense override: ${chapter.tense}")
                                            if (chapter.pacing.isNotBlank()) appendLine("Pacing override: ${chapter.pacing}")
                                            if (chapter.instructions.isNotBlank()) appendLine("Chapter instructions: ${chapter.instructions}")
                                        }
                                        if (project.series.isNotBlank()) append("Series: ").append(project.series).append(". ")
                                        if (project.synopsis.isNotBlank()) appendLine("SOURCE [Book Synopsis]: " + project.synopsis.take(500))
                                        if (project.notes.isNotBlank()) appendLine("SOURCE [Project Notes]: " + project.notes.take(600))
                                        val currentChapterIndex = project.chapters.indexOfFirst { it.id == chapter?.id }
                                        append("ACTIVE CHAPTER: ")
                                        if (currentChapterIndex >= 0) append("Chapter ").append(currentChapterIndex + 1).append(" — ")
                                        append(chapter?.title ?: "Not selected").appendLine()
                                        val previousChapterContext = if (currentChapterIndex > 0) {
                                            project.chapters.take(currentChapterIndex).takeLast(2).mapIndexed { offset, previousChapter ->
                                                val previousIndex = currentChapterIndex - minOf(2, currentChapterIndex) + offset
                                                val previousText = if (activeWritingView == "Edited") previousChapter.editedBody else previousChapter.body
                                                val excerptLimit = if (aiTaskMode == "Continuity check") 900 else 650
                                                Triple(previousIndex + 1, previousChapter.title, previousText.takeLast(excerptLimit))
                                            }.filter { it.third.isNotBlank() }
                                        } else emptyList()
                                        if (previousChapterContext.isNotEmpty()) {
                                            appendLine("PREVIOUS CHAPTER CONTINUITY — excerpts only; these are earlier events, not the current continuation point:")
                                            previousChapterContext.forEach { (number, title, excerpt) ->
                                                append("SOURCE [Chapter ").append(number).append(" — ").append(title).appendLine("]:")
                                                appendLine(excerpt)
                                            }
                                            appendLine("Maintain continuity with these earlier events, character knowledge, and established facts. Do not repeat or continue from these excerpts.")
                                        }
                                        val references = listOf(
                                            "Characters" to project.characterEntries,
                                            "Locations" to project.locationEntries,
                                            "Lore" to project.loreEntries,
                                            "Research" to project.researchEntries
                                        ).filter { (category, _) -> selectedAiReferenceCategories.contains(category) }
                                            .flatMap { (category, entries) -> entries.map { category to it } }.take(8)
                                        if (references.isNotEmpty()) {
                                            appendLine("Story reference notes (category labels are authoritative):")
                                            references.forEach { (category, entry) ->
                                                append("- SOURCE [Story Bible / ").append(category).append(" / ").append(entry.title)
                                                    .append("]: ").append(entry.details.take(if (aiTaskMode == "Continuity check") 260 else 180)).appendLine()
                                            }
                                        }
                                        val activeDraft = if (activeWritingView == "Edited") chapter?.editedBody.orEmpty() else chapter?.body.orEmpty()
                                        val referenceDraft = if (activeWritingView == "Edited") chapter?.body.orEmpty() else chapter?.editedBody.orEmpty()
                                        appendLine("Active writing view: $activeWritingView")
                                        if (activeDraft.isNotBlank()) {
                                            val activeLimit = if (aiTaskMode == "Continuity check") 5000 else 2200
                                            appendLine(if (aiTaskMode == "Continuity check") "SOURCE [Chapter ${currentChapterIndex + 1} — ${chapter?.title ?: "Untitled"} / $activeWritingView] — inspect this excerpt for consistency; do not rewrite it:" else "ACTIVE DRAFT — this is the text to continue or work from. Its final words are the exact continuation point:")
                                            if (activeDraft.length > activeLimit) appendLine("[Earlier text omitted; only the ending excerpt is included.]")
                                            append(activeDraft.takeLast(activeLimit))
                                            appendLine()
                                        } else {
                                            appendLine("The active draft is empty. Do not invent prior events; begin a suitable opening for this chapter.")
                                        }
                                        if (referenceDraft.isNotBlank()) {
                                            appendLine(if (aiTaskMode == "Continuity check") "SOURCE [Chapter ${currentChapterIndex + 1} — ${chapter?.title ?: "Untitled"} / ${if (activeWritingView == "Edited") "Manuscript" else "Edited"} — alternate version] — compare carefully; differences are not automatically contradictions:" else "Alternate-version reference only — do not continue from this version or overwrite its distinct choices:")
                                            append(referenceDraft.takeLast(700))
                                            appendLine()
                                        }
                                        if (aiPrompt.isNotBlank()) {
                                            appendLine(if (aiTaskMode == "Continuity check") "Author focus / question:" else "User request:")
                                            append(aiPrompt.trim())
                                        }
                                    }
                                    aiResult = ""
                                    aiResultContext = ""
                                    showAiReplaceConfirm = false
                                    aiBusy = true
                                    val generated = withContext(Dispatchers.IO) {
                                        runCatching { generateWithCoreAI(modelPath, request, aiMaxTokens) }
                                            .getOrElse { "AI Core error: " + (it.localizedMessage ?: "generation failed") }
                                    }
                                    if (selectedProjectId == requestProjectId && selectedChapterId == requestChapterId && activeWritingView == requestWritingView && aiTaskMode == requestTaskMode) {
                                        aiResult = generated
                                        aiResultContext = "$requestTaskMode • $requestChapterLabel • $requestWritingView version"
                                    } else {
                                        ioMessage = "AI finished for a different chapter, draft version, or task; its result was discarded to prevent a mix-up."
                                    }
                                    aiBusy = false
                                }
                            }, enabled = !aiBusy) { Text(if (aiBusy) "Generating…" else "Generate") }
                            if (aiResult.isNotBlank()) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(if (aiTaskMode == "Continuity check") "CONTINUITY REPORT" else "SUGGESTED TEXT", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        Text("${wordCount(aiResult)} words", color = Muted, fontSize = 10.sp)
                                        if (aiResultContext.isNotBlank()) Text("Generated for: $aiResultContext", color = Starlight, fontSize = 10.sp)
                                        if (aiResultContext.startsWith("Continuity check")) {
                                            Text("Targeted review only: this report checks the supplied chapter excerpt, up to two earlier excerpts, and up to eight selected Story Bible entries. It is not a full-book scan.",
                                                color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = {
                                            clipboardManager.setText(AnnotatedString(aiResult))
                                            ioMessage = if (aiResultContext.startsWith("Continuity check")) "Continuity report copied to clipboard." else "AI suggestion copied to clipboard."
                                        }) { Text("Copy") }
                                        TextButton(onClick = {
                                            aiResult = ""
                                            aiResultContext = ""
                                            showAiReplaceConfirm = false
                                        }) { Text("Clear suggestion") }
                                    }
                                }
                                Text(aiResult, color = Paper, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()))
                                if (aiTaskMode == "Writing" && !aiResult.startsWith("AI Core error") && chapter != null) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = {
                                            updateChapter { current ->
                                                val separator = if (current.editedBody.isBlank()) "" else System.lineSeparator() + System.lineSeparator()
                                                current.copy(editedBody = current.editedBody + separator + aiResult)
                                            }
                                            activeTab = "Write"
                                            activeWritingView = "Edited"
                                            ioMessage = "Suggestion appended to edited draft; original manuscript preserved."
                                        }, modifier = Modifier.weight(1f)) { Text("Append to edited") }
                                        TextButton(onClick = { showAiReplaceConfirm = true }, modifier = Modifier.weight(1f)) {
                                            Text("Replace edited chapter", color = Color(0xFFE3B6C2))
                                        }
                                    }
                                }
                            }
                            if (showAiReplaceConfirm) {
                                AlertDialog(
                                    onDismissRequest = { showAiReplaceConfirm = false },
                                    title = { Text("Replace edited chapter?") },
                                    text = { Text("This replaces the entire edited version of “${chapter?.title ?: "this chapter"}” with the generated suggestion. Twizted Studio will automatically save the current edited text to chapter history first (when it contains text). The original manuscript remains unchanged.") },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            val previousEdited = chapter?.editedBody.orEmpty()
                                            updateChapter { current ->
                                                val snapshot = if (previousEdited.isNotBlank()) {
                                                    ChapterRevision(
                                                        "revision-${System.currentTimeMillis()}",
                                                        System.currentTimeMillis(),
                                                        true,
                                                        previousEdited
                                                    )
                                                } else null
                                                current.copy(
                                                    editedBody = aiResult,
                                                    revisions = if (snapshot != null) (current.revisions + snapshot).takeLast(30) else current.revisions
                                                )
                                            }
                                            showAiReplaceConfirm = false
                                            activeTab = "Write"
                                            activeWritingView = "Edited"
                                            ioMessage = if (previousEdited.isNotBlank())
                                                "Previous edited chapter saved to history; AI suggestion applied. Original manuscript preserved."
                                            else "AI suggestion applied. Original manuscript preserved."
                                        }) { Text("Replace edited chapter") }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { showAiReplaceConfirm = false }) { Text("Cancel") }
                                    }
                                )
                            }
                            }
                        }
                        "Ideas" -> {
                            Surface(color = Color(0xFF211833), shape = RoundedCornerShape(19.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("✦  IDEAS & DEVELOPMENT STUDIO", color = Starlight, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp)
                                    Text("A separate planning room for this book. Brainstorm, test ideas, develop characters and outline changes without silently changing your manuscript or Story Bible.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
                                    Text("CURRENT BOOK", color = Purple, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                    Text(project.title, color = Paper, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    Text("${studioMessages.count { it.role == "user" }} prompts  •  Private on-device session", color = Muted, fontSize = 10.sp)
                                }
                            }
                            OutlinedTextField(value = studioPrompt, onValueChange = { studioPrompt = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 180.dp),
                                label = { Text("Your idea, question, or development request") },
                                placeholder = { Text("Example: Help me strengthen the midpoint and make the character's choice feel inevitable…") },
                                minLines = 3, colors = fieldColors())
                            Button(onClick = {
                                val userText = studioPrompt.trim()
                                if (modelPath.isBlank()) ioMessage = "Import a GGUF model in AI Core before using Ideas Studio."
                                else if (userText.isBlank()) ioMessage = "Write an idea or question first."
                                else {
                                    val projectSnapshot = project
                                    val chapterSnapshot = chapter
                                    val historySnapshot = studioMessages.takeLast(8)
                                    studioMessages = studioMessages + StudioMessage("user", userText)
                                    studioPrompt = ""
                                    aiBusy = true
                                    coroutineScope.launch {
                                        val request = buildString {
                                            appendLine("ROLE: You are the author's private book-development partner inside Twizted Studio.")
                                            appendLine("PURPOSE: Brainstorm, critique, plan, and help develop this book. Do not write a full chapter unless explicitly requested.")
                                            appendLine("BOUNDARIES: Discussion only. Never claim that you changed the manuscript, chapter records, Story Bible, or settings. Present proposed changes as suggestions for the author to review. Preserve established canon; label speculative ideas clearly.")
                                            appendLine("BOOK: ${projectSnapshot.title}")
                                            if (projectSnapshot.genre.isNotBlank()) appendLine("GENRE: ${projectSnapshot.genre}")
                                            if (projectSnapshot.synopsis.isNotBlank()) appendLine("SYNOPSIS: ${projectSnapshot.synopsis.take(1800)}")
                                            if (projectSnapshot.notes.isNotBlank()) appendLine("AUTHOR NOTES: ${projectSnapshot.notes.take(1400)}")
                                            appendLine("WRITING DEFAULTS: style=${projectSnapshot.writingStyle}; tone=${projectSnapshot.tone}; POV=${projectSnapshot.pov}; tense=${projectSnapshot.tense}; pacing=${projectSnapshot.pacing}; target chapters=${projectSnapshot.targetChapterCount}; target words=${projectSnapshot.targetWordCount}.")
                                            chapterSnapshot?.let { current ->
                                                appendLine("SELECTED CHAPTER: ${current.title}")
                                                appendLine("CHAPTER EXCERPT: ${(current.editedBody.ifBlank { current.body }).take(2200)}")
                                            }
                                            listOf("Characters" to projectSnapshot.characterEntries, "Locations" to projectSnapshot.locationEntries, "Lore" to projectSnapshot.loreEntries, "Research" to projectSnapshot.researchEntries, "Planning" to projectSnapshot.planningEntries).forEach { (category, entries) ->
                                                if (entries.isNotEmpty()) {
                                                    appendLine("STORY BIBLE — $category:")
                                                    entries.take(5).forEach { entry -> appendLine("${entry.title}: ${entry.details.take(450)}") }
                                                }
                                            }
                                            historySnapshot.forEach { message -> appendLine("${if (message.role == "user") "AUTHOR" else "DEVELOPMENT PARTNER"}: ${message.content.take(1000)}") }
                                            appendLine("AUTHOR'S CURRENT REQUEST: $userText")
                                            appendLine("Respond with practical, clearly structured ideas. For a broad revision, outline scope, affected chapters or story-bible areas, continuity risks, and a safe review sequence. Ask at most one essential clarifying question.")
                                        }
                                        val generated = withContext(Dispatchers.IO) {
                                            runCatching { generateWithCoreAI(modelPath, request, 256) }
                                                .getOrElse { "AI Core error: " + (it.localizedMessage ?: "generation failed") }
                                        }
                                        if (selectedProjectId == projectSnapshot.id) studioMessages = studioMessages + StudioMessage("assistant", generated)
                                        else ioMessage = "Ideas Studio finished for another book. Reopen that book to review its saved conversation."
                                        aiBusy = false
                                    }
                                }
                            }, enabled = !aiBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(if (aiBusy) "Thinking…" else "Discuss with Ideas Studio")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text("IDEAS STUDIO RESPONSE", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                TextButton(onClick = { studioMessages = emptyList(); studioPrompt = "" }, enabled = !aiBusy) { Text("Clear chat") }
                            }
                            Surface(color = Color(0xFF171326), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 430.dp)) {
                                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (studioMessages.none { it.role == "assistant" }) {
                                        if (aiBusy) {
                                            Text("Ideas Studio is thinking…", color = Starlight, fontWeight = FontWeight.SemiBold)
                                            Text("Your request is being processed on this device. The reply will appear in this panel.", color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                                        } else {
                                            Text("Your AI responses will appear here", color = Starlight, fontWeight = FontWeight.SemiBold)
                                            Text("Send a question or development idea above. Your conversation and the book's planning context will appear in this window.", color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                                        }
                                    }
                                    studioMessages.forEach { message ->
                                        val isUser = message.role == "user"
                                        Surface(color = if (isUser) Color(0xFF33264B) else Color(0xFF211833), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Text(if (isUser) "YOU" else "IDEAS STUDIO", color = if (isUser) Starlight else Purple, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                                Text(message.content, color = Paper, fontSize = 13.sp, lineHeight = 19.sp)
                                                if (!isUser) {
                                                    TextButton(onClick = {
                                                        aiPrompt = "Use this development direction as guidance for the selected writing task. Do not change canon beyond the instructions I give in the Writing Oracle.\n\n" + message.content
                                                        activeTab = "AI Core"
                                                        aiTaskMode = "Writing"
                                                        ioMessage = "Development notes transferred to the Writing Oracle prompt. Review and edit before generating."
                                                    }, enabled = !aiBusy) { Text("Send to Writing Oracle") }
                                                }
                                            }
                                        }
                                    }
                                    if (aiBusy && studioMessages.any { it.role == "user" }) {
                                        Text("Generating response…", color = Muted, fontSize = 11.sp)
                                    }
                                }
                            }
                            Text("Ideas Studio is a planning conversation, not an automatic editor. Nothing in your book changes unless you deliberately move approved guidance into a writing or editing action.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
                        }
                        else -> {
                            Text(project.title, color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("✧  THE STORY ARCHIVE", color = Starlight, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.25.sp)
                            Text("Organize characters, locations, lore, research and planning for this book.", color = Muted, fontSize = 11.sp)
                            Text("PROJECT NOTES", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            OutlinedTextField(value = project.notes, onValueChange = { value -> updateProject { it.copy(notes = value) } },
                                placeholder = { Text("Ideas, themes, open questions, research leads…", color = Muted) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp, max = 150.dp), colors = fieldColors(),
                                textStyle = LocalTextStyle.current.copy(color = Paper, fontSize = 13.sp, lineHeight = 19.sp))
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Characters", "Locations", "Lore", "Research", "Planning", "Drafts").forEach { category ->
                                    val categoryCount = bibleEntries(category).size
                                    val categoryIcon = when (category) {
                                        "Characters" -> Icons.Filled.Person
                                        "Locations" -> Icons.Filled.Place
                                        "Lore" -> Icons.Filled.MenuBook
                                        "Planning" -> Icons.Filled.EditNote
                                        else -> Icons.Filled.Science
                                    }
                                    FilterChip(selected = selectedBibleCategory == category, onClick = {
                                        selectedBibleCategory = category
                                        bibleSearchQuery = ""
                                    }, leadingIcon = {
                                        Icon(categoryIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }, label = { Text("$category  ·  $categoryCount") })
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(selectedBibleCategory.uppercase(), color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Spacer(Modifier.weight(1f))
                                if (selectedBibleCategory == "Characters") {
                                    TextButton(onClick = { showGlobalCharacters = true }) { Text("Global collection (${globalCharacters.size})", color = Purple, fontSize = 10.sp) }
                                }
                                Button(onClick = {
                                    editingBibleEntryId = null
                                    draftBibleTitle = ""
                                    draftBibleDetails = ""
                                    showBibleEntryDialog = true
                                }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))) {
                                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(4.dp)); Text("Add entry")
                                }
                            }
                            OutlinedTextField(
                                value = bibleSearchQuery,
                                onValueChange = { bibleSearchQuery = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                placeholder = { Text("Search ${selectedBibleCategory.lowercase()}…", color = Muted) },
                                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Purple) },
                                trailingIcon = {
                                    if (bibleSearchQuery.isNotBlank()) TextButton(onClick = { bibleSearchQuery = "" }) { Text("Clear") }
                                },
                                colors = fieldColors()
                            )
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                val allEntries = bibleEntries(selectedBibleCategory)
                                val categoryWordCount = allEntries.sumOf { entry ->
                                    entry.details.trim().split(Regex("\\s+")).count { it.isNotBlank() }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${allEntries.size} entries  ·  $categoryWordCount reference words",
                                        color = Muted, fontSize = 10.sp
                                    )
                                    TextButton(onClick = { bibleSortAlphabetically = !bibleSortAlphabetically }) {
                                        Text(if (bibleSortAlphabetically) "A–Z" else "Saved order", color = Purple, fontSize = 11.sp)
                                    }
                                }
                                val query = bibleSearchQuery.trim()
                                val matchingEntries = allEntries.filter { query.isBlank() ||
                                    it.title.contains(query, ignoreCase = true) || it.details.contains(query, ignoreCase = true) }
                                val entries = if (bibleSortAlphabetically) matchingEntries.sortedBy { it.title.lowercase() } else matchingEntries
                                if (entries.isEmpty()) {
                                    Text(
                                        if (allEntries.isEmpty()) "This archive is waiting for its first entry." else "No matching entries. Try another search.",
                                        color = Muted, modifier = Modifier.padding(vertical = 16.dp)
                                    )
                                }
                                entries.forEach { entry ->
                                    Surface(color = Color(0xE6191428), shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(if (wideLayout) 18.dp else 13.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("✧", color = AccentGlow, fontSize = 16.sp)
                                                Spacer(Modifier.width(7.dp))
                                                Text(entry.title, color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                if (entry.details.isNotBlank()) {
                                                    val entryWordCount = entry.details.trim().split(Regex("\\s+")).count { it.isNotBlank() }
                                                    Text("$entryWordCount words", color = Muted, fontSize = 10.sp)
                                                }
                                            }
                                            if (entry.details.isNotBlank()) {
                                                Spacer(Modifier.height(5.dp))
                                                Text(entry.details, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                                            }
                                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                                TextButton(onClick = {
                                                    clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(buildString {
                                                        append(entry.title)
                                                        if (entry.details.isNotBlank()) {
                                                            append("\n\n")
                                                            append(entry.details)
                                                        }
                                                    }))
                                                    ioMessage = "Copied ${entry.title} to clipboard."
                                                }) { Text("Copy") }
                                                if (selectedBibleCategory == "Characters") TextButton(onClick = {
                                                    if (globalCharacters.none { it.title.equals(entry.title, ignoreCase = true) && it.details == entry.details }) {
                                                        globalCharacters = globalCharacters + GlobalCharacter("global-${System.currentTimeMillis()}", entry.title, entry.details)
                                                        ioMessage = "Saved ${entry.title} as a reusable global character. The book character remains independent."
                                                    } else ioMessage = "A matching character already exists in the global collection."
                                                }) { Text("Save to Global") }
                                                TextButton(onClick = {
                                                    editingBibleEntryId = entry.id
                                                    draftBibleTitle = entry.title
                                                    draftBibleDetails = entry.details
                                                    showBibleEntryDialog = true
                                                }) { Text("Edit") }
                                                TextButton(onClick = { pendingDeleteBibleEntryId = entry.id }) {
                                                    Text("Delete", color = Color(0xFFE39AAB))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("ON-DEVICE STORAGE  •  $engineVer", color = Muted, fontSize = 9.sp, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                }

                if (showGlobalCharacters) {
                    AlertDialog(onDismissRequest = { showGlobalCharacters = false },
                        title = { Text("Global character collection") },
                        text = {
                            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("These are reusable originals. Adding one to this book creates a separate copy; editing or removing a book copy never changes the global original.", color = Muted, fontSize = 11.sp)
                                Button(onClick = {
                                    showGlobalCharacters = false
                                    editingGlobalCharacterId = null
                                    draftGlobalCharacterTitle = ""
                                    draftGlobalCharacterDetails = ""
                                    globalCharacterError = ""
                                    showGlobalCharacterEditor = true
                                }, modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))) {
                                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Create global character")
                                }
                                if (globalCharacters.isEmpty()) Text("No global characters yet. Use Save to Global on a character in this book to add its original profile here.", color = Muted)
                                globalCharacters.forEach { original ->
                                    Surface(color = Color(0xFF171326), shape = RoundedCornerShape(12.dp)) {
                                        Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                            Text(original.title, color = Paper, fontWeight = FontWeight.SemiBold)
                                            if (original.details.isNotBlank()) Text(original.details, color = Muted, fontSize = 11.sp)
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                                TextButton(onClick = {
                                                    val copy = BibleEntry("character-${System.currentTimeMillis()}-${(0..999).random()}", original.title, original.details)
                                                    updateProject { p -> p.copy(characterEntries = p.characterEntries + copy, characters = "") }
                                                    ioMessage = "Added an independent copy of ${original.title} to ${project.title}. The global original was not changed."
                                                }) { Text("Add copy to this book") }
                                                TextButton(onClick = {
                                                    editingGlobalCharacterId = original.id
                                                    draftGlobalCharacterTitle = original.title
                                                    draftGlobalCharacterDetails = original.details
                                                    globalCharacterError = ""
                                                    showGlobalCharacters = false
                                                    showGlobalCharacterEditor = true
                                                }) { Text("Edit original") }
                                                TextButton(onClick = { pendingDeleteGlobalCharacterId = original.id }) {
                                                    Text("Delete original", color = Color(0xFFE39AAB))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showGlobalCharacters = false }) { Text("Done") } })
                }
                if (showGlobalCharacterEditor) {
                    AlertDialog(
                        onDismissRequest = {
                            showGlobalCharacterEditor = false
                            showGlobalCharacters = true
                            globalCharacterError = ""
                        },
                        title = { Text(if (editingGlobalCharacterId == null) "Create global character" else "Edit global original") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("This is the reusable original. Changes here do not alter copies already added to individual books.", color = Muted, fontSize = 11.sp)
                                OutlinedTextField(
                                    value = draftGlobalCharacterTitle,
                                    onValueChange = { draftGlobalCharacterTitle = it; globalCharacterError = "" },
                                    label = { Text("Character name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = draftGlobalCharacterDetails,
                                    onValueChange = { draftGlobalCharacterDetails = it },
                                    label = { Text("Character profile, traits, history…") },
                                    minLines = 4,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (globalCharacterError.isNotBlank()) {
                                    Text(globalCharacterError, color = Color(0xFFFF9AAB), fontSize = 11.sp)
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val cleanTitle = draftGlobalCharacterTitle.trim()
                                val cleanDetails = draftGlobalCharacterDetails.trim()
                                val editingId = editingGlobalCharacterId
                                if (cleanTitle.isBlank()) {
                                    globalCharacterError = "Enter a character name."
                                } else {
                                    val duplicate = globalCharacters.any {
                                        it.id != editingId && it.title.equals(cleanTitle, ignoreCase = true) && it.details == cleanDetails
                                    }
                                    if (duplicate) {
                                        globalCharacterError = "This exact character profile already exists in the global collection."
                                    } else {
                                        globalCharacters = if (editingId == null) {
                                            globalCharacters + GlobalCharacter(
                                                "global-${System.currentTimeMillis()}-${(0..999).random()}",
                                                cleanTitle,
                                                cleanDetails
                                            )
                                        } else {
                                            globalCharacters.map { original ->
                                                if (original.id == editingId) original.copy(title = cleanTitle, details = cleanDetails)
                                                else original
                                            }
                                        }
                                        showGlobalCharacterEditor = false
                                        showGlobalCharacters = true
                                        globalCharacterError = ""
                                    }
                                }
                            }) { Text(if (editingGlobalCharacterId == null) "Create character" else "Save original") }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                showGlobalCharacterEditor = false
                                showGlobalCharacters = true
                                globalCharacterError = ""
                            }) { Text("Cancel") }
                        }
                    )
                }
                if (pendingDeleteGlobalCharacterId != null) {
                    val deletingOriginal = globalCharacters.firstOrNull { it.id == pendingDeleteGlobalCharacterId }
                    AlertDialog(
                        onDismissRequest = { pendingDeleteGlobalCharacterId = null },
                        title = { Text("Delete global original?") },
                        text = {
                            Text("Delete “${deletingOriginal?.title ?: "this character"}” from the global collection? Copies already added to individual books will remain unchanged.")
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                globalCharacters = globalCharacters.filterNot { it.id == pendingDeleteGlobalCharacterId }
                                pendingDeleteGlobalCharacterId = null
                            }) { Text("Delete original", color = Color(0xFFE39AAB)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingDeleteGlobalCharacterId = null }) { Text("Cancel") }
                        }
                    )
                }
                if (showChapterDirection && chapter != null) {
                    AlertDialog(onDismissRequest = { showChapterDirection = false },
                        title = { Text("Chapter AI direction") },
                        text = {
                            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Leave a field blank to inherit the book default. These overrides affect this chapter only.", color = Muted, fontSize = 11.sp)
                                OutlinedTextField(value = draftChapterTargetWords, onValueChange = { draftChapterTargetWords = it.filter(Char::isDigit) }, label = { Text("Target chapter word count") }, singleLine = true)
                                OutlinedTextField(value = draftChapterPov, onValueChange = { draftChapterPov = it }, label = { Text("POV override") }, placeholder = { Text("e.g. Iris — third-person limited") })
                                OutlinedTextField(value = draftChapterStyle, onValueChange = { draftChapterStyle = it }, label = { Text("Writing style override") })
                                OutlinedTextField(value = draftChapterTone, onValueChange = { draftChapterTone = it }, label = { Text("Tone override") })
                                OutlinedTextField(value = draftChapterTense, onValueChange = { draftChapterTense = it }, label = { Text("Tense override") })
                                OutlinedTextField(value = draftChapterPacing, onValueChange = { draftChapterPacing = it }, label = { Text("Pacing override") })
                                OutlinedTextField(value = draftChapterInstructions, onValueChange = { draftChapterInstructions = it }, label = { Text("Chapter-specific AI instructions") }, minLines = 3)
                            }
                        },
                        confirmButton = { TextButton(onClick = {
                            updateChapter { it.copy(targetWordCount = draftChapterTargetWords.toIntOrNull() ?: 0,
                                pov = draftChapterPov.trim(), writingStyle = draftChapterStyle.trim(), tone = draftChapterTone.trim(),
                                tense = draftChapterTense.trim(), pacing = draftChapterPacing.trim(), instructions = draftChapterInstructions.trim()) }
                            showChapterDirection = false
                        }) { Text("Save chapter direction") } },
                        dismissButton = { TextButton(onClick = { showChapterDirection = false }) { Text("Cancel") } })
                }
                if (showRevisionDialog) {
                    AlertDialog(
                        onDismissRequest = { showRevisionDialog = false },
                        title = { Text("Chapter version history") },
                        text = {
                            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                                Text("Saved versions for the ${if (activeWritingView == "Edited") "edited draft" else "original manuscript"}. Up to 30 versions are kept per chapter.", color = Muted, fontSize = 12.sp)
                                Spacer(Modifier.height(8.dp))
                                if (revisionChoices.isEmpty()) Text("No saved versions for this view yet.", color = Muted)
                                revisionChoices.forEach { revision ->
                                    TextButton(onClick = {
                                        updateChapter { if (revision.edited) it.copy(editedBody = revision.content) else it.copy(body = revision.content) }
                                        ioMessage = "Restored chapter version from ${java.text.SimpleDateFormat("MMM d, yyyy • HH:mm", java.util.Locale.getDefault()).format(java.util.Date(revision.createdAt))}."
                                        showRevisionDialog = false
                                    }, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth()) {
                                            Text(java.text.SimpleDateFormat("MMM d, yyyy • HH:mm", java.util.Locale.getDefault()).format(java.util.Date(revision.createdAt)), color = Paper)
                                            Text("${wordCount(revision.content)} words • Tap to restore", color = Muted, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showRevisionDialog = false }) { Text("Close") } }
                    )
                }
                if (showRecoveryDialog) {
                    AlertDialog(
                        onDismissRequest = { showRecoveryDialog = false },
                        title = { Text("Project recovery") },
                        text = {
                            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                                Text("Automatic snapshots preserve earlier saved versions as you work. The newest 10 are kept on this device.", color = Muted, fontSize = 12.sp)
                                Spacer(Modifier.height(10.dp))
                                if (recoveryChoices.isEmpty()) Text("No recovery snapshots yet. Make a change and allow it to save.", color = Muted)
                                recoveryChoices.forEach { snapshot ->
                                    TextButton(onClick = {
                                        runCatching {
                                            val raw = snapshot.readText(Charsets.UTF_8)
                                            validateProjectBackup(raw)
                                            val restored = decodeProjects(raw, prefs)
                                            require(restored.isNotEmpty()) { "Snapshot contains no projects" }
                                            projects = restored
                                            projectDataSafeToSave = true
                                            selectedProjectId = restored.first().id
                                            selectedChapterId = restored.first().chapters.firstOrNull()?.id.orEmpty()
                                            activeTab = "Library"
                                            ioMessage = "Recovered project version from ${java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(snapshot.lastModified()))}."
                                        }.onFailure { ioMessage = "Recovery failed: ${it.localizedMessage ?: "invalid snapshot"}" }
                                        showRecoveryDialog = false
                                    }, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth()) {
                                            Text(java.text.SimpleDateFormat("MMM d, yyyy • HH:mm", java.util.Locale.getDefault()).format(java.util.Date(snapshot.lastModified())), color = Paper)
                                            Text("${snapshot.length() / 1024} KB • Tap to restore", color = Muted, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showRecoveryDialog = false }) { Text("Close") } }
                    )
                }
                if (showProjectDetails) {
                    AlertDialog(onDismissRequest = { showProjectDetails = false },
                        title = { Text("Book details") },
                        text = {
                            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = draftAuthor, onValueChange = { draftAuthor = it }, label = { Text("Author") }, singleLine = true)
                                OutlinedTextField(value = draftSeries, onValueChange = { draftSeries = it }, label = { Text("Series") }, singleLine = true)
                                OutlinedTextField(value = draftGenre, onValueChange = { draftGenre = it }, label = { Text("Genre") }, singleLine = true)
                                OutlinedTextField(value = draftSynopsis, onValueChange = { draftSynopsis = it }, label = { Text("Synopsis") }, minLines = 3)
                                Divider(color = Color(0xFF454154))
                                Text("WRITING DIRECTION — BOOK DEFAULTS", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("These guide autocomplete, drafting, editing, and AI development. Individual chapters can override them.", color = Muted, fontSize = 11.sp)
                                OutlinedTextField(value = draftTargetChapters, onValueChange = { draftTargetChapters = it.filter(Char::isDigit) }, label = { Text("Target total chapters") }, singleLine = true)
                                OutlinedTextField(value = draftTargetWords, onValueChange = { draftTargetWords = it.filter(Char::isDigit) }, label = { Text("Target total word count") }, singleLine = true)
                                OutlinedTextField(value = draftWritingStyle, onValueChange = { draftWritingStyle = it }, label = { Text("Writing style") }, placeholder = { Text("Cinematic, literary, lyrical, minimalist…") })
                                OutlinedTextField(value = draftTone, onValueChange = { draftTone = it }, label = { Text("Tone") }, placeholder = { Text("Dark, hopeful, suspenseful, humorous…") })
                                OutlinedTextField(value = draftPov, onValueChange = { draftPov = it }, label = { Text("Default POV") }, placeholder = { Text("First person, third-person limited…") })
                                OutlinedTextField(value = draftTense, onValueChange = { draftTense = it }, label = { Text("Default tense") }, placeholder = { Text("Past or present") })
                                OutlinedTextField(value = draftPacing, onValueChange = { draftPacing = it }, label = { Text("Pacing") }, placeholder = { Text("Slow-burn, balanced, fast-paced…") })
                                OutlinedTextField(value = draftNarrativeVoice, onValueChange = { draftNarrativeVoice = it }, label = { Text("Narrative voice") }, minLines = 2)
                                OutlinedTextField(value = draftDescriptionLevel, onValueChange = { draftDescriptionLevel = it }, label = { Text("Description level") }, placeholder = { Text("Minimal, balanced, richly descriptive") })
                                OutlinedTextField(value = draftDialogueStyle, onValueChange = { draftDialogueStyle = it }, label = { Text("Dialogue style") }, placeholder = { Text("Naturalistic, dramatic, witty…") })
                                OutlinedTextField(value = draftAutomationInstructions, onValueChange = { draftAutomationInstructions = it }, label = { Text("AI automation instructions") }, minLines = 3)
                                Divider(color = Color(0xFF454154))
                                val detailAssets = projects.firstOrNull { it.id == editingProjectId }?.assets.orEmpty()
                                Divider(color = Color(0xFF454154))
                                Text("LOCAL BOOK ATTACHMENTS · ${detailAssets.size}", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                if (detailAssets.isEmpty()) {
                                    Text("No imported attachments are stored for this book.", color = Muted, fontSize = 11.sp)
                                } else {
                                    detailAssets.forEach { asset ->
                                        TextButton(
                                            onClick = {
                                                runCatching {
                                                    val root = File(filesDir, "imported-assets").canonicalFile
                                                    val file = File(filesDir, asset.relativePath).canonicalFile
                                                    require(file.path.startsWith(root.path + File.separator) && file.isFile) {
                                                        "This attachment is missing from this book's private storage."
                                                    }
                                                    val contentUri = FileProvider.getUriForFile(
                                                        this@MainActivity, "${packageName}.fileprovider", file
                                                    )
                                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                        setDataAndType(contentUri, asset.mimeType.ifBlank { "*/*" })
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    startActivity(viewIntent)
                                                }.onFailure {
                                                    ioMessage = if (it is android.content.ActivityNotFoundException)
                                                        "No app is installed that can open ${asset.name}."
                                                    else "Could not open attachment: ${it.localizedMessage ?: "unknown error"}"
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(asset.name, color = Paper, fontSize = 11.sp)
                                                Text("${asset.mimeType} · ${"%.1f".format(asset.sizeBytes / 1024.0)} KB · source: ${asset.sourcePath}",
                                                    color = Muted, fontSize = 9.sp)
                                                Text("Tap to open", color = Purple, fontSize = 9.sp)
                                            }
                                        }
                                    }
                                    Text("Files are stored in this book's private attachment folder. They are not mixed into manuscript text.",
                                        color = Muted, fontSize = 10.sp)
                                }
                                Text("FRONT MATTER", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                OutlinedTextField(value = draftDedication, onValueChange = { draftDedication = it }, label = { Text("Dedication") }, minLines = 2)
                                OutlinedTextField(value = draftCopyright, onValueChange = { draftCopyright = it }, label = { Text("Copyright / edition line") }, minLines = 2)
                                OutlinedTextField(value = draftAcknowledgements, onValueChange = { draftAcknowledgements = it }, label = { Text("Acknowledgements") }, minLines = 3)
                                Text("STATUS", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Draft", "Editing", "Complete").forEach { value ->
                                        FilterChip(selected = draftStatus == value, onClick = { draftStatus = value }, label = { Text(value) })
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = {
                            val id = editingProjectId
                            projects = projects.map { p -> if (p.id == id) p.copy(author = draftAuthor.trim(),
                                series = draftSeries.trim(), genre = draftGenre.trim(), synopsis = draftSynopsis.trim(), status = draftStatus,
                                dedication = draftDedication.trim(), copyright = draftCopyright.trim(), acknowledgements = draftAcknowledgements.trim(),
                                targetChapterCount = draftTargetChapters.toIntOrNull() ?: 0, targetWordCount = draftTargetWords.toIntOrNull() ?: 0,
                                writingStyle = draftWritingStyle.trim(), tone = draftTone.trim(), pov = draftPov.trim(), tense = draftTense.trim(),
                                pacing = draftPacing.trim(), narrativeVoice = draftNarrativeVoice.trim(), descriptionLevel = draftDescriptionLevel.trim(),
                                dialogueStyle = draftDialogueStyle.trim(), automationInstructions = draftAutomationInstructions.trim()) else p }
                            showProjectDetails = false
                        }) { Text("Save details") } },
                        dismissButton = { TextButton(onClick = { showProjectDetails = false }) { Text("Cancel") } })
                }
                if (showNewProject) {
                    AlertDialog(onDismissRequest = { showNewProject = false }, title = { Text("New book project") },
                        text = { OutlinedTextField(value = draftName, onValueChange = { draftName = it }, label = { Text("Book title") }, singleLine = true) },
                        confirmButton = { TextButton(onClick = {
                            val name = draftName.trim().ifBlank { "Untitled book" }
                            val id = "project-${System.currentTimeMillis()}"
                            projects = projects + ProjectData(id, name, listOf(ChapterData("chapter-${System.currentTimeMillis()}", "Chapter One")))
                            selectedProjectId = id
                            selectedChapterId = projects.last().chapters.first().id
                            showNewProject = false
                            activeTab = "Write"
                        }) { Text("Create") } },
                        dismissButton = { TextButton(onClick = { showNewProject = false }) { Text("Cancel") } })
                }
                if (showNewChapter) {
                    AlertDialog(onDismissRequest = { showNewChapter = false }, title = { Text("New chapter") },
                        text = { OutlinedTextField(value = draftName, onValueChange = { draftName = it }, label = { Text("Chapter title") }, singleLine = true) },
                        confirmButton = { TextButton(onClick = {
                            val item = ChapterData("chapter-${System.currentTimeMillis()}", draftName.trim().ifBlank { "Untitled chapter" })
                            updateProject { it.copy(chapters = it.chapters + item) }
                            selectedChapterId = item.id
                            showNewChapter = false
                        }) { Text("Add") } },
                        dismissButton = { TextButton(onClick = { showNewChapter = false }) { Text("Cancel") } })
                }
                if (showChapterPicker) {
                    AlertDialog(
                        onDismissRequest = { showChapterPicker = false },
                        title = { Text("Choose a chapter") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = chapterSearchQuery,
                                    onValueChange = { chapterSearchQuery = it },
                                    label = { Text("Search chapter titles") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = fieldColors()
                                )
                                val matchingChapters = project.chapters.withIndex().filter {
                                    it.value.title.contains(chapterSearchQuery.trim(), ignoreCase = true)
                                }
                                Column(
                                    Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (matchingChapters.isEmpty()) {
                                        Text("No chapter titles match that search.", color = Muted, fontSize = 12.sp)
                                    }
                                    matchingChapters.forEach { indexed ->
                                        TextButton(
                                            onClick = {
                                                selectedChapterId = indexed.value.id
                                                showChapterPicker = false
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(Modifier.fillMaxWidth()) {
                                                Text(
                                                    "${indexed.index + 1}. ${indexed.value.title}",
                                                    color = if (indexed.value.id == selectedChapterId) Purple else Paper,
                                                    maxLines = 1
                                                )
                                                Text(
                                                    "${wordCount(indexed.value.body)} manuscript words",
                                                    color = Muted,
                                                    fontSize = 10.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showChapterPicker = false }) { Text("Close") } }
                    )
                }
                if (pendingDeleteProjectId != null) {
                    val deletingProject = projects.firstOrNull { it.id == pendingDeleteProjectId }
                    AlertDialog(
                        onDismissRequest = { pendingDeleteProjectId = null },
                        title = { Text("Delete book project?") },
                        text = { Text("“${deletingProject?.title ?: "This book"}” and all of its chapters and notes will be removed from this device. This cannot be undone. Export a backup first if you may need it later.") },
                        confirmButton = {
                            TextButton(onClick = {
                                val deletedProjectId = pendingDeleteProjectId
                                val remaining = projects.filterNot { it.id == deletedProjectId }
                                if (remaining.isNotEmpty()) {
                                    projects = remaining
                                    if (selectedProjectId == pendingDeleteProjectId) {
                                        selectedProjectId = remaining.first().id
                                        selectedChapterId = remaining.first().chapters.firstOrNull()?.id.orEmpty()
                                    }
                                }
                                if (deletedProjectId != null) prefs.edit().remove("studio_chat_$deletedProjectId").apply()
                                pendingDeleteProjectId = null
                            }) { Text("Delete book", color = Color(0xFFE39AAB)) }
                        },
                        dismissButton = { TextButton(onClick = { pendingDeleteProjectId = null }) { Text("Cancel") } }
                    )
                }
                if (pendingDeleteChapterId != null) {
                    val deletingChapter = project.chapters.firstOrNull { it.id == pendingDeleteChapterId }
                    AlertDialog(
                        onDismissRequest = { pendingDeleteChapterId = null },
                        title = { Text("Delete chapter?") },
                        text = { Text("“${deletingChapter?.title ?: "This chapter"}” and its saved versions will be removed from this book. This cannot be undone.") },
                        confirmButton = {
                            TextButton(onClick = {
                                val remaining = project.chapters.filterNot { it.id == pendingDeleteChapterId }
                                if (remaining.isNotEmpty()) {
                                    updateProject { it.copy(chapters = remaining) }
                                    selectedChapterId = remaining.first().id
                                }
                                pendingDeleteChapterId = null
                            }) { Text("Delete chapter", color = Color(0xFFE39AAB)) }
                        },
                        dismissButton = { TextButton(onClick = { pendingDeleteChapterId = null }) { Text("Cancel") } }
                    )
                }
                if (showWritingPreferences) {
                    AlertDialog(
                        onDismissRequest = { showWritingPreferences = false },
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Settings, null, tint = Purple)
                                Spacer(Modifier.width(8.dp))
                                Text("Writing preferences")
                            }
                        },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Manuscript text size", color = Paper, fontWeight = FontWeight.SemiBold)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = { editorFontSize = (editorFontSize - 1).coerceAtLeast(14) },
                                        enabled = editorFontSize > 14) {
                                        Icon(Icons.Filled.TextDecrease, null)
                                    }
                                    Text("$editorFontSize sp", color = Starlight, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                                    OutlinedButton(onClick = { editorFontSize = (editorFontSize + 1).coerceAtMost(22) },
                                        enabled = editorFontSize < 22) {
                                        Icon(Icons.Filled.TextIncrease, null)
                                    }
                                }
                                Text("This preference is saved on this device and also appears in the writing screen.", color = Muted, fontSize = 11.sp)
                            }
                        },
                        confirmButton = { TextButton(onClick = { showWritingPreferences = false }) { Text("Done") } }
                    )
                }
                if (pendingWorkspaceBackup != null) {
                    val backup = pendingWorkspaceBackup!!
                    AlertDialog(
                        onDismissRequest = { pendingWorkspaceBackup = null },
                        title = { Text("Replace this workspace?") },
                        text = {
                            Text(if (backup.isLegacy)
                                "This is an older book-only backup. Importing it will replace your books, but keep the global character collection, Ideas Studio conversations, and editor settings currently on this device."
                            else
                                "This complete workspace backup will replace the books, global character collection, Ideas Studio conversations, and editor font setting currently on this device. Make sure you have exported a backup of the current workspace if you may need it.")
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                runCatching {
                                    if (!backup.isLegacy && backup.assetContents.isNotEmpty()) {
                                        val assetRoot = File(filesDir, "imported-assets").canonicalFile
                                        backup.projects.forEach { project ->
                                            project.assets.forEach { asset ->
                                                val expectedPrefix = "imported-assets/${project.id}/"
                                                require(asset.relativePath.startsWith(expectedPrefix) && !asset.relativePath.contains("..")) {
                                                    "Attachment path for ${asset.name} is invalid."
                                                }
                                                val destination = File(filesDir, asset.relativePath).canonicalFile
                                                require(destination.path.startsWith(assetRoot.path + File.separator)) { "Attachment destination is outside private book storage." }
                                                val encoded = backup.assetContents["${project.id}/${asset.relativePath}"]
                                                    ?: error("Backup is missing attachment data for ${asset.name}.")
                                                val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                                                require(bytes.size.toLong() == asset.sizeBytes) { "Attachment size check failed for ${asset.name}." }
                                                check(destination.parentFile?.let { it.mkdirs() || it.isDirectory } == true) { "Could not create attachment folder." }
                                                val temporary = File(destination.parentFile, destination.name + ".restore")
                                                temporary.writeBytes(bytes)
                                                check(temporary.renameTo(destination)) { "Could not finalize attachment ${asset.name}." }
                                            }
                                        }
                                    }
                                    val editor = prefs.edit()
                                        .putString("projects_json", encodeProjects(backup.projects))
                                    if (!backup.isLegacy) {
                                        editor.putString("global_characters_json", encodeGlobalCharacters(backup.globalCharacters))
                                        prefs.all.keys.filter { it.startsWith("studio_chat_") }.forEach { editor.remove(it) }
                                        backup.studioChats.forEach { (projectId, messages) -> editor.putString("studio_chat_$projectId", messages) }
                                        editor.putInt("editor_font_size", backup.editorFontSize)
                                    }
                                    check(editor.commit()) { "Could not save the restored workspace." }
                                    projects = backup.projects
                                    projectDataSafeToSave = true
                                    if (!backup.isLegacy) {
                                        globalCharacters = backup.globalCharacters
                                        globalCharactersSafeToSave = true
                                        editorFontSize = backup.editorFontSize
                                    }
                                    selectedProjectId = backup.projects.first().id
                                    selectedChapterId = backup.projects.first().chapters.firstOrNull()?.id.orEmpty()
                                    studioMessages = decodeStudioMessages(backup.studioChats[selectedProjectId] ?: "[]")
                                    activeTab = "Library"
                                    ioMessage = if (backup.isLegacy)
                                        "Legacy book backup restored. Existing global characters and Ideas Studio conversations were kept."
                                    else "Complete workspace restored successfully."
                                }.onFailure { ioMessage = "Workspace restore failed: ${it.localizedMessage ?: "could not save restored data"}" }
                                pendingWorkspaceBackup = null
                            }) { Text("Replace workspace", color = Color(0xFFE39AAB)) }
                        },
                        dismissButton = { TextButton(onClick = { pendingWorkspaceBackup = null }) { Text("Cancel") } }
                    )
                }
                if (pendingDeleteModelPath != null) {
                    val deletingModel = File(pendingDeleteModelPath!!)
                    AlertDialog(
                        onDismissRequest = { pendingDeleteModelPath = null },
                        title = { Text("Remove local model copy?") },
                        text = {
                            Text("This removes only the copy stored inside Twizted Studio: ${deletingModel.name}. It does not delete or modify the original model in Velvet Core or any other folder. The active model cannot be removed.")
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val modelDirectory = File(filesDir, "models").canonicalFile
                                val candidate = deletingModel.canonicalFile
                                val isInsideLibrary = candidate.parentFile == modelDirectory
                                val isActive = modelPath.isNotBlank() && runCatching {
                                    File(modelPath).canonicalFile == candidate
                                }.getOrDefault(false)
                                if (!isInsideLibrary) {
                                    directDownloadMessage = "Removal blocked: this file is outside Twizted Studio's private model library."
                                } else if (isActive) {
                                    directDownloadMessage = "The active model cannot be removed. Switch to another model first."
                                } else if (!candidate.exists()) {
                                    directDownloadMessage = "This model file is already missing."
                                } else if (candidate.delete()) {
                                    directDownloadMessage = "Removed ${candidate.name} from Twizted Studio. Other app and folder copies were not touched."
                                } else {
                                    directDownloadMessage = "Could not remove ${candidate.name}. No other model files were changed."
                                }
                                privateModelFiles = File(filesDir, "models").listFiles()
                                    ?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
                                    ?.sortedBy { it.name.lowercase() } ?: emptyList()
                                pendingDeleteModelPath = null
                            }) { Text("Remove copy", color = Color(0xFFE39AAB)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingDeleteModelPath = null }) { Text("Cancel") }
                        }
                    )
                }
                if (showGitHubImport) {
                    AlertDialog(
                        onDismissRequest = { if (!githubImportBusy) showGitHubImport = false },
                        title = { Text("Import a book from GitHub") },
                        text = {
                            Column(
                                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Text("Scan a repository first. Nothing is added to your Library until you review the results and choose Import.", color = Muted, fontSize = 11.sp)
                                OutlinedTextField(
                                    value = githubRepositoryUrl,
                                    onValueChange = { githubRepositoryUrl = it; githubScan = null; githubLoadedFiles = emptyList() },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("GitHub repository URL") },
                                    placeholder = { Text("https://github.com/owner/book-repository") },
                                    colors = fieldColors()
                                )
                                OutlinedTextField(
                                    value = githubBranch,
                                    onValueChange = { githubBranch = it; githubScan = null; githubLoadedFiles = emptyList() },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Branch (blank = repository default)") }, colors = fieldColors()
                                )
                                OutlinedTextField(
                                    value = githubFolder,
                                    onValueChange = { githubFolder = it; githubScan = null; githubLoadedFiles = emptyList() },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Book folder (optional)") },
                                    placeholder = { Text("e.g. The-Unclaimed/Story-Bible") },
                                    colors = fieldColors()
                                )
                                OutlinedTextField(
                                    value = githubToken,
                                    onValueChange = { githubToken = it; githubScan = null; githubLoadedFiles = emptyList() },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Private repository token (optional)") },
                                    placeholder = { Text("Fine-grained token with Contents: Read-only") },
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                    colors = fieldColors()
                                )
                                Text("Token is kept only in this open import session and is never saved to preferences. Public repositories do not need one.", color = Muted, fontSize = 9.sp)
                                if (githubImportError.isNotBlank()) Text(githubImportError, color = Color(0xFFE39AAB), fontSize = 10.sp)
                                githubScan?.let { scan ->
                                    val groups = scan.files.groupBy { it.section }
                                    Text("${scan.owner}/${scan.repository} · ${scan.branch}", color = Starlight, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                    Text("${scan.files.size} supported text files found${if (scan.truncated) " (repository listing was capped; some files may not be shown)" else ""}.", color = Muted, fontSize = 10.sp)
                                    listOf(
                                        BookImportSection.CHAPTER, BookImportSection.DRAFT, BookImportSection.CHARACTER,
                                        BookImportSection.LOCATION, BookImportSection.LORE, BookImportSection.RESEARCH,
                                        BookImportSection.IDEA, BookImportSection.METADATA, BookImportSection.ASSET,
                                        BookImportSection.UNCLASSIFIED
                                    ).forEach { section ->
                                        val files = groups[section].orEmpty()
                                        if (files.isNotEmpty()) {
                                            Text("${section.name.replace('_', ' ')} · ${files.size}", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            files.take(8).forEach { file ->
                                                Text("• ${file.path}${if (file.section == BookImportSection.ASSET) " · attachment copied during import" else if (file.content == null) " · not loaded (size limit or unsupported encoding)" else ""}", color = Muted, fontSize = 9.sp)
                                            }
                                            if (files.size > 8) Text("…and ${files.size - 8} more", color = Muted, fontSize = 9.sp)
                                        }
                                    }
                                    val assetCount = scan.files.count { it.section == BookImportSection.ASSET }
                                    if (assetCount > 0) {
                                        Text("$assetCount image/PDF asset files detected. Supported attachments are copied into this book during import (up to 10 MB per file and 40 MB total); larger or failed downloads are skipped and reported in the import notes.", color = Color(0xFFE8C98A), fontSize = 9.sp)
                                    }
                                    if (githubLoadedFiles.isNotEmpty()) {
                                        val loaded = githubLoadedFiles.count { it.content != null }
                                        val chapterCount = githubLoadedFiles.count { it.section == BookImportSection.CHAPTER && it.content != null }
                                        Text("Content loaded: $loaded / ${githubLoadedFiles.size}", color = Starlight, fontSize = 10.sp)
                                        Button(
                                            onClick = {
                                                coroutineScope.launch {
                                                val sourceFiles = githubLoadedFiles.filter { !it.content.isNullOrBlank() }
                                                val chapterFiles = sourceFiles.filter { it.section == BookImportSection.CHAPTER }
                                                    .sortedWith(compareBy<GitHubBookFile> { file ->
                                                        val name = file.name.lowercase()
                                                        when {
                                                            name.startsWith("prologue") -> 0
                                                            else -> Regex("^(?:chapter|ch)[ _.-]*(\\d+)").find(name)?.groupValues?.get(1)?.toIntOrNull()
                                                                ?: Regex("^([0-9]+)").find(name)?.groupValues?.get(1)?.toIntOrNull()
                                                                ?: Int.MAX_VALUE
                                                        }
                                                    }.thenBy { it.path.lowercase() })
                                                if (chapterFiles.isEmpty()) {
                                                    githubImportError = "No chapter files were identified. Check the repository folders or rename files into a Chapters/ or Manuscript/ folder before importing."
                                                } else {
                                                    fun entry(file: GitHubBookFile) = BibleEntry(
                                                        java.util.UUID.randomUUID().toString(),
                                                        file.name.substringBeforeLast('.').replace(Regex("[_\\-]+"), " ").trim().ifBlank { file.name },
                                                        "Source: ${file.path}\n\n${file.content.orEmpty()}"
                                                    )
                                                    val chapterDrafts = sourceFiles.filter { it.section == BookImportSection.DRAFT }
                                                    val chapters = chapterFiles.map { file ->
                                                        val chapterTitle = Regex("(?m)^#\\s+(.+)$").find(file.content.orEmpty())?.groupValues?.get(1)?.trim()
                                                            ?: file.name.substringBeforeLast('.').replace(Regex("[_\\-]+"), " ").trim()
                                                        val relatedDrafts = chapterDrafts.filter { draft ->
                                                            val draftStem = draft.name.substringBeforeLast('.').lowercase()
                                                            draftStem.contains(chapterTitle.lowercase()) || chapterTitle.lowercase().contains(draftStem)
                                                        }
                                                        ChapterData(
                                                            id = java.util.UUID.randomUUID().toString(),
                                                            title = chapterTitle.ifBlank { "Untitled chapter" },
                                                            body = file.content.orEmpty(),
                                                            revisions = relatedDrafts.map { draft ->
                                                                ChapterRevision(java.util.UUID.randomUUID().toString(), System.currentTimeMillis(), true,
                                                                    draft.content.orEmpty())
                                                            }
                                                        )
                                                    }.toMutableList()
                                                    val unmatchedDrafts = chapterDrafts.filter { draft ->
                                                        chapters.none { chapter ->
                                                            val draftStem = draft.name.substringBeforeLast('.').replace(Regex("[^a-z0-9]"), "").lowercase()
                                                            val chapterStem = chapter.title.replace(Regex("[^a-z0-9]"), "").lowercase()
                                                            draftStem.isNotBlank() && chapterStem.isNotBlank() &&
                                                                (draftStem.contains(chapterStem) || chapterStem.contains(draftStem))
                                                        }
                                                    }
                                                    val metadata = sourceFiles.firstOrNull {
                                                        it.section == BookImportSection.METADATA && it.name.endsWith(".json", true)
                                                    }?.content?.let { runCatching { JSONObject(it) }.getOrNull() }
                                                    val readme = sourceFiles.firstOrNull { it.name.equals("README.md", true) }?.content.orEmpty()
                                                    val scannedFiles = githubScan?.files.orEmpty()
                                                    val loadedPaths = sourceFiles.map { it.path }.toSet()
                                                    val notLoadedFiles = scannedFiles.filter {
                                                        it.section != BookImportSection.ASSET && it.path !in loadedPaths
                                                    }
                                                    val oversizedAssets = scannedFiles.filter {
                                                        it.section == BookImportSection.ASSET && it.sizeBytes > 10L * 1024L * 1024L
                                                    }
                                                    val notes = buildString {
                                                        appendLine("[GitHub import source manifest]")
                                                        scannedFiles.forEach { appendLine("${it.section}: ${it.path} (${it.sizeBytes} bytes)") }
                                                        if (githubScan?.truncated == true) {
                                                            appendLine("\n[Import warning: GitHub truncated or capped the repository listing. Review the source repository for files that were not included in this scan.]")
                                                        }
                                                        if (notLoadedFiles.isNotEmpty()) {
                                                            appendLine("\n[Import warning: These scanned text files were not loaded because of per-file or total import limits, or because GitHub did not return readable text. Their source paths are preserved here.]")
                                                            notLoadedFiles.forEach { appendLine("${it.path} (${it.sizeBytes} bytes)") }
                                                        }
                                                        if (oversizedAssets.isNotEmpty()) {
                                                            appendLine("\n[Import warning: These attachments exceed the 10 MB per-file limit and were not copied into the book.]")
                                                            oversizedAssets.forEach { appendLine("${it.path} (${it.sizeBytes} bytes)") }
                                                        }
                                                        if (readme.isNotBlank()) appendLine("\nRepository README / project notes:\n$readme")
                                                        sourceFiles.filter { it.section == BookImportSection.UNCLASSIFIED }
                                                            .forEach { appendLine("\n[Source file: ${it.path}]\n${it.content.orEmpty()}") }
                                                        if (unmatchedDrafts.isNotEmpty()) unmatchedDrafts.forEach {
                                                            appendLine("\n[Unmatched draft preserved from ${it.path}]\n${it.content.orEmpty()}")
                                                        }
                                                    }.take(50000)
                                                    val bookOverview = sourceFiles.firstOrNull { it.name.equals("Book-One-Overview.md", true) }?.content.orEmpty()
                                                    val seriesOverview = sourceFiles.firstOrNull { it.name.equals("Series-Overview.md", true) }?.content.orEmpty()
                                                    val overviewBookTitle = Regex("(?m)^#\\s*Book\\s+One\\s*[—:-]\\s*(.+)$")
                                                        .find(bookOverview)?.groupValues?.get(1)?.trim()
                                                    val overviewSeriesTitle = Regex("(?im)^\\*\\*Series:\\*\\*\\s*\\*?(.+?)\\*?\\s*$")
                                                        .find(seriesOverview)?.groupValues?.get(1)?.trim()?.trim('*')?.trim()
                                                    val bookTitle = metadata?.optString("title")?.takeIf { !it.isNullOrBlank() }
                                                        ?: overviewBookTitle?.takeIf { it.isNotBlank() }
                                                        ?: githubScan?.repository?.replace(Regex("[-_]+"), " ")?.replaceFirstChar { it.uppercase() }
                                                        ?: "Imported book"
                                                    val importedId = java.util.UUID.randomUUID().toString()
                                                    val importedAssets = withContext(Dispatchers.IO) {
                                                        val scan = githubScan ?: error("GitHub scan expired. Scan the repository again.")
                                                        val token = githubToken
                                                        val assetFiles = scan?.files?.filter { it.section == BookImportSection.ASSET }.orEmpty()
                                                            .filter { it.sizeBytes in 1..10L * 1024L * 1024L }
                                                        var total = 0L
                                                        assetFiles.mapIndexedNotNull { index, file ->
                                                            if (total >= 40L * 1024L * 1024L) return@mapIndexedNotNull null
                                                            runCatching {
                                                                val extension = file.name.substringAfterLast('.', "bin").lowercase()
                                                                val safeName = file.name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_").take(100)
                                                                val relative = "imported-assets/${importedId}/${index + 1}_${safeName}"
                                                                val destination = File(filesDir, relative)
                                                                val size = GitHubBookImporter.downloadAsset(scan, file, token, destination)
                                                                if (total + size > 40L * 1024L * 1024L) {
                                                                    destination.delete()
                                                                    null
                                                                } else {
                                                                    total += size
                                                                    ProjectAsset(java.util.UUID.randomUUID().toString(), safeName, relative,
                                                                        when (extension) {
                                                                            "pdf" -> "application/pdf"
                                                                            "svg" -> "image/svg+xml"
                                                                            "png" -> "image/png"
                                                                            "jpg", "jpeg" -> "image/jpeg"
                                                                            "gif" -> "image/gif"
                                                                            "webp" -> "image/webp"
                                                                            else -> "application/octet-stream"
                                                                        }, size, file.path)
                                                                }
                                                            }.getOrNull()
                                                        }
                                                    }
                                                    val importedAssetPaths = importedAssets.map { it.sourcePath }.toSet()
                                                    val skippedAssets = scannedFiles.filter {
                                                        it.section == BookImportSection.ASSET &&
                                                            it.sizeBytes <= 10L * 1024L * 1024L && it.path !in importedAssetPaths
                                                    }
                                                    val notesWithAssetWarnings = if (skippedAssets.isEmpty()) notes else buildString {
                                                        appendLine("[Import warning: These attachments were scanned but not copied because the download failed or the 40 MB total attachment limit was reached.]")
                                                        skippedAssets.forEach { appendLine("${it.path} (${it.sizeBytes} bytes)") }
                                                        appendLine()
                                                        append(notes)
                                                    }.take(50000)
                                                    val imported = ProjectData(
                                                        id = importedId,
                                                        title = bookTitle,
                                                        chapters = chapters,
                                                        characterEntries = sourceFiles.filter { it.section == BookImportSection.CHARACTER }.map(::entry),
                                                        locationEntries = sourceFiles.filter { it.section == BookImportSection.LOCATION }.map(::entry),
                                                        loreEntries = sourceFiles.filter { it.section == BookImportSection.LORE }.map(::entry),
                                                        researchEntries = sourceFiles.filter { it.section == BookImportSection.RESEARCH }.map(::entry),
                                                        planningEntries = sourceFiles.filter { it.section == BookImportSection.IDEA }.map(::entry),
                                                        draftEntries = sourceFiles.filter { it.section == BookImportSection.DRAFT }.map(::entry),
                                                        author = metadata?.optString("author").orEmpty(),
                                                        series = metadata?.optString("series").orEmpty().ifBlank { overviewSeriesTitle.orEmpty() },
                                                        genre = metadata?.optString("genre").orEmpty(),
                                                        synopsis = metadata?.optString("synopsis").orEmpty(),
                                                        status = "Draft",
                                                        notes = notesWithAssetWarnings
                                                    )
                                                    val completedImport = imported.copy(assets = importedAssets)
                                                    projects = projects + completedImport
                                                    selectedProjectId = completedImport.id
                                                    selectedChapterId = completedImport.chapters.firstOrNull()?.id.orEmpty()

                                                    githubToken = ""
                                                    githubImportError = ""
                                                    showGitHubImport = false
                                                    activeTab = "Library"
                                                    ioMessage = "Imported ${completedImport.title}: ${chapterFiles.size} manuscript chapters, ${chapterDrafts.size} draft files, ${completedImport.characterEntries.size + completedImport.locationEntries.size + completedImport.loreEntries.size + completedImport.researchEntries.size + completedImport.planningEntries.size} Story Bible and planning entries, and ${completedImport.assets.size} local attachments. Review the imported book before editing."
                                                }
                                                }
                                            },
                                            enabled = !githubImportBusy && chapterCount > 0,
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF49386C))
                                        ) { Text("Import as new book · $chapterCount chapters") }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                TextButton(
                                    enabled = !githubImportBusy && githubRepositoryUrl.isNotBlank(),
                                    onClick = {
                                        githubImportBusy = true
                                        githubImportError = ""
                                        githubScan = null
                                        githubLoadedFiles = emptyList()
                                        val url = githubRepositoryUrl
                                        val branch = githubBranch
                                        val folder = githubFolder
                                        val token = githubToken
                                        coroutineScope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching { GitHubBookImporter.scan(url, branch, token, folder) }
                                            }
                                            result.onSuccess { githubScan = it }
                                                .onFailure { githubImportError = it.localizedMessage ?: "Could not scan this repository." }
                                            githubImportBusy = false
                                        }
                                    }
                                ) { Text(if (githubImportBusy) "Working…" else "Scan repository") }
                                TextButton(
                                    enabled = !githubImportBusy && githubScan != null && githubLoadedFiles.isEmpty(),
                                    onClick = {
                                        val scan = githubScan ?: return@TextButton
                                        githubImportBusy = true
                                        githubImportError = ""
                                        val token = githubToken
                                        coroutineScope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching { GitHubBookImporter.loadTextFiles(scan, token) }
                                            }
                                            result.onSuccess { githubLoadedFiles = it }
                                                .onFailure { githubImportError = it.localizedMessage ?: "Could not load repository files." }
                                            githubImportBusy = false
                                        }
                                    }
                                ) { Text("Load preview") }
                                TextButton(onClick = { if (!githubImportBusy) { githubToken = ""; showGitHubImport = false } }) { Text("Close") }
                            }
                        }
                    )
                }
                if (showAboutDialog) {
                    AlertDialog(
                        onDismissRequest = { showAboutDialog = false },
                        title = { Text("Twizted Studio") },
                        text = { Text("The author's cosmic archive. Private, on-device writing and story organization. Your projects stay on this device unless you choose to export or back them up.") },
                        confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("Close") } }
                    )
                }
                if (pendingDeleteBibleEntryId != null) {
                    val deletingEntry = bibleEntries(selectedBibleCategory).firstOrNull { it.id == pendingDeleteBibleEntryId }
                    AlertDialog(
                        onDismissRequest = { pendingDeleteBibleEntryId = null },
                        title = { Text("Delete archive entry?") },
                        text = { Text("“${deletingEntry?.title ?: "This entry"}” will be removed from the ${selectedBibleCategory.lowercase()} archive. This cannot be undone.") },
                        confirmButton = {
                            TextButton(onClick = {
                                updateBibleEntries(selectedBibleCategory) { list -> list.filterNot { it.id == pendingDeleteBibleEntryId } }
                                pendingDeleteBibleEntryId = null
                            }) { Text("Delete entry", color = Color(0xFFE39AAB)) }
                        },
                        dismissButton = { TextButton(onClick = { pendingDeleteBibleEntryId = null }) { Text("Keep entry") } }
                    )
                }
                if (showBibleEntryDialog) {
                    AlertDialog(onDismissRequest = { showBibleEntryDialog = false; bibleEntryError = "" },
                        title = { Text(if (editingBibleEntryId == null) "New ${selectedBibleCategory.lowercase()} entry" else "Edit entry") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(value = draftBibleTitle, onValueChange = { draftBibleTitle = it; bibleEntryError = "" },
                                    label = { Text("Name / title") }, singleLine = true)
                                if (bibleEntryError.isNotBlank()) {
                                    Text(bibleEntryError, color = Color(0xFFFF9AAB), fontSize = 11.sp)
                                }
                                OutlinedTextField(value = draftBibleDetails, onValueChange = { draftBibleDetails = it },
                                    label = { Text("Details, traits, history, notes…") }, minLines = 4)
                            }
                        },
                        confirmButton = { TextButton(onClick = {
                            val cleanTitle = draftBibleTitle.trim().ifBlank { "Untitled entry" }
                            val duplicate = bibleEntries(selectedBibleCategory).any {
                                it.id != editingBibleEntryId && it.title.trim().equals(cleanTitle, ignoreCase = true)
                            }
                            if (duplicate) {
                                bibleEntryError = "An entry with this name already exists in ${selectedBibleCategory.lowercase()}."
                            } else {
                                val entry = BibleEntry(editingBibleEntryId ?: "bible-${System.currentTimeMillis()}",
                                    cleanTitle, draftBibleDetails.trim())
                                updateBibleEntries(selectedBibleCategory) { list ->
                                    if (editingBibleEntryId == null) list + entry else list.map { if (it.id == editingBibleEntryId) entry else it }
                                }
                                bibleEntryError = ""
                                showBibleEntryDialog = false
                            }
                        }) { Text("Save entry") } },
                        dismissButton = { TextButton(onClick = { showBibleEntryDialog = false; bibleEntryError = "" }) { Text("Cancel") } })
                }
            }
        }
    }
}

private fun wordCount(text: String): Int = text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color(0xFFB99AFF), unfocusedBorderColor = Color(0xFF514365),
    focusedLabelColor = Starlight, unfocusedLabelColor = Muted,
    focusedTextColor = Paper, unfocusedTextColor = Paper, cursorColor = Starlight,
    focusedContainerColor = Color(0xFF171326), unfocusedContainerColor = Color(0xFF13101F)
)

@Composable
private fun BibleField(label: String, hint: String, value: String, onValueChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        OutlinedTextField(value = value, onValueChange = onValueChange, placeholder = { Text(hint, color = Muted) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 116.dp), colors = fieldColors(),
            textStyle = LocalTextStyle.current.copy(color = Paper, fontSize = 14.sp, lineHeight = 21.sp))
    }
}


private fun writeBookPdf(output: java.io.OutputStream, book: ProjectData, edited: Boolean) {
    val document = PdfDocument()
    val pageWidth = 595
    val pageHeight = 842
    val margin = 52f
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(35, 31, 42)
        textSize = 11f
        typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(55, 43, 78)
        textSize = 28f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(55, 43, 78)
        textSize = 17f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(125, 116, 137)
        textSize = 9f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    var pageNumber = 0
    var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, ++pageNumber).create())
    var y = 72f
    val maxWidth = pageWidth - margin * 2
    fun finishCurrentPage() {
        page.canvas.drawLine(margin, pageHeight - 38f, pageWidth - margin, pageHeight - 38f, footerPaint)
        page.canvas.drawText(pageNumber.toString(), pageWidth - margin - 12f, pageHeight - 22f, footerPaint)
        document.finishPage(page)
    }
    fun nextPage() {
        finishCurrentPage()
        page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, ++pageNumber).create())
        y = 72f
    }
    fun drawWrapped(text: String, paint: Paint = bodyPaint, indent: Float = 0f, spacing: Float = 16f) {
        text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.let { words ->
            var line = ""
            words.forEach { word ->
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(candidate) > maxWidth - indent && line.isNotEmpty()) {
                    if (y > pageHeight - 58f) nextPage()
                    page.canvas.drawText(line, margin + indent, y, paint)
                    y += spacing
                    line = word
                } else line = candidate
            }
            if (line.isNotEmpty()) {
                if (y > pageHeight - 58f) nextPage()
                page.canvas.drawText(line, margin + indent, y, paint)
                y += spacing
            }
        }
    }
    fun sectionHeading(text: String) {
        if (y > pageHeight - 100f) nextPage()
        drawWrapped(text, headingPaint, spacing = 24f)
        y += 8f
    }

    // Cover page
    val titleLines = book.title.chunked(34)
    y = 330f
    titleLines.forEach { drawWrapped(it, titlePaint, spacing = 34f) }
    if (book.author.isNotBlank()) {
        y += 18f
        drawWrapped("by ${book.author}", bodyPaint, spacing = 20f)
    }
    if (book.series.isNotBlank()) {
        y += 12f
        drawWrapped(book.series, bodyPaint, spacing = 18f)
    }
    if (book.genre.isNotBlank()) {
        y += 6f
        drawWrapped(book.genre, footerPaint, spacing = 14f)
    }
    y += 30f
    drawWrapped(if (edited) "Edited manuscript" else "Manuscript", footerPaint, spacing = 14f)
    nextPage()

    // Front matter
    var hasFrontMatter = false
    listOf("Dedication" to book.dedication, "Copyright" to book.copyright, "Acknowledgements" to book.acknowledgements).forEach { (label, value) ->
        if (value.isNotBlank()) {
            if (!hasFrontMatter) sectionHeading("Front Matter")
            hasFrontMatter = true
            sectionHeading(label)
            value.lines().forEach { line ->
                if (line.isBlank()) y += 9f else drawWrapped(line)
            }
            y += 18f
        }
    }
    if (book.synopsis.isNotBlank()) {
        if (!hasFrontMatter) sectionHeading("Front Matter")
        hasFrontMatter = true
        sectionHeading("Synopsis")
        book.synopsis.lines().forEach { line ->
            if (line.isBlank()) y += 9f else drawWrapped(line)
        }
        y += 18f
    }
    if (hasFrontMatter) nextPage()

    // Contents
    sectionHeading("Contents")
    book.chapters.forEachIndexed { index, chapter ->
        drawWrapped("Chapter ${index + 1}: ${chapter.title}", bodyPaint, indent = 8f, spacing = 19f)
    }
    nextPage()

    // Each chapter begins on a fresh page; long chapters continue naturally.
    book.chapters.forEachIndexed { index, chapter ->
        if (index > 0 || y > 72f) nextPage()
        sectionHeading("Chapter ${index + 1}")
        drawWrapped(chapter.title, headingPaint, spacing = 25f)
        y += 10f
        val manuscript = if (edited) chapter.editedBody else chapter.body
        manuscript.lineSequence().forEach { paragraph ->
            if (paragraph.isBlank()) y += 9f else {
                drawWrapped(paragraph, indent = 10f)
                y += 4f
            }
        }
    }
    finishCurrentPage()
    document.writeTo(output)
    document.close()
}

private fun buildBookText(book: ProjectData, edited: Boolean): String = buildString {
    appendLine(book.title)
    if (book.author.isNotBlank()) appendLine("by ${book.author}")
    if (book.series.isNotBlank()) appendLine("Series: ${book.series}")
    if (book.genre.isNotBlank()) appendLine("Genre: ${book.genre}")
    appendLine()
    if (book.synopsis.isNotBlank()) {
        appendLine("SYNOPSIS")
        appendLine(book.synopsis.trim())
        appendLine()
    }
    listOf("DEDICATION" to book.dedication, "COPYRIGHT" to book.copyright,
        "ACKNOWLEDGEMENTS" to book.acknowledgements).forEach { (heading, value) ->
        if (value.isNotBlank()) {
            appendLine(heading)
            appendLine(value.trim())
            appendLine()
        }
    }
    appendLine("CONTENTS")
    book.chapters.forEachIndexed { index, chapter ->
        appendLine("${index + 1}. ${chapter.title}")
    }
    appendLine()
    book.chapters.forEachIndexed { index, chapter ->
        appendLine("CHAPTER ${index + 1}: ${chapter.title}")
        appendLine()
        val body = if (edited) chapter.editedBody else chapter.body
        appendLine(body.trim())
        appendLine()
        appendLine()
    }
}

private fun xmlEscape(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

private fun writeBookEpub(output: java.io.OutputStream, book: ProjectData, edited: Boolean) {
    val archive = java.io.ByteArrayOutputStream()
    ZipOutputStream(archive).use { zip ->
        val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply { update(mime) }
        val mimetype = ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = mime.size.toLong()
            compressedSize = mime.size.toLong()
            this.crc = crc.value
        }
        zip.putNextEntry(mimetype)
        zip.write(mime)
        zip.closeEntry()
        fun add(path: String, content: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        add("META-INF/container.xml", """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
 <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""")
        val frontMatter = buildString {
            append("<section epub:type=\"titlepage\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><h1>${xmlEscape(book.title)}</h1>")
            if (book.author.isNotBlank()) append("<p class=\"author\">by ${xmlEscape(book.author)}</p>")
            if (book.series.isNotBlank()) append("<p class=\"series\">${xmlEscape(book.series)}</p>")
            if (book.genre.isNotBlank()) append("<p class=\"genre\">${xmlEscape(book.genre)}</p>")
            append("</section>")
            if (book.synopsis.isNotBlank()) append("<section><h2>Synopsis</h2><p>${xmlEscape(book.synopsis).replace("\n", "<br/>")}</p></section>")
            if (book.dedication.isNotBlank()) append("<section><h2>Dedication</h2><p>${xmlEscape(book.dedication).replace("\n", "<br/>")}</p></section>")
            if (book.copyright.isNotBlank()) append("<section><h2>Copyright</h2><p>${xmlEscape(book.copyright).replace("\n", "<br/>")}</p></section>")
            if (book.acknowledgements.isNotBlank()) append("<section><h2>Acknowledgements</h2><p>${xmlEscape(book.acknowledgements).replace("\n", "<br/>")}</p></section>")
        }
        add("OEBPS/front-matter.xhtml", """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>${xmlEscape(book.title)}</title><link rel="stylesheet" href="style.css" type="text/css"/></head><body>$frontMatter</body></html>""")
        val chapterFiles = book.chapters.mapIndexed { index, chapter ->
            val fileName = "chapter-${index + 1}.xhtml"
            val body = if (edited) chapter.editedBody else chapter.body
            val paragraphs = body.split(Regex("\\r?\\n\\s*\\r?\\n"))
                .filter { it.isNotBlank() }
                .joinToString("\n") { paragraph -> "<p>" + xmlEscape(paragraph.trim()).replace("\n", "<br/>") + "</p>" }
            add("OEBPS/$fileName", """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
<head><title>${xmlEscape(chapter.title)}</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
<body><h1>${xmlEscape(chapter.title)}</h1>$paragraphs</body></html>""")
            fileName
        }
        val manifestItems = """<item id="front" href="front-matter.xhtml" media-type="application/xhtml+xml"/>""" + "\n" + chapterFiles.mapIndexed { index, file ->
            """<item id="chapter${index + 1}" href="$file" media-type="application/xhtml+xml"/>"""
        }.joinToString("\n")
        val spineItems = """<itemref idref="front"/>""" + "\n" + chapterFiles.indices.joinToString("\n") { index -> """<itemref idref="chapter${index + 1}"/>""" }
        add("OEBPS/nav.xhtml", """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>Contents</title></head><body><nav epub:type="toc" id="toc"><h1>Contents</h1><ol>
<li><a href="front-matter.xhtml">Title &amp; front matter</a></li>
${book.chapters.mapIndexed { index, chapter -> "<li><a href=\"chapter-${index + 1}.xhtml\">${xmlEscape(chapter.title)}</a></li>" }.joinToString("\n")}
</ol></nav></body></html>""")
        add("OEBPS/content.opf", """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="book-id" xml:lang="en">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="book-id">${xmlEscape(book.id)}</dc:identifier>
<dc:title>${xmlEscape(book.title)}</dc:title>
<dc:creator>${xmlEscape(book.author.ifBlank { "Unknown author" })}</dc:creator>
<dc:language>en</dc:language>
<dc:description>${xmlEscape(book.synopsis)}</dc:description>
${if (book.genre.isNotBlank()) "<dc:subject>${xmlEscape(book.genre)}</dc:subject>" else ""}
${if (book.series.isNotBlank()) "<meta property=\"belongs-to-collection\" id=\"series\">${xmlEscape(book.series)}</meta><meta refines=\"#series\" property=\"collection-type\">series</meta>" else ""}
</metadata>
<manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
<item id="style" href="style.css" media-type="text/css"/>
$manifestItems
</manifest><spine>$spineItems</spine></package>""")
        add("OEBPS/style.css", """
body { font-family: serif; line-height: 1.55; margin: 5%; }
h1, h2 { color: #382b50; page-break-after: avoid; }
h1 { text-align: center; margin: 2em 0 1em; }
.author { text-align: center; font-style: italic; }
p { margin: 0.55em 0; text-indent: 1.2em; }
""")
    }
    val bytes = archive.toByteArray()
    val entries = linkedMapOf<String, ByteArray>()
    java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { input ->
        val first = input.nextEntry ?: error("EPUB archive is empty")
        check(first.name == "mimetype" && first.method == ZipEntry.STORED) {
            "EPUB mimetype must be the first uncompressed entry"
        }
        check(String(input.readBytes(), Charsets.US_ASCII) == "application/epub+zip") {
            "EPUB mimetype declaration is invalid"
        }
        input.closeEntry()
        var entry = input.nextEntry
        while (entry != null) {
            entries[entry.name] = input.readBytes()
            input.closeEntry()
            entry = input.nextEntry
        }
    }
    val required = listOf("META-INF/container.xml", "OEBPS/content.opf", "OEBPS/nav.xhtml",
        "OEBPS/front-matter.xhtml", "OEBPS/style.css")
    required.forEach { check(entries.containsKey(it)) { "EPUB is missing required file: $it" } }
    book.chapters.indices.forEach { index ->
        check(entries.containsKey("OEBPS/chapter-${index + 1}.xhtml")) {
            "EPUB is missing chapter ${index + 1}"
        }
    }
    entries.filterKeys { it.endsWith(".xml") || it.endsWith(".opf") || it.endsWith(".xhtml") }
        .forEach { (_, content) ->
            val parser = android.util.Xml.newPullParser()
            parser.setInput(java.io.StringReader(String(content, Charsets.UTF_8)))
            while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) { }
        }
    output.write(bytes)
}