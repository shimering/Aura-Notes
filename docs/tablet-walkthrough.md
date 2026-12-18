# Aura Notes on iPad and Android tablets

**Walkthrough and roadmap · 17 December 2026**

[Open Aura Notes](https://aura-notes-pwa.gazarxperia.workers.dev) · [Keyboard findings](#ipad-keyboard-findings) · [Upcoming phases](#upcoming-phases) · [Release checklist](#release-checklist)

Writing and switching drawing tools worked smoothly on the connected iPad. The remaining issue is getting the full keyboard after using Apple Pencil with Scribble enabled. Physical Android tablet testing is still pending.

## Walk through a note

Use a disposable note for this walkthrough. Aura can save the strokes and text you enter.

![Tablet header with Notes, save status, Draw, Type, Insert, Paper, Pages and Focus mode above the drawing toolbar](tablet-images/toolbar.png)

### 1. Open your workspace

Tap **Notes** and create a blank note. Give it a title, then open **Paper** to choose a background. Use **Pages** to check where you are in the note. On a narrow screen, tap the save indicator to check the status. **Saved on device** confirms a local save only.

### 2. Write and correct a line

Choose **Draw** and a pen. Write 20 separate letters, then draw connected loops without lifting the tip. Highlight a word, erase part of a stroke and tap **Undo**. Watch for a line that stops following the tip until you lift it. That was the original handwriting failure.

### 3. Make the tools fit your hand

Drag the dotted grip to the edge opposite your writing hand. Tap the grip for **Toolbar position** or **Frosted glass**. Double-tap it to return to the previous tool.

<img src="tablet-images/docking.png" width="410" alt="Portrait tablet with the toolbar docked left and the four position options open">

To recreate the yellow star in the first screenshot, select the highlighter, choose a width and open the color menu. Choose yellow, keep **Include tool and width** checked and tap **4** under **Replace a favorite**. Switch to a pen and tap the fourth favorite to recall the highlighter. This replaces the previous slot. The default fourth swatch is green.

Toolbar position and favorites are stored on this device. If Aura says **Available for this session only**, the changes may disappear when you close it.

### 4. Switch from ink to text

Write a stroke, lift the stylus and tap **Type** once with your finger. Enter a short sentence and return to **Draw**. Use **Insert** when you want a separate text box, picture or table. If only the cursor appears on iPad, see the keyboard findings below.

#### Text box gestures

Tap the box with a finger to select it. Drag anywhere inside the selected box to move it. Pull the purple side handle to rewrap the lines. Drag the round lower-right knob outward to enlarge the box and its text or inward to shrink them, preserving the line breaks.

Double-tap blank paper to add a text box and start typing. Double-tap a word to edit an existing box. Tap inside the text to move the caret. Tap outside the box to finish. Use **Select** for other object actions.

#### Return to a page

Open **Pages**, add a second page and write a sentence. Switch to another note and come back. Aura remembers the last page of each note on this device. Open **Pages** again to find the current page highlighted and focused. If the remembered page no longer exists, Aura opens the first page.

### 5. Check the page in portrait

Tap the corner icon for **Focus mode**. Rotate the tablet, write near the edge of the paper and exit Focus mode. After the save indicator settles, reopen the note from **Notes** and check the ink, text and page layout.

## Completed work

| Milestone | What changed | Evidence |
| --- | --- | --- |
| Handwriting · `b53625a` | Continuous Pencil input and incremental ink rendering | The second iPad ink trial was smooth. Earlier stalls occurred online and offline, with the palm resting or lifted. |
| Tablet layout · `915dc8e` | Two toolbar rows and a notes drawer | The iPad preview received positive feedback on drawing and tool changes. |
| Phases 1 and 2 · `839146c` | Movable toolbar, four favorites, Focus mode and updated paper themes | The iPad user confirmed smooth writing, docking, tool switching and favorite selection. Keyboard behavior was tested separately. |

## iPad keyboard findings

**Working option on the tested iPad** — Turn off **Settings → Apple Pencil → Scribble**, then draw and tap **Type** with a finger. The full keyboard appeared on the connected iPad. This setting affects other apps too. Re-enable it in the same place if you prefer system handwriting recognition. [Apple’s Scribble guide](https://support.apple.com/guide/ipad/ipad355ab2a7/ipados)

Apple Pencil Scribble handles system text entry. Aura’s **Scribble to Text** command converts ink already in a note. These are separate features.

| Test with system Scribble enabled | Observed result |
| --- | --- |
| iPad Search | Full keyboard appeared. |
| Aura after Pencil input | The editor received focus and showed a caret. The full keyboard did not reliably appear. |
| Numeric field before editor focus | Keyboard flashed and closed. |
| Temporary empty password field | Only the floating keyboard appeared. |
| Email field before editor focus | Only the floating keyboard was available. |

The temporary trials were removed. None shipped. A visible caret alone does not establish that typing works. The floating keyboard was observed, but successful text entry through it was not confirmed.

## Upcoming phases

These are proposed priorities. No native migration or release date has been agreed.

#### Local progress on 17 December 2026

The local build retains the caret in a plain text box when drawing clears the browser selection. A previous selection collapses to its end so the next keystroke preserves the selected text. Selected drawing tools have an outline and the active favorite has a checkmark. Short side toolbars keep Undo visible while scrolling. Escape returns focus from toolbar settings to the grip.

Run `npm test` for the caret regression tests. With Chrome installed and the `playwright` package available to Node, run `npm run build` followed by `node tablet-check.cjs`. The script loads the build in a fresh browser context with network requests intercepted. It uses simulated pen input, touch taps and keyboard events.

| Chrome viewport | Draw → Type cycles | Ink positions detected after typing | Toolbar checks |
| --- | --- | --- | --- |
| 820 × 1180 | 10/10 | 10/10 | Passed |
| 1180 × 820 | 10/10 | 10/10 | Passed |
| 640 × 600 | 10/10 | 10/10 | Passed |

Toolbar checks covered left docking in light mode and right docking in dark mode, Escape focus, Undo reachability, pen and favorite selection, and opening the size menu. These results leave the physical keyboard, Scribble, S Pen, palm rejection, screen readers and reopening on device unverified.

### Phase 3 — Make Draw → Type predictable

- Keep the tested web behavior as the baseline. Avoid temporary input fields and delays in production.
- Test the installed app and Safari side by side with Scribble on and off. Record the keyboard type and whether the first character lands at the intended caret.
- If one-tap typing with Scribble enabled remains essential, evaluate a small native iPad prototype. Test whether [Apple’s Scribble delegate](https://developer.apple.com/documentation/uikit/uiscribbleinteractiondelegate) can control the actual embedded editor. Wrapping the website alone is unproven.

**Decision to proceed** — Require ten consecutive Draw → Type cycles in each orientation with the full keyboard, correct first character and preserved ink. For a native prototype, also confirm Scribble still works in another app. If the prototype fails, retain the web app and document the limitation.

### Phase 4 — Validate Android tablets and smaller windows

- Run the same writing and typing sequence on a physical Galaxy Tab with S Pen. Record the Android version, browser, keyboard and handwriting settings.
- Try portrait, landscape and split screen. Check palm contact, scrolling, pinch zoom, side docking and keyboard overlap.

**Done when** — The stylus writes continuously, fingers can navigate without leaving marks, and the caret and primary controls remain reachable in every tested layout.

### Phase 5 — Refine the tablet interface

- Review the notes drawer, page navigation and tool menus in light and dark themes. Keep frequent actions visible and move rarely used options into existing menus.
- Make selected tools and favorites distinguishable without color alone. Check labels and focus order with VoiceOver and TalkBack.
- Compare screenshots at the same zoom before and after each change. Check both left- and right-handed toolbar positions.

**Done when** — A user can find a note, write, correct a stroke, type, switch pages and return to the note without clipped controls or losing their place.

## Release checklist

- [ ] Run `npm test` and `npm run build` on the candidate revision.
- [ ] Repeat the walkthrough on a physical iPad and Android tablet. Use a disposable note.
- [ ] Check offline writing, reopening and reconnection. Verify sync separately on another signed-in device when configured.
- [ ] Record the device results below, including any failed or skipped checks.
- [ ] Review the device preview before pushing. After deployment, verify the installed app loads the intended revision and repeat the writing and typing checks.

| Revision | Device and OS | Browser or installed app | Orientation | Handwriting setting | Keyboard and first character | Ink after reopen | Result |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Pending | iPad | Installed | Portrait and landscape | Scribble on / off | — | — | Pending |
| Pending | Galaxy Tab | Chrome and installed | Portrait, landscape and split screen | Record S Pen settings | — | — | Pending |
