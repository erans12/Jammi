# Jammi design specification (UI/UX redesign)

Status: **proposal, not implemented.** `docs/ROADMAP.md` lists the full redesign as a deferred backlog item. Do not
start it during the P0 Preview/diagnostics sprint. Each phase in §5 needs the owner's go-ahead. All rules in
`CLAUDE.md` apply: no regressions, a measured test for each change, the E2E workflow on a `qa/**` branch for
UI/camera/preview/export changes, and backward-compatible session JSON. Code base reviewed: 0.9.9 (versionCode 24).

Design intent: Jammi should feel like **an instrument and a stage, not a video editor**. The musician has a guitar
on their lap and the phone is on a tripod 1–2 m away, so every recording-time control must be big, high-contrast
and reachable with one thumb.

---

## 1. Current screen inventory (0.9.9)

UI is built in code in `MainActivity`. `screen()` rebuilds `root` for the current `page`
(`"Projects"` or `"Record"`). Sheets are `Dialog`s made by `openSheet(title)`: bottom gravity, fixed 72 % height,
a `ScrollView`, a text "━━" handle and a 28 sp bold heading.

| Surface | Method(s) | Content today |
|---|---|---|
| Splash | `splash()` | Calls `screen()` and fades/translates `root` in over 350 ms. There is no real splash. |
| Projects | `screen()` with `page=="Projects"` | Teal "jammi" wordmark, settings icon (→ `microphoneSheet`), "Made by you." heading, list of identical `CARD` rows (generic `wave` icon tinted by file-name hash, name, "N takes · date", "›"), empty state "Start with a sound.", full-width "+  New session" (`newProject()`). Rows call `openProject(file)`. |
| Record | `screen()` with `page=="Record"` | Header: back (`go("Projects")`), project name (tap → `renameProject()`), Watch (`reviewSession`), Export (`exportSheet`). `FeatherStage` camera preview with overlay of previous takes (`prepareVisuals`). Horizontal take strip (64 dp thumbnails with a track-colour stroke → `takeSheet`), history icon (→ "Performances" → `versionsSheet`). Status row: `message` (12 sp, 2 lines), `clock`, metronome icon. 4 dp `inputMeter`. Transport: Play (`playAll`), 76 dp Record (`begin`/`stopAll`), Mixer (`mixSheet`). Footer `tool()` row with 10 sp captions: Scene, Count-in, Sync, Mic. |
| Take saved | `takeFinished(t)` | Sheet: "✓ Keep · next layer", "↻ Retake", "▶ Listen together". |
| Take | `takeSheet(t)` | Retake, Versions, 6 name presets (Voice/Harmony/Guitar/Ney/Oud/Rhythm), Watch, Rename, Mute, Timing (`timing`), Delete (AlertDialog). |
| Mix | `mixSheet()`, `renderTakes()`, `channelSheet(t)`, `channelControls()`, `pinTransport()` | One card per take (name, rename/delete icons, duration, Level slider), Smart Mix on/off button with a 40-word paragraph, "Master colour" presets Dry/Room/Echo/Warm/Hall, Amount slider, pinned Play/Stop. Pan/Reverb only in `channelSheet`. No Solo, no "reset to automatic". |
| Scene | `sceneSheet()`, `addSceneGuides()` | Explanation paragraph, "Shared scene" Switch, 2/3/4/5 positions, one boundary slider per seam. |
| Metronome / Count-in | `metronomeSheet()`, inline count-in sheet | Switch, BPM slider, −/Tap tempo/+, beats per bar, click volume; 3/5/10 s count-in. |
| Microphone & sync | `microphoneSheet()`, `chooseHeadphones()`, `checkLevel()`, `routing()` | Phone/Headphone mic, choose headphones, calibration state, Calibrate, Check level, Recording details, diagnostics row, Bluetooth paragraph. No USB/external-mic choice and no output-device choice. |
| Calibration | `syncSheet()`, `calibrate(device)` | Device name, numbered instructions (5–7 lines), Measure, Clear measurement. |
| Preview | `reviewSession()`, `review(t)`, `reviewBlend(file)` | `Dialog` at 85 % height with a `FeatherStage`, "Smooth scene" and "Close". There is no play/pause/seek. A touch outside the window dismisses it (see ROADMAP P0 evidence). `review(t)`: 360 dp `VideoView` + Close. |
| Export | `exportSheet()`, `exportSession()`, `exportVideo(t)`, `exportMix()` | Diagnostics row at the top (it must be visible, E2E `-diagnostics-buttons`), "All takes together · MP4", "Watch all takes", "Full mix · WAV", per-take MP4s, "Save diagnostics · TXT". Progress is a deprecated `ProgressDialog`. No resolution choice, size estimate or plan info. |
| Diagnostics | `diagnosticsRow()`, `copyDiagnostics()`, `shareDiagnostics()`, `saveDiagnostics()` | Buttons only, duplicated in the Export and Microphone sheets. |
| System dialogs | 10 × `AlertDialog.Builder` (rename, delete, "Calibrate first?") and 1 × `Toast` | Default `Theme.Material` look. |

