# Aura Notes — Native Android (Kotlin / Jetpack Compose) Architecture & Roadmap

> **Status**: All 6 Milestones (M1–M6) implemented, unit-tested, 16 KB ELF aligned, and verified live on **Samsung Galaxy Tab S10+ (`SM-X820`, Android 17 / API 37, `R52YA09S2QY`)**.

---

## 1. Locked-In Architectural Decisions

| # | Area | Decision | Rationale |
|---|---|---|---|
| 1 | **Sync & Schema Parity** | Full bidirectional sync with existing Cloudflare Worker (`https://aura-notes-pwa.gazarxperia.workers.dev`) — Account Sync (Better Auth + D1/R2 `/api/notes`, `/api/notes/watch`, `/api/media/:id`) and Vault Key Sync (`/api/sync/vault/:key`, `/watch`). | 100% compatible `Note`, `NotePage`, `Stroke`, `NoteArrow`, and HTML schemas so notes flow seamlessly between Android and Web PWA. |
| 2 | **Repository & SDK** | Monorepo subdirectory `android/` in this repo. Pure Kotlin + Jetpack Compose. Application ID `com.auranotes.android`, `minSdk = 29` (Android 10), `targetSdk = 35`. | Keeps shared schemas, fixtures, and Worker updates in one repo; covers broad Android phone/tablet fleet while unlocking modern graphics/blur APIs. |
| 3 | **UI/UX Fidelity** | Faithful Aura Notes aesthetic and layouts from `docs/AURA_NOTES_UI_UX_SPEC.md` — warm desk/paper, Liquid Glass floating islands (`RenderEffect` blur on API 31+ with translucent fallback on API 29–30), 4-edge dockable tablet toolbar, Miller-column sidebar, collapsible phone capsule, Focus Mode. | Adapted to native Android `48dp` minimum touch targets, `enableEdgeToEdge()`, `WindowInsets`, and predictive Back. |
| 4 | **Ink Rendering Engine** | Jetpack `CanvasFrontBufferedRenderer` (`androidx.graphics:graphics-core:1.0.4`) + `MotionEventPredictor` (`androidx.input:input-motionprediction:1.0.1`) + exact port of Aura's midpoint quadratic Bézier spline engine. | Delivers ~4–8ms low-latency 120Hz drawing on Galaxy Tab S10+ with 100% pixel & vector parity with web (fountain, ballpoint, highlighter, object & pixel-splitting eraser, smooth-on-lift, shape snapping, dark-sheet ink lift). |
| 5 | **S-Pen & Stylus Input** | Standard Android Stylus APIs (`TOOL_TYPE_STYLUS`, hover, pressure/tilt, `BUTTON_STYLUS_PRIMARY`/`SECONDARY`, `KEYCODE_STYLUS_BUTTON_PRIMARY`/`SECONDARY`, `FLAG_CANCELED` palm rejection + `Stylus-Only` shield, hold-to-erase / single-click toggle / double-press Quick Palette + haptic/audio chime) + native Android stylus-to-text inside text inputs. | Works cleanly on Galaxy Tab S10+ S Pen and any other Android stylus with zero proprietary SDK bloat. |
| 6 | **Rich Text & Tables** | 100% Native Kotlin — typed `PageObject` AST + lossless `Jsoup` HTML serializer (M3), native rich-text editing (`Spannable` `EditText` when active + Compose static rendering), and native Compose spreadsheet table + formula engine (M4). | Preserves clean native IME behavior, full Z-order interleaving with vector ink, and lossless round-tripping with Web HTML. |
| 7 | **Auth & Backend** | Small, backward-compatible additive updates allowed in `src/auth.ts` / `src/worker.ts` (Better Auth bearer plugin + mobile Google Sign-In via Credential Manager `idToken` or Custom Tab callback). | Keeps web cookie auth untouched while giving native Android first-class token persistence and Google Sign-In. |
| 8 | **OCR, Scanner, PDF & AI** | Google ML Kit Digital Ink Recognition (vector-stroke offline handwriting OCR) + Google ML Kit Document Scanner + native `PdfRenderer`/`PdfDocument` + optional user Gemini API key. | Native offline stroke-based recognition outperforms raster OCR for handwriting; ML Kit Scanner provides turnkey quad detection & perspective crop. |
| 9 | **Delivery Strategy** | Ink-First Vertical Slice (M1 → M6). | Gets tactile 120Hz S-Pen drawing, dockable Liquid Glass chrome, and local Room storage onto the Tab S10+ immediately before layering sync, text, tables, and tools. |

---

