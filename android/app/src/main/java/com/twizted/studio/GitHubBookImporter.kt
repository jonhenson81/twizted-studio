package com.twizted.studio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

internal enum class BookImportSection {
    CHAPTER, DRAFT, CHARACTER, LOCATION, LORE, RESEARCH, IDEA, METADATA, ASSET, UNCLASSIFIED
}

internal data class GitHubBookFile(
    val path: String,
    val name: String,
    val section: BookImportSection,
    val sizeBytes: Long,
    val content: String? = null
)

internal data class GitHubBookScan(
    val owner: String,
    val repository: String,
    val branch: String,
    val files: List<GitHubBookFile>,
    val truncated: Boolean
)

internal object GitHubBookImporter {
    private const val API = "https://api.github.com"
    private const val MAX_FILES = 250
    private const val MAX_FILE_BYTES = 2 * 1024 * 1024L
    private const val MAX_TOTAL_BYTES = 12 * 1024 * 1024L
    private val textExtensions = setOf("md", "markdown", "txt", "json", "yaml", "yml", "csv", "xml", "html", "htm", "rtf")
    private val assetExtensions = setOf("pdf", "png", "jpg", "jpeg", "webp", "svg", "gif", "bmp")

    fun parseRepositoryUrl(input: String): Pair<String, String> {
        val normalized = input.trim().removeSuffix(".git").trimEnd('/')
        val match = Regex("^(?:https?://)?(?:www\\.)?github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)(?:/.*)?$", RegexOption.IGNORE_CASE)
            .matchEntire(normalized) ?: error("Enter a GitHub repository URL like https://github.com/owner/repository.")
        return match.groupValues[1] to match.groupValues[2]
    }

    fun scan(repositoryUrl: String, branchInput: String, token: String, folderInput: String = ""): GitHubBookScan {
        val (owner, repository) = parseRepositoryUrl(repositoryUrl)
        val branch = branchInput.trim().ifBlank {
            requestJson("$API/repos/$owner/$repository", token).optString("default_branch").ifBlank { "main" }
        }
        val folder = folderInput.trim().trim('/').replace('\\', '/')
        val encodedBranch = URLEncoder.encode(branch, "UTF-8").replace("+", "%20")
        val treeJson = requestJson("$API/repos/$owner/$repository/git/trees/$encodedBranch?recursive=1", token)
        val tree = treeJson.optJSONArray("tree") ?: error("GitHub returned no repository file list.")
        val truncated = treeJson.optBoolean("truncated")
        val candidates = mutableListOf<GitHubBookFile>()
        var capped = false
        for (index in 0 until tree.length()) {
            if (candidates.size >= MAX_FILES) {
                capped = true
                break
            }
            val item = tree.optJSONObject(index) ?: continue
            if (item.optString("type") != "blob") continue
            val path = item.optString("path")
            if (folder.isNotBlank() && path != folder && !path.startsWith("$folder/")) continue
            val size = item.optLong("size", 0L)
            if (path.isBlank() || size < 0L) continue
            val extension = path.substringAfterLast('.', "").lowercase()
            if (extension !in textExtensions && extension !in assetExtensions) continue
            if (extension in assetExtensions) {
                candidates += GitHubBookFile(path, path.substringAfterLast('/'), BookImportSection.ASSET, size)
                continue
            }
            if (size > MAX_FILE_BYTES) {
                candidates += GitHubBookFile(path, path.substringAfterLast('/'), BookImportSection.UNCLASSIFIED, size)
                continue
            }
            candidates += GitHubBookFile(path, path.substringAfterLast('/'), classify(path), size)
        }
        return GitHubBookScan(owner, repository, branch, candidates, truncated || capped)
    }

