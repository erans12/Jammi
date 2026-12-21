# Jammi 0.11.0-audio2 (versionCode 54) — Review/Play level with MIC takes: one transparent whole-mix gain

On top of 0.11.0-audio1 (53). Same package and key, no project format change. Recording (MIC), monitoring while overdubbing and the
export are unchanged; original recordings are untouched.

## Owner finding (2026-12-21)
After audio1 the takes "sound better but much quieter" (heard in Review, "Watch all takes", Redmi Buds 6 Play).

## Gain staging measured (real takes, the app's own classes, Smart Mix off, Dry, gain 1)
| Stage | 12-20 Raw: Take 2 + Take 10 | 12-21 MIC: Take 4 + Take 5 |
|---|---|---|
| Recording | −16.1 / −16.3 LUFS, peak −5.5 (clamped, 81 / 162 flat tops) | −21.5 / −25.5 LUFS, peak −5.3 / −8.3, clean |
| Overdub monitoring (layer 1 as backing) | −16.1 LUFS | −21.5 LUFS |
| Review / multitrack playback (before) | −14.5 LUFS, TP −1.5 | **−20.5 LUFS**, TP −4.9 |
| Review / multitrack playback (audio2) | −14.5 LUFS (unchanged) | **−17.5 LUFS**, TP −2.0, limiter not engaged |
| Export | −14.0 LUFS, limiter deepest −0.3 dB | −14.1 LUFS, limiter deepest −2.8 dB on 1.1 % of frames |

Cause: Review used the monitoring trim, which only ever lowers the mix to −14 LUFS. Clamped Raw takes summed to −13.6 LUFS, so
Review ≈ export; MIC takes (≈5 dB lower for the same playing, ≈6 dB more crest) stayed 6.4 dB under the export.

## Change
`MonitorMix.playbackTrim`: Review and Play (not while recording) apply **one gain to the whole mix** (never per take, so the balance
between layers is unchanged): up toward −14 LUFS, but only until the measured mix peak reaches −2 dBFS (1 dB under the limiter's
−1 dBTP), capped at +12 dB. The peak is measured with the same mixer/preset/effect amount (`mixPeakDb`), cached per mix signature,
and measured ahead of time after takes are measured. Unknown peak or a mix already at/above −14 LUFS → exactly the old trim.
Logged as `playback level` (mixLufs, mixPeakDbfs, trimDb, cached, ms, smartMix).

The remaining ≈3.4 dB to the export's loudness can only come from limiting the pick transients (what the export does), or from the
headphone volume. Not done: the owner's rule is a transparent gain with headroom kept.

## Verified (how)
- `tests/test_playback_level.py` (new; fails on audio1): +2.83 dB on a quiet MIC-like mix, output peak −2.00 dBFS, limiter min gain
  0.00 dB, loudness rises by exactly the gain, layer balance unchanged, loud mixes / no headroom / unknown peak keep the old trim,
  boost cap, muted and history takes ignored; source guards for Review-only use, same mixer, signature, prewarm.
- Real takes (table above): MIC Review +2.9 dB, limiter untouched; Raw session identical to before.
- 35/35 `tests/test_*.py`, `qa/jvm/compare.sh … v097` 26 PASS / 0 FAIL.

## Not verified on the phone
1. Review of Session Dec 21 · 16:03 with Smart Mix off and on: `playback level` trimDb ≈ +2.9 dB (off), heard louder, no distortion.
2. The scan time on the phone (`ms`) and that Review starts without a noticeable delay.
3. Overdub monitoring is unchanged on purpose: backing at the recorded level (MIC −21.5 LUFS vs −16.1 with Raw). If the previous take is
   too quiet while overdubbing, *Previous takes* goes to 150 %; to be decided with the owner.
