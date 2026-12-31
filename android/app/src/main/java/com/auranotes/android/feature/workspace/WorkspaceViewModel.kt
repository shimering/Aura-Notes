package com.auranotes.android.feature.workspace

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.auranotes.android.AuraNotesApplication
import com.auranotes.android.core.data.NotePayloadStore
import com.auranotes.android.core.data.SettingsRepository
import com.auranotes.android.core.model.AppSettings
import com.auranotes.android.core.model.AppThemeMode
import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.BUILT_IN_TEMPLATES
import com.auranotes.android.core.model.EraserMode
import com.auranotes.android.core.model.FavoritePenSlot
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NoteArrow
import com.auranotes.android.core.model.NotePage
import com.auranotes.android.core.model.NoteTemplate
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.SelectMode
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.TabletDockEdge
import com.auranotes.android.core.model.TabletToolbarPrefs
import com.auranotes.android.core.model.WritingOptions
import com.auranotes.android.feature.ink.ArrowTarget
import com.auranotes.android.feature.ink.AuraStrokeMath
import com.auranotes.android.feature.ink.InkHistory
import com.auranotes.android.feature.ink.InkTransform
import com.auranotes.android.feature.ink.LayerItem
import com.auranotes.android.feature.ink.MarqueeGeometry
import com.auranotes.android.feature.ink.PageBounds
import com.auranotes.android.feature.ink.PageCamera
import com.auranotes.android.feature.ink.PagePoint
import com.auranotes.android.feature.ink.SelectionAndArrowsMath
import com.auranotes.android.feature.richtext.AuraImageStore
import com.auranotes.android.feature.richtext.NoteHtmlCodec
import com.auranotes.android.feature.richtext.PageObject
import com.auranotes.android.feature.richtext.PictureObject
import com.auranotes.android.feature.richtext.TextBoxObject
import com.auranotes.android.feature.richtext.newObjectId
import com.auranotes.android.feature.table.CellCoord
import com.auranotes.android.feature.table.NoteTableEngine
import com.auranotes.android.feature.table.NoteTableObject
import com.auranotes.android.feature.table.TableCellSelection
import com.auranotes.android.feature.tools.DigitalInkOcrEngine
import com.auranotes.android.feature.tools.NoteToolsEngine
import com.auranotes.android.feature.tools.SmartFolder
import com.auranotes.android.feature.sync.AuthActionResult
import com.auranotes.android.feature.sync.AuthConfig
import com.auranotes.android.feature.sync.AuthSession
import com.auranotes.android.feature.sync.SyncLogic
import com.auranotes.android.feature.sync.SyncRunSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max
import kotlin.math.min

enum class RibbonTab(val tabletLabel: String, val phoneLabel: String) {
    DRAW("Draw", "Draw"),
    TYPE("Type", "Type"),
    INSERT("Insert", "Insert"),
    PAPER("Paper", "Paper")
}

data class QuickPaletteState(
    val visible: Boolean = false,
    val anchorX: Float = 200f,
    val anchorY: Float = 200f
)

data class WorkspaceUiState(
    val selectedNoteId: String? = null,
    val currentPageIndex: Int = 0,
    val activeTool: PenTool = PenTool.FOUNTAIN,
    val lastWritingTool: PenTool = PenTool.FOUNTAIN,
    val penColor: String = "#1e293b",
    val penWidth: Double = 4.0,
    val eraserWidth: Double = 24.0,
    val eraserMode: EraserMode = EraserMode.OBJECT,
    val previousToolSnapshot: ToolSnapshot? = null,
    val activeTab: RibbonTab = RibbonTab.DRAW,
    val isSidebarOpen: Boolean = false,
    val showPhoneNotesList: Boolean = true,
    val isFocusMode: Boolean = false,
    val showSettings: Boolean = false,
    val showSyncModal: Boolean = false,
    val showPagePicker: Boolean = false,
    val openPopoverId: String? = null,
    val quickPalette: QuickPaletteState = QuickPaletteState(),
    val searchQuery: String = "",
    val activeTagFilter: String? = null,
    val millerFolderPath: List<String> = emptyList(),
    val isSaving: Boolean = false,
    val isSyncing: Boolean = false,
    val isAuthBusy: Boolean = false,
    val isOnline: Boolean = true,
    val syncError: String? = null,
    val authError: String? = null,
    val authSession: AuthSession = AuthSession.SignedOut,
    val authConfig: AuthConfig = AuthConfig(),
    val lastSyncSummary: SyncRunSummary? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val camera: PageCamera = PageCamera(),
    val autoFit: Boolean = true,
    val viewportW: Int = 0,
    val viewportH: Int = 0,
    val toastMessage: String? = null,
    val barrelEraserActive: Boolean = false,
    // Milestone 3: Selection, Positioned Objects, Rich Text & Snapping Arrows
    val selectMode: SelectMode = SelectMode.RECT,
    val selectedStrokeIds: Set<String> = emptySet(),
    val selectedObjectIds: Set<String> = emptySet(),
    val selectedArrowId: String? = null,
    val editingTextBoxId: String? = null,
    val selectionTransform: InkTransform? = null,
    val arrowCreateKind: ArrowKind? = null,
    val measuredObjectHeights: Map<String, Double> = emptyMap(),
    // Milestone 4: Native Compose Spreadsheet Tables & Formulas
    val activeTableSelection: TableCellSelection? = null,
    val tableRangeSelectMode: Boolean = false,
    // Milestone 5: PDF, ML Kit OCR, Smart Folders, Links & AI Summary
    val showNoteTools: Boolean = false,
    val activeSmartFolder: SmartFolder = SmartFolder.ALL,
    val isOcrBusy: Boolean = false,
    val isSummaryBusy: Boolean = false,
    val summaryOutput: String? = null,
    val toolsError: String? = null
)

data class ToolSnapshot(
    val tool: PenTool,
    val color: String,
    val width: Double
)

class WorkspaceViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AuraNotesApplication
    private val noteRepo = app.noteRepository
    private val settingsRepo = app.settingsRepository
    private val authRepo = app.authRepository
    private val syncEngine = app.syncEngine
    val imageStore: AuraImageStore = app.imageStore

    val syncOrigin: StateFlow<String> = settingsRepo.syncOrigin.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        SettingsRepository.DEFAULT_SYNC_ORIGIN
    )

    val geminiApiKey: StateFlow<String> = settingsRepo.geminiApiKey.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ""
    )

    private var autoSyncJob: Job? = null
    private var watchJob: Job? = null
    @Volatile
    private var lastInkActivityAtMs: Long = 0L

    private val _optimisticNotes = MutableStateFlow<Map<String, Note>>(emptyMap())
    private val _allNotes = MutableStateFlow<List<Note>>(emptyList())
    private val _activeNote = MutableStateFlow<Note?>(null)
    private var activeNoteLoadJob: Job? = null
    private val saveMutex = Mutex()

    val allNotes: StateFlow<List<Note>> = _allNotes.asStateFlow()
    val activeNote: StateFlow<Note?> = _activeNote.asStateFlow()

    val appSettings: StateFlow<AppSettings> = settingsRepo.appSettings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppSettings()
    )

    val writingOptions: StateFlow<WritingOptions> = settingsRepo.writingOptions.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        WritingOptions()
    )

    val toolbarPrefs: StateFlow<TabletToolbarPrefs> = settingsRepo.tabletToolbarPrefs.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        TabletToolbarPrefs()
    )

    val menuOpacity: StateFlow<Float> = settingsRepo.menuOpacity.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0.25f
    )

    private val _uiState = MutableStateFlow(WorkspaceUiState())
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    private val inkHistory = InkHistory(maxSteps = 100)
    private var initializedFromPrefs = false

    init {
        viewModelScope.launch {
            if (noteRepo.isEmpty()) {
                val seed = noteRepo.ensureSeeded()
                _activeNote.value = seed
                _uiState.update { it.copy(selectedNoteId = seed.id, showPhoneNotesList = false) }
            }
            noteRepo.notes.collect { list ->
                // Prune optimistic overrides once Room has persisted >= updatedAt
                val remainingOpt = _optimisticNotes.value.let { current ->
                    if (current.isEmpty()) current
                    else {
                        val byId = list.associateBy { it.id }
                        current.filter { (id, opt) ->
                            val db = byId[id]
                            db != null && db.updatedAt < opt.updatedAt
                        }
                    }
                }
                _optimisticNotes.value = remainingOpt
                val merged = if (remainingOpt.isEmpty()) list else list.map { db ->
                    val opt = remainingOpt[db.id]
                    if (opt != null && opt.updatedAt >= db.updatedAt) {
                        NotePayloadStore.toLightweightSummary(opt)
                    } else {
                        db
                    }
                }
                _allNotes.value = merged
                val curId = _uiState.value.selectedNoteId
                val writable = list.filterNot { it.isFolderEntry }
                if (curId == null && writable.isNotEmpty()) {
                    val firstId = writable.first().id
                    _uiState.update { it.copy(selectedNoteId = firstId) }
                    loadActiveNoteAsync(firstId)
                } else if (curId != null && list.none { it.id == curId }) {
                    val nextId = writable.firstOrNull()?.id
                    _uiState.update {
                        it.copy(
                            selectedNoteId = nextId,
                            currentPageIndex = 0
                        )
                    }
                    inkHistory.clear()
                    syncUndoFlags()
                    loadActiveNoteAsync(nextId)
                } else if (curId != null) {
                    val summary = list.firstOrNull { it.id == curId }
                    val opt = remainingOpt[curId]
                    val currentFull = _activeNote.value
                    if (opt != null) {
                        _activeNote.value = opt
                    } else if (summary != null && (currentFull == null || currentFull.id != curId || currentFull.updatedAt < summary.updatedAt)) {
                        loadActiveNoteAsync(curId)
                    }
                }
            }
        }
        viewModelScope.launch {
            settingsRepo.appSettings.collect { s ->
                if (!initializedFromPrefs) {
                    initializedFromPrefs = true
                    _uiState.update {
                        it.copy(
                            activeTool = if (s.defaultPenTool.isDrawingTool) s.defaultPenTool else PenTool.FOUNTAIN,
                            lastWritingTool = if (s.defaultPenTool.isWritingTool) s.defaultPenTool else PenTool.FOUNTAIN,
                            penColor = s.defaultPenColor,
                            penWidth = s.defaultPenWidth,
                            eraserWidth = s.defaultEraserWidth,
                            eraserMode = s.defaultEraserMode
                        )
                    }
                }
            }
        }
        refreshAuthAndStartSync()
    }

    private fun loadActiveNoteAsync(noteId: String?) {
        activeNoteLoadJob?.cancel()
        if (noteId == null) {
            _activeNote.value = null
            return
        }
        _optimisticNotes.value[noteId]?.let { opt ->
            _activeNote.value = opt
            return
        }
        activeNoteLoadJob = viewModelScope.launch {
            val full = noteRepo.getNote(noteId)
            if (_uiState.value.selectedNoteId == noteId) {
                val opt = _optimisticNotes.value[noteId]
                _activeNote.value = if (opt != null && (full == null || opt.updatedAt >= full.updatedAt)) opt else full
                refitCameraForCurrentPage()
            }
        }
    }

    fun currentNote(): Note? {
        val id = _uiState.value.selectedNoteId ?: return null
        _optimisticNotes.value[id]?.let { if (!it.isFolderEntry) return it }
        _activeNote.value?.takeIf { it.id == id && !it.isFolderEntry }?.let { return it }
        return null
    }

    fun currentPage(): NotePage? {
        val note = currentNote() ?: return null
        return note.pageAt(_uiState.value.currentPageIndex)
    }

    private fun syncUndoFlags() {
        _uiState.update { it.copy(canUndo = inkHistory.canUndo, canRedo = inkHistory.canRedo) }
    }

    fun selectNote(noteId: String, jumpToQuery: String = "") {
        val summary = allNotes.value.firstOrNull { it.id == noteId } ?: return
        if (summary.isFolderEntry) {
            openFolderColumn(summary.id)
            return
        }
        activeNoteLoadJob?.cancel()
        activeNoteLoadJob = viewModelScope.launch {
            val fullNote = _optimisticNotes.value[noteId] ?: noteRepo.getNote(noteId) ?: summary
            val pageIdx = if (jumpToQuery.isNotBlank()) noteRepo.findMatchingPageIndex(fullNote, jumpToQuery) else 0
            inkHistory.clear()
            // Build Miller ancestor path so nested notes show context when reopening drawer
            val path = buildAncestorPath(fullNote.parentId, allNotes.value)
            _activeNote.value = fullNote
            _uiState.update {
                it.copy(
                    selectedNoteId = fullNote.id,
                    currentPageIndex = pageIdx,
                    isSidebarOpen = false,
                    showPhoneNotesList = false,
                    showPagePicker = false,
                    openPopoverId = null,
                    millerFolderPath = path,
                    autoFit = true,
                    canUndo = false,
                    canRedo = false
                )
            }
            refitCameraForCurrentPage()
        }
    }

    private fun buildAncestorPath(parentId: String?, list: List<Note>): List<String> {
        val byId = list.associateBy { it.id }
        val result = mutableListOf<String>()
        var cur = parentId
        val visited = mutableSetOf<String>()
        while (cur != null && visited.add(cur)) {
            result.add(0, cur)
            cur = byId[cur]?.parentId
        }
        return result
    }

    fun openFolderColumn(folderId: String) {
        val path = buildAncestorPath(folderId, allNotes.value) + folderId
        _uiState.update { it.copy(millerFolderPath = path.distinct()) }
    }

    fun closeMillerColumnFrom(index: Int) {
        _uiState.update { it.copy(millerFolderPath = it.millerFolderPath.take(index)) }
    }

    fun createNoteFromTemplate(template: NoteTemplate = BUILT_IN_TEMPLATES.first(), parentId: String? = null) {
        viewModelScope.launch {
            val created = noteRepo.createFromTemplate(template, parentId)
            inkHistory.clear()
            _activeNote.value = created
            _uiState.update {
                it.copy(
                    selectedNoteId = created.id,
                    currentPageIndex = 0,
                    isSidebarOpen = false,
                    showPhoneNotesList = false,
                    openPopoverId = null,
                    autoFit = true,
                    canUndo = false,
                    canRedo = false
                )
            }
            refitCameraForCurrentPage()
        }
    }

    fun createFolder(title: String, parentId: String? = null) {
        viewModelScope.launch {
            val folder = noteRepo.createFolder(title, parentId)
            openFolderColumn(folder.id)
        }
    }

    fun groupNotesInFolder(draggedId: String, targetId: String, title: String) {
        viewModelScope.launch {
            val folder = noteRepo.groupNotesInNewFolder(draggedId, targetId, title)
            if (folder != null) openFolderColumn(folder.id)
        }
    }

    fun moveToFolder(noteId: String, newParentId: String?) {
        viewModelScope.launch {
            noteRepo.moveToFolder(noteId, newParentId, allNotes.value)
        }
    }

    fun renameNoteOrFolder(id: String, title: String) {
        viewModelScope.launch { noteRepo.renameNote(id, title) }
    }

    fun updateCurrentTitle(newTitle: String) {
        val note = currentNote() ?: return
        persistNoteOptimistically(note.copy(title = newTitle))
    }

    fun togglePin(id: String) {
        viewModelScope.launch { noteRepo.togglePin(id) }
    }

    fun addTag(noteId: String, tag: String) {
        viewModelScope.launch { noteRepo.addTag(noteId, tag) }
    }

    fun removeTag(noteId: String, tag: String) {
        viewModelScope.launch { noteRepo.removeTag(noteId, tag) }
    }

    fun deleteNoteOrFolder(id: String) {
        viewModelScope.launch {
            settingsRepo.recordDeletedNoteId(id)
            noteRepo.deleteNoteOrFolder(id)
            _uiState.update { st ->
                st.copy(millerFolderPath = st.millerFolderPath.filterNot { it == id })
            }
            scheduleAutoSync()
        }
    }

    // ---- Pages ----

    fun selectPage(index: Int) {
        val note = currentNote() ?: return
        val clamped = index.coerceIn(0, note.pageCount() - 1)
        if (clamped == _uiState.value.currentPageIndex) {
            _uiState.update { it.copy(showPagePicker = false) }
            return
        }
        inkHistory.clear()
        _uiState.update {
            it.copy(
                currentPageIndex = clamped,
                showPagePicker = false,
                autoFit = true,
                canUndo = false,
                canRedo = false
            )
        }
        refitCameraForCurrentPage()
    }

    fun addPage() {
        val note = currentNote() ?: return
        val cur = currentPage()
        viewModelScope.launch {
            val newPage = noteRepo.createBlankPage(
                inkBackground = cur?.inkBackground,
                pageLayout = cur?.pageLayout,
                pageColor = cur?.pageColor
            )
            val updated = note.withAddedPage(newPage)
            persistNoteOptimistically(updated)
            inkHistory.clear()
            _uiState.update {
                it.copy(
                    currentPageIndex = updated.pageCount() - 1,
                    showPagePicker = false,
                    autoFit = true,
                    canUndo = false,
                    canRedo = false
                )
            }
            refitCameraForCurrentPage()
        }
    }

    fun deleteCurrentPage() {
        val note = currentNote() ?: return
        if (note.pageCount() <= 1) return
        val idx = _uiState.value.currentPageIndex
        val updated = note.withDeletedPage(idx)
        persistNoteOptimistically(updated)
        inkHistory.clear()
        _uiState.update {
            it.copy(
                currentPageIndex = idx.coerceIn(0, updated.pageCount() - 1),
                showPagePicker = false,
                canUndo = false,
                canRedo = false
            )
        }
    }

    fun toggleCurrentPageBookmark() {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(bookmarked = it.bookmarked != true) })
    }

    fun setInkBackground(bg: InkBackground) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(inkBackground = bg) })
    }

    fun setPageColor(hex: String?) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(pageColor = hex) })
    }

    fun setPageLayout(layout: PageLayout) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(pageLayout = layout) })
        _uiState.update { it.copy(autoFit = true) }
        refitCameraForCurrentPage(overrideLayout = layout)
    }

    // ---- Ink Actions & Undo/Redo ----

    fun commitStroke(stroke: Stroke) {
        markInkActivity()
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        inkHistory.record(page.inkStrokes)
        val updated = note.withUpdatedPage(idx) { it.copy(inkStrokes = it.inkStrokes + stroke) }
        persistNoteOptimistically(updated)
        syncUndoFlags()
    }

    fun commitEraseBatch(before: List<Stroke>, after: List<Stroke>) {
        markInkActivity()
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        inkHistory.record(before)
        val updated = note.withUpdatedPage(idx) { it.copy(inkStrokes = after) }
        persistNoteOptimistically(updated)
        syncUndoFlags()
    }

    fun clearAllInk() {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        if (page.inkStrokes.isEmpty()) return
        inkHistory.record(page.inkStrokes)
        val updated = note.withUpdatedPage(idx) { it.copy(inkStrokes = emptyList()) }
        persistNoteOptimistically(updated)
        syncUndoFlags()
    }

    fun undoInk() {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val prev = inkHistory.undo(page.inkStrokes) ?: return
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(inkStrokes = prev) })
        syncUndoFlags()
    }

    fun redoInk() {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val next = inkHistory.redo(page.inkStrokes) ?: return
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(inkStrokes = next) })
        syncUndoFlags()
    }

    // ---- Tools, Favorites & S-Pen ----

    fun selectTool(tool: PenTool) {
        val st = _uiState.value
        val snapshot = if (st.activeTool != tool && tool != PenTool.SELECT && tool != PenTool.TEXT) {
            ToolSnapshot(st.activeTool, st.penColor, st.penWidth)
        } else st.previousToolSnapshot

        val openPop = if (tool == PenTool.SELECT && st.activeTool == PenTool.SELECT) {
            if (st.openPopoverId == "select") null else "select"
        } else null

        _uiState.update {
            it.copy(
                activeTool = tool,
                lastWritingTool = if (tool.isWritingTool) tool else it.lastWritingTool,
                previousToolSnapshot = snapshot,
                activeTab = when {
                    tool.isDrawingTool || tool == PenTool.SELECT -> RibbonTab.DRAW
                    tool == PenTool.TEXT -> RibbonTab.TYPE
                    else -> it.activeTab
                },
                arrowCreateKind = null,
                editingTextBoxId = if (tool == PenTool.TEXT) it.editingTextBoxId else null,
                selectedStrokeIds = if (tool == PenTool.SELECT) it.selectedStrokeIds else emptySet(),
                selectedObjectIds = if (tool == PenTool.SELECT || tool == PenTool.TEXT) it.selectedObjectIds else emptySet(),
                selectedArrowId = if (tool == PenTool.SELECT) it.selectedArrowId else null,
                activeTableSelection = if (tool == PenTool.SELECT || tool == PenTool.TEXT) it.activeTableSelection else null,
                tableRangeSelectMode = false,
                selectionTransform = null,
                openPopoverId = openPop
            )
        }
    }

    fun setSelectMode(mode: SelectMode) {
        _uiState.update {
            it.copy(activeTool = PenTool.SELECT, selectMode = mode, arrowCreateKind = null, openPopoverId = null)
        }
    }

    fun toggleArrowCreate(kind: ArrowKind?) {
        _uiState.update { cur ->
            val next = if (cur.arrowCreateKind == kind) null else kind
            cur.copy(
                arrowCreateKind = next,
                editingTextBoxId = null,
                selectedStrokeIds = emptySet(),
                selectedObjectIds = emptySet(),
                selectedArrowId = null,
                selectionTransform = null,
                toastMessage = when (next) {
                    ArrowKind.STRAIGHT -> "Drag on the page to draw a straight snapping arrow"
                    ArrowKind.CURVED -> "Drag on the page to draw a curved snapping arrow"
                    null -> cur.toastMessage
                }
            )
        }
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(
                selectedStrokeIds = emptySet(),
                selectedObjectIds = emptySet(),
                selectedArrowId = null,
                editingTextBoxId = null,
                activeTableSelection = null,
                tableRangeSelectMode = false,
                selectionTransform = null,
                arrowCreateKind = null
            )
        }
    }

    fun swapPreviousTool() {
        val st = _uiState.value
        val prev = st.previousToolSnapshot ?: return
        _uiState.update {
            it.copy(
                activeTool = prev.tool,
                penColor = prev.color,
                penWidth = prev.width,
                lastWritingTool = if (prev.tool.isWritingTool) prev.tool else it.lastWritingTool,
                previousToolSnapshot = ToolSnapshot(st.activeTool, st.penColor, st.penWidth)
            )
        }
    }

    fun selectPenColor(hex: String) {
        _uiState.update { it.copy(penColor = hex) }
    }

    fun selectPenWidth(width: Double) {
        _uiState.update { it.copy(penWidth = width.coerceIn(1.0, 24.0)) }
    }

    fun selectEraserWidth(width: Double) {
        _uiState.update { it.copy(eraserWidth = width.coerceIn(8.0, 64.0)) }
    }

    fun selectEraserMode(mode: EraserMode) {
        _uiState.update { it.copy(eraserMode = mode) }
    }

    fun applyFavorite(slot: FavoritePenSlot) {
        val st = _uiState.value
        val targetTool = slot.tool ?: st.lastWritingTool
        _uiState.update {
            it.copy(
                activeTool = targetTool,
                lastWritingTool = if (targetTool.isWritingTool) targetTool else it.lastWritingTool,
                penColor = slot.color,
                penWidth = slot.width ?: it.penWidth,
                previousToolSnapshot = ToolSnapshot(st.activeTool, st.penColor, st.penWidth)
            )
        }
    }

    fun saveFavorite(index: Int, includeToolAndWidth: Boolean) {
        val st = _uiState.value
        val slot = FavoritePenSlot(
            color = st.penColor,
            tool = if (includeToolAndWidth) st.lastWritingTool else null,
            width = if (includeToolAndWidth) st.penWidth else null
        )
        viewModelScope.launch {
            settingsRepo.updateTabletToolbarPrefs { prefs ->
                val list = prefs.favorites.toMutableList()
                while (list.size < 4) list.add(FavoritePenSlot("#1e293b"))
                if (index in 0..3) list[index] = slot
                prefs.copy(favorites = list)
            }
        }
    }

    fun setDockEdge(edge: TabletDockEdge) {
        viewModelScope.launch {
            settingsRepo.updateTabletToolbarPrefs { it.copy(edge = edge) }
        }
    }

    fun setToolbarGlass(glass: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateTabletToolbarPrefs { it.copy(glass = glass) }
        }
    }

    fun onBarrelEraserChanged(active: Boolean) {
        _uiState.update { it.copy(barrelEraserActive = active) }
    }

    fun onBarrelHoverClick() {
        val st = _uiState.value
        if (st.activeTool == PenTool.ERASER) {
            selectTool(st.lastWritingTool)
        } else {
            selectTool(PenTool.ERASER)
        }
    }

    fun openQuickPalette(x: Float, y: Float) {
        _uiState.update {
            it.copy(
                quickPalette = QuickPaletteState(visible = true, anchorX = x, anchorY = y),
                openPopoverId = null
            )
        }
    }

    fun closeQuickPalette() {
        _uiState.update { it.copy(quickPalette = it.quickPalette.copy(visible = false)) }
    }

    // ---- Camera & Viewport ----

    fun onViewportMeasured(width: Int, height: Int) {
        val changed = width != _uiState.value.viewportW || height != _uiState.value.viewportH
        _uiState.update { it.copy(viewportW = width, viewportH = height) }
        if (changed && _uiState.value.autoFit) {
            refitCameraForCurrentPage(width = width, height = height)
        }
    }

    fun onCameraChanged(camera: PageCamera, manual: Boolean) {
        _uiState.update { it.copy(camera = camera, autoFit = !manual) }
    }

    fun zoomBy(factor: Float) {
        val st = _uiState.value
        val layout = currentPage()?.pageLayout ?: PageLayout.PORTRAIT
        val maxZoom = if (layout == PageLayout.CANVAS) 6.0f else 4.0f
        val oldZ = st.camera.zoom
        val newZ = (oldZ * factor).coerceIn(0.25f, maxZoom)
        val cx = st.viewportW * 0.5f
        val cy = st.viewportH * 0.5f
        val pageX = (cx - st.camera.panX) / oldZ
        val pageY = (cy - st.camera.panY) / oldZ
        _uiState.update {
            it.copy(
                camera = PageCamera(
                    zoom = newZ,
                    panX = cx - pageX * newZ,
                    panY = cy - pageY * newZ
                ),
                autoFit = false
            )
        }
    }

    fun resetZoom100() {
        val st = _uiState.value
        val page = currentPage()
        val (pw, _) = AuraStrokeMath.getPageDimensions(page?.pageLayout, page?.inkStrokes ?: emptyList())
        val panX = ((st.viewportW - pw) * 0.5f).coerceAtLeast(24f)
        val panY = 140f
        _uiState.update { it.copy(camera = PageCamera(1f, panX, panY), autoFit = false) }
    }

    fun refitCameraForCurrentPage(
        width: Int = _uiState.value.viewportW,
        height: Int = _uiState.value.viewportH,
        overrideLayout: PageLayout? = null
    ) {
        if (width <= 0 || height <= 0) return
        val page = currentPage()
        val layout = overrideLayout ?: page?.pageLayout ?: PageLayout.PORTRAIT
        val (pw, ph) = AuraStrokeMath.getPageDimensions(layout, page?.inkStrokes ?: emptyList())
        val density = app.resources.displayMetrics.density
        val topReserve = if (layout == PageLayout.CANVAS) 0f else 104f * density
        val bottomReserve = if (layout == PageLayout.CANVAS) 0f else 92f * density
        val sideGutter = 28f * density
        val zoom = if (layout == PageLayout.CANVAS) {
            1.0f
        } else {
            val maxReadable = (1.8f * (density / 2f)).coerceIn(1.0f, 2.2f)
            min(maxReadable, ((width - sideGutter * 2f) / pw).coerceIn(0.25f, maxReadable))
        }
        val panX = if (layout == PageLayout.CANVAS) 0f else (width - pw * zoom) * 0.5f
        val panY = if (layout == PageLayout.CANVAS) 0f else {
            val scaledH = ph * zoom
            if (scaledH + topReserve + bottomReserve < height) {
                topReserve + (height - topReserve - bottomReserve - scaledH) * 0.5f
            } else {
                topReserve
            }
        }
        _uiState.update { it.copy(camera = PageCamera(zoom, panX, panY), autoFit = true) }
    }

    // ---- UI Chrome & Settings ----

    fun selectTab(tab: RibbonTab) = _uiState.update {
        val nextTool = when (tab) {
            RibbonTab.TYPE -> PenTool.TEXT
            RibbonTab.DRAW -> if (it.activeTool == PenTool.TEXT) it.lastWritingTool else it.activeTool
            else -> it.activeTool
        }
        it.copy(
            activeTab = tab,
            activeTool = nextTool,
            arrowCreateKind = if (tab == RibbonTab.INSERT) it.arrowCreateKind else null,
            editingTextBoxId = if (tab == RibbonTab.TYPE) it.editingTextBoxId else null,
            openPopoverId = null
        )
    }
    fun setSidebarOpen(open: Boolean) = _uiState.update { it.copy(isSidebarOpen = open, openPopoverId = null) }
    fun showPhoneNotes(show: Boolean) = _uiState.update { it.copy(showPhoneNotesList = show, openPopoverId = null) }
    fun setFocusMode(enabled: Boolean) = _uiState.update { it.copy(isFocusMode = enabled, openPopoverId = null) }
    fun setShowSettings(show: Boolean) = _uiState.update { it.copy(showSettings = show, openPopoverId = null) }
    fun setShowSyncModal(show: Boolean) = _uiState.update { it.copy(showSyncModal = show, openPopoverId = null, authError = null) }
    fun setShowPagePicker(show: Boolean) = _uiState.update { it.copy(showPagePicker = show, openPopoverId = null) }
    fun togglePopover(id: String) = _uiState.update {
        it.copy(openPopoverId = if (it.openPopoverId == id) null else id)
    }
    fun dismissPopovers() = _uiState.update { it.copy(openPopoverId = null) }
    fun setSearchQuery(q: String) = _uiState.update { it.copy(searchQuery = q) }
    fun setActiveTagFilter(tag: String?) = _uiState.update { it.copy(activeTagFilter = tag) }

    fun showToast(msg: String) = _uiState.update { it.copy(toastMessage = msg) }
    fun clearToast() = _uiState.update { it.copy(toastMessage = null) }

    fun setTheme(mode: AppThemeMode) {
        viewModelScope.launch { settingsRepo.updateAppSettings { it.copy(theme = mode) } }
    }

    fun setMenuOpacity(opacity: Float) {
        viewModelScope.launch { settingsRepo.setMenuOpacity(opacity) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepo.updateAppSettings(transform) }
    }

    fun updateWritingOptions(transform: (WritingOptions) -> WritingOptions) {
        viewModelScope.launch { settingsRepo.updateWritingOptions(transform) }
    }

    // ---- Auth, Bidirectional Sync, Watch Push & Backup ----

    fun markInkActivity() {
        lastInkActivityAtMs = System.currentTimeMillis()
    }

    fun refreshAuthAndStartSync() {
        viewModelScope.launch {
            _uiState.update { it.copy(isOnline = syncEngine.isOnline()) }
            val cfg = authRepo.fetchAuthConfig()
            val session = authRepo.fetchSession()
            _uiState.update { it.copy(authConfig = cfg, authSession = session) }
            restartWatchLoop()
            val settings = settingsRepo.getAppSettingsOnce()
            if (settings.autoSyncEnabled && (session is AuthSession.SignedIn || SyncLogic.isValidVaultKey(settings.syncVaultKey))) {
                syncNow(silent = true)
            }
        }
    }

    fun signInWithEmail(email: String, password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true, authError = null) }
            when (val res = authRepo.signInWithEmail(email, password)) {
                is AuthActionResult.Ok -> {
                    val session = authRepo.fetchSession()
                    _uiState.update { it.copy(isAuthBusy = false, authSession = session, authError = null) }
                    restartWatchLoop()
                    if (session is AuthSession.SignedIn) {
                        showToast("Signed in as ${session.user.displayName}")
                        syncNow(silent = false)
                    }
                }
                is AuthActionResult.Error -> {
                    _uiState.update { it.copy(isAuthBusy = false, authError = res.message) }
                }
            }
        }
    }

    fun signUpWithEmail(name: String, email: String, password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true, authError = null) }
            when (val res = authRepo.signUpWithEmail(name, email, password)) {
                is AuthActionResult.Ok -> {
                    val session = authRepo.fetchSession()
                    _uiState.update { it.copy(isAuthBusy = false, authSession = session, authError = null) }
                    restartWatchLoop()
                    if (session is AuthSession.SignedIn) {
                        showToast("Account created for ${session.user.displayName}")
                        syncNow(silent = false)
                    }
                }
                is AuthActionResult.Error -> {
                    _uiState.update { it.copy(isAuthBusy = false, authError = res.message) }
                }
            }
        }
    }

    fun startGoogleSignIn(onUrlReady: (String) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true, authError = null) }
            val result = authRepo.requestGoogleOAuthUrl()
            _uiState.update { it.copy(isAuthBusy = false) }
            result.onSuccess(onUrlReady).onFailure { err ->
                _uiState.update { it.copy(authError = err.message ?: "Google sign-in unavailable") }
            }
        }
    }

    fun completeNativeAuth(token: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true, authError = null) }
            authRepo.saveNativeBearerToken(token)
            val session = authRepo.fetchSession()
            _uiState.update {
                it.copy(
                    isAuthBusy = false,
                    authSession = session,
                    authError = if (session is AuthSession.SignedIn) null else "Could not verify Google sign-in session."
                )
            }
            restartWatchLoop()
            if (session is AuthSession.SignedIn) {
                showToast("Signed in as ${session.user.displayName}")
                syncNow(silent = false)
            }
        }
    }

    fun changePassword(current: String, next: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true, authError = null) }
            when (val res = authRepo.changePassword(current, next)) {
                is AuthActionResult.Ok -> {
                    _uiState.update { it.copy(isAuthBusy = false) }
                    showToast("Password updated. Other devices were signed out.")
                }
                is AuthActionResult.Error -> {
                    _uiState.update { it.copy(isAuthBusy = false, authError = res.message) }
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthBusy = true, authError = null) }
            authRepo.signOut().onSuccess {
                _uiState.update {
                    it.copy(
                        isAuthBusy = false,
                        authSession = AuthSession.SignedOut,
                        syncError = null
                    )
                }
                restartWatchLoop()
                showToast("Signed out")
            }.onFailure { err ->
                _uiState.update { it.copy(isAuthBusy = false, authError = err.message ?: "Sign out failed") }
            }
        }
    }

    fun createNewVault() {
        val key = SyncLogic.generateRandomVaultKey()
        connectVault(key)
    }

    fun connectVault(rawKey: String) {
        val clean = rawKey.trim()
        if (!SyncLogic.isValidVaultKey(clean)) {
            _uiState.update { it.copy(syncError = "Vault key must be 8–128 letters, numbers, dashes, or underscores.") }
            return
        }
        viewModelScope.launch {
            settingsRepo.updateAppSettings { it.copy(syncVaultKey = clean) }
            restartWatchLoop()
            syncNow(silent = false)
        }
    }

    fun disconnectVault() {
        viewModelScope.launch {
            settingsRepo.updateAppSettings { it.copy(syncVaultKey = "") }
            watchJob?.cancel()
            _uiState.update { it.copy(syncError = null, lastSyncSummary = null) }
            showToast("Disconnected Sync Vault")
        }
    }

    fun syncNow(silent: Boolean = false) {
        viewModelScope.launch {
            val online = syncEngine.isOnline()
            _uiState.update { it.copy(isOnline = online) }
            if (!online) {
                if (!silent) _uiState.update { it.copy(syncError = "Offline — notes are saved locally.") }
                return@launch
            }
            val session = _uiState.value.authSession
            val settings = settingsRepo.getAppSettingsOnce()
            val signedInUser = (session as? AuthSession.SignedIn)?.user
            val vaultKey = settings.syncVaultKey.trim()

            if (signedInUser == null && !SyncLogic.isValidVaultKey(vaultKey)) {
                if (!silent) showToast("Sign in or connect a Sync Vault Key first")
                return@launch
            }

            _uiState.update { it.copy(isSyncing = true, syncError = null) }
            val result = if (signedInUser != null) {
                syncEngine.syncAccountNotes(signedInUser.id)
            } else {
                syncEngine.syncVaultWithCloud(vaultKey)
            }
            result.onSuccess { summary ->
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        syncError = null,
                        lastSyncSummary = summary
                    )
                }
                if (!silent) {
                    showToast("${summary.mode} synced (${summary.pulled} pulled, ${summary.pushed} pushed)")
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        syncError = err.message ?: "Sync failed"
                    )
                }
                if (settings.autoSyncEnabled) {
                    syncEngine.enqueueBackgroundSync()
                }
            }
        }
    }

    private fun scheduleAutoSync() {
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            // 600ms debounce + 1800ms ink-busy deferral so drawing never stutters
            delay(600L)
            while (true) {
                val sinceInk = System.currentTimeMillis() - lastInkActivityAtMs
                if (sinceInk >= 1800L) break
                delay((1800L - sinceInk).coerceAtLeast(150L))
            }
            val settings = settingsRepo.getAppSettingsOnce()
            if (!settings.autoSyncEnabled) return@launch
            val canSync = _uiState.value.authSession is AuthSession.SignedIn ||
                SyncLogic.isValidVaultKey(settings.syncVaultKey)
            if (canSync) {
                syncNow(silent = true)
            }
        }
    }

    private fun restartWatchLoop() {
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            val settings = settingsRepo.getAppSettingsOnce()
            if (!settings.autoSyncEnabled) return@launch
            val userId = (_uiState.value.authSession as? AuthSession.SignedIn)?.user?.id
            val vaultKey = settings.syncVaultKey
            if (userId == null && !SyncLogic.isValidVaultKey(vaultKey)) return@launch

            syncEngine.runWatchLoop(
                signedInUserId = userId,
                vaultKey = vaultKey,
                onRemoteChanged = {
                    // Defer remote pull while user is actively writing ink
                    while (System.currentTimeMillis() - lastInkActivityAtMs < 1800L) {
                        delay(400L)
                    }
                    syncNow(silent = true)
                }
            )
        }
    }

    suspend fun buildBackupJson(): String {
        val notes = noteRepo.getAllNotesOnce()
        val settings = settingsRepo.getAppSettingsOnce()
        return SyncLogic.exportVaultJson(notes, settings)
    }

    suspend fun buildMarkdownExport(): String {
        val notes = noteRepo.getAllNotesOnce()
        return SyncLogic.exportAllNotesMarkdown(notes)
    }

    fun importBackupJson(rawJson: String) {
        viewModelScope.launch {
            runCatching {
                val archive = SyncLogic.parseVaultJson(rawJson)
                val existing = noteRepo.getAllNotesOnce()
                val merged = SyncLogic.mergeNotes(existing, archive.notes)
                noteRepo.upsertAll(merged)
                archive.settings?.let { importedSettings ->
                    settingsRepo.updateAppSettings { cur ->
                        cur.copy(
                            theme = importedSettings.theme,
                            stylusOnly = importedSettings.stylusOnly,
                            defaultPenTool = importedSettings.defaultPenTool,
                            defaultPenColor = importedSettings.defaultPenColor,
                            defaultPenWidth = importedSettings.defaultPenWidth,
                            defaultEraserWidth = importedSettings.defaultEraserWidth,
                            defaultEraserMode = importedSettings.defaultEraserMode,
                            spenHoldEraseMs = importedSettings.spenHoldEraseMs,
                            spenDoublePressOpensMenu = importedSettings.spenDoublePressOpensMenu
                        )
                    }
                }
                showToast("Imported ${archive.notes.size} note(s) from backup")
                scheduleAutoSync()
            }.onFailure { err ->
                showToast("Import failed: ${err.message ?: "invalid JSON"}")
            }
        }
    }

    // ---- Milestone 3: Rich Text Boxes, Pictures, Marquee Selection, Arrows & Z-Order ----

    fun currentObjectsWithMeasuredHeights(page: NotePage?): List<PageObject> {
        if (page == null) return emptyList()
        val parsed = NoteHtmlCodec.parse(page.content)
        val heights = _uiState.value.measuredObjectHeights
        if (heights.isEmpty()) return parsed
        return parsed.map { obj ->
            val h = heights[obj.id]
            if (h != null && h > 16.0) obj.withGeometry(height = h) else obj
        }
    }

    fun reportObjectHeight(id: String, pageHeight: Double) {
        val cur = _uiState.value.measuredObjectHeights[id]
        if (cur != null && kotlin.math.abs(cur - pageHeight) < 2.0) return
        _uiState.update { it.copy(measuredObjectHeights = it.measuredObjectHeights + (id to pageHeight)) }
    }

    private fun updateCurrentPageObjects(transform: (List<PageObject>) -> List<PageObject>) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val cur = currentObjectsWithMeasuredHeights(page)
        val next = transform(cur)
        val html = NoteHtmlCodec.serialize(next)
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(content = html) })
    }

    private fun editorOriginFor(page: NotePage): PagePoint {
        val layout = page.pageLayout ?: PageLayout.PORTRAIT
        val (pw, _) = AuraStrokeMath.getPageDimensions(layout, page.inkStrokes)
        val isTablet = app.resources.configuration.smallestScreenWidthDp >= 600
        return SelectionAndArrowsMath.editorOrigin(layout, pw.toDouble(), isTablet)
    }

    private var lastTapTargetKey: String? = null
    private var lastTapTimeMs: Long = 0L
    private var lastTapScreenX: Float = 0f
    private var lastTapScreenY: Float = 0f
    private var toolBeforeQuickTextEdit: PenTool? = null
    private var tabBeforeQuickTextEdit: RibbonTab? = null

    fun addTextBox(at: PagePoint? = null, restoreToolAfterEdit: Boolean = false) {
        val note = currentNote() ?: return
        val st = _uiState.value
        val idx = st.currentPageIndex
        val page = note.pageAt(idx)
        val (pw, ph) = AuraStrokeMath.getPageDimensions(page.pageLayout ?: PageLayout.PORTRAIT, page.inkStrokes)
        val origin = editorOriginFor(page)
        val boxW = min(320.0, pw.toDouble() - 96.0).coerceAtLeast(180.0)
        val rawX = at?.let { it.x - origin.x } ?: ((pw.toDouble() - origin.x * 2.0 - boxW) * 0.5)
        val rawY = at?.let { it.y - origin.y - 16.0 } ?: (80.0 + (NoteHtmlCodec.parse(page.content).size % 5) * 44.0)
        val x = rawX.coerceIn(0.0, max(0.0, pw.toDouble() - origin.x - boxW))
        val y = rawY.coerceIn(0.0, max(0.0, ph.toDouble() - origin.y - 80.0))
        val newBox = TextBoxObject(
            id = newObjectId(),
            x = x,
            y = y,
            width = boxW,
            height = 56.0,
            innerHtml = ""
        )
        if (restoreToolAfterEdit && st.activeTool.isDrawingTool) {
            toolBeforeQuickTextEdit = st.activeTool
            tabBeforeQuickTextEdit = st.activeTab
        } else {
            toolBeforeQuickTextEdit = null
            tabBeforeQuickTextEdit = null
        }
        updateCurrentPageObjects { it + newBox }
        _uiState.update {
            it.copy(
                activeTab = RibbonTab.TYPE,
                activeTool = PenTool.TEXT,
                selectedObjectIds = setOf(newBox.id),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                activeTableSelection = null,
                tableRangeSelectMode = false,
                editingTextBoxId = newBox.id,
                arrowCreateKind = null
            )
        }
    }

    fun startEditingTextBox(id: String, restoreToolAfterEdit: Boolean = false) {
        val st = _uiState.value
        if (restoreToolAfterEdit && st.activeTool.isDrawingTool) {
            toolBeforeQuickTextEdit = st.activeTool
            tabBeforeQuickTextEdit = st.activeTab
        } else if (!restoreToolAfterEdit) {
            toolBeforeQuickTextEdit = null
            tabBeforeQuickTextEdit = null
        }
        _uiState.update {
            it.copy(
                activeTab = RibbonTab.TYPE,
                activeTool = PenTool.TEXT,
                selectedObjectIds = setOf(id),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                activeTableSelection = null,
                tableRangeSelectMode = false,
                editingTextBoxId = id,
                selectionTransform = null,
                arrowCreateKind = null
            )
        }
    }

    fun updateTextBoxHtml(id: String, innerHtml: String) {
        updateCurrentPageObjects { list ->
            list.map { obj ->
                if (obj is TextBoxObject && obj.id == id) obj.copy(innerHtml = innerHtml) else obj
            }
        }
    }

    fun setActiveTextBoxAlign(align: String) {
        val targetId = _uiState.value.editingTextBoxId
            ?: _uiState.value.selectedObjectIds.singleOrNull()
            ?: return
        updateCurrentPageObjects { list ->
            list.map { obj ->
                if (obj is TextBoxObject && obj.id == targetId) obj.copy(textAlign = align) else obj
            }
        }
    }

    fun finishEditingTextBox() {
        val editingId = _uiState.value.editingTextBoxId ?: return
        val restoreTool = toolBeforeQuickTextEdit
        val restoreTab = tabBeforeQuickTextEdit
        toolBeforeQuickTextEdit = null
        tabBeforeQuickTextEdit = null

        // Clean up empty untouched text boxes
        var removed = false
        val page = currentPage()
        if (page != null) {
            val objs = NoteHtmlCodec.parse(page.content)
            val target = objs.firstOrNull { it.id == editingId } as? TextBoxObject
            if (target != null && NoteHtmlCodec.extractPlainText(target.innerHtml).isBlank()) {
                updateCurrentPageObjects { list -> list.filterNot { it.id == editingId } }
                removed = true
            }
        }
        _uiState.update {
            it.copy(
                editingTextBoxId = null,
                selectedObjectIds = if (removed) it.selectedObjectIds - editingId else it.selectedObjectIds,
                activeTool = restoreTool ?: it.activeTool,
                activeTab = restoreTab ?: it.activeTab
            )
        }
    }

    fun finishTableCellEditing() {
        val sel = _uiState.value.activeTableSelection ?: return
        _uiState.update {
            it.copy(
                selectedObjectIds = setOf(sel.tableId),
                activeTableSelection = null,
                tableRangeSelectMode = false
            )
        }
    }

    fun onStylusDrawStarted(dismissKeyboard: () -> Unit = {}) {
        val st = _uiState.value
        if (st.editingTextBoxId != null) {
            dismissKeyboard()
            finishEditingTextBox()
        }
        if (st.selectedObjectIds.isNotEmpty() ||
            st.selectedStrokeIds.isNotEmpty() ||
            st.selectedArrowId != null ||
            st.activeTableSelection != null
        ) {
            clearSelection()
        }
    }

    fun onStylusSwitchToDraw(dismissKeyboard: () -> Unit = {}) {
        if (_uiState.value.editingTextBoxId != null) {
            dismissKeyboard()
            finishEditingTextBox()
        }
        toolBeforeQuickTextEdit = null
        tabBeforeQuickTextEdit = null
        _uiState.update {
            val targetTool = if (it.lastWritingTool.isWritingTool) it.lastWritingTool else PenTool.FOUNTAIN
            it.copy(
                activeTab = RibbonTab.DRAW,
                activeTool = targetTool,
                selectedObjectIds = emptySet(),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                activeTableSelection = null,
                tableRangeSelectMode = false,
                selectionTransform = null
            )
        }
    }

    fun addPicture(dataUri: String, naturalW: Int, naturalH: Int) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val (pw, _) = AuraStrokeMath.getPageDimensions(page.pageLayout ?: PageLayout.PORTRAIT, page.inkStrokes)
        val targetW = min(360.0, pw.toDouble() * 0.55).coerceAtLeast(160.0)
        val ratio = if (naturalW > 0 && naturalH > 0) naturalH.toDouble() / naturalW.toDouble() else 0.75
        val targetH = targetW * ratio
        val x = ((pw.toDouble() - targetW) * 0.5).coerceAtLeast(32.0)
        val y = (140.0 + (NoteHtmlCodec.parse(page.content).size % 4) * 36.0)
        val pic = PictureObject(
            id = newObjectId(),
            x = x,
            y = y,
            width = targetW,
            height = targetH,
            src = dataUri
        )
        updateCurrentPageObjects { it + pic }
        reportObjectHeight(pic.id, targetH)
        _uiState.update {
            it.copy(
                activeTool = PenTool.SELECT,
                selectedObjectIds = setOf(pic.id),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                editingTextBoxId = null,
                arrowCreateKind = null,
                toastMessage = "Picture added — drag handles to move, resize or rotate"
            )
        }
    }

    fun selectObject(id: String) {
        _uiState.update {
            it.copy(
                selectedObjectIds = setOf(id),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                editingTextBoxId = null,
                activeTableSelection = null,
                tableRangeSelectMode = false,
                selectionTransform = null,
                arrowCreateKind = null
            )
        }
    }

    private fun hitTestObject(
        objs: List<PageObject>,
        origin: PagePoint,
        ranks: Map<String, Int>,
        point: PagePoint,
        slop: Double
    ): PageObject? {
        val sorted = objs.sortedBy { obj ->
            SelectionAndArrowsMath.objectRank(obj.id, (obj as? PictureObject)?.layer, ranks)
        }
        return sorted.lastOrNull { obj ->
            val ox = origin.x + obj.x
            val oy = origin.y + obj.y
            val dx = point.x - ox
            val dy = point.y - oy
            val rad = Math.toRadians(-obj.rotationDeg)
            val c = kotlin.math.cos(rad)
            val s = kotlin.math.sin(rad)
            val lx = dx * c - dy * s
            val ly = dx * s + dy * c
            val w = obj.width * obj.scale
            val h = obj.height * obj.scale
            lx >= -slop && lx <= w + slop && ly >= -slop && ly <= h + slop
        }
    }

    private fun tableCellAtPoint(table: NoteTableObject, origin: PagePoint, point: PagePoint): CellCoord {
        val ox = origin.x + table.x
        val oy = origin.y + table.y
        val dx = point.x - ox
        val dy = point.y - oy
        val rad = Math.toRadians(-table.rotationDeg)
        val c = kotlin.math.cos(rad)
        val s = kotlin.math.sin(rad)
        val lx = (dx * c - dy * s) / table.scale.coerceAtLeast(0.1)
        val ly = (dx * s + dy * c) / table.scale.coerceAtLeast(0.1)
        var accX = 0.0
        var col = table.colCount - 1
        for (i in table.colWidths.indices) {
            accX += table.colWidths[i]
            if (lx <= accX) {
                col = i
                break
            }
        }
        var accY = 0.0
        var row = table.rowCount - 1
        for (i in table.rowHeights.indices) {
            accY += table.rowHeights[i]
            if (ly <= accY) {
                row = i
                break
            }
        }
        return CellCoord(row.coerceIn(0, (table.rowCount - 1).coerceAtLeast(0)), col.coerceIn(0, (table.colCount - 1).coerceAtLeast(0)))
    }

    /**
     * Web-parity unified finger tap / double-tap handler (active in Draw mode when `stylusOnly == true`,
     * and in Type mode):
     * - Single tap on TextBox / Picture / Table / Arrow / Ink -> selects the element (without leaving Draw mode).
     * - Double tap on TextBox -> begins typing inside it.
     * - Double tap on Table -> begins cell editing at the tapped cell.
     * - Single tap on blank paper -> finishes editing / clears selection.
     * - Double tap on blank paper -> creates a new TextBox at the tapped point and begins typing!
     */
    fun onPageFingerTap(
        point: PagePoint,
        screenX: Float,
        screenY: Float,
        dismissKeyboard: () -> Unit = {}
    ) {
        val page = currentPage() ?: return
        val st = _uiState.value
        val objs = currentObjectsWithMeasuredHeights(page)
        val origin = editorOriginFor(page)
        val ranks = SelectionAndArrowsMath.layerRanks(page.layerOrder)
        val zoom = st.camera.zoom.toDouble().coerceAtLeast(0.25)
        val objSlop = (8.0 / zoom).coerceIn(4.0, 20.0)
        val inkTol = (14.0 / zoom).coerceIn(10.0, 28.0)

        val now = System.currentTimeMillis()
        fun isDoubleTapFor(key: String): Boolean {
            return lastTapTargetKey == key &&
                (now - lastTapTimeMs) <= 420L &&
                kotlin.math.hypot((screenX - lastTapScreenX).toDouble(), (screenY - lastTapScreenY).toDouble()) <= 120.0
        }
        fun recordTap(key: String?) {
            lastTapTargetKey = key
            lastTapTimeMs = now
            lastTapScreenX = screenX
            lastTapScreenY = screenY
        }

        val hitObj = hitTestObject(objs, origin, ranks, point, objSlop)

        // If actively editing a text box, tapping outside finishes editing first
        if (st.editingTextBoxId != null) {
            if (hitObj?.id == st.editingTextBoxId) return
            dismissKeyboard()
            finishEditingTextBox()
            if (hitObj == null) {
                clearSelection()
                recordTap("__blank__")
                return
            }
        }

        // If actively editing a table, tapping outside exits cell editing
        if (st.activeTableSelection != null && hitObj?.id != st.activeTableSelection.tableId) {
            _uiState.update { it.copy(activeTableSelection = null, tableRangeSelectMode = false) }
        }

        val targets = objs.map {
            ArrowTarget(it.id, PageBounds(origin.x + it.x, origin.y + it.y, it.width * it.scale, it.height * it.scale))
        }
        val hitArrow = SelectionAndArrowsMath.hitTestArrow(page.arrows.orEmpty(), targets, point, tolerance = inkTol)
        if (hitArrow != null) {
            recordTap(null)
            _uiState.update {
                it.copy(
                    selectedArrowId = hitArrow.id,
                    selectedStrokeIds = emptySet(),
                    selectedObjectIds = emptySet(),
                    editingTextBoxId = null,
                    activeTableSelection = null,
                    tableRangeSelectMode = false,
                    selectionTransform = null
                )
            }
            return
        }

        if (hitObj != null) {
            val tapKey = "obj:${hitObj.id}"
            when (hitObj) {
                is TextBoxObject -> {
                    if (isDoubleTapFor(tapKey)) {
                        recordTap(null)
                        startEditingTextBox(hitObj.id, restoreToolAfterEdit = _uiState.value.activeTool.isDrawingTool)
                    } else {
                        recordTap(tapKey)
                        selectObject(hitObj.id)
                    }
                }
                is NoteTableObject -> {
                    if (isDoubleTapFor(tapKey)) {
                        recordTap(null)
                        val cell = tableCellAtPoint(hitObj, origin, point)
                        selectTableCell(hitObj.id, cell.row, cell.col)
                    } else {
                        recordTap(tapKey)
                        selectObject(hitObj.id)
                    }
                }
                else -> {
                    recordTap(null)
                    selectObject(hitObj.id)
                }
            }
            return
        }

        val sortedStrokes = page.inkStrokes.sortedByDescending { SelectionAndArrowsMath.inkRank(it, ranks) }
        val hitStroke = SelectionAndArrowsMath.hitTestStroke(sortedStrokes, point, tolerance = inkTol)
        if (hitStroke != null) {
            recordTap(null)
            val expanded = SelectionAndArrowsMath.expandStrokeGroups(page.inkStrokes, setOf(hitStroke.id))
            _uiState.update {
                it.copy(
                    selectedStrokeIds = expanded,
                    selectedObjectIds = emptySet(),
                    selectedArrowId = null,
                    editingTextBoxId = null,
                    activeTableSelection = null,
                    tableRangeSelectMode = false,
                    selectionTransform = null
                )
            }
            return
        }

        // Blank paper: double-tap creates a new TextBox and begins typing!
        if (isDoubleTapFor("__blank__")) {
            recordTap(null)
            addTextBox(point, restoreToolAfterEdit = _uiState.value.activeTool.isDrawingTool)
            return
        }

        clearSelection()
        recordTap("__blank__")
    }

    fun onMarqueeFinished(marquee: MarqueeGeometry) {
        val page = currentPage() ?: return
        val objs = currentObjectsWithMeasuredHeights(page)
        val origin = editorOriginFor(page)
        val hitStrokes = SelectionAndArrowsMath.selectStrokeIds(page.inkStrokes, marquee)
        val hitObjects = objs.filter { obj ->
            val b = PageBounds(origin.x + obj.x, origin.y + obj.y, obj.width * obj.scale, obj.height * obj.scale)
            SelectionAndArrowsMath.marqueeSelectsBox(marquee, b)
        }.map { it.id }.toSet()

        _uiState.update {
            it.copy(
                selectedStrokeIds = hitStrokes,
                selectedObjectIds = hitObjects,
                selectedArrowId = null,
                editingTextBoxId = null,
                activeTableSelection = null,
                tableRangeSelectMode = false,
                selectionTransform = null
            )
        }
    }

    fun onTapSelect(point: PagePoint) {
        val page = currentPage() ?: return
        val st = _uiState.value
        val objs = currentObjectsWithMeasuredHeights(page)
        val origin = editorOriginFor(page)
        val ranks = SelectionAndArrowsMath.layerRanks(page.layerOrder)
        val zoom = st.camera.zoom.toDouble().coerceAtLeast(0.25)
        val objSlop = (8.0 / zoom).coerceIn(4.0, 20.0)
        val inkTol = (14.0 / zoom).coerceIn(10.0, 28.0)
        val targets = objs.map {
            ArrowTarget(it.id, PageBounds(origin.x + it.x, origin.y + it.y, it.width * it.scale, it.height * it.scale))
        }

        val hitArrow = SelectionAndArrowsMath.hitTestArrow(page.arrows.orEmpty(), targets, point, tolerance = inkTol)
        if (hitArrow != null) {
            _uiState.update {
                it.copy(
                    selectedArrowId = hitArrow.id,
                    selectedStrokeIds = emptySet(),
                    selectedObjectIds = emptySet(),
                    editingTextBoxId = null,
                    activeTableSelection = null,
                    tableRangeSelectMode = false,
                    selectionTransform = null
                )
            }
            return
        }

        val hitObj = hitTestObject(objs, origin, ranks, point, objSlop)
        val sortedStrokes = page.inkStrokes.sortedByDescending { SelectionAndArrowsMath.inkRank(it, ranks) }
        val hitStroke = SelectionAndArrowsMath.hitTestStroke(sortedStrokes, point, tolerance = inkTol)

        // In Select mode, if both an ink stroke and an object sit under the tap, pick whichever is visually on top
        val objRank = hitObj?.let { SelectionAndArrowsMath.objectRank(it.id, (it as? PictureObject)?.layer, ranks) }
        val strokeRank = hitStroke?.let { SelectionAndArrowsMath.inkRank(it, ranks) }

        if (hitStroke != null && (hitObj == null || (strokeRank != null && objRank != null && strokeRank > objRank))) {
            val expanded = SelectionAndArrowsMath.expandStrokeGroups(page.inkStrokes, setOf(hitStroke.id))
            _uiState.update {
                it.copy(
                    selectedStrokeIds = expanded,
                    selectedObjectIds = emptySet(),
                    selectedArrowId = null,
                    editingTextBoxId = null,
                    activeTableSelection = null,
                    tableRangeSelectMode = false,
                    selectionTransform = null
                )
            }
            return
        }

        if (hitObj != null) {
            selectObject(hitObj.id)
            return
        }

        clearSelection()
    }

    fun previewSelectionTransform(xform: InkTransform?) {
        _uiState.update { it.copy(selectionTransform = xform) }
    }

    fun commitSelectionTransform(xform: InkTransform) {
        _uiState.update { it.copy(selectionTransform = null) }
        if (xform.isIdentity) return
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val selStrokes = _uiState.value.selectedStrokeIds
        val selObjects = _uiState.value.selectedObjectIds

        var updatedStrokes = page.inkStrokes
        if (selStrokes.isNotEmpty()) {
            inkHistory.record(page.inkStrokes)
            updatedStrokes = page.inkStrokes.map { s ->
                if (s.id in selStrokes) SelectionAndArrowsMath.transformStroke(s, xform) else s
            }
        }

        var updatedHtml = page.content
        if (selObjects.isNotEmpty()) {
            val objs = currentObjectsWithMeasuredHeights(page)
            val origin = editorOriginFor(page)
            val transformedObjs = objs.map { obj ->
                if (obj.id !in selObjects) obj
                else {
                    // Objects use `transform-origin: top left` (0, 0) matching Web CSS
                    val newTopLeft = SelectionAndArrowsMath.transformPoint(
                        PagePoint(origin.x + obj.x, origin.y + obj.y),
                        xform
                    )
                    val nextX = newTopLeft.x - origin.x
                    val nextY = newTopLeft.y - origin.y
                    when (obj) {
                        is PictureObject -> {
                            val newW = (obj.width * xform.scale).coerceIn(40.0, 8192.0)
                            val newH = (obj.height * xform.scale).coerceAtLeast(32.0)
                            reportObjectHeight(obj.id, newH)
                            obj.withGeometry(
                                x = nextX,
                                y = nextY,
                                width = newW,
                                height = newH,
                                rotationDeg = obj.rotationDeg + Math.toDegrees(xform.rotationRad)
                            )
                        }
                        else -> {
                            val nextScale = (obj.scale * xform.scale).coerceIn(0.25, 6.0)
                            obj.withGeometry(
                                x = nextX,
                                y = nextY,
                                scale = nextScale,
                                rotationDeg = obj.rotationDeg + Math.toDegrees(xform.rotationRad)
                            )
                        }
                    }
                }
            }
            updatedHtml = NoteHtmlCodec.serialize(transformedObjs)
        }

        persistNoteOptimistically(
            note.withUpdatedPage(idx) { it.copy(inkStrokes = updatedStrokes, content = updatedHtml) }
        )
        syncUndoFlags()
    }

    fun resizeTextBoxWidth(id: String, newWidth: Double) {
        updateCurrentPageObjects { list ->
            list.map { obj ->
                if (obj is TextBoxObject && obj.id == id) obj.withGeometry(width = newWidth) else obj
            }
        }
    }

    fun rotatePicture90(id: String) {
        updateCurrentPageObjects { list ->
            list.map { obj ->
                if (obj is PictureObject && obj.id == id) {
                    obj.withGeometry(rotationDeg = obj.rotationDeg + 90.0)
                } else obj
            }
        }
    }

    fun addArrow(arrow: NoteArrow) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        persistNoteOptimistically(
            note.withUpdatedPage(idx) { it.copy(arrows = (it.arrows ?: emptyList()) + arrow) }
        )
        _uiState.update {
            it.copy(
                arrowCreateKind = null,
                activeTool = PenTool.SELECT,
                selectedArrowId = arrow.id,
                selectedStrokeIds = emptySet(),
                selectedObjectIds = emptySet()
            )
        }
    }

    fun updateArrow(arrow: NoteArrow) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        persistNoteOptimistically(
            note.withUpdatedPage(idx) { page ->
                page.copy(arrows = (page.arrows ?: emptyList()).map { if (it.id == arrow.id) arrow else it })
            }
        )
    }

    private fun boundsIntersect(a: PageBounds, b: PageBounds): Boolean {
        return a.x <= b.right && a.right >= b.x && a.y <= b.bottom && a.bottom >= b.y
    }

    fun stepSelectionLayer(direction: String) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val objs = currentObjectsWithMeasuredHeights(page)
        val origin = editorOriginFor(page)
        val st = _uiState.value
        val ranks = SelectionAndArrowsMath.layerRanks(page.layerOrder)
        val targets = objs.map {
            ArrowTarget(it.id, PageBounds(origin.x + it.x, origin.y + it.y, it.width * it.scale, it.height * it.scale))
        }

        data class BoundedLayer(val item: LayerItem, val bounds: PageBounds?)

        val bounded = mutableListOf<BoundedLayer>()
        for (obj in objs) {
            val pLayer = (obj as? PictureObject)?.layer
            val b = PageBounds(origin.x + obj.x, origin.y + obj.y, obj.width * obj.scale, obj.height * obj.scale)
            bounded += BoundedLayer(
                item = LayerItem(
                    keys = listOf("object:${obj.id}"),
                    selected = obj.id in st.selectedObjectIds,
                    rank = SelectionAndArrowsMath.objectRank(obj.id, pLayer, ranks)
                ),
                bounds = b
            )
        }
        // Group strokes by groupId (or individual id) so grouped strokes step together
        val strokeGroups = page.inkStrokes.groupBy { it.groupId ?: it.id }
        for ((_, groupStrokes) in strokeGroups) {
            val keys = groupStrokes.map { "ink:${it.id}" }
            val anySelected = groupStrokes.any { it.id in st.selectedStrokeIds }
            val rank = groupStrokes.minOf { SelectionAndArrowsMath.inkRank(it, ranks) }
            bounded += BoundedLayer(
                item = LayerItem(keys = keys, selected = anySelected, rank = rank),
                bounds = SelectionAndArrowsMath.getStrokesBounds(groupStrokes)
            )
        }
        for (arrow in page.arrows.orEmpty()) {
            val g = SelectionAndArrowsMath.arrowGeometry(arrow, targets)
            val ab = PageBounds(
                x = minOf(g.start.x, g.end.x, g.control.x) - 8.0,
                y = minOf(g.start.y, g.end.y, g.control.y) - 8.0,
                width = (maxOf(g.start.x, g.end.x, g.control.x) - minOf(g.start.x, g.end.x, g.control.x)) + 16.0,
                height = (maxOf(g.start.y, g.end.y, g.control.y) - minOf(g.start.y, g.end.y, g.control.y)) + 16.0
            )
            bounded += BoundedLayer(
                item = LayerItem(
                    keys = listOf("arrow:${arrow.id}"),
                    selected = arrow.id == st.selectedArrowId,
                    rank = SelectionAndArrowsMath.arrowRank(arrow.id, ranks)
                ),
                bounds = ab
            )
        }

        // Compute union bounds of selected items so a single Front/Back tap skips past
        // non-overlapping strokes elsewhere on the page until it visibly crosses an overlapping item.
        var selectedBounds: PageBounds? = null
        for (b in bounded) {
            if (b.item.selected && b.bounds != null) {
                selectedBounds = if (selectedBounds == null) b.bounds else SelectionAndArrowsMath.unionBounds(selectedBounds, b.bounds)
            }
        }
        val keyToBounds = HashMap<String, PageBounds>()
        for (b in bounded) {
            val box = b.bounds ?: continue
            for (k in b.item.keys) keyToBounds[k] = box
        }

        val stack = bounded.sortedBy { it.item.rank }.map { it.item }.toMutableList()
        val hasOverlappingNeighbor = selectedBounds != null && stack.any { item ->
            !item.selected && item.keys.any { k -> keyToBounds[k]?.let { boundsIntersect(selectedBounds, it) } == true }
        }

        var nextOrder: List<String>? = null
        val maxSteps = if (hasOverlappingNeighbor) stack.size else 1
        var crossedOverlap = false
        for (pass in 0 until maxSteps) {
            val step = if (direction == "front") 1 else -1
            var moved = false
            var i = if (step == 1) stack.size - 2 else 1
            while (i >= 0 && i < stack.size) {
                if (stack[i].selected && !stack[i + step].selected) {
                    val crossed = stack[i + step]
                    stack[i + step] = stack[i]
                    stack[i] = crossed
                    moved = true
                    if (selectedBounds != null && crossed.keys.any { k ->
                            keyToBounds[k]?.let { boundsIntersect(selectedBounds, it) } == true
                        }
                    ) {
                        crossedOverlap = true
                    }
                }
                i -= step
            }
            if (!moved) break
            nextOrder = stack.flatMap { it.keys }
            if (crossedOverlap || !hasOverlappingNeighbor) break
        }

        if (nextOrder != null) {
            persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(layerOrder = nextOrder) })
            showToast(if (direction == "front") "Brought forward" else "Sent backward")
        } else {
            showToast(if (direction == "front") "Already in front" else "Already at back")
        }
    }

    fun toggleGroupSelectedStrokes() {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val sel = _uiState.value.selectedStrokeIds
        if (sel.size < 2) return
        val selectedList = page.inkStrokes.filter { it.id in sel }
        val distinctGroups = selectedList.map { it.groupId }.distinct()
        val ungrouping = distinctGroups.size == 1 && distinctGroups.first() != null
        val newGroupId = if (ungrouping) null else "grp-${System.currentTimeMillis()}"
        inkHistory.record(page.inkStrokes)
        val updated = page.inkStrokes.map { s ->
            if (s.id in sel) s.copy(groupId = newGroupId) else s
        }
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(inkStrokes = updated) })
        syncUndoFlags()
        showToast(if (ungrouping) "Strokes ungrouped" else "Grouped ${sel.size} strokes")
    }

    fun recolorSelectedStrokes(colorHex: String) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val sel = _uiState.value.selectedStrokeIds
        if (sel.isEmpty()) return
        inkHistory.record(page.inkStrokes)
        val updated = page.inkStrokes.map { s -> if (s.id in sel) s.copy(color = colorHex) else s }
        persistNoteOptimistically(note.withUpdatedPage(idx) { it.copy(inkStrokes = updated) })
        syncUndoFlags()
    }

    fun deleteSelection() {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val st = _uiState.value

        var updatedStrokes = page.inkStrokes
        if (st.selectedStrokeIds.isNotEmpty()) {
            inkHistory.record(page.inkStrokes)
            updatedStrokes = page.inkStrokes.filterNot { it.id in st.selectedStrokeIds }
        }
        var updatedHtml = page.content
        if (st.selectedObjectIds.isNotEmpty()) {
            val objs = currentObjectsWithMeasuredHeights(page)
            updatedHtml = NoteHtmlCodec.serialize(objs.filterNot { it.id in st.selectedObjectIds })
        }
        val updatedArrows = if (st.selectedArrowId != null) {
            page.arrows?.filterNot { it.id == st.selectedArrowId }
        } else {
            page.arrows
        }
        persistNoteOptimistically(
            note.withUpdatedPage(idx) {
                it.copy(
                    inkStrokes = updatedStrokes,
                    content = updatedHtml,
                    arrows = updatedArrows
                )
            }
        )
        clearSelection()
        syncUndoFlags()
    }

    // ---- Milestone 4: Native Spreadsheet Tables & Formulas ----

    fun insertTable(rows: Int = 3, cols: Int = 3) {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val (pw, _) = AuraStrokeMath.getPageDimensions(page.pageLayout ?: PageLayout.PORTRAIT, page.inkStrokes)
        val tableW = cols * NoteTableEngine.DEFAULT_COL_WIDTH
        val x = ((pw.toDouble() - tableW) * 0.5).coerceAtLeast(32.0)
        val y = 160.0 + (NoteHtmlCodec.parse(page.content).size % 4) * 32.0
        val table = NoteTableEngine.createTable(rows = rows, cols = cols, x = x, y = y)
        updateCurrentPageObjects { it + table }
        _uiState.update {
            it.copy(
                activeTab = RibbonTab.DRAW,
                activeTool = PenTool.SELECT,
                selectedObjectIds = setOf(table.id),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                editingTextBoxId = null,
                arrowCreateKind = null,
                activeTableSelection = TableCellSelection(table.id, CellCoord(0, 0)),
                tableRangeSelectMode = false
            )
        }
    }

    fun selectTableCell(tableId: String, row: Int, col: Int) {
        val st = _uiState.value
        val cur = st.activeTableSelection
        val nextSel = if (st.tableRangeSelectMode && cur != null && cur.tableId == tableId) {
            cur.copy(focus = CellCoord(row, col))
        } else {
            TableCellSelection(tableId, CellCoord(row, col))
        }
        _uiState.update {
            it.copy(
                selectedObjectIds = setOf(tableId),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                editingTextBoxId = null,
                activeTableSelection = nextSel
            )
        }
    }

    fun toggleTableRangeSelect() {
        _uiState.update { it.copy(tableRangeSelectMode = !it.tableRangeSelectMode) }
    }

    private fun mutateActiveTable(transform: (NoteTableObject, TableCellSelection) -> Pair<NoteTableObject, String?>) {
        val sel = _uiState.value.activeTableSelection ?: return
        var errorMsg: String? = null
        var nextTableRef: NoteTableObject? = null
        updateCurrentPageObjects { list ->
            list.map { obj ->
                if (obj is NoteTableObject && obj.id == sel.tableId) {
                    val (updated, err) = transform(obj, sel)
                    errorMsg = err
                    nextTableRef = updated
                    updated
                } else obj
            }
        }
        errorMsg?.let { showToast(it) }
        nextTableRef?.let { t ->
            val clampedAnchor = CellCoord(
                sel.anchor.row.coerceIn(0, t.rowCount - 1),
                sel.anchor.col.coerceIn(0, t.colCount - 1)
            )
            val clampedFocus = CellCoord(
                sel.focus.row.coerceIn(0, t.rowCount - 1),
                sel.focus.col.coerceIn(0, t.colCount - 1)
            )
            _uiState.update { it.copy(activeTableSelection = sel.copy(anchor = clampedAnchor, focus = clampedFocus)) }
        }
    }

    fun commitTableCellInput(tableId: String, row: Int, col: Int, rawInput: String) {
        updateCurrentPageObjects { list ->
            list.map { obj ->
                if (obj is NoteTableObject && obj.id == tableId) {
                    NoteTableEngine.updateCellInput(obj, row, col, rawInput)
                } else obj
            }
        }
    }

    fun addTableRow() = mutateActiveTable { t, sel -> NoteTableEngine.addRow(t, sel.bottom) to null }
    fun removeTableRow() = mutateActiveTable { t, sel -> NoteTableEngine.removeRow(t, sel.anchor.row) to null }
    fun addTableCol() = mutateActiveTable { t, sel -> NoteTableEngine.addColumn(t, sel.right) to null }
    fun removeTableCol() = mutateActiveTable { t, sel -> NoteTableEngine.removeColumn(t, sel.anchor.col) to null }

    fun mergeSelectedTableCells() = mutateActiveTable { t, sel ->
        val (merged, err) = NoteTableEngine.mergeRange(t, sel)
        if (err == null) {
            _uiState.update {
                it.copy(
                    activeTableSelection = TableCellSelection(t.id, CellCoord(sel.top, sel.left)),
                    tableRangeSelectMode = false
                )
            }
        }
        merged to err
    }

    fun unmergeSelectedTableCell() = mutateActiveTable { t, sel ->
        NoteTableEngine.unmergeCell(t, sel.anchor.row, sel.anchor.col) to null
    }

    fun toggleTableSelectionBold() = mutateActiveTable { t, sel ->
        val anchorBold = t.grid.getOrNull(sel.anchor.row)?.getOrNull(sel.anchor.col)?.style?.bold == true
        NoteTableEngine.updateSelectionStyle(t, sel) { it.copy(bold = !anchorBold) } to null
    }

    fun setTableSelectionFill(hex: String?) = mutateActiveTable { t, sel ->
        NoteTableEngine.updateSelectionStyle(t, sel) { it.copy(bgColor = hex) } to null
    }

    fun moveSelectedTableCells(dy: Int, dx: Int) {
        val sel = _uiState.value.activeTableSelection ?: return
        var movedOk = false
        mutateActiveTable { t, s ->
            val next = NoteTableEngine.moveCells(t, s, dy, dx)
            if (next != null) {
                movedOk = true
                next to null
            } else {
                t to "Cannot move cells outside table or onto a merged cell"
            }
        }
        if (movedOk) {
            _uiState.update {
                it.copy(
                    activeTableSelection = sel.copy(
                        anchor = CellCoord(sel.anchor.row + dy, sel.anchor.col + dx),
                        focus = CellCoord(sel.focus.row + dy, sel.focus.col + dx)
                    )
                )
            }
        }
    }

    fun pasteTsvTextAsTable(tsvText: String) {
        val table = NoteTableEngine.parseTsvToTable(tsvText)
        if (table == null) {
            showToast("Clipboard does not contain tab-separated spreadsheet rows")
            return
        }
        updateCurrentPageObjects { it + table }
        _uiState.update {
            it.copy(
                activeTool = PenTool.SELECT,
                selectedObjectIds = setOf(table.id),
                activeTableSelection = TableCellSelection(table.id, CellCoord(0, 0)),
                tableRangeSelectMode = false,
                toastMessage = "Pasted ${table.rowCount}×${table.colCount} table from clipboard"
            )
        }
    }

    fun deleteActiveTable() {
        val tableId = _uiState.value.activeTableSelection?.tableId ?: return
        updateCurrentPageObjects { list -> list.filterNot { it.id == tableId } }
        clearSelection()
    }

    // ---- Milestone 5: PDF Import, ML Kit Digital Ink OCR, Smart Folders, Backlinks & Summary ----

    fun setShowNoteTools(show: Boolean) {
        _uiState.update { it.copy(showNoteTools = show, toolsError = null, openPopoverId = null) }
    }

    fun setSmartFolder(folder: SmartFolder) {
        _uiState.update { it.copy(activeSmartFolder = folder) }
    }

    fun setGeminiApiKey(key: String) {
        viewModelScope.launch { settingsRepo.setGeminiApiKey(key) }
    }

    fun importPdfPages(importedPages: List<NotePage>) {
        if (importedPages.isEmpty()) return
        val note = currentNote() ?: return
        val existingPages = note.allPages()
        val firstIsBlank = existingPages.size == 1 &&
            existingPages[0].inkStrokes.isEmpty() &&
            existingPages[0].content.isBlank() &&
            existingPages[0].pdfImage.isNullOrBlank()

        val combined = if (firstIsBlank) importedPages else existingPages + importedPages
        val first = combined.first()
        val rest = if (combined.size > 1) combined.drop(1) else null
        val updated = note.copy(
            firstPageId = first.id,
            content = first.content,
            inkStrokes = first.inkStrokes,
            inkPreviewUrl = first.inkPreviewUrl,
            inkBackground = first.inkBackground,
            pageColor = first.pageColor,
            pageLayout = first.pageLayout,
            textLayout = first.textLayout,
            layerOrder = first.layerOrder,
            arrows = first.arrows,
            pdfImage = first.pdfImage,
            pdfText = first.pdfText,
            bookmarked = first.bookmarked,
            recognizedText = first.recognizedText,
            extraPages = rest
        )
        persistNoteOptimistically(updated)
        val jumpIdx = if (firstIsBlank) 0 else existingPages.size
        selectPage(jumpIdx)
        showToast("Imported ${importedPages.size} PDF page${if (importedPages.size == 1) "" else "s"}")
    }

    fun runHandwritingOcr(languageTag: String = "en-US") {
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        viewModelScope.launch {
            _uiState.update { it.copy(isOcrBusy = true, toolsError = null) }
            DigitalInkOcrEngine.recognizeStrokes(page.inkStrokes, languageTag)
                .onSuccess { text ->
                    persistNoteOptimistically(
                        note.withUpdatedPage(idx) { it.copy(recognizedText = text) }
                    )
                    _uiState.update { it.copy(isOcrBusy = false, toolsError = null) }
                    showToast("Recognized handwriting (${text.length} chars)")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isOcrBusy = false,
                            toolsError = err.message ?: "Handwriting recognition failed"
                        )
                    }
                }
        }
    }

    fun insertTextIntoNewBox(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val note = currentNote() ?: return
        val idx = _uiState.value.currentPageIndex
        val page = note.pageAt(idx)
        val (pw, _) = AuraStrokeMath.getPageDimensions(page.pageLayout ?: PageLayout.PORTRAIT, page.inkStrokes)
        val boxW = min(460.0, pw.toDouble() - 96.0).coerceAtLeast(220.0)
        val escaped = clean
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\n", "<br>")
        val box = TextBoxObject(
            id = newObjectId(),
            x = ((pw.toDouble() - boxW) * 0.5).coerceAtLeast(32.0),
            y = 120.0 + (NoteHtmlCodec.parse(page.content).size % 4) * 36.0,
            width = boxW,
            innerHtml = escaped
        )
        updateCurrentPageObjects { it + box }
        _uiState.update {
            it.copy(
                activeTool = PenTool.SELECT,
                selectedObjectIds = setOf(box.id),
                selectedStrokeIds = emptySet(),
                selectedArrowId = null,
                editingTextBoxId = null
            )
        }
    }

    fun runLocalHighlights() {
        val note = currentNote() ?: return
        val full = NoteToolsEngine.extractNoteFullText(note)
        if (full.isBlank()) {
            _uiState.update { it.copy(toolsError = "Add typed text or run Handwriting OCR before summarizing.") }
            return
        }
        val summary = NoteToolsEngine.extractHighlights(full)
        _uiState.update { it.copy(summaryOutput = summary, toolsError = null) }
    }

    fun runGeminiSummary() {
        val note = currentNote() ?: return
        val full = NoteToolsEngine.extractNoteFullText(note)
        if (full.isBlank()) {
            _uiState.update { it.copy(toolsError = "Add typed text or run Handwriting OCR before summarizing.") }
            return
        }
        val key = geminiApiKey.value
        viewModelScope.launch {
            _uiState.update { it.copy(isSummaryBusy = true, toolsError = null) }
            NoteToolsEngine.generateGeminiSummary(full, key, app.networkClient.httpClient)
                .onSuccess { text ->
                    _uiState.update { it.copy(isSummaryBusy = false, summaryOutput = text, toolsError = null) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSummaryBusy = false,
                            toolsError = err.message ?: "Gemini summary failed"
                        )
                    }
                }
        }
    }

    fun toggleNoteLink(targetNoteId: String) {
        val note = currentNote() ?: return
        if (targetNoteId == note.id) return
        val cur = note.linkedNoteIds.orEmpty()
        val next = if (targetNoteId in cur) cur - targetNoteId else cur + targetNoteId
        persistNoteOptimistically(note.copy(linkedNoteIds = next.ifEmpty { null }))
    }

    private fun persistNoteOptimistically(updated: Note) {
        val prevTime = _optimisticNotes.value[updated.id]?.updatedAt ?: updated.updatedAt
        val monotonic = updated.copy(updatedAt = max(System.currentTimeMillis(), prevTime + 1L))
        // Publish synchronously to optimistic map, activeNote, and lightweight _allNotes
        _optimisticNotes.update { it + (monotonic.id to monotonic) }
        if (_uiState.value.selectedNoteId == monotonic.id) {
            _activeNote.value = monotonic
        }
        val summary = NotePayloadStore.toLightweightSummary(monotonic)
        _allNotes.update { list ->
            list.map { if (it.id == monotonic.id) summary else it }
        }
        viewModelScope.launch {
            saveMutex.withLock {
                saveWithIndicator { noteRepo.saveNote(monotonic) }
            }
            scheduleAutoSync()
        }
    }

    private suspend fun saveWithIndicator(block: suspend () -> Unit) {
        _uiState.update { it.copy(isSaving = true) }
        block()
        _uiState.update { it.copy(isSaving = false) }
    }
}