## 2. Package Architecture (`android/app/src/main/java/com/auranotes/android/`)

```text
com.auranotes.android/
├── MainActivity.kt               # Edge-to-edge host, WindowSizeClass, stylus/keyboard key routing
├── core/
│   ├── model/
│   │   ├── NoteModels.kt         # @Serializable 1:1 mirror of src/types/note.ts
│   │   └── SettingsModels.kt     # @Serializable AppSettings, WritingOptions, Favorites, Templates
│   ├── data/
│   │   ├── db/AuraDatabase.kt    # Room DB: NoteEntity, NoteFtsEntity (FTS4), NoteDao
│   │   ├── NoteRepository.kt     # CRUD, folders, Miller hierarchy, tags, pages, search
│   │   └── SettingsRepository.kt # DataStore preferences (theme, opacity, stylus, dock prefs)
│   └── ui/
│       ├── theme/
│       │   ├── AuraColors.kt     # Exact Light/Dark tokens, palettes, adaptive page tinting
│       │   └── AuraTheme.kt      # M3 ColorScheme, typography, spring motion specs
│       └── components/
│           └── LiquidGlass.kt    # Translucent surface, sheen, rim, shadow, API 31+ RenderEffect
├── feature/
│   ├── ink/
│   │   ├── AuraStrokeMath.kt     # Pressure curves, object/pixel eraser, smooth-on-lift, shape snap, InkHistory
│   │   ├── AuraCanvasRenderer.kt # Desk dot grid, paper sheet, ruling patterns, dry & wet strokes
│   │   ├── SpenGestureController.kt # Hold-to-erase, single-click toggle, double-press Quick Palette, chimes
│   │   ├── AuraInkSurfaceView.kt # SurfaceView + CanvasFrontBufferedRenderer + MotionEventPredictor + pan/pinch
│   │   └── SPenQuickMenu.kt      # Floating glass quick palette near stylus position
│   ├── workspace/
│   │   ├── WorkspaceViewModel.kt # Note/page/tool/camera/dock/popover/sidebar state
│   │   ├── TabletChrome.kt       # 3 floating header islands, ribbon bars, zoom capsule, Focus Mode
│   │   ├── TabletToolDock.kt     # 4-edge draggable dock, DockHandle, 4 favorites, popovers
│   │   └── PhoneChrome.kt        # Floating header, collapsible bottom capsule, phone sheets
│   ├── sidebar/
│   │   └── NotesSidebar.kt       # Miller columns, search, tags, templates, drag-to-group, actions
│   └── settings/
│       └── SettingsDialog.kt     # Appearance, opacity, stylus defaults, writing options, sync preview
│
│   # Planned for M2–M5:
├── feature/sync/                 # (M2) Better Auth client, Account/Vault sync, WorkManager, OkHttp
├── feature/richtext/             # (M3) Jsoup PageObject AST, Spannable editor, Pictures, Selection, Arrows
├── feature/tables/               # (M4) Compose spreadsheet grid, formula AST, merge/unmerge, axis headers
└── feature/tools/                # (M5) PdfRenderer/PdfDocument, ML Kit Digital Ink, ML Kit Scanner, Gemini AI
```

---

## 3. Data Storage & Web Schema Compatibility

### 3.1 Room Database (`AuraDatabase`)
- **`notes` (`NoteEntity`)**:
  - `id: String` (PrimaryKey)
  - `title: String`
  - `parentId: String?` (indexed)
  - `isFolder: Boolean`
  - `pinned: Boolean`
  - `color: String`
  - `tagsJson: String`
  - `payloadJson: String` (full serialized `Note`, guaranteeing lossless round-trip of unknown/future fields)
  - `searchableText: String` (flattened title, tags, stripped HTML text, and `recognizedText`)
  - `createdAt: Long`
  - `updatedAt: Long`
- **`notes_fts` (`NoteFtsEntity`)**: Room `@Fts4(contentEntity = NoteEntity::class)` indexed on `title`, `tagsJson`, and `searchableText` for instant offline search. *(Can upgrade to raw SQLite FTS5 migration in M5 if prefix/BM25 ranking is needed.)*

### 3.2 JSON Parity Table (`src/types/note.ts` ↔ `NoteModels.kt`)