### UX problems

1. **Generic "AI-generated" look.** A teal-to-navy gradient, a lower-case wordmark in plain `sans-serif-medium`,
   rounded grey cards everywhere and pastel accents with no meaning. Nothing is uniquely Jammi.
2. **Repetitive cards and button stacks.** `action()` makes every option a full-width 54 dp `CARD` button, so sheets
   read as lists of identical grey bars. Primary, secondary and destructive actions look the same (Delete looks
   like Rename).
3. **Text-heavy sheets.** Scene, Sync, Microphone and Smart Mix explain themselves in paragraphs of 12–14 sp
   `MUTED` text. Musicians 1.5 m away cannot read them.
4. **Mixed glyph systems.** `JamIcon` vectors next to font glyphs "■ ✓ ↻ ▶ ━━ › − +". Rendering depends on the font
   and the visual weight is inconsistent.
5. **Colour tokens are misleading and scattered.** `LIME` is actually coral `0xffff896b`. Accents such as
   `0xff74dfc8`, `0xffb598f4`, `0xffffc467` and `0xfff28eaa` are hard-coded inline. The project-cover tint comes
   from a file-name hash and has no meaning.
6. **Small critical information.** The status `message` is 12 sp grey, tool captions are 10 sp, and the input meter
   is 4 dp. Errors and "Calibrate first" don't stand out.
7. **Dialog-based Preview** can be cancelled by a touch outside the window, has no transport, and takes 85 % of the
   screen. The Preview is the product's "wow" moment and is treated as a pop-up.
8. **Deprecated `ProgressDialog`** for export. It is modal, generic and gives no preview of what is being rendered.
9. **No hierarchy in Export.** Diagnostics come first (a QA visibility workaround), the main MP4 action is a grey bar
   like the others, and Watch is duplicated here, in the header and in the take sheet.
10. **No onboarding or templates.** `template="Solo portrait"` exists in the JSON but there is no UI for it. A new
    user lands directly in the camera.
11. **No RTL/Hebrew readiness and no motion system.** Every animation is ad hoc (`splash` 350 ms, countdown 220 ms).

---

## 2. Target screen map

