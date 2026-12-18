# Apple HIG Tokens & WebKit PWA Reference (Aura Notes)

Reference companion to [apple-pwa-ui](../SKILL.md). Consult when styling components, auditing contrast/materials, or debugging iOS/iPadOS Safari and standalone Home Screen PWA behavior.

## 1. Design Token Mapping (`tailwind.config.js` ↔ Apple HIG)

| Role | Aura Notes Token (`tailwind.config.js`) | Light | Dark | Apple HIG Analog |
| --- | --- | --- | --- | --- |
| App canvas | `canvas-light` / `canvas-dark` | `#fbfbfa` | `#121214` | `systemBackground` / grouped warm off-white |
| Note desk surround | `--note-desk-color` (`src/index.css`) | `#e8e8e5` | `#0d0d0f` | Recessed workspace backdrop |
| Elevated surface | `surface-light` / `surface-dark` | `#ffffff` | `#1c1c1f` | `secondarySystemBackground` |
| Subtle fill | `surface-subtle-light` / `surface-subtle-dark` | `#f4f4f3` | `#26262b` | `tertiarySystemFill` |
| Primary label | `ink-light` / `ink-dark` | `#191919` | `#f0f0f2` | `label` |
| Secondary label | `ink-muted-light` / `ink-muted-dark` | `#6f6e6b` | `#9a9a9f` | `secondaryLabel` |
| Accents | `accent-primary`, `accent-violet`, `accent-amber`, `accent-emerald`, `accent-rose` | `#3b82f6` / `#8b5cf6` / ... | same (adjust opacity/ring in dark mode) | System tint colors |
| Frosted glass shadow | `shadow-glass` / `shadow-glass-dark` | `0 8px 32px rgba(0,0,0,0.08)` | `0 8px 32px rgba(0,0,0,0.37)` | Floating sheet / palette elevation |
| Floating popover shadow | `shadow-floating` | `0 12px 40px -10px rgba(0,0,0,0.15)` | darker alpha | Pull-down menu / popover |
| Typography | `font-sans`, `font-serif`, `font-mono` | `-apple-system, BlinkMacSystemFont, ...` | same | SF Pro / New York / SF Mono |

### Radius & Spacing Rhythm
- **Touch targets:** `44px` minimum (`min-h-11 min-w-11`). Maintain `>= 8px` gap between adjacent primary controls when space allows.
- **Toolbar containers:** Continuous-feel `rounded-[20px]` (matches `.workspace-ribbon[data-tablet] [data-edge]` in `src/index.css`).
- **Inner buttons & pills:** Concentric corners (`outerRadius - padding`, e.g., `12px` inside a `20px` container with `8px` padding).
- **Menus & sheets:** `rounded-2xl` / `rounded-[20px]` with `max-h` bounded by `--app-height` so menus never clip behind the keyboard or Home Indicator.

## 2. Materials, Vibrancy & Contrast
- Always pair `-webkit-backdrop-filter` with `backdrop-filter`. (Several rules in `src/index.css`—such as lines 789, 886, 942, 973, 1024, 1063, 1078, and 1299—currently declare `backdrop-filter` without the `-webkit-` prefix; add the prefix whenever touching those blocks.)
- Aura Notes offers an explicit frosted-glass toggle (`glass: boolean` in `TabletTools.tsx`) backed by `--frost` and solid `--tools`. Keep text/icon contrast `>= 4.5:1` in both solid and frosted modes, and respect `@media (prefers-reduced-transparency: reduce)`.
- Do not stack heavy translucent layers over dark ink strokes without a sufficient alpha backing (`>= 0.72` light / `>= 0.78` dark) or ink bleeds distractingly behind tool labels.

## 3. iOS Safari & Standalone Home Screen PWA Quirks

| Mechanism / Quirk | Where Aura Notes Handles It | Rule |
| --- | --- | --- |
| Full-bleed viewport | `index.html` (`viewport-fit=cover`, `apple-mobile-web-app-capable=yes`) | Always pad outer chrome with `env(safe-area-inset-*)` |
| Status bar & theme chrome | `index.html` (`theme-color` light `#ffffff`, dark `#121214`) | Update media-matched `theme-color` if base header tint changes |
| WebKit visualViewport lag | `src/utils/useKeyboardViewport.ts` (`requestAnimationFrame` throttle) | Keep deferred reads inside `rAF`; never read `innerHeight` synchronously during focus |
| WebKit bug #313800 (standalone portrait missing height) | `src/utils/useKeyboardViewport.ts` (`--phone-toolbar-reserved-bottom`) | Preserve this CSS variable calculation; subtract it from `env(safe-area-inset-bottom)` in `.phone-toolbar-shell` |
| Keyboard-shifted scroll offset | `src/utils/useKeyboardViewport.ts` (`document.scrollingElement.scrollTop = 0`) | Keep reset when keyboard closes on touch WebKit |
| Rubber-band & callout suppression | `src/index.css` (`overscroll-behavior-y: none`, `-webkit-tap-highlight-color: transparent`, `-webkit-touch-callout: none`) | Only re-enable `-webkit-touch-callout: default` inside `[contenteditable="true"]` and `.canvas-paste-target` |
| Form zoom on focus | iOS Safari auto-zooms inputs with `font-size < 16px` | Keep editable inputs (`<input>`, `<textarea>`, `select`) at `>= 16px` on `<640px` |

## 4. iPadOS Layout, Docking & Multitasking Breakpoints
- **iPhone Portrait (`<640px`, test at `390×844`):**
  - Compact bottom `.phone-toolbar-shell`, modal `<dialog>` for `PhonePagePicker` and sidebar drawer.
  - When `data-keyboard-open="true"`, hide floating ink chrome (`[data-ink-ui="stylus-status"]`, `[data-ink-ui="zoom-controls"]`, `[data-ink-ui="floating-tools"]`) and surface quick formatting.
- **iPad Split View / Slide Over (`640–819px`, test at `640×820` & `640×600`):**
  - Short or narrow windows must keep `Undo stroke` reachable without requiring menu hunting when the toolbar is side-docked.
  - Avoid fixed `min-w` widths wider than `320px` on popovers or drawers.
- **iPad Portrait (`820×1180`) & Landscape (`1180×820`):**
  - Verify `TabletTools.tsx` docking at `top`, `bottom`, `left`, and `right`. Right-handed writers often dock `left`; left-handed writers often dock `right`.
  - Keep `.dock-grip` unambiguous: drag snaps to an edge, tap opens `DockSettings`, double-tap swaps to previous tool, `Escape` returns focus to `.dock-grip`.

## 5. Apple Pencil vs. Finger Ergonomics & Scribble
- `canvas.ink-canvas` uses `touch-action: none` so 120Hz coalesced Pencil strokes never trigger Safari scroll/zoom.
- Two-finger/finger gestures should navigate or select without leaving stray marks when stylus-only palm rejection is active.
- **iPad Scribble constraint (from `docs/tablet-walkthrough.md`):** Do not add hidden/temporary password/email/numeric inputs or artificial focus delays to force the full keyboard while system Scribble is enabled. Preserve direct editor focus and caret restoration tests (`npm test`).
- **Dynamic Type & Motion:** Prefer `rem` units and flexible heights over fixed pixel boxes; wrap hover/scale/slide animations with `motion-reduce:transition-none` / `@media (prefers-reduced-motion: reduce)`.
