# Sync audit sync1 → audio3 (2026-12-21, local Mac session, Redmi Note 15 Pro+ over ADB)

**Status: no synchronization regression measured. The owner's report is pending a real-world listening verification.**

## Report
After audio1 to audio3 the owner heard "a noticeable synchronization regression" against sync1 (0.11.0-sync1, versionCode 50,
commit d1619d5). The owner heard it in the preview (Review), most clearly in *Session Dec 21 · 16:03* (Takes 4 and 5, recorded with audio1 = MIC).
What exactly is heard was not yet specified: flam between layers, picture against sound, layers against the click, or growing over time.

## 1. Code audit (d1619d5 → 3163547)
`git diff --stat d1619d5 3163547 -- src` touches four files: `MainActivity`, `MonitorMix`, `RecordingRoute` and the new `HeadroomTest`.

| Commit | Runtime change | Timing relevance |
|---|---|---|
| a497485 audio1-probe | `HeadroomTest` (Developer-only test, own AudioRecord) | none: not in the capture, calibration or playback paths |
| 675dece audio1 | phone mic Auto = `MIC` instead of `UNPROCESSED`; calibration keys carry the source (`syncKey` `#MIC`, `RecordingRoute.calibrationKey` `:MIC`); calibration and capture use one source (`captureSourceFor`) | input latency could differ per source → measured in §3: it does not |
| 5ca6463 audio2 | Review/Play only (`review = streamingMix && !recording`): one whole-mix gain (`MonitorMix.playbackTrim` → `backingTrim`) set before the AudioTrack is created | none for overdubs (recording = true keeps the old path); first Play could wait 0.45–0.54 s for the peak scan |
| 3163547 audio3 | that scan is prefetched in the background (never during capture) and shared with Play | removes the wait: on the phone `cached:true ms:0` |

Unchanged since sync1: `TransportTiming`, `VideoTimeline`, `StageCompositor`, `SessionVisuals`, `LatencyProbe`, `SyncState`, `OutputKeepAlive`,
`ClickTrack`, `ClockEstimate`, `DriftEstimate`, the trim / video-lead formulas and the project JSON (no key added or renamed).

## 2. Evidence from the owner's sessions (diagnostics 2026-12-20 18:07 and 2026-12-21 17:23)
- Calibrations correct on both days, each from the takes' own stream: Dec 20 (Raw) settled −13.67 ms, Dec 21 (MIC) settled −18.71 ms;
  consecutive MIC probes agree within 0.06 ms; all takes `syncVerified:true`, timestamp offset drift ≤ 1.1 ms per take.
- Preview health identical: audio starts ~155 ms after the request, 1 underrun, ~10 clock back-steps of ≤ 30–39 ms per preview on both
  sync1 (Dec 20) and audio3 (Dec 21 17:15, `playback level cached:true ms:0`).
- Layers against the click they were played to (`qa/sync/GridTiming.java`, on-beat onset medians, 78 BPM, human playing — a comparison,
  not an engine measurement):

  | Session | Layer 1 | Layer 2 | Layer 2 − layer 1 |
  |---|---|---|---|
  | Dec 21 16:03 (audio1, MIC) Take 4 / Take 5 | −28.2 ms | −19.8 ms | +8.4 ms |
  | Dec 20 17:30 (sync1, Raw) Take 2 / Take 10 | −36.6 ms | −27.6 ms | +9.0 ms |

  Both sessions show the same picture: the overdub sits ~8–9 ms later than the first layer. Nothing MIC-specific.

## 3. Acoustic loopback on the phone (audio3, 2026-12-21 17:43–18:00)
Setup as on 2026-12-17 (`docs/SYNC_INVESTIGATION_2026-12-17.md` §3): one Redmi Buds 6 Play earbud at the bottom microphone, new test
session *Session Dec 21 · 17:43* (shared scene off, click on, 90 BPM, one-bar count-in), Developer audio source switched between Auto (= MIC)
and Raw and back to Auto. Analysis: `qa/sync/loopback_analysis.py` (self-test passes) on the original take audio
(`Jammi-syncAB-20261221.zip`). Previous takes were at the default level (backing trim 0 dB), so takes 2–4 also contain the earlier takes'
recorded clicks; those are aligned within ~2.4 ms, so they can bias a residual by at most that much.

**Calibrations (one Bluetooth stream, epoch 2):**
- First Headphone sync 120–340 s after the stream started: 20.38 → −2.48 ms over 9 probes (≈ −6 ms/min) → "Connection unstable".
  Correct behaviour (SyncState refuses an unsettled stream, the D3 drift).
