# Jammi 0.9.2 — experimental Blend scene

Watch all takes → Blend scene · render preview → Save blended MP4 or Back to original.

The button renders the complete session, including the existing audio mix, using the export compositor. It expands adjacent strips and uses smoothstep opacity feathering (up to 90 px total at 1080 width, capped for narrow slots). Original camera files and PCM are unchanged. Color matching samples the same upper-background patch in three frames per take, rejects unstable/dark/clipped samples, and limits each RGB correction to ±12%. It assumes a fixed camera and unobstructed upper background; it is a heuristic, not subject segmentation. Gains remain fixed over time.

Normal Watch remains a hard-cut fast preview; the rendered preview is the exact MP4 saved by Save blended MP4. Normal export retains narrow feathering and no automatic color correction. No permanent project setting is applied.

Not implemented: automatic camera alignment, automatic seam placement, moving masks, subject segmentation, occlusion recovery, exposure locking. A performer or instrument crossing a seam can ghost; moved cameras or different backgrounds cannot be repaired by feathering. Color estimates can be wrong if the background patch differs. Use Back to original if the result is worse.

Validation: Android compilation and APK signature verification passed; all 12 existing test scripts passed, plus BlendColorTest for identity fallback and correction bounds. No device/emulator GPU rendering, real-camera comparison, or Bluetooth validation was performed. Device validation required before release.

Research: Adobe documents mask feather as edge softening, opacity as transparency, and mask expansion as border adjustment:
https://helpx.adobe.com/premiere/desktop/add-video-effects/work-with-masks/refining-and-combining-masks.html

Device acceptance: stationary camera, two and three takes; compare normal and blended preview; check hands/instrument at seam, color consistency, audio sync, cancellation, Save result, and return to original. Repeat with unequal boundaries and excluded takes.
