# `apple-interface-design` Workspace Plugin Implementation Plan

**Goal:** Add a repo-only Antigravity workspace plugin in `.agents/plugins/apple-interface-design/` with always-on Apple iPad/iPhone PWA rules, the `apple-pwa-ui` design skill, and the `phase5-ui-audit` workflow and Playwright audit script.

**Spec:** [2026-12-18-apple-interface-design-plugin.md](../specs/2026-12-18-apple-interface-design-plugin.md)

**Scope:** Repo-only (`.agents/` and `docs/superpowers/`). No changes to `src/`, `index.html`, `package.json`, or `tablet-check.cjs`. Native SwiftUI skill intentionally skipped.

## Tasks

- [x] **Task 1: Save spec and plan docs**
  - Create `docs/superpowers/specs/2026-12-18-apple-interface-design-plugin.md`.
  - Create `docs/superpowers/plans/2026-12-18-apple-interface-design-plugin.md`.
- [x] **Task 2: Create plugin manifest and always-on rules**
  - Create `.agents/plugins/apple-interface-design/plugin.json`.
  - Create `.agents/plugins/apple-interface-design/rules/AGENTS.md` (<= 4 KB).
- [x] **Task 3: Create `apple-pwa-ui` skill and reference**
  - Create `.agents/plugins/apple-interface-design/skills/apple-pwa-ui/SKILL.md`.
  - Create `.agents/plugins/apple-interface-design/skills/apple-pwa-ui/references/hig-tokens-and-webkit.md`.
- [x] **Task 4: Create `phase5-ui-audit` skill, checklist, and audit script**
  - Create `.agents/plugins/apple-interface-design/skills/phase5-ui-audit/SKILL.md`.
  - Create `.agents/plugins/apple-interface-design/skills/phase5-ui-audit/references/audit-checklist.md`.
  - Create `.agents/plugins/apple-interface-design/skills/phase5-ui-audit/scripts/apple-viewport-audit.cjs`.
- [x] **Task 5: Validate everything**
  - Validated `plugin.json` JSON parsing, both `SKILL.md` frontmatters, and `rules/AGENTS.md` byte size (2,623 bytes, < 24 KB).
  - Ran `node --check`, `--help` (exit 0), and missing-Playwright check (exit 2) on `apple-viewport-audit.cjs`.
  - Skipped `npm test` and `npm run build` because `node_modules` is not installed in this fresh clone and no app source/config files were modified.
- [x] **Task 6: Commit locally**
  - Stage only the new `docs/superpowers/` and `.agents/plugins/apple-interface-design/` files and commit on the current branch. Do not push.
