# Aura Notes — Complete Web App UI & UX Specification

> **Purpose**: Exhaustive, source-verified UI and UX specification of the original **Aura Notes** React/Vite/Tailwind PWA (`d:\AI Apps\Notes App`), authored as a planning blueprint for building a native **Android Kotlin (Jetpack Compose / Material 3)** version. **Implementation has not started.**

---

## 1. Overview & Core UX Principles

### 1.1 Product Vision
Aura Notes is a minimalist, local-first, multi-modal note-taking studio that bridges tactile stylus handwriting (Samsung S Pen & Apple Pencil) with keyboard-driven multi-color rich text editing, spreadsheet-capable tables, PDF annotation, document scanning, and offline OCR.

### 1.2 Core Principles
1. **Serene, tactile aesthetic**: Warm desk ground, floating crisp paper sheet, refined Liquid Glass chrome in light and dark themes, generous whitespace.
2. **First-class stylus ergonomics**: 120Hz+ coalesced pointer capture (`getCoalescedEvents()`), pressure-sensitive width curves, intelligent palm rejection (`Stylus-Only` shield), hardware barrel-button gestures, and hover Quick Palette.
3. **Seamless Ink + Text coexistence**: Vector ink layers sit behind or in front of positioned text boxes, tables, pictures, and PDF pages with shared Z-ordering and snapping connectors.
4. **Local-first & offline resilient**: Immediate local persistence with optional background vault sync or account sync; ink activity defers sync so drawing never stutters.
5. **Ergonomic adaptability**: Distinct layouts for Phone (`< 640px`), Tablet (`>= 640px` with coarse pointer), narrow Desktop (`640–1023px`), and docked Desktop (`>= 1024px`).

### 1.3 Brand Icon Motif (`public/icon.svg`)
- `512×512` viewBox, dark rounded square container (`rx="128"`, fill `#121214`).
- Stylized notepad card (`#1e1e24`, stroke `#2d2d38`, `3px`, `rx="28"`).
- Sweeping ribbon stroke with linear gradient `#4f46e5` → `#7c3aed` → `#ec4899` (`stroke-width="14"`, rounded caps).
- White stylus nib diagonally angled with `#7c3aed` seam line and `#ec4899` tip dot, above 3 muted text-line bars (`#3b3b4f`).

### 1.4 Core Data Model Summary (`src/types/note.ts`, `src/types/settings.ts`)

| Type | Key Fields |
|---|---|
| `Note` | `id`, `title`, `parentId?`, `isFolder?`, `linkedNoteIds?`, `isTemplate?`, `firstPageId?`, `extraPages?`, `tags[]`, `color` (accent), `pinned?`, `createdAt`, `updatedAt`, plus extends `NotePageData` |
| `NotePage` | `id` + `NotePageData` |
| `NotePageData` | `content` (rich HTML), `inkStrokes: Stroke[]`, `inkPreviewUrl?`, `inkBackground?` (`'none' \| 'ruled' \| 'grid' \| 'dotted'`), `pageColor?`, `pageLayout?` (`'portrait' \| 'landscape' \| 'canvas'`), `textLayout?` (`x, y, scale, rotation`), `layerOrder?: string[]`, `arrows?: NoteArrow[]`, `pdfImage?`, `pdfText?`, `bookmarked?`, `recognizedText?` |
| `Stroke` | `id`, `points: StrokePoint[]` (`x, y, pressure, time`), `color`, `width`, `tool: PenTool`, `opacity?`, `groupId?`, `layer?: 'front' \| 'back'` |
| `NoteArrow` | `id`, `kind: 'straight' \| 'curved'`, `start`, `end`, `bend?`, `color`, `width`, `startAnchor?` (`objectId, side?`), `endAnchor?` |
| `AppSettings` | `theme` (`'light' \| 'dark'`), `viewMode` (`'text' \| 'ink'`), `isSidebarOpen` (`true`), `stylusOnly` (`true`), `defaultPenTool` (`'fountain'`), `defaultPenColor` (`'#1e293b'`), `defaultPenWidth` (`4`), `defaultEraserWidth` (`24`), `defaultEraserMode` (`'object'`), `spenHoldEraseMs` (`250`), `spenDoublePressOpensMenu` (`true`), `syncVaultKey` (`''`), `autoSyncEnabled` (`true`), `syncThemeAndLayout` (`true`), `syncStylusPrefs` (`true`), `lastSyncedAt?`, `updatedAt` |

---

## 2. Design System, Themes & Materials

### 2.1 Core Palette Tokens (`tailwind.config.js`, `index.html`, `src/index.css`)
Theme toggling applies `.dark` class on `<html>`. Meta `<meta name="theme-color">`: Light `#efeee9`, Dark `#141319`.

| Token | Light Mode | Dark Mode |
|---|---|---|
| Tailwind `canvas` | `#fbfbfa` | `#121214` |
| Tailwind `surface` | `#ffffff` | `#1c1c1f` |
| Tailwind `surface.subtle` | `#f4f4f3` | `#26262b` |
| Tailwind `ink` | `#191919` | `#f0f0f2` |
| Tailwind `ink.muted` | `#6f6e6b` | `#9a9a9f` |
| Tailwind `accent.primary` | `#3b82f6` | `#3b82f6` |
| Tailwind `accent.violet` | `#8b5cf6` | `#8b5cf6` |
| Tailwind `accent.amber` | `#f59e0b` | `#f59e0b` |
| Tailwind `accent.emerald` | `#10b981` | `#10b981` |
| Tailwind `accent.rose` | `#f43f5e` | `#f43f5e` |
| `--note-desk-color` | `#efeee9` | `#141319` |
| `--note-paper-color` | `#fffefb` | `#1c1c1f` |

### 2.2 Liquid Glass Tokens (`:root` vs `:root.dark`)
User-configurable `--menu-opacity` slider in Settings: `10%–100%` (step `1%`, default `25%`, stored in `localStorage['aura.menuOpacity']`).

| CSS Variable | Light Mode | Dark Mode |
|---|---|---|
| `--lg-surface` | `rgb(255 255 255 / var(--menu-opacity, 25%))` | `rgb(32 30 44 / var(--menu-opacity, 25%))` |
| `--lg-surface-thick` | `rgb(255 255 255 / calc(var(--menu-opacity, 25%) + 18%))` | `rgb(28 26 40 / calc(var(--menu-opacity, 25%) + 18%))` |
| `--lg-surface-solid` | `#ffffff` | `#25232f` |
| `--lg-sheen` | `linear-gradient(160deg, rgb(255 255 255 / 20%) 0%, rgb(255 255 255 / 2%) 38%, rgb(255 255 255 / 8%) 100%)` | `linear-gradient(160deg, rgb(255 255 255 / 18%) 0%, rgb(255 255 255 / 2%) 40%, rgb(255 255 255 / 8%) 100%)` |
| `--lg-lens` | `rgb(255 255 255 / calc(var(--menu-opacity, 25%) + 10%))` | `rgb(255 255 255 / calc(var(--menu-opacity, 25%) * .4))` |
| `--lg-rim` | `inset 0 1px 1px rgb(255 255 255 / 92%), inset 0 -0.5px 1px rgb(255 255 255 / 45%), inset 0 0 0 1px rgb(255 255 255 / 50%)` | `28% / 8% / 0.5px 16%` |
| `--lg-shadow` | `0 2px 6px rgb(31 21 48 / 7%), 0 10px 28px -6px rgb(31 21 48 / 15%), 0 0 0 0.5px rgb(31 21 48 / 12%)` | `0 2px 6px rgb(0 0 0 / 28%), 0 12px 32px -6px rgb(0 0 0 / 48%), 0 0 0 0.5px rgb(255 255 255 / 14%)` |
| `--lg-shadow-floating` | `0 6px 16px rgb(31 21 48 / 9%), 0 22px 52px -10px rgb(31 21 48 / 22%), 0 0 0 0.5px rgb(31 21 48 / 14%)` | `0 8px 20px rgb(0 0 0 / 36%), 0 26px 60px -10px rgb(0 0 0 / 62%), 0 0 0 0.5px rgb(255 255 255 / 18%)` |
| `--lg-blur` | `blur(20px) saturate(190%) brightness(1.03)` | `blur(22px) saturate(185%) brightness(1.06)` |
| `--lg-blur-heavy` | `blur(28px) saturate(195%) brightness(1.03)` | `blur(30px) saturate(190%) brightness(1.06)` |
| `.lg-modal-backdrop` | `rgb(22 18 32 / 34%)` + `blur(6px)` | `rgb(6 5 10 / 54%)` + `blur(6px)` |

- **Utility classes**: `.glass-panel` / `.lg-capsule` use `--lg-sheen`, `--lg-surface`, `--lg-blur`, `--lg-rim`, `--lg-shadow`, `border: 0`. `.lg-sheet` / `.lg-modal-card` use `--lg-surface-thick`, `--lg-blur-heavy`, `--lg-shadow-floating`.
- **Reduced transparency (`@media (prefers-reduced-transparency: reduce)`)**: All glass surfaces fall back to solid `var(--lg-surface-solid)` with no `backdrop-filter`, `0 4px 16px rgb(0 0 0 / 16%), 0 0 0 1px var(--notes-ui-line)`. Backdrops become flat `rgb(0 0 0 / 55%)`.
- **Tablet per-toolbar override**: `glass: false` (default solid toolbar surface `--lg-surface-solid`) vs `glass: true` (Liquid Glass translucent dock & popovers).

