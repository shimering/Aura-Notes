# Apple iPad & iPhone PWA Interface Guardrails

Always follow these rules when creating or modifying UI components, styles, layout, or interactions in Aura Notes.

## 1. Minimum Touch Targets
- Every interactive control (buttons, tabs, swatches, toolbar handles, drawer toggles) must have at least a **44×44px** hit area on touch viewports (`pointer: coarse` or viewport width `< 1024px`).
- Visual glyphs may be smaller than 44px if padded to a 44×44px hit box. Do not shrink tap targets to fit extra controls onto a bar; move secondary actions into existing menus instead.

## 2. Safe Areas & Standalone WebKit Viewport
- Respect `env(safe-area-inset-*)` and the CSS custom properties managed by `src/utils/useKeyboardViewport.ts`: `--app-safe-top`, `--app-height`, `--app-top`, `--app-bottom`, and `--phone-toolbar-reserved-bottom`.
- Never replace `height: var(--app-height, 100dvh)` with raw `100vh` (breaks under iOS Safari chrome and the on-screen keyboard).
- Do not remove or bypass the standalone Home Screen WebKit workaround (WebKit bug #313800) in `src/utils/useKeyboardViewport.ts`.

## 3. Non-Color State Cues
- Never communicate active/selected state with color alone. Selected drawing tools, active favorite ink swatches, active ribbon tabs, and the current page indicator must combine color with a structural cue (outline/ring, checkmark/icon, weight, or label) **and** the matching ARIA attribute (`aria-pressed`, `aria-selected`, or `aria-current`).

## 4. Keyboard, Escape & VoiceOver
- Popovers, menus, and drawers must return focus to their trigger button when dismissed with `Escape` (as asserted for `Position toolbar` and `Pen size` in `tablet-check.cjs`).
- Every icon-only control must carry a clear, unique `aria-label` (or `aria-labelledby`). Keep DOM and visual focus order logical across top, bottom, left, and right docked toolbars and the notes drawer.

## 5. Stylus & iPad Scribble Discipline
- Preserve `touch-action: none` and `-webkit-touch-callout: none` on `canvas.ink-canvas` and `.note-desk` so finger pan/pinch and palm rejection remain intact during Apple Pencil and S Pen input.
- Do **not** introduce speculative iPad Scribble workarounds (temporary/hidden input fields, focus delays, or synthetic blur/refocus timers). Those were tested and rejected in `docs/tablet-walkthrough.md`.

## 6. Verification
- After any UI change affecting phone or tablet layouts, toolbars, menus, or drawers, run `npm test` and `npm run build`.
- When Chrome and Node `playwright` are available, also run `node tablet-check.cjs` and (for visual/Phase 5 polish) use the `phase5-ui-audit` skill.
