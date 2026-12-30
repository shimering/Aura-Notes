package com.auranotes.android.feature.sync

import com.auranotes.android.core.data.SyncWireJson
import com.auranotes.android.core.model.AppSettings
import com.auranotes.android.core.model.AppThemeMode
import com.auranotes.android.core.model.EraserMode
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.ViewMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class AuthUser(
    val id: String,
    val email: String = "",
    val name: String = "",
    val image: String? = null,
    val emailVerified: Boolean = false
) {
    val displayName: String
        get() = name.trim().ifEmpty { email.trim().ifEmpty { "Signed in" } }
}

@Serializable
data class AuthConfig(
    val available: Boolean = false,
    val google: Boolean = false
)

sealed class AuthSession {
    data class SignedIn(val user: AuthUser) : AuthSession()
    data object SignedOut : AuthSession()
    data object Unavailable : AuthSession()
}

sealed class AuthActionResult {
    data object Ok : AuthActionResult()
    data class Error(val message: String) : AuthActionResult()
}

@Serializable
data class PersistedCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expiresAt: Long = Long.MAX_VALUE,
    val secure: Boolean = true,
    val httpOnly: Boolean = true,
    val hostOnly: Boolean = false
)

@Serializable
data class AccountNoteMeta(
    val id: String,
    val title: String = "",
    val tags: List<String> = emptyList(),
    val color: String = "",
    val pinned: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deleted: Boolean = false,
    val sizeBytes: Long = 0L
)

@Serializable
data class AccountNotesListResponse(
    val notes: List<AccountNoteMeta> = emptyList()
)

@Serializable
data class SyncSettingsWire(
    val theme: AppThemeMode? = null,
    val viewMode: ViewMode? = null,
    val isSidebarOpen: Boolean? = null,
    val stylusOnly: Boolean? = null,
    val defaultPenTool: PenTool? = null,
    val defaultPenColor: String? = null,
    val defaultPenWidth: Double? = null,
    val defaultEraserWidth: Double? = null,
    val defaultEraserMode: EraserMode? = null,
    val spenHoldEraseMs: Long? = null,
    val spenDoublePressOpensMenu: Boolean? = null,
    val syncVaultKey: String? = null,
    val updatedAt: Long? = null
)

@Serializable
data class SyncVaultPayload(
    val vaultKey: String,
    val notes: List<Note>,
    val settings: SyncSettingsWire,
    val deletedNoteIds: List<String> = emptyList(),
    val updatedAt: Long,
    val clientDeviceId: String? = null
)

@Serializable
data class SyncVaultResponse(
    val vaultKey: String? = null,
    val notes: List<Note> = emptyList(),
    val settings: SyncSettingsWire? = null,
    val deletedNoteIds: List<String> = emptyList(),
    val updatedAt: Long = 0L,
    val rev: Long = 0L
)

@Serializable
data class WatchReply(
    val changed: Boolean = false,
    val version: String? = null
)

@Serializable
data class VaultBackupArchive(
    val app: String = "Aura Notes Studio",
    val version: String = "1.0.0",
    val exportedAt: String,
    val settings: AppSettings? = null,
    val notes: List<Note>
)

data class SyncRunSummary(
    val mode: String,
    val pushed: Int = 0,
    val pulled: Int = 0,
    val deleted: Int = 0,
    val syncedAt: Long = System.currentTimeMillis()
)

/**
 * Pure Kotlin port of `src/services/syncService.ts` merge, tombstone, vault-key,
 * JSON backup, and Markdown export helpers.
 */
object SyncLogic {
    const val TOMBSTONE_MAX_AGE_MS = 90L * 24L * 60L * 60L * 1000L
    const val MAX_SYNC_PAYLOAD_BYTES = 20 * 1024 * 1024
    private val VAULT_KEY_REGEX = Regex("^[A-Za-z0-9_-]{8,128}$")
    private val KEY_CHARS = "23456789abcdefghjkmnpqrstuvwxyz"
    private val secureRandom = SecureRandom()
    private val HTML_TAG_REGEX = Regex("<[^>]+>")

    fun generateRandomVaultKey(): String {
        fun seg() = buildString(4) {
            repeat(4) { append(KEY_CHARS[secureRandom.nextInt(KEY_CHARS.length)]) }
        }
        return "aura-sync-${seg()}-${seg()}-${seg()}"
    }

    fun isValidVaultKey(key: String?): Boolean {
        val trimmed = key?.trim() ?: return false
        return VAULT_KEY_REGEX.matches(trimmed)
    }

    fun pruneTombstones(
        tombstones: Map<String, Long>,
        now: Long = System.currentTimeMillis()
    ): Map<String, Long> {
        val cutoff = now - TOMBSTONE_MAX_AGE_MS
        return tombstones.filterValues { it >= cutoff }
    }

