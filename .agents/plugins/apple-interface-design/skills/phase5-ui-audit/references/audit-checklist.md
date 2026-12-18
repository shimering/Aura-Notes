# Phase 5 UI Audit Checklist (Aura Notes)

Derived from Phase 5 in `docs/tablet-walkthrough.md`. Use alongside `audit-<label>.json` and before/after screenshots from `apple-viewport-audit.cjs`.

## 1. Navigation & Core Flows
- [ ] **Notes drawer (`Sidebar.tsx`):** Opens cleanly, does not trap scroll, closes on backdrop/Escape, returns focus to `Notes list` trigger.
- [ ] **Page navigation (`NotePageBar.tsx` / `PhonePagePicker`):** Current page is highlighted with a non-color cue (checkmark + `aria-current="page"`) and receives focus when the picker opens.
- [ ] **Frequent vs. rare actions:** Frequent writing/correction actions (Draw, Type, Undo, Pen/Highlighter, Favorites, Pages) remain visible; rarely used options live inside existing menus.
- [ ] **Zero clipped controls:** No visible button, tab, swatch, or label is clipped or extends past the viewport edge at `390×844`, `640×820`, `820×1180`, or `1180×820`.

## 2. Toolbar Docking & Handedness (`TabletTools.tsx` / `PenToolbar.tsx`)
- [ ] **Left docking** (right-handed writers) verified in light and dark mode; `Undo stroke` remains reachable without scrolling off-screen.
- [ ] **Right docking** (left-handed writers) verified in light and dark mode; popovers open inward and never clip off the right edge.
- [ ] **Top / bottom docking** clear safe areas (`env(safe-area-inset-top)` and `env(safe-area-inset-bottom)` minus `--phone-toolbar-reserved-bottom`).
- [ ] **Frosted glass & solid modes:** Text and icons maintain legible contrast (`>= 4.5:1`) with `glass: true` and `glass: false`.

## 3. Touch Targets & Ergonomics
- [ ] Every visible primary button, tab, swatch, and handle meets **44×44px** (`h-11 w-11` / `min-h-[44px] min-w-[44px]`).
- [ ] Controls inside `.phone-toolbar-shell` remain reachable with a thumb and stay clear of the Home Indicator.
- [ ] Small inline/canvas resize handles that intentionally appear smaller are triaged explicitly and documented if exempt.

## 4. Non-Color States, Contrast & Themes
- [ ] **Light & dark themes:** Borders, dividers, muted labels (`ink-muted`), and active fills are legible in both themes.
- [ ] **Active tool:** Outline/ring + filled accent + `aria-pressed="true"`.
- [ ] **Active favorite swatch:** Ring + checkmark (`Check` icon) + `aria-pressed="true"`.
- [ ] **Active mode tab (`Draw`, `Type`, etc.):** Indicator/weight + `aria-selected="true"`.

## 5. Accessibility, Keyboard & Focus Order
- [ ] Every icon-only control has a unique, clear accessible name (`aria-label` or `aria-labelledby`).
- [ ] Pressing `Escape` closes `Position toolbar` (`DockSettings`), `Pen size`, color menu, and drawers, returning focus to the trigger.
- [ ] Focus order follows visual reading order in top, bottom, left, and right docked configurations.
- [ ] Respects `prefers-reduced-motion: reduce` and `prefers-reduced-transparency: reduce`.

## 6. Automated vs. Physical Device Boundaries
Record separately when updating `docs/tablet-walkthrough.md`:
- **Automated (Playwright / Vitest):** Hit targets, viewport clipping, accessible names, `aria-pressed` / `aria-selected`, Escape focus return, before/after screenshots at matched zoom.
- **Physical device pending (cannot be verified in headless Chrome):** VoiceOver / TalkBack reading order, Apple Pencil Scribble + full keyboard, S Pen barrel button & palm rejection, real Home Screen standalone status-bar/inset rendering (WebKit bug #313800), and offline reopen/sync persistence.