    fun loadTextFiles(scan: GitHubBookScan, token: String): List<GitHubBookFile> {
        var totalBytes = 0L
        return scan.files.map { file ->
            if (file.section == BookImportSection.ASSET) return@map file
            if (file.section == BookImportSection.UNCLASSIFIED && file.sizeBytes > MAX_FILE_BYTES) return@map file
            if (file.sizeBytes > MAX_FILE_BYTES || totalBytes + file.sizeBytes > MAX_TOTAL_BYTES) return@map file
            val encodedPath = file.path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
            val json = requestJson("$API/repos/${scan.owner}/${scan.repository}/contents/$encodedPath?ref=${URLEncoder.encode(scan.branch, "UTF-8")}", token)
            if (json.optString("encoding") != "base64") return@map file
            val raw = json.optString("content").replace("\n", "").replace("\r", "")
            val bytes = runCatching { Base64.getDecoder().decode(raw) }.getOrNull() ?: return@map file
            if (bytes.size > MAX_FILE_BYTES || totalBytes + bytes.size > MAX_TOTAL_BYTES) return@map file
            totalBytes += bytes.size
            file.copy(content = bytes.toString(Charsets.UTF_8))
        }
    }

    fun downloadAsset(scan: GitHubBookScan, file: GitHubBookFile, token: String, destination: File): Long {
        require(file.section == BookImportSection.ASSET) { "Only detected asset files can be downloaded here." }
        require(file.sizeBytes in 1..10L * 1024L * 1024L) { "Asset exceeds the 10 MB per-file import limit." }
        destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) error("Could not create the book attachment folder.") }
        val branch = scan.branch.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val path = file.path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val connection = URL("https://raw.githubusercontent.com/${scan.owner}/${scan.repository}/$branch/$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "Twizted-Studio-Android")
        if (token.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer $token")
        val temporary = File(destination.parentFile, destination.name + ".part")
        try {
            val status = connection.responseCode
            require(status in 200..299) { "GitHub asset download failed (HTTP $status)." }
            var copied = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= 10L * 1024L * 1024L) { "Asset exceeded the 10 MB per-file limit." }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            require(copied > 0L) { "GitHub returned an empty asset." }
            if (destination.exists()) destination.delete()
            check(temporary.renameTo(destination)) { "Could not finalize downloaded attachment." }
            return copied
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    internal fun classify(path: String): BookImportSection {
        val normalized = path.lowercase().replace('\\', '/')
        val parts = normalized.split('/').filter { it.isNotBlank() }
        val rawFolders = parts.dropLast(1)
        val folders = rawFolders.map { it.replace(Regex("^\\d+[-_. ]*"), "") }
        val file = parts.lastOrNull().orEmpty()
        val stem = file.substringBeforeLast('.')
        val all = (folders + stem).joinToString(" ")
        val planningDocument = Regex(
            "(outline|overview|beat[-_ ]?sheet|scene[-_ ]?plan|chapter[-_ ]?boundary|architecture|crosswalk|preparation|work[-_ ]?package|chronology|fact[-_ ]?sheet|writing[-_ ]?rules|tone|calendar)",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(stem)

        return when {
            file in setOf("book.json", "metadata.json", "manifest.json") || (file == "readme.md" && folders.isEmpty()) -> BookImportSection.METADATA
            file == "readme.md" && folders.any { it in setOf("final-chapters", "chapters", "episodes", "interludes") } -> BookImportSection.IDEA
            folders.any { it in setOf("characters", "cast", "character-profiles", "character_profiles") } -> BookImportSection.CHARACTER
            folders.any { it in setOf("locations", "location", "settings", "places", "world-locations", "hollow-station") } -> BookImportSection.LOCATION
            folders.any { it in setOf("reference-atlas", "reference_atlas") } &&
                (stem.contains("map") || stem.contains("city")) -> BookImportSection.LOCATION
            folders.any { it in setOf("revision-history", "drafts", "alternate-drafts", "versions", "revisions") } &&
                file == "readme.md" -> BookImportSection.IDEA
            folders.any {
                it in setOf(
                    "lore", "worldbuilding", "world-building", "story-bible", "story_bible", "world-bible",
                    "history", "magic-system", "magic-and-abilities", "glossary", "lineages", "languages",
                    "cosmology", "origin-earth", "other-earths", "peoples-and-species", "species",
                    "factions-and-institutions", "artifacts-and-relics", "artifacts", "relics", "appendices",
                    "reference-atlas", "reference_atlas"
                )
            } -> BookImportSection.LORE
            folders.any { it in setOf("continuity", "chapter-summaries", "chapter-summaries-and-notes") } -> BookImportSection.IDEA
            folders.any { it in setOf("revision-history", "drafts", "alternate-drafts", "versions", "revisions") } -> BookImportSection.DRAFT
            folders.any { it in setOf("visual-archive", "illustrations") } -> BookImportSection.IDEA
            file in setOf("canon-status.md", "changelog.md", "master-index.md") -> BookImportSection.IDEA
            folders.any { it in setOf("reference-atlas", "reference_atlas") } &&
                (stem.contains("map") || stem.contains("city")) -> BookImportSection.LOCATION
            folders.any { it in setOf("research", "references", "sources", "bibliography") } -> BookImportSection.RESEARCH
            folders.any { it in setOf("ideas", "brainstorm", "brainstorming", "outlines", "plot", "planning", "project") } -> BookImportSection.IDEA
            folders.any { it == "development-archive" } &&
                (file == "readme.md" || stem.contains("conversation-index")) -> BookImportSection.IDEA
            folders.any { it in setOf("assets", "images", "maps", "art", "attachments") } -> BookImportSection.ASSET
            planningDocument -> BookImportSection.IDEA
            folders.any { it in setOf("final-chapters", "final-manuscript", "manuscript-chapters") } -> BookImportSection.CHAPTER
            rawFolders.any { it.matches(Regex("01[-_. ]*chapters")) } && folders.any { it == "manuscript" } -> BookImportSection.IDEA
            folders.any { it in setOf("chapters", "episodes", "interludes") } -> BookImportSection.CHAPTER
            Regex("(?i)^(chapter|ch|prologue|epilogue)[ _.-]*[0-9ivx]*").containsMatchIn(stem) ||
                Regex("^[0-9]{1,3}[ _.-]+").containsMatchIn(stem) -> BookImportSection.CHAPTER
            all.contains("draft") -> BookImportSection.DRAFT
            all.contains("character") -> BookImportSection.CHARACTER
            all.contains("location") || all.contains("setting") -> BookImportSection.LOCATION
            all.contains("lore") || all.contains("world") || all.contains("glossary") || all.contains("cosmology") ||
                all.contains("magic") || all.contains("species") || all.contains("people") || all.contains("lineage") ||
                all.contains("culture") || all.contains("language") || all.contains("script") || all.contains("belief") ||
                all.contains("religion") || all.contains("philosoph") || all.contains("artifact") ||
                all.contains("faction") || all.contains("directorate") -> BookImportSection.LORE
            all.contains("city") || all.contains("map") || all.contains("station") || all.contains("setting") -> BookImportSection.LOCATION
            all.contains("research") || all.contains("reference") -> BookImportSection.RESEARCH
            all.contains("outline") || all.contains("idea") || all.contains("plot") || all.contains("continuity") ||
                all.contains("timeline") || all.contains("tracker") || all.contains("audit") || all.contains("architecture") ||
                all.contains("manuscript") || all.contains("sequence") || all.contains("conversation index") ||
                all.contains("source transcript") -> BookImportSection.IDEA
            else -> BookImportSection.UNCLASSIFIED
        }
    }

    private fun requestJson(address: String, token: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 15000
        connection.readTimeout = 20000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        connection.setRequestProperty("User-Agent", "Twizted-Studio-Android")
        if (token.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer $token")
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
                error(when (status) {
                    401, 403 -> "GitHub access denied or rate limited. Check the repository and token permissions. $message"
                    404 -> "Repository, branch, or file not found. For a private repository, check your access token."
                    else -> "GitHub request failed (HTTP $status). $message"
                })
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }
}