```
Splash (animated, ≤ 900 ms, never blocks input)
└─ Home · project library
   ├─ Project card ─ long-press: Rename · Duplicate · Delete (with Undo)
   ├─ Settings (gear) ─ Audio settings · Calibration · Diagnostics · About/version · Plan
   ├─ Plan badge (Free / Premium) ─ Subscription screen
   └─ New jam (primary FAB-bar)
      └─ Template picker: Duo · Trio · Quartet · Five · Solo (single take) [maps to sceneSlots + template]
         └─ Record (first take)  ── framing guides for slot 1, tripod tip as a single dismissible chip
            └─ Overdub (take N)  ── previous takes playing in their slots, active slot highlighted
               ├─ Take strip ─ Take sheet: Retake · Versions · Name chips · Mute · Timing · Delete
               ├─ Quick tools: Scene · Click · Count-in · Input (mic chip shows the route)
               ├─ Preview (full-screen page, not a dialog)
               │  ├─ Transport: play/pause · restart · seek bar with take markers
               │  └─ Mix shortcut ─ Smart Mix
               ├─ Smart Mix (sheet, with pinned transport)
               │  ├─ Per track: Volume · Pan · Reverb · Mute · Solo · Reset to automatic
               │  ├─ Smart Mix bypass (A/B)
               │  └─ Room: Dry · Room · Echo · Warm · Hall + Amount
               └─ Export & share (page)
                  ├─ Resolution: 480p · 720p · 1080p · 4K (only if capture supports it)
                  ├─ Estimated size and duration, Free/Premium limits, watermark notice
                  ├─ Render progress (inline, cancellable) ─ Share sheet / Save to device
                  └─ More: Full mix WAV · single-take MP4s · Diagnostics row
Audio settings (page): Input (Phone · Wired · USB/external · Bluetooth) · Output · BT warning · Level check · Recording details
Calibration (page): device, 3 pictogram steps, Measure, result, Clear
Diagnostics (page): Copy · Share · Save, last-error summary, report size
Subscription (page): Free vs Premium comparison, no prices; dev entitlement toggle only in developer builds
```

Screen notes:

- **Splash.** Five vertical bars in the track colours rise like a level meter and settle into the wordmark. Home is
  built underneath and taps go through immediately (UX_NOTES: no artificial loading steps). The animation is skipped
  when `ANIMATOR_DURATION_SCALE == 0`.
- **Home.** Two-column grid of 9:16 cover cards. The cover is the first frame of the composed scene, with a thin
  coloured bar per take at the bottom. The bar replaces "N takes". A single 64 dp "New jam" bar sits at the bottom.
  Empty state: a large serif-italic line, "Start with a sound.", above the New jam bar.
- **Template picker.** One sheet with five big tiles, each showing the slot split as coloured columns. One tap
  starts the project. Default (one-tap path): last used template, preselected.
- **Record and Overdub** share one page. The camera fills the width. Active slot: track-colour outline, other
  slots dimmed 30 %. Bottom dock (from top to bottom): status pill, take strip (56 dp), transport row with
  Preview 64 dp · Record 88 dp · Mix 64 dp. Tools sit in a 48 dp chip row above the dock. During recording
  everything except Stop fades to 0 and is disabled; the clock grows to 40 sp tabular figures and the slot outline
  pulses in tally red.
- **Preview.** A full-screen page that replaces the 85 % dialog. It cannot be closed by an outside touch, which
  removes the cause of the P0 symptom by design. The real fix still follows the P0 root-cause work. Transport: 64 dp
  play/pause, restart, a seek bar with coloured take markers and time labels, and a "Mix" chip that opens the Smart
  Mix sheet over the running preview.
- **Smart Mix.** One 72 dp track strip per take (§4.8). A master "Smart Mix" switch at the top doubles as A/B
  bypass while playing. "Reset to automatic" exists per track and globally. Solo is new and render-time only. If
  persisted, add `solo` with `optBoolean(…, false)`; never rename keys.