### 2.3 Scoped Surface Tokens

| Scope | Token | Light | Dark |
|---|---|---|---|
| **Workspace / Phone UI** (`.phone-notes`, `.phone-editor-header`, `.phone-ribbon`, `.phone-pages`, `.workspace-*`) | `--notes-ui-text` | `#201b2e` | `#f3eef9` |
| | `--notes-ui-muted` | `#5d556e` | `#c2b7d0` |
| | `--notes-ui-accent` | `#5e32a8` | `#e1ccff` |
| | `--notes-ui-active` | `rgb(124 75 193 / 15%)` | `rgb(183 136 255 / 22%)` |
| | `--notes-ui-edge` | `rgb(255 255 255 / 72%)` | `rgb(255 255 255 / 18%)` |
| | `--notes-ui-line` | `rgb(56 36 86 / 12%)` | `rgb(255 255 255 / 12%)` |
| **Ribbon** (`.note-ribbon`) | `--ribbon-panel` | `rgb(255 255 255 / 18%)` | `rgb(255 255 255 / 4%)` |
| | `--ribbon-border` | `rgb(77 52 109 / 12%)` | `rgb(228 205 255 / 14%)` |
| | `--ribbon-text` | `#242033` | `#f2edf8` |
| | `--ribbon-muted` | `#5d556e` | `#bfb4ce` |
| | `--ribbon-hover` | `rgb(124 75 193 / 10%)` | `rgb(179 129 255 / 14%)` |
| | `--ribbon-accent` | `#6237a7` | `#dfc9ff` |
| | `--ribbon-active` | `rgb(124 75 193 / 14%)` | `rgb(179 129 255 / 22%)` |
| **Tablet Writing Surface** (`main:has([data-writing-edge])`) | `--desk` | `#efeee9` | `#141319` |
| | `--sheet` | `#fffdf8` | `#201f26` |
| | `--tools` | `#ffffff` | `#2a2834` |
| | `--tool-shadow` | `0 3px 8px rgb(31 21 48 / 6%), 0 12px 32px -6px rgb(31 21 48 / 14%), 0 0 0 0.5px rgb(31 21 48 / 10%)` | `0 10px 28px rgb(0 0 0 / 42%), 0 0 0 0.5px rgb(255 255 255 / 14%)` |

### 2.4 Typography & Rich Text Styling
- **Font families**:
  - `sans`: `-apple-system, BlinkMacSystemFont, Segoe UI, Roboto, Helvetica Neue, Arial, sans-serif`
  - `serif`: `Georgia, Cambria, Times New Roman, serif`
  - `mono`: `Menlo, Monaco, Courier New, monospace`
- **Editable note content (`.editable-note-content`)**:
  - `h1`: `1.65em`, weight `700`
  - `h2`: `1.35em`, weight `650`
  - `blockquote`: `border-inline-start: 2px solid #94a3b8; padding-inline-start: 0.75em`
  - `ul` nested list styles: `disc` → `circle` → `square`; `ol`: `decimal` → `lower-alpha` → `lower-roman`; `padding-left: 1.75rem`; `li::marker`: `#787774` (dark `#9a9a9f`)
  - Regular links (`a[href]:not([download])`): `#6d28d9` (dark `#c4b5fd`), underlined with `2px` offset
  - File downloads (`a[download]`): bordered pill `1px solid currentColor`, `border-radius: 5px`, `padding: 2px 8px`
  - Empty placeholder (`:empty::before`): `#9ca3af`, italic
  - Editing box (`[contenteditable="true"]`): border `#8154dd`, `border-radius: 6px`, `caret-color: #9058f7`, re-enables selection & callout; non-editing note text disables selection (`user-select: none; -webkit-touch-callout: none`)
  - Table cells (`td`/`th`): `1px solid #94a3b8`, `padding: 4px 6px`; active cell outline `2px solid #1477e6`, selected range tint `rgb(20 119 230 / 14%)`; resize handles `#7c3aed` (hover `#4c1d95`) or `#1477e6` (`[data-group]`)
  - Table action bars: dark blurred pills `#202535` / `#20242ce8` / `#242426fa`, green `#128548` Axis FAB & `#118948` axis insert bar

### 2.5 Motion, Spring Curves & Reduced Motion
- `--lg-spring`: `cubic-bezier(0.32, 0.72, 0, 1)`
- `--lg-spring-pop`: `cubic-bezier(0.34, 1.32, 0.64, 1)`
- Tablet button press: `background-color .18s var(--lg-spring), color .18s var(--lg-spring), transform .16s var(--lg-spring-pop)`; `:active { transform: scale(0.93) }`
- Ribbon panel content fade: `tablet-fade .18s ease-out` (opacity `0 → 1`)
- Popovers/modals/sheets: `tablet-reveal .22s var(--lg-spring-pop)` (`opacity: 0; scale(.95)` → `opacity: 1; scale(1)`)
- Tablet mode lens slide: `transform 280ms var(--lg-spring), width 280ms var(--lg-spring)`
- Phone tool capsule expand/collapse: `width 280ms var(--lg-spring)`; chevron rotates `180deg ↔ 0deg` (`240ms cubic-bezier(.2, .75, .25, 1)`); tools fade `opacity 140ms ease`
- Sidebar drawer/dock: `transition-[width,transform,opacity] duration-200 ease-out`
- `@media (prefers-reduced-motion: reduce)`: forces all transitions/animations to `0.01ms !important` and disables smooth column scrolling.

---

## 3. Responsive Architecture, Breakpoints & Shell States

### 3.1 Form-Factor Detection (`src/App.tsx`)
| Mode | Condition |
|---|---|
| `isPhone` | `window.innerWidth < 640` |
| `isTablet` | `!isPhone && window.matchMedia('(any-pointer: coarse)').matches` |
| `isDockedWorkspace` | `!isTablet && window.innerWidth >= 1024` |
| `isDrawer` | `!isPhone && !isDockedWorkspace` (all tablets + narrow desktops `640–1023px`) |

### 3.2 CSS Breakpoints (`src/index.css`)
| Breakpoint | Behavior |
|---|---|
| `<= 350px` | Compacts phone tool buttons (`gap: 2px; font-size: 12px; padding-inline: 3px; svg width: 16px`) |
| `<= 540px` | Tighter ribbon header/tabs/groups padding; compact font select `119px` → `92px` |
| `<= 639px` / `>= 640px` | Phone vs Desk gutters (`0.75rem` → `1.5rem`); phone desk `padding-top: 62px`, `padding-bottom: max(76px, calc(env(safe-area-inset-bottom) + 68px))` (`0` for canvas) |
| `<= 740px` | Tablet top/bottom docked toolbar removes gap, hides `Redo stroke` from main pill, exposes `.compact-redo` in overflow menu |
| `<= 760px` | Tablet header hides `Pages` word (keeps `1/N`), collapses `Notes` to `44px` icon-only (`font-size: 0`), island padding `3px`, tab padding `10px` (`13px`), title `15px` |
| `max-height: 795px` | Tablet left/right docked toolbar makes `.stroke-history` sticky at bottom, hides `Redo stroke`, exposes `.compact-redo` |
| `<= 1000px` / `>= 1001px` | Tablet save pill hides text label `<= 1000px` (icon only); `>= 1001px` uses `min-width: 132px` showing full status text |
| `>= 1024px` (`lg:`) | Sidebar transitions from `fixed` overlay to `relative` docked column |
| `(pointer: coarse)` | Enforces `44×44px` minimum on sidebar actions, create/shortcut buttons, notes toggle, page bar, ribbon tabs/commands, zoom controls, pen toolbar buttons; forces `font-size: 16px` on search input (no iOS zoom); `.notes-row-actions` always `opacity: 1`; compact ribbon height `53px` → `56px` |

### 3.3 App Shell States (`src/App.tsx`)
1. **Initial Loading (`isLoading`)**: Centered pulsing `40×40px` `rounded-2xl` gradient (`from-violet-600 to-pink-500`) + `"Opening Aura Notes Studio..."`.
2. **Offline Account Choice (`offlineChoice`)**: Shown when session check returns `unavailable` with a cached offline account ID:
   - Heading: `"Account verification unavailable"`
   - Body: `"If this is your device, you can open the account notes saved here. Sync resumes when Aura Notes verifies your account."`
   - Actions: Primary violet `"Open cached account notes"` + outlined `"Open device notes"`.
3. **Top Status/Alert Banners** (stacked above workspace):
   - Offline cached account (`role="status"`, `bg-amber-100 text-amber-950`): `"Showing cached account notes. Sync is paused until your account is verified."` + `"Check account"` button.
   - Save error (`role="alert"`, `bg-rose-100 text-rose-950`): `"A change could not be saved on this device."` + `"Retry saving"` button.
