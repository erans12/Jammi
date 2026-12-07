# Jammi 0.10.0 — one preview engine, real export quality, export plans, USB microphones, Night Session look (GitHub Release `v0.10.0-build15`)

versionCode 25 (0.9.9 was 24), same application ID `com.jammi.studio` and signing key; installs over 0.9.9
without touching projects. Project JSON: one new optional key per take (`solo`, read with `optBoolean(…, false)`);
nothing renamed, old projects open unchanged (emulator `legacy` mode builds a 0.9.6-format project and exports it).
Recordings (PCM/MP4) are never rewritten.

Built on branch `claude/nifty-pasteur-jk3moj` at commit `32f3ed9` (includes the 4-take decode-order fix) by a manual run of
`build-apk.yml` (#15); certificate checked `C2C351FC…1877`; APK `Jammi-0.10.0.apk`, 344,534 bytes. **Not merged into `main`**
(owner's decision). A stuck queued run (#14, commit `7e3bddf`, without the 4-take fix) may still publish `v0.10.0-build14`: install build15.

## What changed, compared with 0.9.9

| Area | 0.9.9 | 0.10.0 |
|---|---|---|
| Preview / overlay | One `MediaPlayer` per take, `SEEK_CLOSEST` re-seeks, separate drawing path from export; on the Redmi the dialog closed itself and the overlay reported player errors | `StageCompositor`: one TextureView + one GL context, one `MediaCodec` decoder per take through `SessionExport.drawClip` (the export shader), clocked by the AudioTrack position. Preview is the export picture by construction (emulator: mean difference 7.9 of 255). `SessionVisuals` stays only as an automatic fallback if GL fails, logged |
| Preview dialog | Touch outside closed it; no transport | Touch outside ignored; Restart, Pause/Play, seek bar with time, Mix over the running Preview, Close. Play from any position |
| Idle overlay | Players kept decoding | The overlay holds its picture when nothing plays; it shows the previous take before the next recording starts |
| Preview picture rules | — | Picture clock never steps back within one playback; a paused or scrubbed picture is the last frame at or before the position (emulator: 0 ms off); no backwards flash during catch-up; a decoder seeked before its first output keeps its codec data |
| Session export | Camera, its preroll encoder and the overlay kept running beside the export | Export runs alone: camera and overlay close and reopen afterwards. Emulator: no more "Decoder stalled", and an 8 s 1080p two-take export took 23–25 s instead of 67–74 s. On the phone this also avoids two hardware encoders at once |
| Export bitrate | Encoder default mode; owner's export measured **3.8 Mbit/s** of 16 requested | `EncoderSetup`: CBR where the encoder supports it, else VBR; High profile when listed; 1 keyframe/s; logged fallback if the encoder refuses. Same for capture |
| Colour | Untagged | Export tagged BT.709, limited range, SDR (checked in every emulator export) |
| Frame rate | Camera auto range | Camera asks for a fixed 30–30 fps range when offered (`camera fps-range` logged) |
| Measurements | — | Each take and export reports measured Mbit/s, fps, dropped frames and colour tags (`VideoProbe`, diagnostics) |
| Export quality | Always 1080×1920 | 480p / 720p / 1080p / 4K presets with a size estimate; 4K only for 4K recordings and encoders that accept it (never upscales) |
| Plans | — | **Free:** 480p, first 30 s, "♪ Jammi" mark bottom-right. **Premium:** all qualities, no mark. **Dev test:** explicitly labelled developer mode, everything unlocked. Local setting only: **no billing, no prices, no accounts.** Default on this build: Dev test |
| External microphones | Phone or headset only | USB / wired microphones listed in Microphone & sync, recordable while listening on Bluetooth or wired headphones. Chosen microphone missing → recording refuses with its name (never a silent phone fallback). Unplugged while recording → stops and keeps the take. Plugged in → logged and offered |
| Mix | Mute, volume, pan, reverb | + **Solo** per track (saved in the project, honoured by preview and export; export warns when Solo is on) and **Reset to automatic** per track |
| Look | 0.9 style | "Night Session" palette (saffron accent, track colours, tally-red Record), rounded sheets with a handle, animated splash (skipped when system animations are off). Same screens and flow; see `docs/DESIGN.md` for the screen map and the full redesign plan |
| Diagnostics | — | Report adds: Solo state, chosen input, export plan, preview engine and its fps / decode / draw / swap timings, decoder errors, encoder mode |

## Verified (how)

- **JVM:** all 20 `tests/test_*.py` pass (new: `test_video_quality.py`, `test_export_plan.py`,
  `test_external_input.py`; `test_regressions.py` extended), numeric gate 25/25. They measure: bitrate table and
  frame statistics (dropped frames from timestamp gaps); every tier × preset × source × encoder combination,
  Free 30 s cap, watermark placement outside the performer slots, size estimates; USB/wired input selection
  with stub devices (exact identity, unique type+name match, missing device refuses with its name, media mode for
  external inputs); and code guards for the preview rules (idle hold, skip unchanged frames, seek-from-target,
  3 s forward-seek limit, late frames onto the texture, no backwards flash, no flush before the first output,
  pending-frame latching, monotonic picture clock (`TransportTiming.Steady`, 6 cases), export closes camera and
  visuals, overlay index on an empty stage). Each guard was checked to fail without its fix.
- **Emulator end-to-end** (API 34, `qa-android.yml` on this branch, 12 runs, each fixing what the previous one found; final run 47911337391 on the released commit: **76 PASS, 0 FAIL** (incl. mandatory 4-take movement 4/4);
  see `docs/QA_HISTORY.md`): Preview drawn by the GL compositor with 0 decoder errors; stays open after a touch
  outside; restart, pause, paused seek (0 ms from the correct frame), Mix over Preview; 5/5 repeated open → play →
  close rounds; 4-take Preview with all 4 pictures moving;
  previous take moving while recording; preview == export (7.9 / 255); exports with every take in its slot;
  BT.709 tags; 30.00 fps with 0 dropped frames; 4-take export 4/4 slots; Free plan 480×854, 30 s, watermark;
  Premium 720×1280 without mark; diagnostics report/share/copy; 0.9.6-format project opens and exports; monkey +
  lifecycle 0 crashes, 0 ANRs.

## Not verified on the phone (the emulator cannot show these)

- **Real export and capture bitrate.** The emulator's software encoder offers neither CBR nor VBR, so it stays
  in default mode (≈1–1.5 Mbit/s there). Whether the Redmi's encoder now reaches 12–20 Mbit/s must be read from
  the phone (diagnostics → take/export lines show measured Mbit/s and the encoder mode).
- **A/V sync while Preview plays.** The emulator draws Preview at 2–8 fps in software GL, so playback sync is only
  logged there (INFO), not judged. Pause, seek and preview==export were judged.
- Preview with 3–4 takes at full speed on the Redmi (hardware decoder count). Whether the dialog-closing and
  "Take 6 player error" problems of 0.9.9 are gone — the new engine no longer uses `MediaPlayer`, but only the
  phone proves it.
- Fixed 30 fps camera range on the Redmi; colour tags read by Gallery / Instagram / WhatsApp.
- USB microphones and USB + Bluetooth headphones on HyperOS (no USB audio on the emulator). Latency calibration
  per microphone/headphone pair must be run once per pair.
- The splash and the new look on the phone's screen.
- Export time on the phone (emulator, software codecs: an 8 s two-take 1080p export 23–25 s with the camera closed; not representative).

## Not done in this release (and why)

- Smart Mix adaptive noise reduction / corrective EQ: needs listening tests on real takes first.
- Stereo USB capture: changes the take format (mono PCM today) — needs the owner's approval (rule 10).
- Foreground service for long recordings; 4K capture; the full screen restructuring from `docs/DESIGN.md`
  (this release restyles, it does not move screens).
- Billing and prices: not started, by instruction.
