package com.jammi.studio;

/**
 * The one coordinate system for the stage, shared by the live camera, the previous-take overlay, the combined
 * preview and the exported video. Every take is drawn as a full 9:16 frame centred in the canvas (optionally
 * mirrored as a whole) and then clipped to its slot; slot boundaries are in canvas (screen) coordinates, so
 * what the musician sees while recording is exactly what is exported.
 */
final class Composition {
    /** Placement of one take on a canvas of the given size (all values in canvas pixels). */
    static final class Placement {
        int frameX, frameY, frameW, frameH;  // where the full camera frame is drawn
        int clipLeft, clipRight;             // visible horizontal band
        int featherStart, featherWidth;      // soft left edge (0 width = hard edge)
        boolean mirror;
    }

    static Placement shared(int canvasW, int canvasH, float[] cuts, int slot, boolean mirror) {
        int last = cuts.length - 2;
        int s = Math.max(0, Math.min(last, slot));
        int[] frame = SceneLayout.fit(canvasW, canvasH);
        int[] region = SceneLayout.region(canvasW, canvasH, cuts[s], cuts[s + 1]);
        int feather = Math.max(2, Math.min(frame[2] / 24, Math.max(1, region[2] / 4)));
        Placement p = new Placement();
        p.frameX = frame[0];
        p.frameY = frame[1];
        p.frameW = frame[2];
        p.frameH = frame[3];
        p.clipLeft = Math.max(frame[0], region[0] - (s > 0 ? feather : 0));
        p.clipRight = Math.min(frame[0] + frame[2], region[0] + region[2] + (s < last ? feather : 0));
        p.featherStart = s > 0 ? region[0] - feather : 0;
        p.featherWidth = s > 0 ? feather * 2 : 0;
        p.mirror = mirror;
        return p;
    }

    /** Grid layout used when the stage is not shared: each take fitted into its own cell. */
    static Placement grid(int canvasW, int canvasH, int count, int index, int videoW, int videoH, int margin, int top, boolean mirror) {
        int cols = Math.max(1, (int) Math.ceil(Math.sqrt(count * 9.0 / 16))), rows = (count + cols - 1) / cols;
        int cw = canvasW / cols, ch = (canvasH - top) / rows;
        float scale = Math.min((cw - margin) / (float) videoW, (ch - margin) / (float) videoH);
        Placement p = new Placement();
        p.frameW = Math.round(videoW * scale);
        p.frameH = Math.round(videoH * scale);
        p.frameX = index % cols * cw + (cw - p.frameW) / 2;
        p.frameY = top + index / cols * ch + (ch - p.frameH) / 2;
        p.clipLeft = p.frameX;
        p.clipRight = p.frameX + p.frameW;
        p.mirror = mirror;
        return p;
    }
}