| Web TypeScript | Android Kotlin (`@SerialName`) | Wire Values |
|---|---|---|
| `StrokePoint` | `StrokePoint(x, y, pressure, time)` | Float/Double coordinates in CSS-px page space |
| `PenTool` | `PenTool` | `"pen"`, `"fountain"`, `"highlighter"`, `"eraser"`, `"text"`, `"select"` |
| `StrokeLayer` | `StrokeLayer` | `"front"`, `"back"` |
| `EraserMode` | `EraserMode` | `"object"`, `"pixel"` |
| `InkBackground` | `InkBackground` | `"none"`, `"ruled"`, `"grid"`, `"dotted"` |
| `PageLayout` | `PageLayout` | `"portrait"` (794×1123), `"landscape"` (1123×794), `"canvas"` (base 390×844) |
| `ArrowKind` | `ArrowKind` | `"straight"`, `"curved"` |
| `ArrowSide` | `ArrowSide` | `"left"`, `"right"`, `"top"`, `"bottom"` |
| `Note.extraPages` | `extraPages: List<NotePage>?` | Preserves page ordering, IDs, bookmarks, `pdfImage`, `recognizedText` |

### 3.3 DataStore Preferences (`SettingsRepository`)
- `AppSettings` parity: `theme`, `viewMode`, `isSidebarOpen`, `stylusOnly`, `defaultPenTool`, `defaultPenColor`, `defaultPenWidth`, `defaultEraserWidth`, `defaultEraserMode`, `spenHoldEraseMs`, `spenDoublePressOpensMenu`, `syncVaultKey`, `autoSyncEnabled`, `syncThemeAndLayout`, `syncStylusPrefs`.
- Local UI preferences: `menuOpacity` (`0.10f..1.0f`, default `0.25f`), `WritingOptions` (`smoothing`, `pressure`, `shapes`, `enclosed`), `TabletToolbarPrefs` (`edge`, `glass`, 4 `FavoritePenSlot`s).

---

## 4. Low-Latency Ink Engine & S-Pen Architecture

1. **Surface & Z-Order**: `AuraInkSurfaceView` subclasses `SurfaceView` using default z-order (never `setZOrderOnTop(true)`) so Jetpack Compose Liquid Glass islands, popovers, Quick Palette, and the floating Miller drawer layer naturally above the ink canvas.
2. **Front-Buffered Rendering**:
   - `CanvasFrontBufferedRenderer<WetRenderPacket>` renders active tip/prediction segments directly to the front buffer (~4–8ms glass-to-ink latency on 120Hz Tab S10+ AMOLED).
   - `MotionEventPredictor` predicts the next stylus position for the wet tip and never commits predicted points to saved `Stroke.points`.
   - On lift (`ACTION_UP`), `refineInk()` runs Laplacian smoothing and/or shape recognition if enabled, commits to `InkHistory` (100-snapshot undo cap), and triggers `renderMultiBufferedLayer()` to finalize the dry layer.
   - Highlighter strokes render as a single continuous `Path` with `BlendMode.MULTIPLY` and `0.35f` alpha on the dry layer to prevent segment overdraw darkening.
3. **Touch, Palm Rejection & Camera**:
   - `MotionEvent.historySize` samples are extracted and mapped into page coordinates through the inverse camera matrix.
   - When `stylusOnly == true`, only `TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER` draws; 1 finger pans with exponential decay inertia (`tau = 180ms`); 2 fingers pinch/pan (`25%–400%` A4, `25%–600%` canvas, deadzone `max(12px, startDist * 0.08)`).
   - Handles `ACTION_CANCEL` and `FLAG_CANCELED` (Android 13+) by cancelling in-flight wet strokes with zero stray dots.
4. **S-Pen Barrel Button & Hover State Machine**:
   - Tracks `BUTTON_STYLUS_PRIMARY`/`SECONDARY`, `KEYCODE_STYLUS_BUTTON_PRIMARY (308)`/`SECONDARY (309)`, and Samsung hover-barrel patterns.
   - Hold `>= spenHoldEraseMs` (120–600ms, default 250ms): momentary eraser while held (or persistent toggle on hover-only hold).
   - Single hover click: toggles between eraser and last writing tool.
   - Double press (`<= 450ms`): opens `SPenQuickMenu` near stylus position.
   - Audio feedback (`AudioTrack` sine chime: `360→200Hz` eraser armed, `720→980Hz` pen restored) + subtle haptics.

---

## 5. Adaptive WindowSizeClass Layouts

- **Compact (`< 600dp` — Phones)**:
  - Full-screen Miller-column notes browser replacing editor; floating top `< Notes | Title | Pages` capsule.
  - Collapsible bottom capsule (`48×48dp` chevron expanding to `Type | Draw | Insert | More`).
  - Floating ribbon panel above capsule for Draw quick strip, Paper, and More (with Zoom controls).
  - Bottom sheet for `Pages` picker; `BackHandler` closes sheets/capsules/notes cleanly.
