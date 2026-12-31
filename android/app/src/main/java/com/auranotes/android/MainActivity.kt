package com.auranotes.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.auranotes.android.core.model.AppThemeMode
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.ui.theme.AuraNotesTheme
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.feature.ink.ArrowTarget
import com.auranotes.android.feature.ink.AuraInkCanvas
import com.auranotes.android.feature.ink.AuraInkSurfaceView
import com.auranotes.android.feature.ink.AuraStrokeMath
import com.auranotes.android.feature.ink.InkCanvasConfig
import com.auranotes.android.feature.ink.PageBounds
import com.auranotes.android.feature.ink.SPenQuickMenu
import com.auranotes.android.feature.ink.SelectionAndArrowsMath
import com.auranotes.android.feature.richtext.ActiveRichTextController
import com.auranotes.android.feature.richtext.AuraImageStore
import com.auranotes.android.feature.richtext.PageObjectsOverlay
import com.auranotes.android.feature.richtext.PictureObject
import com.auranotes.android.feature.settings.SettingsDialog
import com.auranotes.android.feature.sidebar.NotesSidebarOverlay
import com.auranotes.android.feature.sync.AuthSession
import com.auranotes.android.feature.sync.SyncDialog
import com.auranotes.android.feature.sync.SyncLogic
import com.auranotes.android.feature.tools.NoteToolsDialog
import com.auranotes.android.feature.tools.PdfEngine
import com.auranotes.android.feature.workspace.PhoneChromeOverlay
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.auranotes.android.feature.workspace.TabletChromeOverlay
import com.auranotes.android.feature.workspace.TabletToolDock
import com.auranotes.android.feature.workspace.WorkspaceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: WorkspaceViewModel by viewModels()
    private var inkSurfaceView: AuraInkSurfaceView? = null

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val isPhone = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact
            val settings by viewModel.appSettings.collectAsState()
            val menuOpacity by viewModel.menuOpacity.collectAsState()
            val isDark = settings.theme == AppThemeMode.DARK

            SideEffect {
                val style = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                window.isNavigationBarContrastEnforced = false
            }

            AuraNotesTheme(
                darkTheme = isDark,
                menuOpacity = menuOpacity
            ) {
                AuraNotesRoot(
                    viewModel = viewModel,
                    isPhone = isPhone,
                    onInkViewReady = { inkSurfaceView = it }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "auranotes" && data.host == "auth-callback") {
            val tokenFromFragment = data.fragment
                ?.split('&')
                ?.firstOrNull { it.startsWith("token=") }
                ?.substringAfter("token=")
                ?.let { android.net.Uri.decode(it) }
            val token = tokenFromFragment?.takeIf { it.isNotBlank() }
                ?: data.getQueryParameter("token")?.takeIf { it.isNotBlank() }
            if (token != null) {
                viewModel.completeNativeAuth(token)
            } else {
                viewModel.refreshAuthAndStartSync()
            }
            return
        }
        val syncKey = data.getQueryParameter("sync")
        if (SyncLogic.isValidVaultKey(syncKey)) {
            viewModel.connectVault(syncKey!!)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY,
            KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> {
                if (event.repeatCount == 0) inkSurfaceView?.spenGesture?.onKeyDown()
                return true
            }
            KeyEvent.KEYCODE_Z -> {
                if (event.isCtrlPressed && event.isShiftPressed) {
                    viewModel.redoInk()
                    return true
                } else if (event.isCtrlPressed) {
                    viewModel.undoInk()
                    return true
                }
            }
            KeyEvent.KEYCODE_Y -> {
                if (event.isCtrlPressed) {
                    viewModel.redoInk()
                    return true
                }
            }
            KeyEvent.KEYCODE_N -> {
                if (event.isCtrlPressed) {
                    viewModel.createNoteFromTemplate()
                    return true
                }
            }
            KeyEvent.KEYCODE_S -> {
                if (event.isCtrlPressed) {
                    viewModel.syncNow(silent = false)
                    return true
                }
            }
            KeyEvent.KEYCODE_FORWARD_DEL,
            KeyEvent.KEYCODE_DEL -> {
                val st = viewModel.uiState.value
                if (st.editingTextBoxId == null && (st.selectedStrokeIds.isNotEmpty() || st.selectedObjectIds.isNotEmpty() || st.selectedArrowId != null)) {
                    viewModel.deleteSelection()
                    return true
                }
            }
            KeyEvent.KEYCODE_ESCAPE -> {
                val st = viewModel.uiState.value
                when {
                    st.editingTextBoxId != null -> viewModel.finishEditingTextBox()
                    st.activeTableSelection != null -> viewModel.clearSelection()
                    st.arrowCreateKind != null -> viewModel.toggleArrowCreate(null)
                    st.selectedStrokeIds.isNotEmpty() || st.selectedObjectIds.isNotEmpty() || st.selectedArrowId != null -> viewModel.clearSelection()
                    st.quickPalette.visible -> viewModel.closeQuickPalette()
                    st.openPopoverId != null -> viewModel.dismissPopovers()
                    st.showNoteTools -> viewModel.setShowNoteTools(false)
                    st.showSyncModal -> viewModel.setShowSyncModal(false)
                    st.showSettings -> viewModel.setShowSettings(false)
                    st.showPagePicker -> viewModel.setShowPagePicker(false)
                    st.isSidebarOpen -> viewModel.setSidebarOpen(false)
                    st.isFocusMode -> viewModel.setFocusMode(false)
                    else -> return super.onKeyDown(keyCode, event)
                }
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY,
            KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> {
                inkSurfaceView?.spenGesture?.onKeyUp()
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }
}

@Composable
private fun AuraNotesRoot(
    viewModel: WorkspaceViewModel,
    isPhone: Boolean,
    onInkViewReady: (AuraInkSurfaceView) -> Unit
) {
    val allNotes by viewModel.allNotes.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val writingOptions by viewModel.writingOptions.collectAsState()
    val toolbarPrefs by viewModel.toolbarPrefs.collectAsState()
    val menuOpacity by viewModel.menuOpacity.collectAsState()
    val syncOrigin by viewModel.syncOrigin.collectAsState()
    val geminiApiKey by viewModel.geminiApiKey.collectAsState()
    val palette = LocalAuraPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val activeNoteState by viewModel.activeNote.collectAsState()
    val activeNote = activeNoteState
    val activePage = remember(activeNote, uiState.currentPageIndex) {
        activeNote?.pageAt(uiState.currentPageIndex)
    }

    // Storage Access Framework launchers for JSON & Markdown backup/export
    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val content = viewModel.buildBackupJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
                viewModel.showToast("Vault backup exported")
            }.onFailure { err ->
                viewModel.showToast("Export failed: ${err.message}")
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                } ?: error("Could not read file")
                viewModel.importBackupJson(raw)
            }.onFailure { err ->
                viewModel.showToast("Import failed: ${err.message}")
            }
        }
    }

    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val content = viewModel.buildMarkdownExport()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
                viewModel.showToast("Markdown export saved")
            }.onFailure { err ->
                viewModel.showToast("Markdown export failed: ${err.message}")
            }
        }
    }

    val pickPictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            AuraImageStore.encodePickedImageToDataUri(context, uri)
                .onSuccess { (dataUri, w, h) -> viewModel.addPicture(dataUri, w, h) }
                .onFailure { err -> viewModel.showToast("Could not add picture: ${err.message}") }
        }
    }

    val importPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.showToast("Importing PDF…")
            PdfEngine.importPdfToPages(context, uri)
                .onSuccess { pages -> viewModel.importPdfPages(pages) }
                .onFailure { err -> viewModel.showToast("PDF import failed: ${err.message}") }
        }
    }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val noteToExport = activeNote ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.showToast("Exporting PDF…")
            PdfEngine.exportNoteToPdf(context, noteToExport, uri)
                .onSuccess { count -> viewModel.showToast("Exported $count-page PDF") }
                .onFailure { err -> viewModel.showToast("PDF export failed: ${err.message}") }
        }
    }

    val docScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data) ?: return@rememberLauncherForActivityResult
        val pages = scanResult.pages.orEmpty()
        if (pages.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            for (scannedPage in pages) {
                AuraImageStore.encodePickedImageToDataUri(context, scannedPage.imageUri)
                    .onSuccess { (dataUri, w, h) -> viewModel.addPicture(dataUri, w, h) }
            }
            viewModel.showToast("Scanned ${pages.size} document page${if (pages.size == 1) "" else "s"}")
        }
    }

    val launchDocumentScanner: () -> Unit = {
        val activity = context as? Activity
        if (activity != null) {
            val options = GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(5)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
            GmsDocumentScanning.getClient(options)
                .getStartScanIntent(activity)
                .addOnSuccessListener { intentSender ->
                    docScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }
                .addOnFailureListener { err ->
                    viewModel.showToast("Document scanner unavailable: ${err.message}")
                }
        }
    }

    val richTextController = remember { ActiveRichTextController() }
    var inkSurfaceRef by remember { mutableStateOf<AuraInkSurfaceView?>(null) }
    var erasePreviewStrokes by remember { mutableStateOf<List<Stroke>?>(null) }
    val pageObjects = remember(activePage?.id, activePage?.content, uiState.measuredObjectHeights) {
        viewModel.currentObjectsWithMeasuredHeights(activePage)
    }
    val effectiveStrokes = erasePreviewStrokes ?: activePage?.inkStrokes ?: emptyList()
    val pageLayout = activePage?.pageLayout ?: PageLayout.PORTRAIT
    val (pageW, pageH) = remember(pageLayout, effectiveStrokes) {
        AuraStrokeMath.getPageDimensions(pageLayout, effectiveStrokes)
    }
    val editorOrigin = remember(pageLayout, pageW, isPhone) {
        SelectionAndArrowsMath.editorOrigin(pageLayout, pageW.toDouble(), isTablet = !isPhone)
    }
    val objectsMinRank = remember(pageObjects, activePage?.layerOrder) {
        if (pageObjects.isEmpty()) {
            null
        } else {
            val ranks = SelectionAndArrowsMath.layerRanks(activePage?.layerOrder)
            pageObjects.minOf { obj ->
                SelectionAndArrowsMath.objectRank(obj.id, (obj as? PictureObject)?.layer, ranks)
            }
        }
    }
    val arrowTargets = remember(pageObjects, editorOrigin) {
        pageObjects.map { obj ->
            ArrowTarget(
                id = obj.id,
                bounds = PageBounds(
                    editorOrigin.x + obj.x,
                    editorOrigin.y + obj.y,
                    obj.width * obj.scale,
                    obj.height * obj.scale
                )
            )
        }
    }

    var phoneCapsuleExpanded by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.toastMessage) {
        val msg = uiState.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    val hasBackTarget = uiState.editingTextBoxId != null ||
        uiState.activeTableSelection != null ||
        uiState.arrowCreateKind != null ||
        uiState.selectedStrokeIds.isNotEmpty() ||
        uiState.selectedObjectIds.isNotEmpty() ||
        uiState.selectedArrowId != null ||
        uiState.quickPalette.visible ||
        uiState.showNoteTools ||
        uiState.showSyncModal ||
        uiState.showSettings ||
        uiState.openPopoverId != null ||
        uiState.showPagePicker ||
        uiState.isSidebarOpen ||
        uiState.isFocusMode ||
        (isPhone && !uiState.showPhoneNotesList)

    BackHandler(enabled = hasBackTarget) {
        when {
            uiState.editingTextBoxId != null -> viewModel.finishEditingTextBox()
            uiState.activeTableSelection != null -> viewModel.clearSelection()
            uiState.arrowCreateKind != null -> viewModel.toggleArrowCreate(null)
            uiState.selectedStrokeIds.isNotEmpty() || uiState.selectedObjectIds.isNotEmpty() || uiState.selectedArrowId != null -> viewModel.clearSelection()
            uiState.quickPalette.visible -> viewModel.closeQuickPalette()
            uiState.showNoteTools -> viewModel.setShowNoteTools(false)
            uiState.showSyncModal -> viewModel.setShowSyncModal(false)
            uiState.showSettings -> viewModel.setShowSettings(false)
            uiState.openPopoverId != null -> viewModel.dismissPopovers()
            uiState.showPagePicker -> viewModel.setShowPagePicker(false)
            uiState.isSidebarOpen -> viewModel.setSidebarOpen(false)
            uiState.isFocusMode -> viewModel.setFocusMode(false)
            isPhone && !uiState.showPhoneNotesList -> viewModel.showPhoneNotes(true)
        }
    }

    val canvasConfig = InkCanvasConfig(
        notePageKey = "${activeNote?.id ?: "none"}:${activePage?.id ?: "none"}",
        strokes = activePage?.inkStrokes ?: emptyList(),
        inkBackground = activePage?.inkBackground ?: InkBackground.NONE,
        pageColor = activePage?.pageColor,
        pageLayout = pageLayout,
        isDark = palette.isDark,
        isTablet = !isPhone,
        activeTool = uiState.activeTool,
        lastWritingTool = uiState.lastWritingTool,
        penColor = uiState.penColor,
        penWidth = uiState.penWidth,
        eraserWidth = uiState.eraserWidth,
        eraserMode = uiState.eraserMode,
        stylusOnly = settings.stylusOnly,
        writingOptions = writingOptions,
        spenHoldEraseMs = settings.spenHoldEraseMs,
        spenDoublePressEnabled = settings.spenDoublePressOpensMenu,
        camera = uiState.camera,
        autoFit = uiState.autoFit,
        arrows = activePage?.arrows ?: emptyList(),
        arrowTargets = arrowTargets,
        layerOrder = activePage?.layerOrder,
        selectMode = uiState.selectMode,
        selectedStrokeIds = uiState.selectedStrokeIds,
        selectedArrowId = uiState.selectedArrowId,
        selectionTransform = uiState.selectionTransform,
        arrowCreateKind = uiState.arrowCreateKind,
        pdfImageDataUri = activePage?.pdfImage,
        objectsMinRank = objectsMinRank
    )

    val syncStatusSummary = when (val s = uiState.authSession) {
        is AuthSession.SignedIn -> "Signed in as ${s.user.displayName}"
        else -> if (SyncLogic.isValidVaultKey(settings.syncVaultKey)) {
            "Connected Vault: ${settings.syncVaultKey}"
        } else {
            "Not connected — local device storage"
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            AuraInkCanvas(
                config = canvasConfig,
                modifier = Modifier.fillMaxSize(),
                onViewReady = { view ->
                    inkSurfaceRef = view
                    onInkViewReady(view)
                },
                onStrokeCommitted = viewModel::commitStroke,
                onEraseBatchFinished = viewModel::commitEraseBatch,
                onCameraChanged = viewModel::onCameraChanged,
                onCanvasInteracted = {
                    viewModel.markInkActivity()
                    if (isPhone && phoneCapsuleExpanded) phoneCapsuleExpanded = false
                    if (uiState.openPopoverId != null) viewModel.dismissPopovers()
                },
                onBarrelEraserChanged = viewModel::onBarrelEraserChanged,
                onBarrelDoublePress = viewModel::openQuickPalette,
                onBarrelHoverClick = viewModel::onBarrelHoverClick,
                onViewportMeasured = viewModel::onViewportMeasured,
                onMarqueeFinished = viewModel::onMarqueeFinished,
                onTapSelect = viewModel::onTapSelect,
                onArrowCreated = viewModel::addArrow,
                onPageFingerTap = { pt, sx, sy ->
                    viewModel.onPageFingerTap(
                        point = pt,
                        screenX = sx,
                        screenY = sy,
                        dismissKeyboard = { richTextController.dismissKeyboard() }
                    )
                },
                onStylusDrawStarted = {
                    viewModel.onStylusDrawStarted(dismissKeyboard = { richTextController.dismissKeyboard() })
                },
                onStylusSwitchToDraw = {
                    viewModel.onStylusSwitchToDraw(dismissKeyboard = { richTextController.dismissKeyboard() })
                },
                onErasePreviewChanged = { preview -> erasePreviewStrokes = preview }
            )

            PageObjectsOverlay(
                objects = pageObjects,
                strokes = effectiveStrokes,
                arrows = activePage?.arrows ?: emptyList(),
                arrowTargets = arrowTargets,
                layerOrder = activePage?.layerOrder,
                camera = uiState.camera,
                editorOrigin = editorOrigin,
                pageLayout = pageLayout,
                pageWidth = pageW,
                pageHeight = pageH,
                isDark = palette.isDark,
                isTablet = !isPhone,
                pageColor = activePage?.pageColor,
                activeTool = uiState.activeTool,
                arrowCreateKind = uiState.arrowCreateKind,
                selectedObjectIds = uiState.selectedObjectIds,
                selectedStrokeIds = uiState.selectedStrokeIds,
                selectedArrowId = uiState.selectedArrowId,
                editingTextBoxId = uiState.editingTextBoxId,
                activeTableSelection = uiState.activeTableSelection,
                tableRangeSelectMode = uiState.tableRangeSelectMode,
                selectionTransform = uiState.selectionTransform,
                liveInkHost = inkSurfaceRef,
                imageStore = viewModel.imageStore,
                richTextController = richTextController,
                onSelectObject = viewModel::selectObject,
                onStartEditingTextBox = { id ->
                    viewModel.startEditingTextBox(id, restoreToolAfterEdit = uiState.activeTool.isDrawingTool)
                },
                onUpdateTextBoxHtml = viewModel::updateTextBoxHtml,
                onFinishEditingTextBox = {
                    richTextController.dismissKeyboard()
                    viewModel.finishEditingTextBox()
                },
                onSelectTableCell = viewModel::selectTableCell,
                onDoneTableEdit = viewModel::finishTableCellEditing,
                onToggleTableRangeSelect = viewModel::toggleTableRangeSelect,
                onCommitTableCellInput = viewModel::commitTableCellInput,
                onAddTableRow = viewModel::addTableRow,
                onRemoveTableRow = viewModel::removeTableRow,
                onAddTableCol = viewModel::addTableCol,
                onRemoveTableCol = viewModel::removeTableCol,
                onMergeTableCells = viewModel::mergeSelectedTableCells,
                onUnmergeTableCell = viewModel::unmergeSelectedTableCell,
                onToggleTableBold = viewModel::toggleTableSelectionBold,
                onSetTableFillColor = viewModel::setTableSelectionFill,
                onMoveTableCells = viewModel::moveSelectedTableCells,
                onPasteTsvTable = {
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    viewModel.pasteTsvTextAsTable(clip)
                },
                onDeleteActiveTable = viewModel::deleteActiveTable,
                onReportObjectSize = viewModel::reportObjectHeight,
                onPreviewSelectionTransform = viewModel::previewSelectionTransform,
                onCommitSelectionTransform = viewModel::commitSelectionTransform,
                onResizeTextBoxWidth = viewModel::resizeTextBoxWidth,
                onRotatePicture90 = viewModel::rotatePicture90,
                onUpdateArrow = viewModel::updateArrow,
                onStepLayer = viewModel::stepSelectionLayer,
                onToggleGroupStrokes = viewModel::toggleGroupSelectedStrokes,
                onRecolorSelectedInk = viewModel::recolorSelectedStrokes,
                onDeleteSelection = viewModel::deleteSelection
            )

            if (isPhone) {
                if (uiState.showPhoneNotesList) {
                    NotesSidebarOverlay(
                        allNotes = allNotes,
                        uiState = uiState,
                        isPhone = true,
                        onDismiss = { viewModel.showPhoneNotes(false) },
                        onSelectNote = viewModel::selectNote,
                        onOpenFolder = viewModel::openFolderColumn,
                        onCloseColumnFrom = viewModel::closeMillerColumnFrom,
                        onCreateFromTemplate = viewModel::createNoteFromTemplate,
                        onCreateFolder = viewModel::createFolder,
                        onRename = viewModel::renameNoteOrFolder,
                        onTogglePin = viewModel::togglePin,
                        onMoveToFolder = viewModel::moveToFolder,
                        onAddTag = viewModel::addTag,
                        onRemoveTag = viewModel::removeTag,
                        onDelete = viewModel::deleteNoteOrFolder,
                        onSearchChange = viewModel::setSearchQuery,
                        onTagFilterChange = viewModel::setActiveTagFilter,
                        onSmartFolderChange = viewModel::setSmartFolder,
                        onOpenSettings = { viewModel.setShowSettings(true) },
                        onOpenSyncNotice = { viewModel.setShowSyncModal(true) }
                    )
                } else {
                    PhoneChromeOverlay(
                        note = activeNote,
                        page = activePage,
                        uiState = uiState,
                        capsuleExpanded = phoneCapsuleExpanded,
                        onSetCapsuleExpanded = { phoneCapsuleExpanded = it },
                        onBackToNotes = { viewModel.showPhoneNotes(true) },
                        onTitleChange = viewModel::updateCurrentTitle,
                        onSelectTab = viewModel::selectTab,
                        onSelectTool = viewModel::selectTool,
                        onSelectColor = viewModel::selectPenColor,
                        onUndo = viewModel::undoInk,
                        onTogglePagePicker = { viewModel.setShowPagePicker(!uiState.showPagePicker) },
                        onSelectPage = viewModel::selectPage,
                        onAddPage = viewModel::addPage,
                        onDeletePage = viewModel::deleteCurrentPage,
                        onToggleBookmark = viewModel::toggleCurrentPageBookmark,
                        onSetPageLayout = viewModel::setPageLayout,
                        onSetInkBackground = viewModel::setInkBackground,
                        onSetPageColor = viewModel::setPageColor,
                        onZoomIn = { viewModel.zoomBy(1.15f) },
                        onZoomOut = { viewModel.zoomBy(1f / 1.15f) },
                        onFitPage = { viewModel.refitCameraForCurrentPage() },
                        onAddTextBox = { viewModel.addTextBox() },
                        onPickPicture = {
                            pickPictureLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onInsertTable = { viewModel.insertTable(3, 3) },
                        onOpenNoteTools = { viewModel.setShowNoteTools(true) },
                        onToggleArrowCreate = { kind -> viewModel.toggleArrowCreate(kind) }
                    )
                }
            } else {
                TabletChromeOverlay(
                    note = activeNote,
                    page = activePage,
                    uiState = uiState,
                    dockEdge = toolbarPrefs.edge,
                    onOpenNotes = { viewModel.setSidebarOpen(true) },
                    onTitleChange = viewModel::updateCurrentTitle,
                    onSelectTab = viewModel::selectTab,
                    onToggleFocusMode = { viewModel.setFocusMode(!uiState.isFocusMode) },
                    onTogglePagePicker = { viewModel.setShowPagePicker(!uiState.showPagePicker) },
                    onSelectPage = viewModel::selectPage,
                    onAddPage = viewModel::addPage,
                    onDeletePage = viewModel::deleteCurrentPage,
                    onToggleBookmark = viewModel::toggleCurrentPageBookmark,
                    onSetPageLayout = viewModel::setPageLayout,
                    onSetInkBackground = viewModel::setInkBackground,
                    onSetPageColor = viewModel::setPageColor,
                    onZoomIn = { viewModel.zoomBy(1.15f) },
                    onZoomOut = { viewModel.zoomBy(1f / 1.15f) },
                    onResetZoom = viewModel::resetZoom100,
                    onFitPage = { viewModel.refitCameraForCurrentPage() },
                    onOpenSync = { viewModel.setShowSyncModal(true) },
                    onAddTextBox = { viewModel.addTextBox() },
                    onPickPicture = {
                        pickPictureLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onInsertTable = { viewModel.insertTable(3, 3) },
                    onScanDocument = launchDocumentScanner,
                    onImportPdf = { importPdfLauncher.launch(arrayOf("application/pdf")) },
                    onOpenNoteTools = { viewModel.setShowNoteTools(true) },
                    onToggleArrowCreate = { kind -> viewModel.toggleArrowCreate(kind) },
                    onRichFormat = { cmd -> richTextController.applyCommand(cmd) },
                    onRichTextColor = { color -> richTextController.applyTextColor(color) },
                    onRichHighlightColor = { color -> richTextController.applyHighlightColor(color) },
                    onTextBoxAlign = viewModel::setActiveTextBoxAlign,
                    onNotifyComingSoon = viewModel::showToast
                )

                if (!uiState.isFocusMode) {
                    TabletToolDock(
                        uiState = uiState,
                        toolbarPrefs = toolbarPrefs,
                        stylusOnly = settings.stylusOnly,
                        writingOptions = writingOptions,
                        onSelectTool = viewModel::selectTool,
                        onSelectMode = viewModel::setSelectMode,
                        onSwapPreviousTool = viewModel::swapPreviousTool,
                        onApplyFavorite = viewModel::applyFavorite,
                        onSaveFavorite = viewModel::saveFavorite,
                        onSelectColor = viewModel::selectPenColor,
                        onSelectPenWidth = viewModel::selectPenWidth,
                        onSelectEraserWidth = viewModel::selectEraserWidth,
                        onSelectEraserMode = viewModel::selectEraserMode,
                        onToggleStylusOnly = { v -> viewModel.updateSettings { it.copy(stylusOnly = v) } },
                        onUpdateWritingOptions = viewModel::updateWritingOptions,
                        onSetDockEdge = viewModel::setDockEdge,
                        onSetGlass = viewModel::setToolbarGlass,
                        onUndo = viewModel::undoInk,
                        onRedo = viewModel::redoInk,
                        onClearInk = viewModel::clearAllInk,
                        onTogglePopover = viewModel::togglePopover,
                        onDismissPopovers = viewModel::dismissPopovers
                    )
                }

                if (uiState.isSidebarOpen) {
                    NotesSidebarOverlay(
                        allNotes = allNotes,
                        uiState = uiState,
                        isPhone = false,
                        onDismiss = { viewModel.setSidebarOpen(false) },
                        onSelectNote = viewModel::selectNote,
                        onOpenFolder = viewModel::openFolderColumn,
                        onCloseColumnFrom = viewModel::closeMillerColumnFrom,
                        onCreateFromTemplate = viewModel::createNoteFromTemplate,
                        onCreateFolder = viewModel::createFolder,
                        onRename = viewModel::renameNoteOrFolder,
                        onTogglePin = viewModel::togglePin,
                        onMoveToFolder = viewModel::moveToFolder,
                        onAddTag = viewModel::addTag,
                        onRemoveTag = viewModel::removeTag,
                        onDelete = viewModel::deleteNoteOrFolder,
                        onSearchChange = viewModel::setSearchQuery,
                        onTagFilterChange = viewModel::setActiveTagFilter,
                        onSmartFolderChange = viewModel::setSmartFolder,
                        onOpenSettings = {
                            viewModel.setSidebarOpen(false)
                            viewModel.setShowSettings(true)
                        },
                        onOpenSyncNotice = {
                            viewModel.setSidebarOpen(false)
                            viewModel.setShowSyncModal(true)
                        }
                    )
                }
            }

            if (uiState.quickPalette.visible) {
                SPenQuickMenu(
                    anchorX = uiState.quickPalette.anchorX,
                    anchorY = uiState.quickPalette.anchorY,
                    activeTool = uiState.activeTool,
                    penColor = uiState.penColor,
                    penWidth = uiState.penWidth,
                    eraserWidth = uiState.eraserWidth,
                    eraserMode = uiState.eraserMode,
                    onSelectTool = viewModel::selectTool,
                    onSelectColor = viewModel::selectPenColor,
                    onSelectPenWidth = viewModel::selectPenWidth,
                    onSelectEraserWidth = viewModel::selectEraserWidth,
                    onSelectEraserMode = viewModel::selectEraserMode,
                    onDismiss = viewModel::closeQuickPalette
                )
            }

            if (uiState.showSettings) {
                SettingsDialog(
                    settings = settings,
                    menuOpacity = menuOpacity,
                    writingOptions = writingOptions,
                    onSetTheme = viewModel::setTheme,
                    onSetMenuOpacity = viewModel::setMenuOpacity,
                    onUpdateSettings = viewModel::updateSettings,
                    onUpdateWritingOptions = viewModel::updateWritingOptions,
                    syncStatusSummary = syncStatusSummary,
                    geminiApiKey = geminiApiKey,
                    onSetGeminiApiKey = viewModel::setGeminiApiKey,
                    onOpenSync = {
                        viewModel.setShowSettings(false)
                        viewModel.setShowSyncModal(true)
                    },
                    onDismiss = { viewModel.setShowSettings(false) }
                )
            }

            if (uiState.showNoteTools && activeNote != null && activePage != null) {
                val safeTitle = activeNote.title.ifBlank { "aura-note" }.replace(Regex("[^A-Za-z0-9_-]+"), "-")
                NoteToolsDialog(
                    note = activeNote,
                    page = activePage,
                    allNotes = allNotes,
                    geminiApiKey = geminiApiKey,
                    isOcrBusy = uiState.isOcrBusy,
                    isSummaryBusy = uiState.isSummaryBusy,
                    summaryOutput = uiState.summaryOutput,
                    toolsError = uiState.toolsError,
                    onJumpToPage = viewModel::selectPage,
                    onRunOcr = viewModel::runHandwritingOcr,
                    onInsertRecognizedText = viewModel::insertTextIntoNewBox,
                    onRunLocalHighlights = viewModel::runLocalHighlights,
                    onRunGeminiSummary = viewModel::runGeminiSummary,
                    onToggleLinkNote = viewModel::toggleNoteLink,
                    onOpenLinkedNote = { id -> viewModel.selectNote(id) },
                    onImportPdf = { importPdfLauncher.launch(arrayOf("application/pdf")) },
                    onExportPdf = { exportPdfLauncher.launch("$safeTitle.pdf") },
                    onScanDocument = launchDocumentScanner,
                    onDismiss = { viewModel.setShowNoteTools(false) }
                )
            }

            if (uiState.showSyncModal) {
                val dateStamp = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
                SyncDialog(
                    settings = settings,
                    syncOrigin = syncOrigin,
                    authSession = uiState.authSession,
                    authConfig = uiState.authConfig,
                    isSyncing = uiState.isSyncing,
                    isAuthBusy = uiState.isAuthBusy,
                    syncError = uiState.syncError,
                    authError = uiState.authError,
                    lastSyncSummary = uiState.lastSyncSummary,
                    onSignInEmail = viewModel::signInWithEmail,
                    onSignUpEmail = viewModel::signUpWithEmail,
                    onSignInGoogle = viewModel::startGoogleSignIn,
                    onSignOut = viewModel::signOut,
                    onChangePassword = viewModel::changePassword,
                    onRefreshSession = viewModel::refreshAuthAndStartSync,
                    onCreateVault = viewModel::createNewVault,
                    onConnectVault = viewModel::connectVault,
                    onDisconnectVault = viewModel::disconnectVault,
                    onSyncNow = { viewModel.syncNow(silent = false) },
                    onUpdateSettings = viewModel::updateSettings,
                    onExportJson = { exportJsonLauncher.launch("aura-notes-backup-$dateStamp.json") },
                    onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                    onExportMarkdown = { exportMarkdownLauncher.launch("aura-notes-$dateStamp.md") },
                    onDismiss = { viewModel.setShowSyncModal(false) }
                )
            }
        }
    }
}