4. **Empty Workspace** (no writable note selected): Floating top-left `Notes` toggle, `"No Note Selected"`, `"Create a new note or select an existing one from the sidebar to begin typing or drawing."`, primary violet `"Create New Note"` CTA.

### 3.4 Editor Header Variants
- **Desktop (`workspace-editor-header`)**: Full-width frosted top bar (`z-20`, `gap: 10px`, `padding: 6px max(14px, safe-area)`):
  - Left: `Notes` toggle (`PanelLeft` + `"Notes"`, `aria-expanded`)
  - Center: Note title `<input>` (`flex: 1`, `min-height: 38px`, `17px` weight `650`, placeholder `"Untitled Note"`, `enterKeyHint="done"`)
  - Right: `NotePageBar` pill.
- **Tablet (`workspace-editor-header[data-tablet]`)**: Transparent overlay (`top: 8px; z-index: 25`) over a `76px` gradient optical veil (`[data-writing-edge]::before`), split into **3 floating Liquid Glass pill islands** (`border-radius: 9999px`):
  - **Leading island** (`max-width: 340px`): `Notes` toggle + Note title input (`min-height: 44px`, `16px` weight `600`).
  - **Center island** (`.tablet-modes`): Portaled ribbon mode tabs with animated sliding `.ribbon-tab-lens`.
  - **Trailing island**:
    1. Save/Sync status pill (`.tablet-save`, opens `SyncModal`; warning tint light `#c54a28` / dark `#ffb89b`), priority order:
       - `saveError`: `CircleAlert` + `"Save failed"`
       - `isSaving`: `RefreshCw` + `"Saving"`
       - `!online || offlineAccountId`: `CloudOff` + `"Offline"`
       - `syncError`: `CircleAlert` + `"Sync failed"`
       - `isSyncing`: `RefreshCw` + `"Syncing"`
       - default: `Check` + `"Saved on device"`
    2. `PhonePagePicker` trigger (`Pages 1/N`)
    3. Focus Mode button (`Maximize`/`Minimize`, `aria-label="Focus mode"` / `"Exit focus mode"`).
- **Tablet Focus Mode (`main[data-tablet-focus]`)**: Hides leading island, center island, trailing siblings (keeps Exit Focus anchored top-right `10px`), toolbar shell, zoom capsule, and top veil; resets desk insets to `0` and inner vertical padding to `16px`. Exits via button or `Escape`.
- **Phone (`phone-editor-header`)**: Single floating capsule (`top: 6px; inset-inline: max(10px, safe-area); z-index: 25; border-radius: 9999px`): `ChevronLeft` + `"Notes"` back button, Note title input (`min-height: 44px`, `16px` weight `650`), `PhonePagePicker`.
- **Backdrop inerting**: When `showPhoneNotes` or `showTabletDrawer` is true, `<main>` receives the HTML `inert` attribute.

