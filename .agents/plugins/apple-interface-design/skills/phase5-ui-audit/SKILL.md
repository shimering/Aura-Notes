---
name: phase5-ui-audit
description: Use when auditing or polishing Aura Notes UI for Phase 5, checking iPad or iPhone layouts, capturing before/after screenshots at matched zoom, or verifying 44px touch targets, left/right toolbar docking, light/dark themes, non-color states, and VoiceOver focus order.
---

# Phase 5 UI Audit & Polish Workflow

Repeatable verification and polish loop grounded in `docs/tablet-walkthrough.md` and `tablet-check.cjs`.

**Core principle:** Measure before changing, compare at identical viewport/zoom settings, and verify both light/dark themes and left/right toolbar docking without leaving scratch screenshots in git.

## Workflow Steps

1. **Baseline checks:** Run `npm test` and `npm run build` from the repo root. If Chrome and Node `playwright` are available, also run `node tablet-check.cjs`.
2. **Capture "before" audit & screenshots** (always invoke via `node`, writing output outside the repo):
   ```bash
   node .agents/plugins/apple-interface-design/skills/phase5-ui-audit/scripts/apple-viewport-audit.cjs \
     --label before \
     --out /tmp/aura-apple-audit
   ```
   Pass `--viewports iphone-portrait,ipad-split` to narrow a run, or `--no-screenshots` for a fast JSON-only check.
3. **Triage findings against [audit-checklist.md](./references/audit-checklist.md):**
   - Controls with hit boxes smaller than `44×44px`
   - Clipped or off-screen interactive controls
   - Missing accessible names (`aria-label`, `aria-labelledby`, `title`, or visible text)
   - Active tabs/tools/favorites relying on color alone or missing `aria-selected` / `aria-pressed` / `aria-current`
   - `Escape` focus return and Drawer/Pages focus order
4. **Apply targeted UI fixes** using the `apple-pwa-ui` skill for HIG spacing, materials, safe-area, and non-color state decisions. Keep changes minimal and scoped to the findings.
5. **Rebuild & capture "after" at the exact same viewports/zoom:**
   ```bash
   npm run build
   node .agents/plugins/apple-interface-design/skills/phase5-ui-audit/scripts/apple-viewport-audit.cjs \
     --label after \
     --out /tmp/aura-apple-audit
   ```
6. **Verify & summarize:** Compare `audit-before.json` vs `audit-after.json` and matching PNGs side-by-side. Re-run `npm test` and (when available) `node tablet-check.cjs`. Report automated results separately from unverified physical-device checks (VoiceOver, TalkBack, Apple Pencil Scribble, S Pen palm rejection).

## Default Audit Viewports

| Name | Size | Covers | Docking Checked |
| --- | --- | --- | --- |
| `iphone-portrait` | `390×844` | iPhone 14/15/16 class | Bottom phone toolbar (light & dark) |
| `ipad-portrait` | `820×1180` | iPad Air portrait | `left` & `right` (light & dark) |
| `ipad-landscape` | `1180×820` | iPad Air landscape | `left` & `right` (light & dark) |
| `ipad-split` | `640×820` | iPad Split View / compact window | `left` & `right` (light & dark) |

## Common Mistakes

| Mistake | Why It Fails | Fix |
| --- | --- | --- |
| Comparing screenshots at different zoom levels | Hides real clipping or spacing regressions | Always compare `--label before` vs `--label after` from the same script run/viewports |
| Checking only light mode + top toolbar | Misses dark-mode contrast issues and side-docked `Undo` clipping | Run the full matrix including `left`/`right` docking in both light and dark |
| Committing `/tmp/aura-apple-audit` PNGs into the repo | Bloats git history with scratch captures | Keep `--out` in `/tmp/` unless explicitly updating `docs/screenshots/` |
| Claiming VoiceOver/Scribble passed from Playwright | Headless Chrome cannot test real iOS VoiceOver, Scribble, or palm rejection | Clearly mark physical-device items as pending in `docs/tablet-walkthrough.md` |
