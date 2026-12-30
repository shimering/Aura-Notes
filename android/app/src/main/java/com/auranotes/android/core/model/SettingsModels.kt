package com.auranotes.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AppThemeMode {
    @SerialName("light") LIGHT,
    @SerialName("dark") DARK
}

@Serializable
enum class ViewMode {
    @SerialName("text") TEXT,
    @SerialName("ink") INK
}

@Serializable
data class AppSettings(
    val theme: AppThemeMode = AppThemeMode.LIGHT,
    val viewMode: ViewMode = ViewMode.INK,
    val isSidebarOpen: Boolean = true,
    val stylusOnly: Boolean = true,
    val defaultPenTool: PenTool = PenTool.FOUNTAIN,
    val defaultPenColor: String = "#1e293b",
    val defaultPenWidth: Double = 4.0,
    val defaultEraserWidth: Double = 24.0,
    val defaultEraserMode: EraserMode = EraserMode.OBJECT,
    val spenHoldEraseMs: Long = 250L,
    val spenDoublePressOpensMenu: Boolean = true,
    val syncVaultKey: String = "",
    val autoSyncEnabled: Boolean = true,
    val syncThemeAndLayout: Boolean = true,
    val syncStylusPrefs: Boolean = true,
    val lastSyncedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
data class WritingOptions(
    val smoothing: Boolean = false,
    val pressure: Boolean = true,
    val shapes: Boolean = false,
    val enclosed: Boolean = false
)

@Serializable
enum class TabletDockEdge {
    @SerialName("top") TOP,
    @SerialName("bottom") BOTTOM,
    @SerialName("left") LEFT,
    @SerialName("right") RIGHT;

    val isHorizontal: Boolean
        get() = this == TOP || this == BOTTOM

    val label: String
        get() = when (this) {
            TOP -> "Top"
            BOTTOM -> "Bottom"
            LEFT -> "Left"
            RIGHT -> "Right"
        }
}

@Serializable
data class FavoritePenSlot(
    val color: String,
    val tool: PenTool? = null,
    val width: Double? = null
)

@Serializable
data class TabletToolbarPrefs(
    val edge: TabletDockEdge = TabletDockEdge.BOTTOM,
    val glass: Boolean = false,
    val favorites: List<FavoritePenSlot> = DEFAULT_FAVORITES
) {
    companion object {
        val DEFAULT_FAVORITES = listOf(
            FavoritePenSlot(color = "#1e293b"),
            FavoritePenSlot(color = "#2563eb"),
            FavoritePenSlot(color = "#dc2626"),
            FavoritePenSlot(color = "#059669")
        )
    }
}

data class NoteTemplate(
    val id: String,
    val name: String,
    val description: String,
    val title: String,
    val tags: List<String>,
    val color: String,
    val content: String,
    val defaultBackground: InkBackground = InkBackground.NONE,
    val defaultLayout: PageLayout = PageLayout.PORTRAIT
)

val BUILT_IN_TEMPLATES: List<NoteTemplate> = listOf(
    NoteTemplate(
        id = "blank",
        name = "Blank Note",
        description = "Start from a clean page",
        title = "Untitled Note",
        tags = emptyList(),
        color = "#3b82f6",
        content = ""
    ),
    NoteTemplate(
        id = "meeting",
        name = "Meeting Notes",
        description = "Agenda, decisions, and action items",
        title = "Meeting Notes",
        tags = listOf("Meeting"),
        color = "#8b5cf6",
        content = "<h2>Meeting Notes</h2><p><strong>Date:</strong> <br/><strong>Attendees:</strong> </p><h3>Agenda</h3><ul><li></li></ul><h3>Discussion</h3><p></p><h3>Decisions</h3><ul><li></li></ul><h3>Action Items</h3><ul><li><strong>Owner:</strong> — <em>due</em></li></ul>",
        defaultBackground = InkBackground.RULED
    ),
    NoteTemplate(
        id = "daily",
        name = "Daily Journal",
        description = "Reflect, plan, and capture the day",
        title = "Daily Journal",
        tags = listOf("Journal"),
        color = "#10b981",
        content = "<h2>Daily Journal</h2><p><strong>Three things I'm grateful for</strong></p><ul><li></li><li></li><li></li></ul><h3>Today's focus</h3><p></p><h3>Notes &amp; ideas</h3><p></p><h3>Tomorrow</h3><ul><li></li></ul>",
        defaultBackground = InkBackground.DOTTED
    ),
    NoteTemplate(
        id = "sketch",
        name = "Sketch Pad",
        description = "Blank canvas for stylus drawing",
        title = "Sketch",
        tags = listOf("Sketch"),
        color = "#f59e0b",
        content = "",
        defaultLayout = PageLayout.CANVAS
    ),
    NoteTemplate(
        id = "checklist",
        name = "Checklist",
        description = "A simple task list",
        title = "Checklist",
        tags = listOf("Tasks"),
        color = "#ef4444",
        content = "<h2>Checklist</h2><ul><li>☐ </li><li>☐ </li><li>☐ </li></ul>",
        defaultBackground = InkBackground.RULED
    )
)