- Then, interleaved in the same stream: MIC −4.71, −6.08, −7.79, −8.29 · Raw −9.06, −9.33 · MIC −10.52, −10.67 · Raw −11.60, −12.46 ·
  MIC −12.94, −12.90 ms (each pair 27.5 s apart).
- **MIC versus Raw input latency:** a fit `correction = a + b·t (+ c·t²) + Δ·[Raw]` over the 10 interleaved probes gives
  **Δ = −0.08 ms** (linear, residual sd 0.44 ms) / **+0.25 ms** (quadratic, sd 0.23 ms). MIC and Raw have the same input latency on this
  phone within ±0.3 ms, so the Raw→MIC change shifts no take against its picture or its click.

**Takes (30 s each, 46–47 clicks, none missed, confidence ≥ 0.79):**

| Take | Source | Calibration applied | Round trip | Applied | Residual median | sd | P95 \|e\| | max \|e\| | Drift ms/min |
|---|---|---|---|---|---|---|---|---|---|
| 1 | MIC | −10.67 | 692.83 | 690.50 | +2.33 | 0.20 | 2.40 | 2.44 | −1.04 |
| 2 | MIC | −10.67 | 737.90 | 735.88 | +2.02 | 0.14 | 2.10 | 2.10 | −0.37 |
| 3 | Raw | −12.46 | 692.74 | 692.06 | +0.68 | 0.52 | 1.19 | 1.21 | −3.17 |
| 4 | MIC | −12.90 | 861.96 | 862.15 | −0.18 | 0.06 | 0.31 | 0.34 | +0.22 |
| sync1 baseline (2026-12-17 A2–A6, Raw) | | | | | −1.17 … −2.23 | ≤ 0.08 | ≤ 2.30 | ≤ 2.32 | ≤ +0.22 |

All values in ms. Takes 1 and 2 were recorded 2–3 min after their calibration while the stream still drifted (the next calibration had
moved by −1.9 ms), which explains their +2 ms; take 4, recorded right after its calibration, lands at −0.18 ms. The four takes' original
audio is clean: flat tops 0, full-scale samples 0, peaks −22.4 … −12.0 dBFS.

## 4. Conclusion
- Measured on the device: audio3 overdubs land within |median| ≤ 2.33 ms and P95 ≤ 2.40 ms of the click, the same as sync1
  (≤ 2.23 / ≤ 2.30 ms). MIC and Raw have the same input latency (±0.3 ms). Preview start and clock health are unchanged. No timing code changed.
- The reported regression is therefore **not reproduced by measurement**. It stays open as **pending real-world listening verification**
  by the owner. The release 0.11.0-rc1 ships the audio3 code unchanged; no timing offset was guessed or added.
- Not measured today: the picture against the sound in Review (this loopback measures audio against audio; the picture uses the same
  timestamps, and the unchanged input latency means no new picture shift), wired or USB inputs, and other earbuds.

## 5. Next step when the owner listens
1. Say which of these is heard: layers flam, picture against sound, layers against the click, or a drift that grows over the take.
2. Note the session, take numbers and the time in the take.
3. Targeted measurement for that symptom: a clap test on video for picture against sound, the loopback above for layers, or a
   long take for growth.
4. If sync1 code is needed back on the phone: a rollback build (sync1 code with versionCode ≥ 57) can be made (`docs/ROLLBACK.md`).

## rc1 on the phone (18:42–18:51)
The release 0.11.0-rc1 (same code) was installed over audio3. Play on Session Dec 21 · 16:03: +2.92 dB cached, 0 underruns, 0 seeks,
11 back-steps ≤ 35 ms. Headphone sync settled −8.71 / −9.12 ms on a new stream; loopback Take 5 (MIC) recorded. The owner stopped all
testing before Take 5 was exported, so rc1's own residual is not measured (RELEASE_0.11.0-rc1.md).

## Artefacts
- Phone: test session *Session Dec 21 · 17:43* (5 loopback takes; Take 5 on rc1) and `Download/Jammi/Jammi-syncAB-20261221.zip`; the owner's projects
  were not changed. Developer audio source restored to Auto.
- Mac (not in git, the owner's recordings): `~/Jammi-backups/2026-12-21-sync-ab/` (JammiDiag log of the run, the ZIP and WAVs),
  `~/Jammi-backups/2026-12-21-audio1/` (owner's Dec 21 takes and diagnostics), `~/Jammi-backups/2026-12-20-sync1-vc50/` (sync1 takes).
