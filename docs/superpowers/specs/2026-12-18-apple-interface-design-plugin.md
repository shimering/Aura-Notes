# `apple-interface-design` Workspace Plugin — Design Spec

**Date:** 2026-12-18  
**Repository:** `Aura-Notes` (repo-only under `.agents/`)  
**Status:** Approved

## Intent & Why
Equip Antigravity inside Aura Notes with Apple Human Interface Guidelines (HIG) and iOS/iPadOS Progressive Web App (PWA) design expertise, plus a repeatable Phase 5 UI polish and audit workflow. Future UI edits should make the React 19 + Tailwind CSS + Vite PWA feel genuinely native on iPad and iPhone while respecting the app's existing handwriting, keyboard viewport, and tablet verification invariants.

## Goals
1. Create `.agents/plugins/apple-interface-design/plugin.json` so Antigravity auto-discovers the plugin inside this repository.
2. Add always-on guardrails in `.agents/plugins/apple-interface-design/rules/AGENTS.md` (44×44px minimum touch targets, safe-area & standalone WebKit viewport rules, non-color active-state cues, VoiceOver labels & Escape focus return, stylus/Scribble discipline, and verification requirements).
3. Add on-demand skill `apple-pwa-ui` (`SKILL.md` + `references/hig-tokens-and-webkit.md`) covering Apple HIG tokens mapped to `tailwind.config.js` and `src/index.css`, frosted materials, iPadOS movable toolbar docking & Split View/Slide Over layouts, iPhone compact ergonomics, Apple Pencil vs. finger input, and iOS Safari / Home Screen WebKit quirks.
4. Add on-demand skill `phase5-ui-audit` (`SKILL.md` + `references/audit-checklist.md` + `scripts/apple-viewport-audit.cjs`) aligned with `docs/tablet-walkthrough.md` and `tablet-check.cjs` for matched-zoom before/after screenshots, light/dark themes, left/right docking, hit-target sizing, clipping detection, accessible names, and active-state checks.
5. Keep everything scoped to this repository and verify the plugin structure, script syntax, existing Vitest suite, and production build.

## Non-Goals
- Native iPadOS / SwiftUI / `WKWebView` shell guidance (explicitly deferred; can be added later as a third skill inside the same plugin).
- Modifying Aura Notes application source code (`src/`, `index.html`, `package.json`, `tablet-check.cjs`) in this pass.
- Installing plugins or skills globally outside this repository.

## Anti-Goals
- Bloated generic HIG essays that consume context budget without Aura Notes grounding.
- Recommending speculative iPad Scribble workarounds (temporary/hidden input fields, artificial focus delays) already ruled out in `docs/tablet-walkthrough.md`.

## Constraints
- Repo-only discovery under `.agents/plugins/apple-interface-design/`.
- `rules/AGENTS.md` kept concise (well under Antigravity's 24 KB per-file rule limit).
- Each `SKILL.md` uses valid YAML frontmatter (`name` matching directory name, `description` starting with `Use when...`, third-person, <= 1024 chars) and keeps bulky tables/checklists in `references/`.
- `apple-viewport-audit.cjs` must handle `--help` / `-h` before requiring `playwright` and exit cleanly with code 2 if `playwright` is not installed.

## Approaches Considered
- **Approach A (Chosen — scoped to PWA):** Single auto-discovered workspace plugin at `.agents/plugins/apple-interface-design/` bundling compact always-on rules plus two focused skills (`apple-pwa-ui` and `phase5-ui-audit`). Skips native SwiftUI for now.
- **Approach B (Rejected):** Two separate plugins (`apple-pwa-design` and a disabled `ipados-native-shell`). Unnecessary overhead while native SwiftUI is out of scope.
- **Approach C (Rejected):** Loose `.agents/skills/` plus root `AGENTS.md`. Loses single-unit plugin toggling and mixes Apple UI rules with general repository instructions.

## Planned Layout
```text
.agents/plugins/apple-interface-design/
├── plugin.json
├── rules/
│   └── AGENTS.md
└── skills/
    ├── apple-pwa-ui/
    │   ├── SKILL.md
    │   └── references/
    │       └── hig-tokens-and-webkit.md
    └── phase5-ui-audit/
        ├── SKILL.md
        ├── references/
        │   └── audit-checklist.md
        └── scripts/
            └── apple-viewport-audit.cjs
```

## Left to the Builder
- Exact wording of checklists and code examples, grounded in actual Aura Notes components (`Sidebar.tsx`, `NoteRibbon.tsx`, `TabletTools.tsx`, `PenToolbar.tsx`, `NotePageBar.tsx`, `useKeyboardViewport.ts`, `src/index.css`, `tailwind.config.js`).
- Exact JSON schema for `audit-<label>.json` emitted by `apple-viewport-audit.cjs`.