### 3.5 Virtual Keyboard & Safe Area Handling (`src/utils/useKeyboardViewport.ts`)
- Custom CSS properties: `--app-safe-top`, `--app-height` (dynamic `visualViewport.height` fallback `100dvh`), `--app-top`, `--app-bottom`, `--phone-surface-color` (matches active page/desk color on phone for rubber-band chrome), `--phone-toolbar-reserved-bottom` (WebKit bug #313800 workaround for standalone portrait iOS PWAs).
- Keyboard open detection: unzoomed (`|scale - 1| < 0.05`), focus on text-accepting element, `fullHeight - viewport.height > 100`. Touch WebKit defers measurement by 1 `rAF`.
- When `#root[data-keyboard-open="true"]`:
  - Pins `#root` (`position: fixed; inset-inline: 0; top: var(--app-top); height: var(--app-height)`).
  - Hides `[data-ink-ui="stylus-status"]`, `[data-ink-ui="zoom-controls"]`, `[data-ink-ui="floating-tools"]`, and `.note-page-bar`.
  - Docks `.phone-toolbar-shell` directly above keyboard (`position: relative; order: 1; padding-block-end: 4px`).
  - Expands `.note-desk-inner` bottom padding to `max(120px, calc(var(--app-height, 50dvh) * 0.45))`.
  - Anchors `.phone-pages` dialog `bottom: var(--app-bottom, 0px)`.
- **Caret auto-scroll (`revealFocused`)**: Observes `.note-desk` via `ResizeObserver` + `input`/`selectionchange`, keeping active box or caret within `topMargin = min(16, 10% height)` and `bottomMargin = min(36, 20% height)`.

---

## 4. Navigation, Sidebar, Hierarchy & Organization

### 4.1 Sidebar Presentation Modes (`src/components/Sidebar.tsx`)
- **Desktop Docked**: `w-80` (`320px`) left column, `border-r`, expands with Miller columns: `min(320 + (columns - 1) * 248px, 78vw)`. Collapses to `w-0 -translate-x-full opacity-0`.
- **Tablet / Narrow Drawer (`isDrawer`)**: Floating Liquid Glass card (`border-radius: 28px`, inset `10px` from top/bottom/left safe areas, `z-40`), width `min(320 + (columns - 1) * 248px, calc(100vw - 20px))`. Scrim: `bg-black/20 backdrop-blur-[4px] z-30`. Auto-focuses close `X`; `Escape` or backdrop tap closes and returns focus to `Notes` toggle.
- **Phone (`.phone-notes`)**: Full-screen overlay replacing editor:
  - Header: `Aura Notes` (`22px`, weight `650`, `-0.04em` tracking) + note count (`N note(s)`), `"Templates"` frosted pill (`border-radius: 14px`).
  - Search bar: `min-height: 48px`, `16px` font.
  - Bottom-right floating `"New note"` button: purple gradient `linear-gradient(155deg, #7544b5, #57328f)`, `border-radius: 15px`, `min-height: 44px`.
  - Bottom shortcut bar (`.notes-list-shortcuts`): `44×44px` icon-only glass buttons (`Settings`, `New folder`, `Download App on Home Screen`).
  - Column 0 shows `"Pinned"` and `"Recent"` section headers when not searching. Active row: `border-radius: 16px`, `--lg-lens`, violet ring (`rgb(124 75 193 / 28%)`, dark `rgb(225 204 255 / 32%)`). Restores scroll position & focus on return.

### 4.2 Search, Tag Filter Strip & Smart Folders (`Sidebar.tsx`, `SmartFolders.tsx`)
- **Search input**: `"Search notes or scribbles…"` (`type="search"`). Matches title, tags, body text, and saved OCR `recognizedText`. Opening a search result jumps straight to the first matching page (`findPage(note, query)`).
- **Tag filter chips** (shown if `allTags.length > 0`): Horizontal scrollable pills (`min-h-[44px] min-w-[44px]`), `"All"` + unique tags. Active chip combines color (`bg-violet-100 text-violet-700` / dark `bg-violet-900/40 text-violet-300`), ring (`ring-1 ring-violet-500/60`), and `aria-pressed="true"`.
- **Smart Folders (`SmartFolders.tsx`)**:
  - Trigger: `FolderSearch` `18px` icon button (`44×44px`) inside search bar.
  - Dialog (`<dialog className="note-tools">`): Lists saved local filters (`localStorage['aura.smartFolders.' + (namespace ?? 'local')]`), each clickable to apply query+tag with `X` delete button; `"Show all notes"` reset; when query or tag is active, shows current criteria + name input (`maxLength={80}`) + `"Save smart folder"` button. Error alert: `"Could not save on this device."`.

### 4.3 OneNote-Style Miller Columns
- Default 1 column (`All notes`). Clicking a folder appends a subfolder column on the right and smoothly scrolls horizontally. Auto-opens ancestor columns when selecting a nested note.
- Multi-column widths (`data-multi-column="true"`):
  - Desktop/Tablet: column 0 = `264px`, subfolder columns = `248px`.
  - Phone (`<= 639px`): column 0 = `46vw` (`min-width: 168px`), subfolder columns = `56vw` (`min-width: 196px`).
- Filtering/searching collapses to 1 flat column with `CornerDownRight` `"in <ParentTitle>"` breadcrumbs.
- **Subfolder header (`min-height: 44px`)**: `ChevronLeft` close/back, truncated folder title, `.folder-count-badge` (`22×20px`, `11px` bold), `FolderPlus` (`"New subfolder"`), `Plus` (`"New note in <folder>"`).
- **Empty states**: Folder `"Drop notes here"`, Root with notes `"No notes found"`, Root empty `"No notes yet"`.

### 4.4 Drag-and-Drop Grouping & Folder Modals
- **Desktop**: Native HTML5 Drag & Drop (`application/x-aura-note-id`).
- **Touch / Pen**: Custom **350ms long-press** (cancels if moved `>= 10px` before activation; disables native `draggable` on coarse pointers; `Escape` cancels; `350ms` post-drop click suppression). Floating `.note-drag-ghost` pill (`max-width: 240px`, `14px` above pointer, `z-80`).
- **Visual cues**: Dragged row `opacity: 0.45`. Valid drop target: violet tint (`rgb(124 75 193 / 12%)`, dark `rgb(167 139 250 / 16%)`) + `inset 0 0 0 2px #7c3aed` (dark `#c4b5fd`).
- **Drop rules**:
  - Onto **Folder**: moves item into folder and opens its column.
  - Onto **Another Note**: opens `"Create folder"` modal (`"Group these notes together in a new folder."`, default `"New Folder"`) and groups both notes inside.
  - Onto **Root Drop Zone** (`.notes-root-drop-zone`, dashed pill `"Drop here to move to top level"`, shown when dragging a nested item) or empty column space: moves to that column's parent.
- **Folder Create/Rename Modal** (`.lg-modal-card max-w-sm rounded-3xl`): Titles `"Create folder"` / `"Rename folder"`, fallback `"Untitled Folder"`.

### 4.5 Row Actions, Confirmations & `TagEditor`
- **Desktop/Tablet**: `Ellipsis` button (`44×44px`, toggles to `X`; `Escape` restores focus) opens inline `.notes-row-actions-panel`:
  - Notes: `Edit tags`, `Export note` (`.md`), `Pin to top`/`Unpin` (amber highlight + ring), `Delete note`, `Move to folder…` `<select>`.
  - Folders: `Rename folder`, `Pin`/`Unpin`, `Delete folder`, `Move to folder…` `<select>`.
- **Phone**: `Ellipsis` opens bottom sheet `<dialog className="phone-pages phone-note-actions">` with full-width `44px` rows + expandable `Move to folder…` + inline `TagEditor` + destructive red Delete (`#b91c1c` / dark `#fca5a5`).
- **Delete confirmations**: Note: `'Delete "<title>"?'`; Folder: `'Delete folder "<title>"? Notes inside will be moved up one level.'` (promotes direct children).
- **`TagEditor.tsx`**: `MAX_TAGS = 12`, `MAX_TAG_LENGTH = 24`, strips leading `#`, case-insensitive dedupe. Counter `X/12`, empty copy `"No tags yet. Tags make notes easy to filter in the sidebar."`, input `"Add a tag…"`, violet `+`, up to `6` matching unused `"Existing tags"` suggestion chips.

### 4.6 Note Templates (`src/utils/templates.ts`)
Menu header `"New from template"` shows user custom templates first (`isTemplate: true`, description `"From your notes"`, deep-cloned titled `<title> copy`), then 5 built-ins:

| ID | Name | Description | Accent | Tags | Initial Content |
|---|---|---|---|---|---|
| `blank` | Blank Note | Start from a clean page | `#3b82f6` | `[]` | Empty |
| `meeting` | Meeting Notes | Agenda, decisions, and action items | `#8b5cf6` | `['Meeting']` | Date/Attendees, Agenda, Discussion, Decisions, Action Items |
| `daily` | Daily Journal | Reflect, plan, and capture the day | `#10b981` | `['Journal']` | Grateful for (3), Today's focus, Notes & ideas, Tomorrow |
| `sketch` | Sketch Pad | Blank canvas for stylus drawing | `#f59e0b` | `['Sketch']` | Empty canvas (`title: 'Sketch'`) |
| `checklist` | Checklist | A simple task list | `#ef4444` | `['Tasks']` | 3 `☐` list items |

---

## 5. Ribbon, Contextual Tabs & Movable Toolbars

### 5.1 Tabs & Contextual Auto-Switching (`src/components/NoteRibbon.tsx`)
- **Desktop/Phone order**: `Home`, `Insert`, `Page Layout`, `Draw` (default: `Insert`).
- **Tablet order & labels**: `Draw`, `Type` (`Home`), `Insert`, `Paper` (`Page Layout`) (default: `Draw`).
- **6 Contextual Selection Tabs** (appended dynamically; `' Tools'` suffix stripped on tablet): `Picture Tools`, `Table Tools`, `Text Box Tools`, `Ink Tools`, `Selection Tools`, `Arrow Tools`.
- **Auto-switching**: Entering `textEditing` switches to `Home`/`Type`; changing `selection.target` switches to `selection.tab`; stylus touching canvas (`drawRequest`) switches to `Draw`.
- Tablist keyboard support: `ArrowLeft`, `ArrowRight`, `Home`, `End`.

### 5.2 Tab Contents
- **Home / Type (`FormatToolbar.tsx`)**: Clipboard (`Paste`, `Cut`, `Copy`), Font (`Family`, `Size`, `Undo`/`Redo`, `B`/`I`/`U`/`S`, `Sub`/`Sup`, `Text color & highlight`, `Clear formatting`), Paragraph (`Bullets`, `Numbering`, `Outdent`, `Indent`, `HR`, `Left`/`Center`/`Right`/`Justify`), Styles (`Body`, `H1`, `H2`, `Quote`).
  - *Tablet Quick Bar*: `Undo`, `Redo`, `Style` select, `U`, `B`, `I`, `Bullets`, `Numbering`, `Colors`, `More ⌄` (opens `.tablet-format-options` glass popover `max-width: 640px`, `border-radius: 26px`).
  - *Phone Typing Bar* (`keyboardOpen && textEditing`): `B`, `I`, `Bullets`, `Numbering`, `More`, `Done`.
- **Insert**: Objects (`Text Box`, `Table` popover `Rows 1–20` default `3` × `Cols 1–10` default `3`), Files (`Picture`, `Scan`, `PDF`), Arrows (`Straight arrow`, `Curved arrow`).
- **Page Layout / Paper**: Shows `"PDF pages keep their original layout."` for PDF pages. Otherwise: Layout (`Portrait`, `Landscape`, `Canvas`), `PAGE_COLORS` (9 swatches, `18×18px`, `border-radius: 5px`), Ruling (`Blank`, `Ruled`, `Grid`, `Dotted`).
- **Draw**: Renders `PenToolbar` drawing controls.
- **Error Banner (`.ribbon-message`)**: `color: #9f1239; background: #ffe4e6; padding: 5px 12px; font-size: 12px; role="alert"`.

### 5.3 Desktop vs Tablet vs Phone Toolbars
- **Desktop (`workspace-ribbon`)**: Top tab row (`min-height: 36px`), right `Text tool` toggle + compact/expand chevron (`53px` compact / `56px` coarse pointer vs `88px` expanded).
- **Tablet 4-Edge Dockable Pencil Palette (`TabletTools.tsx`, `localStorage['aura.tablet.tools.v1']`)**:
  - **Edges**: `top` (`top: 66px`, desk `pad-top: 138px`), `bottom` (`bottom: max(12px, safe-bottom)`, desk `pad-bottom: 112px`, zoom capsule moves to `bottom: 88px`), `left` / `right` (`width: 56px`, `top: calc(50% + 28px)`, `left/right: 10px`, desk inset `68px`, popovers open `10px` inward).
  - **Grip (`DockHandle`, `44×44px`, `GripVertical`)**:
    - Drag (`>= 16px`): shows floating `.dock-target` snap pill (`"Move to <edge>"`, gradient violet/indigo) at nearest edge and snaps on release.
    - Single tap (`280ms` disambiguation or keyboard): opens `DockSettings` popover (4 edge options + `"Liquid glass"` toggle).
    - Double-tap (`<= 280ms`): swaps back to previous tool (restores tool + color + width).
  - **Direct Buttons (`44×44px` circular)**: `Fountain pen`, `Ballpoint pen`, `Highlighter`, `Eraser`, `Select`, `More drawing tools (...)` (hosts `Redo` on narrow/short screens, `Stylus only`, `Toolbar options`, `Convert to text`, `Pen presets`, `Pen diagnostics`, `Clear handwriting`), **4 Favorite Slots**, Ink Color, Pen/Eraser Size, Undo, Redo.
  - **4 Favorite Slots**: Default colors `#1e293b`, `#2563eb`, `#dc2626`, `#059669`. Slot storing `{ color, tool?, width? }` displays a `12px` white `Star` inside the `20px` dot; active favorite displays `2px` outline ring (`3px` offset) + `14px` `Check` badge + `aria-pressed="true"`. Saved via `"Replace a favorite"` inside Ink Color popover (`"Include tool and width (N px)"` checked by default, slots `1–4`).
  - **Popovers**: Only 1 open at a time, clamped `10px` inside viewport edges via `ResizeObserver`; `Escape` dismisses and restores focus to trigger.
- **Phone Collapsible Capsule (`.phone-tool-capsule`)**:
  - Collapsed: `48×48px` circle with purple chevron. Expanded: `width: min(100%, 24rem)` containing `Type`, `Draw`, `Insert`, `More`, collapse chevron. Auto-collapses on canvas `pointerdown` or `Escape`.
  - `.phone-ribbon-panel` (`border-radius: 24px`) above capsule: `Draw` quick strip (`Pen`, `Eraser`, Tool dropdown, Color, Undo, `Ellipsis`), `Insert` sheet (`max-height: min(42dvh, 220px)`), `More` sheet (all tabs + **Page zoom** group).

---

## 6. Page Surfaces, Layouts, Zoom, Pan & Z-Order Layering

### 6.1 Page Geometry (`src/utils/pageLayout.ts`)
| Layout | Dimensions / Growth Formula | Notes |
|---|---|---|
| `portrait` (default) | `794 × 1123` CSS px (A4 @ 96 dpi) | Grows vertically if text exceeds `1123px` |
| `landscape` | `1123 × 794` CSS px | Grows vertically if text exceeds `794px` |
| `canvas` (endless) | Base `390 × 844`; `width = ceil(max(390, contentRight) + 195)`, `height = ceil(max(844, contentBottom) + 422)` | Text column width `390px`, `paddingTop = paddingLeft = 96px`; transparent bg (inherits desk dots unless tinted) |
| PDF Page (`pdfImage`) | Keeps original layout | `fixedPaper = true`, image at `z-index: -20`, `object-fit: contain` |

- **Orientation shrink scaling**: Switching from wider page to portrait/landscape uniformly scales ink `(x, y)` by `nextSize.width / contentRight` when `contentRight > nextSize.width` (single undo commit, clears selection). Entering/leaving `canvas` resets zoom to `100%` and scroll to `(0, 0)`.

### 6.2 Page Colors, Dark Tinting & Ruling Patterns (`src/utils/inkBackground.ts`)
- **Desk pattern**: Dot grid `1px` every `18×18px` (`rgba(15,23,42,0.07)` light / `rgba(255,255,255,0.055)` dark). Desk scrollbars: `14×14px` (min thumb `42px`).
- **Paper border**: `radius: 2px` (`10px` on tablet), `outline: 1px solid rgba(15,23,42,0.09)` (dark `rgba(255,255,255,0.08)`), deep drop shadow.
- **9 `PAGE_COLORS`**: `undefined` (Default: `#fffefb` / dark `#1c1c1f`; tablet `#fffdf8` / `#201f26`), `#faf7f0` (Ivory), `#f0e9dd` (Sand), `#e6ecdf` (Sage), `#e2eaed` (Mist), `#e7e8ea` (Smoke), `#e9e6f0` (Lavender), `#f2e4e1` (Blush), `#ecdfd5` (Clay).
- **Adaptive dark tinting**: When `isLightInk()` luminance `> 0.45`, sets `data-page-tone="dark"` mixing `30%` page color with `#121214` (fallback `#26282c`) and forcing text `#f2f3f5`. Dark ink sets `data-page-tone="light"` with text `#1f2430`.
- **Tablet dark-sheet ink lifting** (untinted dark sheet, saved hex untouched): Lifts non-highlighter dark strokes visually: `amount = max(0, 1 - max(r,g,b)/180)`, channel → `round(c + (255 - c) * (0.35 + 0.5 * amount))`.
- **4 Ruling Backgrounds (`32×32px` CSS patterns)**:
  - `none` — Blank
  - `ruled` — Horizontal `1px` `rgba(100,116,139,0.22)`
  - `grid` — Horizontal + vertical `1px` `rgba(100,116,139,0.22)`
  - `dotted` — Radial dot `1.2px` `rgba(100,116,139,0.38)`

### 6.3 Zoom, Pan & Bitmap Resolution
- **Zoom limits**: A4 `25%–400%` (`0.25–4.0`); Endless Canvas `25%–600%` (`0.25–6.0`). Step button: `×1.15` / `÷1.15`.
- **Fit logic**: A4 fits width with `24px` gutter (`min(1, (vw - 48) / pageW)`); Canvas fits content (`min(1, rw/sw, rh/sh)`). Tablet `ResizeObserver` keeps auto-fit across rotation/Split View/docking unless manually zoomed.
- **2-finger pinch/pan**: Pinch engages after distance delta `>= max(12px, startDist * 0.08)` (prevents accidental zoom jitter while panning). Anchors midpoint; aborts any active 1-finger ink/selection drag.
- **1-finger pan + inertia**: Active when `isStylusOnly` or tool is `text`/`select` (unless hitting handle/arrow/cell or holding `> 260ms` inside `contenteditable`). Tap slop `7px`. Velocity clamped `[-3, 3] px/ms`, exponential decay `tau = 180ms`, stops `< 0.025 px/ms` (starts if `>= 0.06 px/ms` & idle `< 90ms`).
- **Desktop wheel**: `Ctrl/Meta + Wheel` zooms via `exp(-delta * 0.0025)`; Canvas plain wheel zooms via `exp(-delta * 0.0015)`.
- **Zoom capsule UI** (`data-ink-ui="zoom-controls"`, hidden on phone & keyboard open): `-`, `%` (click resets to `100%`), `+`, divider, Fit Width/Content.
- **Bitmap resolution**: `desired = min(3, dpr * zoom)`. A4 `scale = max(1, desired)`. Canvas `scale = max(0.2, min(desired, 3072/w, 3072/h))`. Re-rasterizes `140ms` after zoom settles.

### 6.4 Z-Order Layering Stack (`src/utils/pageLayers.ts`)
Inside isolated `.note-paper`:
- PDF background: `-20`
- Back picture (`data-picture-layer="back"`): `-11`
- Back ink (`stroke.layer === 'back'`): `-10`
- Text boxes / tables / inline objects: `0`
- Front ink (`stroke.layer === 'front'`, default): `30`
- Hover overlay: `34`
- Arrows (`NoteArrowLayer`): `35` (handles `36`)
- Front picture (`data-picture-layer="front"`): `37`
- Selection overlay: `40`, Text width / table resize handles: `41`, SE scale knob: `42`, Table touch controls: `43`, Arrow hint: `45`
- Explicit `layerOrder: string[]` (`object:<id>`, `ink:<id>`, `arrow:<id>`) assigns negative ranks `i - len - 20`. `stepLayers(items, 'front' | 'back')` shifts each selected run across exactly 1 neighbor. Interleaved ink splits into cropped offscreen canvases capped at `4096px` side and `16M / runs.length` pixels.

---

## 7. Handwriting Engine, Stylus & S-Pen Hardware Experience

### 7.1 Tools, Pressure Curves & Rendering (`src/utils/inkSmoothing.ts`)
| Tool | Blend / Opacity | Cap / Join | Width Formula (`getPressureWidth`) |
|---|---|---|---|
| `fountain` (default) | `source-over`, `1.0` | `round` / `round` | `base * (0.2 + 1.6 * pressure^1.3)` |
| `pen` (Ballpoint) | `source-over`, `1.0` | `round` / `round` | `base * (0.5 + 0.9 * pressure)` |
| `highlighter` | `multiply`, `0.35` (saved `0.4`) | `square` / `miter` | Fixed `base * 2.8` (no pressure) |
| `eraser` | `destination-out` | `round` / `round` | Radius `eraserWidth` px (rendered `×2.5`) |

- Missing/zero pressure defaults to `0.5`.
- **Live incremental rendering**: Midpoint quadratic Bézier spline (`mid(p[i-1], p[i]) → quadTo(p[i]) → mid(p[i], p[i+1])`), holding final half-segment until lift so translucent ink never double-draws. Uses `getCoalescedEvents()` batched to `rAF`. Single-point tap draws filled circle `r = max(1, pressureWidth * scale / 2)`.
- **Eraser modes**:
  - `object`: Removes entire vector stroke intersecting circle `eraserWidth`.
  - `pixel`: Splits stroke segments against radius `eraserWidth + padding` (`width * 1.4` highlighter, `width / 2` pens), interpolating exact intersections into `${baseId}~e${index}` strokes.

### 7.2 Presets & Palettes (`PenToolbar.tsx`, `SPenQuickMenu.tsx`, `SettingsModal.tsx`)
- **Pen sizes**: Presets `2px` (Fine), `4px` (Regular), `7px` (Medium), `12px` (Bold); Settings slider `1–16px` (step `1`); Selected ink width input `1–120px`.
- **Eraser sizes**: Presets `12px`, `24px`, `36px`, `56px`; Settings slider `8–64px` (step `4`).
- **`INK_PALETTE` (10 + custom `<input type="color">`)**: `#ffffff` (Pure White), `#e2e8f0` (Platinum), `#1e293b` (Charcoal), `#000000` (Pure Black), `#2563eb` (Ocean Blue), `#1e3a8a` (Midnight Navy), `#059669` (Emerald), `#dc2626` (Crimson), `#7c3aed` (Violet), `#d97706` (Amber).
- **`HIGHLIGHTER_PALETTE` (6 + custom)**: `#fef08a` (Yellow), `#86efac` (Green), `#93c5fd` (Blue), `#d8b4fe` (Purple), `#f472b6` (Pink), `#fdba74` (Orange).
- **Settings quick palette (8 + custom)**: `#1e293b`, `#000000`, `#2563eb`, `#7c3aed`, `#059669`, `#dc2626`, `#d97706`, `#ffffff`.

### 7.3 Writing Options (`src/utils/writing.ts`, `localStorage['aura.writing']`)
1. `pressure` (default `true`): `"Pen pressure"` — when off, forces `0.5`.
2. `smoothing` (default `false`): `"Smooth on lift"` — 3-point Laplacian pass `(a + b - 2p) / 4`, max shift `1.5px`, skipped at sharp corners `(p-a)·(b-p) <= 0` and on highlighter.
3. `shapes` (default `false`): `"Snap shapes"` — single-stroke recognition on lift (`>= 3 pts`, non-highlighter):
   - **Line**: span `>= 36px`, resampled 24 pts, `length < span * 1.12`, max deviation `<= clamp(3, 12, span * 0.065)`.
   - **Closed shapes** (`>= 4 pts`, resampled 65 pts, `min(w,h) >= 24px`, gap `<= min(len*0.14, hypot(w,h)*0.29)`):
     - **Triangle / Rectangle**: Corner split up to 4 vertices (`tol = clamp(3, 18, size*0.10)`), min edge `4*tol`, perimeter ratio `±0.22`, cosine limits (`<= 0.38` 4-gon, `<= 0.93` 3-gon). Rectangles orthogonalized & axis-snapped within `0.1 rad` (~5.7°). Vertices duplicated so renderer draws sharp corners.
     - **Oval / Circle** (`>= 8 pts`): PCA tilt, trimmed bounds, `min(rx,ry) >= 10px`, residual `<= 0.36`, MSE `<= 0.011`, winding `2π ± 0.95 rad`. Exact circle if `|rx - ry| < 0.13 * max(rx, ry)`. Emits 65 pts.
     - Fallback polygon pass at `tol * 1.4` if oval fails.
4. `enclosed` (default `false`): `"Lasso only enclosed ink"` — requires full stroke containment inside lasso polygon.

### 7.4 Palm Rejection & Stylus-Only Rules
- `canvas.ink-canvas` & `.note-desk` preserve `touch-action: none` and `-webkit-touch-callout: none`.
- **Stylus-Only ON (default)**: Stylus inks immediately (auto-switching out of `text` to Draw); 1 finger pans/taps/selects; 2 fingers pinch/pan.
- **Stylus-Only OFF**: 1 finger draws (when drawing tool active outside `contenteditable` / arrow mode); 2nd finger aborts active 1-finger stroke (`abortActiveCanvasDrag()`).
- Active stylus guard suppresses finger `touchstart`/`touchmove` and momentum while stylus tip is down; filters `touchType === 'stylus'`.

### 7.5 S-Pen Hardware Gestures & Quick Palette (`spenDetection.ts`, `spenGesture.ts`, `SPenQuickMenu.tsx`)
- **Signals**: Pointer `buttons & 4` (S Pen barrel), `buttons & 2` (secondary), `buttons & 32` (`BUTTON_STYLUS_PRIMARY`), `button` in `{1, 2, 5}`; Android 14+ keys `keyCode 308/309` (`KEYCODE_STYLUS_BUTTON_PRIMARY/SECONDARY`); Samsung hover quirk `buttons === 1 && pressure === 0` (`>= 2` hover samples, `>= 100ms` after tip lift).
- **State machine**:
  - **Hold to erase**: Hold `>= spenHoldEraseMs` (default `250ms`, slider `120–600ms` step `10ms`) arms momentary eraser; release commits 1 undo step. Samsung hover hold without tip contact toggles tool persistently on release.
  - **Single hover click**: `< spenHoldEraseMs`, `450ms` window toggles between `eraser` and `lastWritingTool`.
  - **Double press (`<= 450ms`)**: Opens `SPenQuickMenu` near stylus position (toggleable via `spenDoublePressOpensMenu`).
  - **Safeguards**: `80ms` contact barrel drop debounce; non-iPad dropped `pointerup` auto-commits after 2 consecutive `pressure === 0` samples.
  - **Audio feedback**: WebAudio sine chime (`70ms`, gain `0.08 → 0.001`): Eraser armed `360Hz → 200Hz`; Pen restored `720Hz → 980Hz`.
  - **Diagnostic Log**: Ring buffer `300` samples (displays latest `60`, throttled `120ms`), copy/download `.txt`/clear.
- **`SPenQuickMenu.tsx`**: Floating `320px` palette (`28px` radius, `max-w-[calc(100vw-2rem)]`, `max-h-[calc(100dvh-2rem)]`), positioned at `(x + 15, y - 40)` clamped `16px` inside viewport. Sections: 2×2 Pen Type grid, Color palette + custom picker + hex readout (hidden when Eraser), Thickness presets (`2/4/7/12px`) or Eraser Mode (`Object`/`Pixel`) + Eraser Size (`12/24/36/56px`).

---

## 8. Object Selection, Transforms & Arrows/Connectors

### 8.1 Marquee Selection & Hit Testing (`inkSelection.ts`, `SelectionOverlay.tsx`)
- **3 modes (`SelectMode`)**: `rect` (default), `ellipse`, `lasso` (points sampled `>= 2px`). Purple dashed overlay (`fill: rgba(124,58,237,0.10)`, `stroke: #7c3aed`, `1.5px`, `dasharray: 5 4`).
- **Stroke capture**: Touches marquee (or strictly enclosed if `writing.enclosed` in lasso). Pulls entire `groupId`.
- **Text Box / Table / Picture capture**: Requires **all 4 bounding corners** inside marquee.
- **Tap/Hold**: Tap slop `7px`. Mouse hover (`4/zoom` px) previews dashed frame + handles. Touch single-tap selects non-table text box; double-tap (`<= 350ms`, `<= 24px`) edits box/places caret or adds new box on blank paper; `1000ms` hold selects ink/picture/table; `480ms` hold on blank paper opens Paste menu (`Paste image or table`); `450ms` hold on table cell opens `CellActionMenu`.

### 8.2 Transform Handles, Snapping & Object Action Bar
- **Frame**: Dashed `2px` `#7c3aed` border + `5%` violet tint.
- **Move**: Starts after `5px` travel. Edge-snapping (`snapObjectMove`, `10/zoom` px tolerance) aligns L/R/T/B edges against neighboring objects on overlapping perpendicular spans.
- **Corner Resize (`nw/ne/sw/se`)**: `24×24px` handles (uniform diagonal scale `0.05–20×`; controlled text box `0.3–min(4, limit)`). Hidden for tables (use SE `44×44px` `.text-scale-knob`).
- **Rotate Grip**: Circle centered `-44px` above frame (`-72/zoom` for tables), continuous `atan2`.
- **Text Width Handle**: `44×44px` target (`10×28px` purple pill) on right midpoint of sole text box; reflows width (`48px–8192px` or paper edge) without scaling font.
- **Object Action Bar** (`-48px` below frame, `-80px` for tables; mirrored in contextual ribbon): count badge, `Edit text`/`Edit table`, `Group ink`/`Ungroup ink`, Picture (`Replace`, `Save`, `Share`, `Rotate 90°`, `Width`), Text (`Width`, PDF download links), Ink (`Color`, `Width 1–120px`), `Front`/`Back` 1-layer step, `Delete` (confirms for text boxes/tables).

### 8.3 Arrows & Connectors (`NoteArrowLayer.tsx`, `noteArrows.ts`)
- **Kinds**: `straight` (line) and `curved` (quadratic Bézier; default bend offset `0.22 * length` perpendicular from midpoint).
- **Creation**: Activate from `Insert` tab (banner: `"Drag from one element to another — ends snap to boxes, tables and pictures · Esc to cancel"`). Drag `>= 12px` creates, selects, and exits arrow mode. Default color = `penColor`, width = `max(2, penWidth)`.
- **Edge Snapping**: `ARROW_SNAP_DISTANCE = 16px` page space; assigns stable `data-note-id="obj-<uuid>"` to text boxes, tables, images, and PDF chips. Snaps to nearest edge midpoint (`left/right/top/bottom`) in local coordinates and follows objects dynamically through move/resize/rotate.
- **Arrowhead**: Filled triangle, `headLength = max(9, width * 3.2)`, `halfWidth = headLength * 0.4`; shaft stops `0.85 * headLength` early.
- **Manipulation**: Hit stroke `max(28/zoom, width + 14)` px. Touch tap or `1000ms` hold (`< 8px` drift) selects. Dragging selected shaft detaches both anchors and moves freely. `44×44px` inversely-scaled handles: `Move tail`, `Move arrowhead`, `Adjust curve` (violet-tinted).
- **`Arrow Tools` tab**: Switch `straight`/`curved`, `Arrow color`, `Arrow width (1–40px)`, `Front`/`Back` layer step, `Delete arrow` (`Delete`/`Backspace` shortcut).

---

## 9. Text Boxes, Rich Text Editing & Media

### 9.1 Text Box Lifecycle & Media Constraints (`TextEditor.tsx`, `noteHtml.ts`)
- Positioned `<div data-note-positioned="true">` with `{ left, top, width, scale, rotate }`. Default width `clamp(96, 320, availableWidth)`.
- Only active box/cell sets `contenteditable="true"` (violet border `#8154dd`, caret `#9058f7`). Exiting calls `finishEditing()`: blurs, strips `contenteditable`, auto-linkifies URLs/emails (`target="_blank" rel="noopener noreferrer"`), prunes empty boxes (unless `keepEmpty`).
- **Media limits**: Images (`png, jpeg, gif, webp, avif, bmp`), max single file `25 MB` (auto-compressed), max total note `40 MB`. Default picture width `clamp(48, 280, availableWidth)`, `data-picture-wrap="free"` (legacy `inline`, `left`, `right`, `free` supported). PDF attachments validate `%PDF-` header and insert as `<a download>` chip.

### 9.2 Rich Text Formatting & Color Palettes (`FormatToolbar.tsx`, `ColorPalette.tsx`)
- Uses `document.execCommand` with mixed-state tracking (`aria-pressed="mixed"` + dashed underline):
  - **Clipboard**: `paste` (plain text), `cut`, `copy`
  - **Fonts**: `Arial`, `Georgia`, `Segoe UI`, `Times New Roman`, `Verdana`, `Courier New`
  - **Sizes**: HTML 1–7 mapped to `8, 10, 12, 14, 18, 24, 36 pt`
  - **Inline**: `bold`, `italic`, `underline`, `strikeThrough`, `subscript`, `superscript`, `removeFormat`
  - **Paragraph/Lists**: `insertUnorderedList`, `insertOrderedList`, `outdent`, `indent`, `insertHorizontalRule`, `justifyLeft/Center/Right/Full` (strips baked theme CSS vars & fixes invalid nesting)
  - **Block styles**: `p` (Body), `h1`, `h2`, `blockquote`
  - **History**: `undo`, `redo`
- **`TEXT_COLORS` (9 + custom)**: Default (`inherit`), Charcoal `#1e293b`, Ocean Blue `#2563eb`, Violet `#7c3aed`, Emerald `#059669`, Crimson `#dc2626`, Amber `#d97706`, Rose `#e11d48`, Teal `#0d9488`.
- **`HIGHLIGHT_COLORS` (7)**: None (`transparent`), Yellow `#fef08a`, Green `#bbf7d0`, Blue `#bfdbfe`, Purple `#e9d5ff`, Pink `#fbcfe8`, Orange `#fed7aa`.

---

## 10. Spreadsheet-Capable Tables

### 10.1 Creation, Limits & Clipboard (`noteTable.ts`, `clipboardTable.ts`)
- Insert form: `Rows 1–20` (default `3`), `Columns 1–10` (default `3`).
- Default cell: `112×32px`; resize range `24–1200px` per row/col; capacity cap `100,000` cells (`rows * cols <= 100000`), max span `999`.
- Clipboard import parses HTML `<table>` (including Excel/Word CF_HTML, `.xlNN` classes, `bgcolor`/`align`/`valign`/`dir`, `pt`/`in`/`cm`/`mm` → px) and RFC-4180 TSV; pasting auto-expands rows/cols and splits intersected merges.

### 10.2 Formula Engine (`data-cell-formula`)
- Grammar: `^=(?:[A-Z]{1,3}[1-9]\d{0,2}|#REF!)(?: *[+-] *(?:[A-Z]{1,3}[1-9]\d{0,2}|#REF!))+$` (addition & subtraction of cell refs, e.g. `=A1+B1-C2`).
- Cycle detection & invalid refs evaluate to `#ERROR`; formatted to `toPrecision(12)`.
- Auto-recalculates on cell edit, row/col insert/delete (shifting refs or rewriting deleted refs to `#REF!`), cell move, or merge/unmerge. Typing directly clears formula.

### 10.3 Merging & Cell Formatting (`TableCellFormat.tsx`)
- Rectangular range selection (`A1:C3`). Blocks partial overlap with existing merges or cells containing formulas.
- **Lossless Merge/Unmerge**: Non-empty cells wrapped in `<div data-merge-slot="r,c">`; unmerging restores slots to original `(r, c)` coordinates.
- **Format options** (mixed values show striped indicator): Background fill + `Clear fill`, H-align (`left/center/right/justify`), V-align (`top/middle/bottom`), Borders (`all/outside/inside/none`), color (default `#94a3b8`), style (`solid/dashed/dotted/double`), width (`1–6px`).

### 10.4 Touch & Desktop Controls (`TableTouchControls.tsx`, `TableResizeHandles.tsx`, `CellActionMenu.tsx`)
All overlays inversely scale (`1 / (placement.scale * zoom)`) to remain constant physical screen size:
- **Axis headers (`.table-axis`)**: Excel `A, B, C…` & `1, 2, 3…`, `26px` thick, `5px` gap (auto-flips if `< 36px` from edge or RTL). Tap selects row/col; drag extends multi-axis selection; `450ms` hold or re-tap opens menu.
- **Move grip (`.table-move-grip`, `38×38px`)**: Corner intersection; drag moves whole table with snapping; tap selects entire table.
- **SE scale knob (`.text-scale-knob`, `44×44px`)**: `+18px` outside bottom-right; uniform resize.
- **Selection frame + extension dots (`.cell-range-dot`, `30×30px` hit)**: Blue `2px` (`#1477e6`) frame; drags extend range across merges.
- **Drag-to-move cells**: `450ms` long-press lifts cells (`opacity: 0.58`); drag `>= 9px` shows green (empty) / amber (occupied) drop preview; confirms overwrite; updates formulas.
- **Row/col count handles (`.table-count-handle`, `36×36px`)**: Tap adds 1; drag out adds multiple (blue dashed preview + `"N rows/columns"` pill); drag in removes (red dashed preview, confirms data loss).
- **Resize handles**: Axis resize grip (selected row/col edge, live `N pt` = `px * 0.75` badge) & Desktop boundary handles (`28×28px` purple pills, turn blue for group axis resize).
- **Compact `CellActionMenu`** (dark `#20242ce8`): `Cut` (disabled if formula), `Copy`, `Paste` (system fallback), `Delete Row(s)/Col(s)`, `Select Cells…`, `More >` (`Merge`, `Unmerge`, `Clear contents`).
- **Green Axis FAB & Panel**: Bottom-right `#128548` pill (`"Row"`/`"Column"`) opens `298px` dark panel with range title, Cut/Copy/Paste/Delete icons, and split green pill (`Add Row Above/Below` or `Add Column Before/After`).

---

## 11. Page Picker & Modals

### 11.1 `NotePageBar` (Desktop) & `PhonePagePicker` (Phone/Tablet)
- **Desktop**: Single glass pill: `"Pages"`, `Prev`, `<select>` `"1 / N"`, `Next`, `Tools` (`Files`), `Add` (purple), `Delete page` (disabled if 1 page, confirms `"Delete page X and its contents?"`).
- **Phone**: Fixed bottom sheet (`border-radius: 28px`, `max-height: min(68dvh, var(--app-height))`, `36×4px` grabber). **Tablet**: Top-right popover (`width: min(420px, 90vw); inset: 64px max(12px, safe-right) auto auto`). Lists `44px` rows (`Bookmark`, `"Page N"`, `Check` + `aria-current="page"` auto-focused), `"PDF, summaries and links"`, footer `"Add page"` / `"Delete page"`.

### 11.2 `NoteTools` Dialog (`src/components/NoteTools.tsx`)
Native `<dialog>` (`width: min(440px, 94vw); max-height: min(86dvh, var(--app-height)); border-radius: 24px`). Busy state locks `<fieldset disabled>`, blocks `Escape`/close, shows bottom status pill (`#ede8fc`/`#422982`).
- **`Document` tab**: Reorder (`Move page earlier`/`later`), Bookmark toggle + quick-jump pills, PDF import (`.pdf` + page range e.g. `1–3, 5`, 40 MB budget), PDF export (`All pages` / `Current page` → flattened image PDF).
- **`Summary` tab**: Scope (`All pages`/`Current page`), `"Local highlights"` (up to 5 extractive passages), `"Recognize handwriting"` (opens `ScribbleRecognitionModal`), collapsible `"Gemini AI summary"` (user API key in `localStorage['aura_gemini_api_key']`), editable 7-row output with `"Copy summary"` and `"Add summary as a page"`.
- **`Links` tab**: Outgoing links (open + unlink `X`), incoming backlinks (`"Links here"`), search input (up to 10 unlinked notes), `"Show in templates"` toggle.

### 11.3 `ScribbleRecognitionModal` (`src/components/ScribbleRecognitionModal.tsx`)
Centered `.lg-modal-card` (`max-w-lg rounded-[28px]`). Auto-runs local offline Tesseract OCR on cropped/Otsu-preprocessed strokes, displays `0–100%` progress bar + white-backed thumbnail (`max-h-28`), editable 5-row transcript, `"Save for search and keep ink"`, checkbox `"Clear recognized ink strokes from canvas after inserting"` (default `false`), optional collapsible Gemini AI panel (`"Send ink to Gemini"`), footer `Copy` / `Retry` / `Cancel` / `"Insert into Note"`.

### 11.4 `DocumentScannerModal` (`src/components/DocumentScannerModal.tsx`)
Full-screen dark (`bg-neutral-950`, all 4 safe areas, `Escape` closes & stops camera). 3-step flow:
1. **`capture`**: Rear camera (`3840×2160` ideal), live quad detection every `250ms` (`320px` canvas, EMA smoothing `α = 0.45`, violet SVG polygon), camera error fallback (`"Take photo"` / `"Choose photo"`), `64×64px` shutter.
2. **`crop`**: Darkened mask outside quad (`rgba(0,0,0,0.45)`), 4 draggable corner handles (`role="slider"`, hit radius `2.2×`), footer `Auto-detect` / `Full frame` / `Rotate 90°` / `Retake` / `"Crop & Preview"`.
3. **`preview`**: Perspective-warped canvas, 4 filter pills (`Document` default, `Original`, `Grayscale`, `B&W` PNG; others JPEG `0.92`), footer `Adjust edges` / `Save` / `Share` / `"Insert into note"`.

### 11.5 `SettingsModal` (`src/components/SettingsModal.tsx`)
Centered `.lg-modal-card` (`max-w-lg rounded-[28px]`). 3 sections:
1. **Appearance**: Theme (`Light`/`Dark`), Menu & bar opacity slider (`10–100%`, default `25%`).
2. **Stylus Defaults**: Pen Style (`Fountain`/`Ballpoint`/`Highlighter`), 8 ink swatches + custom picker, Stroke Width (`1–16px`, default `4`), Eraser Mode (`Object`/`Pixel`), Eraser Size (`8–64px`, step `4`, default `24`), S Pen Hold to Erase (`120–600ms`, step `10`, default `250`), Double Press Opens Quick Palette (`true`), Stylus-Only Palm Shield (`true`).
3. **Cross-Device Sync**: Connection status card + `Manage`/`Connect` button (opens `SyncModal`).

### 11.6 `SyncModal` & `AccountPanel` (`SyncModal.tsx`, `AccountPanel.tsx`)
Centered `.lg-modal-card` (`max-w-xl rounded-[28px]`).
- **`AccountPanel`**: Email Sign-in / Create account (`8+` char password), optional Google Sign-in, signed-in avatar/name/email, Sign out, Change password (`"Password updated. Other devices were signed out."`).
- **Sync storage**: Account Sync status (`Last Synced`, `"Sync Now"`) OR Cloud Vault key pairing (`Create New Sync Vault`, `Connect with Existing Key`, Copy Key, Share Link `?sync=<key>`, Disconnect with confirm).
- **Preferences** (all default `true`): Auto-Sync in Background, Sync Theme & View Mode, Sync Stylus & Inking Preferences.
- **Auto-sync cadence**: Immediate local save; `600ms` debounced auto-sync; `1800ms` ink busy window defers sync/pulls while drawing; `visibilitychange` syncs if `> 2500ms` idle.
- **Backup**: Export Vault (`.json`), Import Backup (`.json`), Export All Notes as Markdown (`.md`).

### 11.7 `InstallModal` (`src/components/InstallModal.tsx`)
Centered `.lg-modal-card` (`max-w-lg rounded-[28px]`). Conditional `"Install App Now"` (`beforeinstallprompt`), OS-auto-selected instruction tabs (`Android / Samsung`, `iPad / iPhone`, `PC / Mac`), 2×2 benefits grid. *(PWA-only — omit in native Android port.)*

---

## 12. Undo/Redo, Accessibility & Keyboard Shortcuts

### 12.1 Undo / Redo (`src/utils/inkHistory.ts`)
- **`InkHistory`**: Snapshot-based (`past` / `future` of `Stroke[][]`), cap = `100`, resets per note/page. Atomic 1-step commits for stroke, entire eraser drag, transform, group/ungroup, ink color/width change, orientation shrink, clear all. Blocked mid-stroke.
- **Text history**: Delegated to browser `execCommand('undo' | 'redo')` inside active `contenteditable`. Object DOM moves/table structure edits save directly without sharing `InkHistory`.

### 12.2 Accessibility Baseline (Target: Material 3 / TalkBack on Android)
- **Touch targets**: Web enforces `44×44px` minimum on coarse pointers → **port to `48×48 dp` minimum (`8 dp` spacing)** on native Android.
- **Non-color state cues**: Selected drawing tools add outline ring + `aria-pressed`; active favorite adds ring + `Check` badge; active ribbon tab adds lens + `aria-selected`; current page adds highlight + `Check` + `aria-current="page"`; mixed rich-text states show dashed underline + `aria-pressed="mixed"`.
- **Focus & dismiss**: Popovers/menus/drawers return focus to their trigger on `Escape`; background `<main>` receives `inert` behind sheets/drawers. Every icon-only button requires a unique label (`contentDescription` in Compose).
- **Reduced motion & transparency**: Honors `prefers-reduced-motion` and `prefers-reduced-transparency`.

### 12.3 Complete Keyboard Shortcuts Table

| Context | Shortcut | Action |
|---|---|---|
| Global | `Ctrl/Cmd + K` or `Ctrl/Cmd + F` | Open notes list & focus search |
| Global (not typing) | `/` | Open notes list & focus search |
| Global (not typing) | `Ctrl/Cmd + N` | Create new blank note |
| Global | `Ctrl/Cmd + S` | Force save & schedule sync |
| Global (not typing) | `Ctrl/Cmd + Z` | Undo ink stroke |
| Global (not typing) | `Ctrl/Cmd + Shift + Z` or `Ctrl/Cmd + Y` | Redo ink stroke |
| Global | `Escape` | Close modals/menus/popovers (restoring focus), exit Focus Mode, cancel arrow mode/draft, clear selection |
| Arrow selected | `Delete` / `Backspace` | Delete selected arrow |
| Text list editing | `Tab` / `Shift + Tab` | Indent / Outdent list item |
| Table cell editing | `Tab` / `Shift + Tab` | Next / Previous table cell |
| Table cell selected | `Shift + Click/Drag` | Extend rectangular cell selection |
| Table resize / axis grip | `ArrowLeft/Right` or `ArrowUp/Down` | Resize by `±1px` (`±10px` with `Shift`) |
| Table count handle | `ArrowDown/Up` or `ArrowRight/Left` | Add (`+1`) or remove (`-1`) row/column |
| Ribbon tablist | `ArrowLeft`, `ArrowRight`, `Home`, `End` | Navigate and activate ribbon tabs |
| Note title / ink width | `Enter` | Blur & commit |
| Canvas zoom (desktop) | `Ctrl/Cmd + Wheel` (plain on Canvas) | Smooth zoom around cursor |
| Android stylus hardware | `KEYCODE_STYLUS_BUTTON_PRIMARY (308)` / `SECONDARY (309)` | Hold to erase / hover click / double-press Quick Palette |

---

## 13. Native Android (Kotlin / Jetpack Compose) Porting Map *(Planning Reference Only)*

| Web Subsystem | Native Android Target |
|---|---|
| Design tokens, Light/Dark, Glass | Material 3 / Material 3 Expressive (`MaterialExpressiveTheme`, `ColorScheme`, `MotionScheme` springs, `RenderEffect` blur on API 31+ with opaque fallback) |
| Responsive breakpoints (`isPhone`/`isTablet`/`isDocked`) | `WindowSizeClass` (Compact `< 600dp`, Medium `600–839dp`, Expanded `>= 840dp`) + `ModalNavigationDrawer` / `PermanentNavigationDrawer` / `ListDetailPaneScaffold` |
| `useKeyboardViewport.ts` + Safe areas | Native Edge-to-Edge (`enableEdgeToEdge()`) + `WindowInsets.safeDrawing` / `imePadding()` (drop WebKit #313800 workaround & `100dvh` hacks) |
| Ink engine (`InkCanvas.tsx`, `inkSmoothing.ts`) | Jetpack Ink API (`androidx.ink.*`) + `InProgressStrokesView` / front-buffered rendering for ultra-low latency + `MotionEvent` historical samples & pressure |
| S-Pen barrel & hover (`spenDetection.ts`, `spenGesture.ts`) | `MotionEvent.TOOL_TYPE_STYLUS`, `BUTTON_STYLUS_PRIMARY` / `SECONDARY`, `onKeyDown(KEYCODE_STYLUS_BUTTON_*)`, Samsung S Pen hover events + `HapticFeedback` / `SoundEffect` |
| Touch targets & accessibility | `minimumInteractiveComponentSize()` (`48×48 dp`), Compose `semantics { role; selected; stateDescription; contentDescription }`, predictive Back (`BackHandler`) |
| Rich text & Tables | Custom Compose/Android `EditText` rich spans (or structured block document model) + Compose grid/table state machine with formula AST |
| Document Scanner (`DocumentScannerModal`) | Google ML Kit Document Scanner API (or CameraX + OpenCV/ML Kit quad detection) |
| Scribble-to-Text OCR (`ScribbleRecognitionModal`) | ML Kit Digital Ink Recognition (native offline handwriting!) + optional Gemini API (`google-genai` / REST) |
| PDF Import / Export (`NoteTools`) | Android `PdfRenderer` (import pages as bitmaps) + `PdfDocument` (export flattened PDF) |
| Local Storage & Sync (`storage.ts`, `syncService.ts`) | Room (SQLite + FTS5 for instant search & OCR indexing) + Proto/Preferences DataStore + WorkManager (background sync respecting active-drawing pause) |
| Auth & Cloud | Credential Manager (Google Sign-In / Passkeys) + existing Cloudflare Worker sync API |
| Web-only artifacts to **drop** | `InstallModal`, `vite-plugin-pwa`, WebKit bug #313800 logic, iOS Scribble caveats, CSS `execCommand` quirks |