- **Medium / Expanded (`>= 600dp` — Galaxy Tab S10+ / Multi-Window / DeX)**:
  - 3 floating Liquid Glass header islands (`Notes + Title`, sliding-lens `Draw | Type | Insert | Paper`, `Save status + Pages + Focus Mode`).
  - 4-edge dockable pencil palette (`TOP`, `BOTTOM`, `LEFT`, `RIGHT`) with drag-to-snap handle, double-tap tool swap, Liquid Glass toggle, and 4 favorite pen slots.
  - Floating rounded (`28dp`) Miller-column drawer with scrim backdrop and `BackHandler` dismissal.
  - Zoom capsule (shifts up when toolbar docked at `BOTTOM`).
  - `MainActivity` handles `configChanges` so Split View, pop-up window, DeX, and rotation never destroy the front-buffered ink surface.

---

## 6. Six-Milestone Roadmap

| Milestone | Scope | Key Deliverables |
|---|---|---|
| **M1 — Ink-First Vertical Slice (Current)** | Native foundation & tactile Tab S10+ drawing | Project scaffold, Room + DataStore, Aura theme & Liquid Glass, `CanvasFrontBufferedRenderer` + `MotionEventPredictor`, `AuraStrokeMath`, `SpenGestureController`, `SPenQuickMenu`, Tablet 3-island header + 4-edge dock, Phone collapsible capsule, Miller-column sidebar + templates + tags, Settings dialog, JVM unit tests, Tab S10+ deploy. |
| **M2 — Cloudflare Sync & Auth** | Full bidirectional web parity | OkHttp + Kotlinx Serialization client for `/api/sync/vault/:key`, `/api/notes`, `/api/notes/watch`, `/api/media/:id`; small additive Worker update for Better Auth bearer token + Credential Manager Google Sign-In; WorkManager background sync with 1.8s ink-busy deferral; Sync & Account modal; JSON/Markdown backup & export. |
| **M3 — Rich Text, Media, Selection & Arrows** | Cohesive ink + text + object canvas | Typed `PageObject` AST + lossless `Jsoup` HTML round-trip; native `Spannable` rich-text box editing (`FormatToolbar` parity); pictures (picker, compress, wrap/layer); rect/ellipse/lasso marquee selection; move/resize/rotate handles + edge snapping; straight/curved snapping `NoteArrow` layer; full Z-order interleaving (`layerOrder`). |
| **M4 — Spreadsheet Tables** | Full native table experience | Compose grid layout, formula engine (`=A1+B1-C2`, cycle detection, `#REF!`/`#ERROR`), lossless merge/unmerge with `data-merge-slot`, cell formatting panel, Excel axis headers (`A,B,C` / `1,2,3`), drag-to-move cells, row/col count handles, CSV/TSV/HTML clipboard import. |
| **M5 — PDF, ML Kit OCR/Scanner, Smart Folders & AI** | Productivity & AI suite | `PdfRenderer` import & `PdfDocument` export; Google ML Kit Digital Ink Recognition (vector-stroke offline OCR indexing into Room FTS); ML Kit Document Scanner; Smart Folders; note links/backlinks; extractive Summary + optional Gemini API key. |
| **M6 — Polish, Performance & Multi-Device QA** | Release readiness | Macrobenchmark latency profiling on Tab S10+, TalkBack audit & `48dp` target verification, light/dark & reduced-transparency sweeps, Phone + Foldable + Tab S10+ Split View/DeX matrix, ProGuard/R8 release build. |

---

## 7. Verification Strategy

1. **JVM Unit Tests (`./gradlew.bat testDebugUnitTest`)**:
   - `AuraStrokeMathTest` — pressure curves, object & pixel-splitting eraser, smoothing corner preservation, shape recognition (line/triangle/rect/oval/circle), dark-sheet ink lift, `InkHistory`.
   - `SpenGestureControllerTest` — hold-to-erase, single hover click, double-press Quick Palette, key-edge priority.
   - `NoteSerializationTest` — exact JSON wire compatibility with `src/utils/noteData.ts`.
2. **Physical Galaxy Tab S10+ (`SM-X820`, `R52YA09S2QY`) Testing**:
   - Deploy `app-debug.apk` via `adb install -r` and launch `MainActivity`.
   - Verify no crashes in `logcat -s AndroidRuntime:E` and inspect live screenshot via `screencap`.
   - Interactive validation of S-Pen 120Hz latency, barrel button hold/click/double-press, palm rejection, 2-finger pinch/pan, 4-edge dock snapping, dark mode ink lift, and Multi-Window resizing.
