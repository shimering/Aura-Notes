---
name: apple-pwa-ui
description: Use when designing, styling, or refining Aura Notes UI components for iPad, iPhone, iOS Safari, standalone Home Screen PWA, Apple Pencil ergonomics, touch targets, frosted glass materials, dark mode, safe areas, Split View, or movable toolbar docking.
---

# Apple iPad & iPhone PWA UI Design

Design Aura Notes web UI so it feels calm, tactile, and native on iPadOS and iOS—without sacrificing web reliability or breaking existing handwriting and keyboard viewport invariants.

**Core principle:** Defer to the paper canvas. Keep frequent controls effortless to reach with a finger or Apple Pencil, give chrome crisp translucency and generous 44×44px hit targets, and never break WebKit viewport math.

## Surface-to-HIG Quick Reference

| Aura Notes Surface | iPadOS / iOS Analog | Key Constraints |
| --- | --- | --- |
| `src/components/Sidebar.tsx` | Navigation drawer / Split View sidebar | Overlay drawer on `<1024px`, safe-area horizontal padding, returns focus to trigger on `Escape` |
| `src/components/NoteRibbon.tsx` | Compact top toolbar / contextual ribbon | Two-row tablet cap; iPhone collapses secondary tools into `phonePanel` (`tools` / `more`) |
| `src/components/TabletTools.tsx` | Floating/dockable Pencil palette | Four edges (`top`, `bottom`, `left`, `right`), `.dock-grip` 44px handle, optional `glass` frost |
| `src/components/PenToolbar.tsx` | Markup / PencilKit tool strip | `aria-pressed` + non-color outline/checkmark on active tool & `.favorite-inks` |
| `src/components/NotePageBar.tsx` | Page indicator + modal sheet | `PhonePagePicker` uses `<dialog>` with `aria-current="page"` focus on open |
| `src/utils/useKeyboardViewport.ts` | Keyboard-avoidant layout guide | Owns `--app-height`, `--app-top`, `--app-bottom`, `--phone-toolbar-reserved-bottom` |

For exact Tailwind token mappings, iOS Safari / standalone Home Screen quirks, and Split View breakpoints, read [hig-tokens-and-webkit.md](./references/hig-tokens-and-webkit.md).

## Design Checklist

1. **Choose the right viewport class first:**
   - **iPhone Portrait (`<640px`, e.g., `390×844`):** Keep primary actions inside bottom/sheet reach via `.phone-toolbar-shell` with `env(safe-area-inset-bottom)` minus `--phone-toolbar-reserved-bottom`.
   - **iPad Split View / Slide Over (`640–819px`, e.g., `640×820`):** Prevent clipped tabs or horizontal scroll traps; ensure `Undo stroke` stays reachable when side-docked.
   - **iPad Portrait (`820×1180`) & Landscape (`1180×820`):** Support both left- and right-handed docking (`.dock-target`, `[data-writing-edge]`) with balanced spacing in light and dark themes.
2. **Apply frosted materials carefully:** Pair `backdrop-filter: blur(...) saturate(...)` with `-webkit-backdrop-filter` for Safari/WebKit, plus an opaque/semi-opaque fallback when frosted glass is toggled off (`glass: false` in `TabletTools.tsx`) or under `@media (prefers-reduced-transparency: reduce)`.
3. **Typography & hierarchy:** Stick to `font-sans` (`-apple-system, BlinkMacSystemFont, ...`) from `tailwind.config.js`. Use `tabular-nums` for page counters (`1 / 2`) and stroke widths (`px`), and avoid hardcoded pixel heights on text rows so Dynamic Type / browser text zoom never clips labels.
4. **Touch & Apple Pencil ergonomics:** Enforce `min-h-[44px] min-w-[44px]` hit areas on touch controls. Keep `touch-action: none` and `-webkit-touch-callout: none` on `canvas.ink-canvas` and `.note-desk`. Do **not** add speculative iPad Scribble input/focus hacks.
5. **Non-color state & accessibility:** Combine color with an outline, checkmark, or icon + `aria-pressed` / `aria-selected` / `aria-current`. Return focus to the trigger element on `Escape` and respect `@media (prefers-reduced-motion: reduce)`.

## Component Pattern: Accessible Frosted Toolbar Control

```tsx
interface FrostedToolButtonProps {
  label: string;
  active: boolean;
  icon: React.ReactNode;
  onSelect: () => void;
}

export function FrostedToolButton({ label, active, icon, onSelect }: FrostedToolButtonProps) {
  return (
    <button
      type="button"
      aria-label={label}
      aria-pressed={active}
      onClick={onSelect}
      className={[
        // 44x44pt Apple HIG minimum tap target even when icon glyph is 18-20px
        'relative grid h-11 w-11 shrink-0 place-items-center rounded-xl',
        'transition-colors active:scale-95 motion-reduce:transition-none motion-reduce:active:scale-100',
        'focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-violet focus-visible:ring-offset-2',
        // Non-color active state: ring + surface tint + aria-pressed
        active
          ? 'bg-accent-violet/15 text-accent-violet ring-2 ring-accent-violet/70 dark:bg-accent-violet/25'
          : 'bg-surface-light/70 text-ink-light hover:bg-surface-subtle-light dark:bg-surface-dark/70 dark:text-ink-dark dark:hover:bg-surface-subtle-dark',
      ].join(' ')}
    >
      <span aria-hidden="true">{icon}</span>
      {active && (
        <span
          aria-hidden="true"
          className="absolute bottom-1 h-1 w-4 rounded-full bg-current"
        />
      )}
    </button>
  );
}
```

## Common Mistakes

| Mistake | Why It Breaks on Apple Devices | Fix |
| --- | --- | --- |
| Using `h-screen` / `100vh` | Clips behind Safari URL bar or pushes fixed toolbars off-screen when keyboard opens | Use `height: var(--app-height, 100dvh)` from `useKeyboardViewport.ts` |
| Omitting `-webkit-backdrop-filter` | Drops frosted blur on older WebKit/Safari builds | Always declare `-webkit-backdrop-filter` alongside `backdrop-filter` |
| Relying on swatch color alone | Fails WCAG / Phase 5 color-blindness & VoiceOver checks | Pair color with outline/ring + checkmark + `aria-pressed` |
| Shrinking buttons to `32–36px` | Frequent mis-taps with thumb or resting palm on iPad/iPhone | Keep hit box `>= 44×44px` (`h-11 w-11`); move rare tools to menus |
| Adding hidden `<input>` or focus delays for Scribble | Tested in `docs/tablet-walkthrough.md`; causes keyboard flash or floating-only keyboard | Keep direct editor focus and document system Scribble toggle |
| Dropping `env(safe-area-inset-*)` | Controls collide with Dynamic Island, rounded corners, or Home Indicator | Use `env(safe-area-inset-*)` and `--phone-toolbar-reserved-bottom` |