    /**
     * Last-Write-Wins merge with tombstone filtering and stroke-count tie-breaker
     * matching `src/services/syncService.ts#mergeNotes`.
     */
    fun mergeNotes(
        localNotes: List<Note>,
        remoteNotes: List<Note>,
        deletedTombstones: Map<String, Long> = emptyMap()
    ): List<Note> {
        val map = LinkedHashMap<String, Note>()

        fun isDeleted(note: Note): Boolean {
            val delAt = deletedTombstones[note.id] ?: return false
            return delAt >= note.updatedAt
        }

        for (n in localNotes) {
            if (!isDeleted(n)) map[n.id] = n
        }

        for (rn in remoteNotes) {
            if (isDeleted(rn)) continue
            val existing = map[rn.id]
            if (existing == null) {
                map[rn.id] = rn
            } else if (rn.updatedAt > existing.updatedAt) {
                map[rn.id] = rn
            } else if (rn.updatedAt == existing.updatedAt) {
                val rnStrokes = rn.allPages().sumOf { it.inkStrokes.size }
                val exStrokes = existing.allPages().sumOf { it.inkStrokes.size }
                if (rnStrokes > exStrokes) {
                    map[rn.id] = rn
                } else if (rnStrokes == exStrokes) {
                    val rnLen = rn.allPages().sumOf { it.content.length }
                    val exLen = existing.allPages().sumOf { it.content.length }
                    if (rnLen >= exLen) map[rn.id] = rn
                }
            }
        }

        return map.values.sortedWith(
            compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAt }
        )
    }

    fun mergeSettings(local: AppSettings, remote: SyncSettingsWire?): AppSettings {
        if (remote == null) return local
        val remoteTime = remote.updatedAt ?: 0L
        if (remoteTime <= local.updatedAt) return local

        return local.copy(
            theme = if (local.syncThemeAndLayout) (remote.theme ?: local.theme) else local.theme,
            viewMode = if (local.syncThemeAndLayout) (remote.viewMode ?: local.viewMode) else local.viewMode,
            isSidebarOpen = if (local.syncThemeAndLayout) (remote.isSidebarOpen ?: local.isSidebarOpen) else local.isSidebarOpen,
            stylusOnly = if (local.syncStylusPrefs) (remote.stylusOnly ?: local.stylusOnly) else local.stylusOnly,
            defaultPenTool = if (local.syncStylusPrefs) (remote.defaultPenTool ?: local.defaultPenTool) else local.defaultPenTool,
            defaultPenColor = if (local.syncStylusPrefs) (remote.defaultPenColor ?: local.defaultPenColor) else local.defaultPenColor,
            defaultPenWidth = if (local.syncStylusPrefs) (remote.defaultPenWidth ?: local.defaultPenWidth) else local.defaultPenWidth,
            defaultEraserWidth = if (local.syncStylusPrefs) (remote.defaultEraserWidth ?: local.defaultEraserWidth) else local.defaultEraserWidth,
            defaultEraserMode = if (local.syncStylusPrefs) (remote.defaultEraserMode ?: local.defaultEraserMode) else local.defaultEraserMode,
            spenHoldEraseMs = if (local.syncStylusPrefs) (remote.spenHoldEraseMs ?: local.spenHoldEraseMs) else local.spenHoldEraseMs,
            spenDoublePressOpensMenu = if (local.syncStylusPrefs) (remote.spenDoublePressOpensMenu ?: local.spenDoublePressOpensMenu) else local.spenDoublePressOpensMenu,
            syncVaultKey = local.syncVaultKey.ifBlank { remote.syncVaultKey ?: "" },
            updatedAt = remoteTime
        )
    }

    fun toWireSettings(s: AppSettings): SyncSettingsWire = SyncSettingsWire(
        theme = s.theme,
        viewMode = s.viewMode,
        isSidebarOpen = s.isSidebarOpen,
        stylusOnly = s.stylusOnly,
        defaultPenTool = s.defaultPenTool,
        defaultPenColor = s.defaultPenColor,
        defaultPenWidth = s.defaultPenWidth,
        defaultEraserWidth = s.defaultEraserWidth,
        defaultEraserMode = s.defaultEraserMode,
        spenHoldEraseMs = s.spenHoldEraseMs,
        spenDoublePressOpensMenu = s.spenDoublePressOpensMenu,
        updatedAt = s.updatedAt
    )

    fun exportVaultJson(notes: List<Note>, settings: AppSettings): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date())
        val archive = VaultBackupArchive(
            exportedAt = iso,
            settings = settings,
            notes = notes
        )
        return SyncWireJson.encodeToString(archive)
    }

    fun parseVaultJson(jsonString: String): VaultBackupArchive {
        val parsed = SyncWireJson.decodeFromString<VaultBackupArchive>(jsonString)
        val seen = HashSet<String>()
        val deduped = parsed.notes.filter { it.id.isNotBlank() && seen.add(it.id) }
        return parsed.copy(notes = deduped)
    }

    fun exportAllNotesMarkdown(notes: List<Note>): String {
        val writable = notes.filterNot { it.isFolderEntry }
        if (writable.isEmpty()) return "# Aura Notes export\n\nNo notes.\n"
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val header = "# Aura Notes export — $dateStr\n\n${writable.size} ${if (writable.size == 1) "note" else "notes"}\n"
        val divider = "\n\n<div style=\"page-break-after: always\"></div>\n\n"
        val body = writable.joinToString(divider) { note ->
            buildString {
                append("# ").append(note.title.ifBlank { "Untitled Note" }).append("\n\n")
                if (note.tags.isNotEmpty()) {
                    append("*Tags: ").append(note.tags.joinToString(", ")).append("*\n\n")
                }
                val pages = note.allPages()
                pages.forEachIndexed { idx, page ->
                    if (pages.size > 1) append("## Page ${idx + 1}\n\n")
                    val plain = htmlToMarkdownPlain(page.content)
                    if (plain.isNotEmpty()) append(plain).append("\n\n")
                    if (page.inkStrokes.isNotEmpty()) {
                        append("*Includes ${page.inkStrokes.size} handwritten stroke(s) — open in Aura Notes to view.*\n\n")
                    }
                }
                append("---\n")
                append("Created: ").append(fmt.format(Date(note.createdAt))).append("\n")
                append("Updated: ").append(fmt.format(Date(note.updatedAt)))
            }
        }
        return "$header\n$body\n"
    }

    private fun htmlToMarkdownPlain(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|h[1-6]|blockquote)>"), "\n")
            .replace(Regex("(?i)<li[^>]*>"), "- ")
            .replace(HTML_TAG_REGEX, "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
