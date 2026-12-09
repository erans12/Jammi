# Shared stage without columns — architecture proposal (for owner approval)

Status: **proposal only**. The current slot compositor (`Composition` / `SceneLayout` / `StageCompositor` /
`SessionExport.drawClip`) stays the default and is not touched until the replacement is validated on the phone.

## 1. Goal (owner, 0.10.0 report)

A performer sits close to the camera, *beside or partly in front of* earlier versions of themselves, in one real room.
Instruments (guitar necks, hands, mic stands) stay complete. Three or four musicians fit in a close-up shot. Overlap
and depth look natural. Widening the feathered seams is explicitly not enough.

## 2. The key fact Jammi can exploit: a fixed camera

All takes are filmed from a tripod, in the same room, with exposure and white balance locked (0.10.1 now stores the look
only after AE/AWB have settled). So every take shows **the same background pixels** wherever the performer is not.
That turns a hard problem (general video matting) into a much easier one: **background subtraction against a clean plate**,
which catches *anything* that is not the room — the person **and** the guitar, the bow, the mic stand — with no
model that has to "know" what a guitar is. Person-only ML segmenters (MediaPipe selfie / multiclass, ML Kit selfie)
do not include instruments; general subject segmenters run at hundreds of ms per frame and need Play-services
dependencies, which conflict with Jammi's dependency-free build.

## 3. Pipeline

```
takes (MP4, untouched) ──► clean plate ──► per-take matte (GPU) ──► depth order ──► composite back→front over plate
```

### 3.1 Clean plate (background without performers)
* **Automatic:** per-pixel temporal median of frames sampled from *all* takes (e.g. 24 frames per take at
  270×480). A pixel is background in most takes as long as performers sit in different places — exactly Jammi's use case.
  Pixels covered in every take (the same spot used twice) are flagged; the UI then asks for a 3-second "empty room" shot.
* **Optional explicit plate:** "Record empty room (3 s)" before the first take: best quality, one tap.
* Stored as a PNG beside the project (non-destructive; regenerated when takes change). Old projects: generated on demand.

### 3.2 Matte per take (the core)
Computed **live in a shader** from the take frame and the plate, at reduced resolution, so preview and export use the
same code (rule 8) and no extra video decoders are needed:
1. Colour distance take↔plate in a luminance-normalised space (chroma distance + a separate luma ratio), so soft shadows
   and the small AE flicker register as "shadow", not as "foreground".
2. Hysteresis threshold (strong / weak) + connectivity to the strong region: thin weak structures (guitar neck, strings
   hand, bow) survive if they touch the body; isolated noise dies. (A plain morphological opening would erase a neck.)
3. Temporal stabilisation: an exponential blend with the previous matte of the same take (ping-pong FBO per take),
   faster on motion, slower when static — removes flicker without ghosting the strumming hand.
4. Edge refinement: guided filter / joint-bilateral upsampling of the low-res matte using the full-resolution frame,
   so hair and fretboard edges follow the real picture instead of a blurred blob.
5. Shadows: the "shadow" component multiplies the plate under the performer (a soft contact shadow), which is what makes
   people look *in* the room rather than pasted on it.

### 3.3 Depth ordering and overlap
* Default order: automatic by the lowest point of each matte (feet/chair lower in frame = closer to the camera).
* User override: drag performers to "front / back" in the Scene sheet (stored per take with `opt*` defaults, keys added,
  never renamed — rule 6).
* Composite: `out = plate; for take in back→front: out = mix(out, take, matte)` — a performer in front naturally covers
  the one behind, including instruments.

### 3.4 Flexible positioning
* Primary: **no positioning at all** — performers sit where they physically were; overlap is handled by the mattes.
  This keeps floor contact, scale and perspective real.
* Secondary (later): small horizontal nudge per take (±10% width) for framing fixes; scaling would break perspective,
  so it is not offered.

### 3.5 Recording experience
* No coloured zones. The live overlay shows previous performers matted over the camera preview (the existing overlay
  compositor gains the matte pass), so the performer can sit beside or slightly behind them and see it immediately.
* A light warning when the new performer overlaps an earlier one at the same depth ("you are inside Take 2").

## 4. Performance on Android (Redmi Note 15 Pro+, SM7635, measured baseline 0.10.0: 27–30 fps preview, 3 takes)

| Stage | Where | Cost estimate (to be measured) |
|---|---|---|
| Plate median (24 frames × N takes at 270×480) | once, background thread after a take is registered | ~1–3 s per project, not on the audio/camera path |
| Matte pass per take (270×480 → 2 FBO passes + guided filter) | GPU, same GL context as now | ≲1–2 ms per take per frame on an Adreno 7xx-class GPU |
| Composite (N takes back→front) | GPU | similar to today's drawClip |
| Video decoders | unchanged: one per take | the real bottleneck today; the matte adds **no** decoder |

* **Audio first:** during recording the overlay stays the lowest priority. 0.10.1 already logs active vs idle
  compositor fps and audio underruns; the matte pass is dropped to half rate automatically if underruns appear.
* Export is offline, so quality settings there can be higher (full-res guided filter).

## 5. Risks and mitigations

| Risk | Mitigation |
|---|---|
| Lighting changes between takes (window daylight) | look locked after AE/AWB settle (0.10.1); plate per lighting; warn when the plate differs from a new take's background by more than a threshold |
| Clothes the colour of the wall | luma + chroma + temporal cues; optional ML person mask as a *union* term later |
| Camera bumped between takes | detect by background mismatch; later: feature-based alignment (homography) of the take to the plate |
| Two performers on the same spot | plate cannot be estimated there → ask for the empty-room shot |
| Thin parts (neck, bow, drumsticks) | hysteresis + connectivity instead of morphology; measured by an edge-recall gate |

## 6. Validation plan (before it replaces anything)

1. **JVM reference** (`StageMatte` in pure Java, mirrored by the GLSL, like `Composition` today): synthetic scenes with
   a known ground-truth mask (person + thin "neck" bar + soft shadow) → gates: IoU ≥ 0.95, thin-structure recall ≥ 0.9,
   temporal flicker < 1% of pixels per frame, shadow not counted as foreground.
2. **Emulator E2E** with generated videos (known masks) through preview and export: preview == export (rule 8).
3. **Phone test set** recorded by the owner: 3 and 4 close-up performers with guitar, partial overlap; owner judges
   realism; we measure fps, underruns and export time.
4. Ships behind **"Shared stage · experimental"** (Developer test mode) until the owner approves; the slot compositor
   remains the default and fallback.

## 7. Phases (each with tests and an emulator run)

1. Plate estimation (JVM + background job) and diagnostics view of the plate.
2. `StageMatte` reference + shader; export path behind the experimental switch.
3. Live preview / overlay matte; audio-priority throttling.
4. Depth order UI and overlap warning.
5. Optional: ML person mask as an additional term (requires bundling a model/runtime without Gradle — owner decision,
   build change → ask first, rule 10).

## 8. Decisions needed from the owner

* Approve the plate-based approach (no ML dependency) as phase 1–4.
* Accept an optional 3-second "empty room" shot when the automatic plate is incomplete.
* Whether the slot layouts stay available as a style after the new stage ships.