- **Audio settings.** Inputs as a radio list with route icons (phone, wired, USB, Bluetooth). Each row shows the
  sample rate Android actually gives (`InputReport`). Bluetooth shows a persistent amber warning row ("Bluetooth
  mics record at call quality (16 kHz). Use the phone or a USB mic for music."). Output lists headphones/speaker
  with the calibration state chip. USB/external input needs new `RecordingRoute` work, which is engineering scope
  and not UI only.
- **Export.** Resolution chips (disabled chips show a lock and the reason, e.g. "4K needs 4K capture"). The
  estimate line is "≈ 38 MB · 0:42" (bitrate × duration). Free plan: 480p, ≤ 30 s, watermark notice ("Free exports
  carry a small Jammi mark in the corner, never over a performer"). Primary button "Export video" (64 dp, saffron).
  Progress replaces the button in place: a 6 dp bar, percentage, the frame being rendered as a thumbnail, and
  Cancel.
- **Subscription.** A feature comparison table, "Premium" in saffron, a CTA "See plans" that is disabled with
  "Pricing coming soon". No prices anywhere until approved. Developer builds (`ApplicationInfo.FLAG_DEBUGGABLE`, or a
  constant generated by `build.sh` for qa builds) show a "Developer entitlement: Free / Premium" toggle at the
  bottom with a red DEV tag. Release builds never render it.

---

## 3. Core journey (musician with an instrument, phone on a tripod)

Principles: the start/stop target is ≥ 88 dp and centred low (thumb zone). After Stop the take is **kept
automatically** and a snackbar offers "Retake" for 6 s. This replaces the "Take saved" sheet and one tap per
take. Retake still keeps the previous version (non-destructive). Calibration is asked for only when a click or
backing will be monitored, as today.

| Journey | Today (0.9.9) | Target | Target taps |
|---|---|---|---|
| First video from scratch (2 takes) | New session · Record · Stop · Keep · Record · Stop · Keep · Export icon · "All takes together" · SAF Save = **10** | New jam · Template (Duo preselected, or tap) · Record · Stop · Record · Stop · Export · Export video · Share target | **8–9** |
| Add a take to an existing project | Open row · Record · Stop · Keep = **4** | Open card · Record · Stop | **3** |
| Preview | Watch icon (dialog opens and auto-plays) = **1**, no pause/seek | Preview (auto-plays) = **1**; pause 1, restart 1, seek drag | **1** |
| Export | Export icon · All takes together · SAF Save = **3** | Export · Export video (last-used resolution) · Share/Save target | **3** |

The countdown (default 3 s) gives time to grab the instrument. A future option ("Stop automatically at the length
of take 1") would make overdubs hands-free. It changes recording behaviour, so it is listed for owner approval
and is not part of the redesign.

---

## 4. Design system ("Night Session")

Implement as `final class JamUi` (new file) holding constants and static factories that take a `Context`.
`MainActivity`'s `text()`, `button()`, `icon()`, `heading()` and `shape()` keep their signatures and delegate, so
existing callers and the QA harness keep working. Keep the old names `BG`, `CARD`, `INK`, `MUTED` and `LIME` as
aliases in phase 1 and migrate callers later.

### 4.1 Colour (ARGB). Contrast measured against `BG` / `SHEET` with the WCAG formula

| Token | Value | Use | Contrast as text |
|---|---|---|---|
| `BG` | `0xFF0E0C14` | Window background ("night stage", violet-black) | – |
| `SURFACE` | `0xFF17141F` | Cards, take strip | – |
| `RAISED` | `0xFF221E2D` | Buttons (secondary), chips | – |
| `SHEET` | `0xFF2A2538` | Bottom sheets, snackbar | – |
| `STROKE` | `0xFF3A3449` | 1 dp dividers, outlines | – |
| `SCRIM` | `0xB30E0C14` | Behind sheets and over video | – |
| `TEXT` | `0xFFF6F1E7` | Primary text (warm paper) | 17.3 / 13.1 |
| `TEXT_2` | `0xFFBDB4CC` | Secondary text | 9.8 / 7.4 |
| `TEXT_3` | `0xFF9A91AA` | Captions, disabled labels (min 12 sp) | 6.5 / 4.9 |
| `SAFFRON` (brand, primary action) | `0xFFFFB627` | New jam, Export, selected chip, Premium | 11.1 / 8.4; `BG` text on it 11.1 |
| `TALLY` (record) | `0xFFFF5A66` | Record button, recording state, destructive | 6.4 / 4.9; `BG` glyph on it 6.4 |
| `SUCCESS` | `0xFF5EE6C4` | Calibrated, saved | 12.6 / 9.6 |
| `WARNING` | `0xFFFFC857` | Calibration needed, Bluetooth | 12.6 / 9.6 |
| `ERROR` | `0xFFFF7A85` | Error text (on dark) | 7.7 / 5.9 |

Track colours (`TRACK`, slot order; they replace `TRACK_COLORS`, same count of 6, and the mapping
`sceneSlot % 6` is unchanged):

| # | Name | Value | On `BG` | `BG` text on it |
|---|---|---|---|---|
| 0 | Mint | `0xFF5EE6C4` | 12.6 | 12.6 |
| 1 | Violet | `0xFFB59BFF` | 8.4 | 8.4 |
| 2 | Amber | `0xFFFFC857` | 12.6 | 12.6 |
| 3 | Sky | `0xFF6DB8FF` | 9.2 | 9.2 |
| 4 | Rose | `0xFFFF8FB3` | 9.1 | 9.1 |
| 5 | Lime | `0xFFB9E46C` | 13.3 | 13.3 |

**On video** (slot outlines, slot chips in Record/Preview): video luminance is unknown, so never draw a bare
colour. Draw a 3 dp `0x99000000` outer stroke under a 2 dp track-colour stroke. Slot chips are a track-colour fill
with `BG` text (≥ 8.4:1 whatever the video). Track colours are UI only and never rendered into the export.
Exception: the optional watermark, which is `TEXT` at 70 % alpha.

Rules: one saffron element per screen (the primary action). Tally red means "recording or destructive" and
nothing else. Track colours identify takes and are never used for generic accents.

### 4.2 Typography (system families only, `Typeface.create(family, style)`)

| Style | Family | Size sp | Weight/style | Letter spacing (em, `setLetterSpacing`) | Use |
|---|---|---|---|---|---|
| `WORDMARK` | `sans-serif-black` | 40 | black | -0.04 | "jammi" on Splash/Home |
| `DISPLAY` | `serif` | 30 | italic | 0 | Empty states, splash tagline (the editorial "voice") |
| `TITLE` | `sans-serif-black` | 24 | black | -0.01 | Page titles, sheet titles |
| `HEADLINE` | `sans-serif-medium` | 18 | medium | 0 | Project names, track names |
| `BODY` | `sans-serif` | 16 | regular | 0 | Default text |
| `LABEL` | `sans-serif-medium` | 15 | medium | 0.01 | Buttons, chips |
| `CAPTION` | `sans-serif` | 13 | regular | 0.01 | Secondary lines (min size anywhere: 12 sp) |
| `OVERLINE` | `sans-serif-condensed` | 12 | bold | 0.12, upper case | Section labels ("INPUT", "ROOM") |
| `CLOCK` | `sans-serif-condensed` | 22 idle / 40 recording | bold | 0, `setFontFeatureSettings("tnum")` | Timer, BPM, dB values |

Respect font scaling (sp). Test at 1.3× (UX_NOTES acceptance). Text is never baked into bitmaps.

### 4.3 Spacing, radii, elevation

- **Spacing scale (dp):** `S1=4, S2=8, S3=12, S4=16, S5=24, S6=32, S7=48`. Page side padding 16. The gap between
  sections is 24. The gap between related controls is 8.
- **Touch targets:** minimum 48 dp. Controls used while holding an instrument (transport, take strip, Stop) are
  ≥ 64 dp. Record/Stop is 88 dp.
- **Radii (dp):** `R_CHIP=999` (pill), `R_BUTTON=16`, `R_CARD=20`, `R_SHEET=28` (top corners only), `R_STAGE=20`,
  `R_THUMB=12`.
- **Elevation:** on dark, depth comes from surface tone first and shadows second. `setElevation` levels: 0 (page),
  2 dp (cards), 8 dp (FAB bar, snackbar), 16 dp (sheets). Use `setOutlineAmbientShadowColor/SpotShadowColor`
  (API 28+, minSdk 31 is fine) with `0xFF000000`. Glow: the Record button uses a `TALLY` spot shadow at 12 dp
  while recording, and the primary saffron button a `SAFFRON` spot shadow at 8 dp.

### 4.4 Component specs (factory names for `JamUi`)

1. **`recordButton(ctx)`.** 88 × 88 dp circle. Idle: `TALLY` fill, 4 dp `BG` inner ring, 4 dp `TEXT` outer ring
   (a "tally lamp"). Recording: it morphs to a 32 dp `TEXT` rounded square (stop) on `TALLY`, and a 1.2 s
   breathing halo scales 1.00↔1.06. Disabled (camera opening): `RAISED` fill + spinner ring. Haptic
   `CONFIRM` on start and `REJECT` on refusal. contentDescription stays "Record or stop a take".
2. **`transportButton(ctx, glyph)`.** 64 dp circle, `RAISED`, 28 dp glyph in `TEXT`. Pressed: ripple
   `0x33FFFFFF`, scale 0.96.
3. **`primaryButton(ctx, label)`.** Height 64 dp, `R_BUTTON`, `SAFFRON` fill, `LABEL` 17 sp in `BG`, optional
   leading 24 dp glyph. **`secondaryButton`:** 52 dp, `RAISED`, `TEXT`. **`dangerButton`:** 52 dp, transparent
   with a 1.5 dp `TALLY` stroke and `TALLY` text. **`textButton`:** 48 dp, no fill, `SAFFRON` text.
4. **`chip(ctx, label, selected)`.** 40 dp tall (48 dp hit area via `TouchDelegate`/padding), pill. Unselected:
   `RAISED` + `TEXT_2`. Selected: `SAFFRON` + `BG` text + a check glyph. Track variant: track-colour 8 dp dot +
   label. Replaces the stacked `action()` bars for presets, counts and resolutions.
5. **`trackStrip(ctx, take)`** (Mix sheet). 72 dp collapsed / 184 dp expanded. A 6 dp left bar in the track
   colour. A 40 dp thumbnail. Name `HEADLINE` in the track colour. A live 3 dp level meter under the name.
   Right: Mute `M` and Solo `S` square toggles (40 dp, `R_BUTTON` 10; Mute on = `TEXT_3` strike, Solo on = track
   fill + `BG` letter). The Volume slider is always visible. Tap to expand to Pan (centre detent, "L 30" / "C" /
   "R 30") and Reverb, plus "Reset to automatic" as a `textButton`. Manual values show a small saffron dot
   ("changed from Smart Mix").
6. **`bottomSheet(title)`.** It replaces `openSheet`'s internals and keeps returning the content
   `LinearLayout` and assigning `sheet`. `SHEET` background, top radius 28, a real 36 × 4 dp handle (drawable, not
   "━━"), `TITLE` heading, height wraps the content up to 88 %, slide up 240 ms. `setCanceledOnTouchOutside(true)`
   for settings sheets, **false** for sheets with running playback. Optional pinned footer (transport or primary
   button) stays visible without scrolling.
7. **`toggle(ctx, label, on)`.** A `Switch` restyled with track/thumb tint lists: on = `SAFFRON` track at 50 % +
   `SAFFRON` thumb, off = `STROKE` track + `TEXT_3` thumb. The row is 56 dp with a `BODY` label and an optional
   `CAPTION` line.
8. **`slider(ctx, color)`.** A `SeekBar` with a custom progress drawable: 6 dp track `STROKE`, fill in `color`,
   24 dp thumb (`TEXT` with a 2 dp `color` ring), 48 dp tall row. The value label (`CLOCK` 15 sp) sits right-aligned
   on the same row as the name. Double-tap resets to the default (Smart Mix value).
9. **`snackbar(msg, action)`.** It replaces `Toast` and transient `say()` messages. `SHEET`, `R_BUTTON`, 8 dp above
   the dock, max 2 lines `BODY`, optional saffron action, 4 s (6 s with action), slide + fade 160 ms.
   **`say()` must keep writing to `message`** (QA reads `a.message`). The status pill mirrors it.
10. **`statusPill`.** The `message` TextView, restyled: 36 dp, `RAISED` pill, `CAPTION`→`BODY` 15 sp, leading
    8 dp dot (`SUCCESS`, `WARNING`, `ERROR` or `TALLY` while recording).
11. **Progress.** Determinate `linearProgress` (6 dp, `STROKE` track, `SAFFRON` fill, radius 3), used inline in
    Export and calibration. Indeterminate: a 24 dp ring. Input meter: 8 dp, three zones (track colour to −12 dBFS,
    `WARNING` to −3, `TALLY` above), peak-hold tick 1 s. No `ProgressDialog` anywhere.
12. **Project card.** Two-column grid, 9:16 cover, `R_CARD`, cover gradient scrim at the bottom 40 %, name
    `HEADLINE`, date `CAPTION`, take colour bars (4 dp each) along the bottom edge.

### 4.5 Motion

| Token | Duration | Interpolator (`PathInterpolator`) | Use |
|---|---|---|---|
| `M_FAST` | 90 ms | standard (0.2, 0, 0, 1) | Press, toggle, chip select |
| `M_BASE` | 160 ms | standard | Snackbar, fades, icon morph |
| `M_SHEET` | 240 ms in / 200 ms out | decelerate (0.05, 0.7, 0.1, 1) / accelerate (0.3, 0, 0.8, 0.15) | Sheets, page transitions |
| `M_HERO` | 360–900 ms | decelerate | Splash, countdown digits, export done |

Rules: motion confirms an action, never delays one. Nothing animates during recording except the clock, the
meter and the halo (no layout passes on the UI thread while capturing). When `ANIMATOR_DURATION_SCALE == 0`, jump
to the end state. Countdown: digit 120 sp `CLOCK`, scale 1.3→1.0 + fade, one per second, tick haptic.

### 4.6 Iconography

Keep `JamIcon` (24-unit grid, round caps/joins). Raise the stroke to 2.0 for glyphs drawn ≤ 28 dp and keep 1.8
above that. Fill only for play, stop, record and Solo/selected states. Remove every font glyph (■ ✓ ↻ ▶ ━━ › − +)
and add vector glyphs: `pause`, `restart`, `share`, `copy`, `check`, `chevron`, `close`, `undo`, `more`, `minus`,
`usb`, `bluetooth`, `speaker`, `wand` (Smart Mix), `lock`, `spark` (Premium), `bug` (Diagnostics), `grid`
(template). Every icon button keeps a `contentDescription` and a tooltip. Icons inherit the colour of their text
label, and track colour is used only where the icon refers to a take.

### 4.7 Brand voice

Short, warm, musician-to-musician. Verbs first ("Record take 2", "Export video"). Never technical in the main
flow: "Headphones need a quick timing check", not "Calibration needed". Celebrate once ("Your jam is ready"),
never with exclamation-mark strings. Errors say what was kept and what to do: "Take 3 is saved. Camera
stopped—tap Record to try again." English only for now. Keep strings in one place so Hebrew/RTL (B16) can follow,
and use `start/end` paddings and gravity everywhere.

---

## 5. Phased implementation plan

Before every phase: run all `tests/test_*.py` + `qa/jvm/compare.sh … v097` (note the result), and capture the
baseline screenshots (below). After every phase: the same tests, the E2E workflow on `qa/design-<phase>` (read
every `QA|` line, 38+/38+), the `legacy` mode (0.9.6 project loads), and a `RELEASE_<v>.md` with verified and
not-verified lists. Each phase ships separately with a phone acceptance checklist.

**Contract the QA harness depends on (must not change without updating `qa/android/*` in the same commit):**
the methods `newProject()`, `openProject(String)`, `go(String)`, `begin(boolean)`, `stopAll()`, `reviewSession()`,
`exportSession()`, `exportSheet()`, `copyDiagnostics()` and `save()`; the fields `message` (TextView, set by
`say()`), `sheet` (Dialog, `isShowing()`/`dismiss()`), `takes`, `cameraReady`, `recording`, `busy`,
`captureWorking`, `exporting`, `playing`, `diagWorking`, `sessionVisuals` (`clips/players/views/ready`),
`projectFile`, `mirror`, `frontCamera`, `countIn`, `sceneCuts`, `pendingExport` and `reviewingVideo`. The
Export sheet must show the strings "Copy diagnostics" and "Share diagnostics" **fully visible without scrolling**,
plus "Save diagnostics" (E2E `-diagnostics-buttons`). Stopping a take must leave a dismissable `sheet` or none
(`recordTake` dismisses it if shown).

| Phase | Scope | Risk control |
|---|---|---|
| 0 | Baseline screenshots + tests on 0.9.9. Add `JamUi` with tokens only, `LIME` etc. still aliased. | No visible change; diff is additive. |
| 1 | Factories (`primaryButton`, `chip`, `slider`, `toggle`, `bottomSheet`, `snackbar`, `statusPill`), new `JamIcon` glyphs, palette swap, font glyphs removed. `openSheet()` keeps its signature and the `sheet` field. | Same screens, same flows; screenshot diff review. JVM test: contrast of every token pair ≥ 4.5 (pure Java, new `tests/test_design_tokens.py`). |
| 2 | Export: replace `ProgressDialog` with inline progress/cancel inside the export sheet/page. Primary "Export video", diagnostics row as a compact pinned footer (still visible → E2E passes). | `exportSession()` semantics, cancellation and `exporting` flag unchanged. E2E export + cancel step. |
| 3 | Record/Overdub restyle: 88 dp record, dock, chip tools, status pill, slot outlines on video, auto-keep + Retake snackbar (replaces `takeFinished` sheet; keep the method as a no-op or snackbar so callers compile). | Camera/encoder code untouched. E2E 2-take workflow + overlay checks. Phone checklist: one-handed use, 1.5 m readability. |
| 4 | Splash animation, Home grid with scene covers, Template picker (writes `sceneSlots`, `sceneCuts`, `template`, all existing keys). | Covers built off the UI thread (like thumbnails today). Legacy-project E2E. |
| 5 | Preview as full-screen page with play/pause/restart/seek + Mix chip. **Only after the P0 Preview root cause is fixed**; `reviewSession()` stays the entry point. | E2E: open → play → close ×5, 3 and 4 takes. |
| 6 | Smart Mix sheet with track strips, Solo, Reset to automatic, bypass A/B. | `LiveMixer` unchanged except Solo gating; JVM test that Solo/Mute produce the expected gains; preview == export mix test. |
| 7 | Audio settings and Calibration pages, Diagnostics page (`copyDiagnostics/shareDiagnostics/saveDiagnostics` reused). | USB input requires `RecordingRoute` work and owner approval; Bluetooth warning text test. |
| 8 | Export resolution + estimate + Free/Premium gating and watermark; Subscription screen; dev entitlement toggle in debuggable builds only. | Needs owner decisions (pricing, billing, watermark). The default entitlement in release must be checked by a test. |
| 9 | Split `MainActivity` into screen classes (B16). | Architecture change: ask first; do last, protected by the full E2E. |

### Screenshots to capture for review (portrait, 1080×2400, emulator + Redmi)

1. Splash mid-animation and final frame.
2. Home, empty state.
3. Home with 3 projects (2-, 3-, 5-take covers).
4. Project long-press menu, and the delete snackbar with Undo.
5. Template picker.
6. Record, first take, idle (camera ready).
7. Record, countdown "3".
8. Record, recording (Stop button, large clock, tally outline).
9. Overdub, take 2 idle with take 1 visible in its slot.
10. After Stop: auto-kept snackbar with Retake.
11. Take sheet.
12. Preview playing, 2 takes, transport visible.
13. Preview, 4 takes, seek bar mid-drag.
14. Smart Mix sheet, collapsed strips.
15. Smart Mix sheet, one strip expanded, Solo on.
16. Smart Mix bypass off (A/B state).
17. Audio settings with phone mic selected.
18. Audio settings with Bluetooth mic selected (warning visible).
19. Calibration before measuring.
20. Calibration after a successful measurement.
21. Export, Free plan (480p selected, 4K locked, watermark notice).
22. Export, Premium dev entitlement (1080p).
23. Export in progress.
24. Export done, share sheet.
25. Diagnostics page.
26. Subscription page, release build (no dev toggle).
27. Subscription page, developer build.
28. Font scale 1.3× on Record and Smart Mix.
29. TalkBack focus on the Record button.
