package com.jammi.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * The Free-tier "Jammi" mark, drawn by the GPU into export frames (never into the recordings). Bottom-right corner,
 * about 22 % of the frame width, semi-transparent; performer slot centres are never covered (see {@link #rect}).
 */
final class Watermark {
    private int program, texture;
    private final FloatBuffer quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    final int width, height;

    /** Placement in a W x H frame, top-left origin: {x, y, w, h}. Pure arithmetic, used by the QA harness too. */
    static int[] rect(int W, int H) { return ExportPlan.watermarkRect(W, H); }

    Watermark(SessionExport.GL gl, int W, int H) throws IOException {
        int[] r = rect(W, H);
        width = r[2];
        height = r[3];
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x8c000000);
        c.drawRoundRect(new RectF(0, 0, width, height), height / 2f, height / 2f, p);
        p.setColor(0xe6ffffff);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(height * .58f);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText("♪ Jammi", width / 2f, height / 2f - (p.descent() + p.ascent()) / 2, p);
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        texture = ids[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
        b.recycle();
        int vs = gl.shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 position; attribute vec2 uv; varying vec2 tex; void main(){gl_Position=vec4(position,0.0,1.0);tex=vec2(uv.x,1.0-uv.y);}");
        int fs = gl.shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float;uniform sampler2D image;varying vec2 tex;void main(){gl_FragColor=texture2D(image,tex);}");
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        quad.put(new float[]{-1, -1, 0, 0, 1, -1, 1, 0, -1, 1, 0, 1, 1, 1, 1, 1}).position(0);
    }

    /** Draws into the current W x H frame (GL origin bottom-left). Bitmap colours are premultiplied. */
    void draw(int W, int H) {
        int[] r = rect(W, H);
        GLES20.glViewport(r[0], H - r[1] - r[3], r[2], r[3]);
        GLES20.glUseProgram(program);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        int p = GLES20.glGetAttribLocation(program, "position"), uv = GLES20.glGetAttribLocation(program, "uv");
        quad.position(0);
        GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(p);
        quad.position(2);
        GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(uv);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "image"), 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glViewport(0, 0, W, H);
    }

    void close() {
        if (program != 0) GLES20.glDeleteProgram(program);
        if (texture != 0) GLES20.glDeleteTextures(1, new int[]{texture}, 0);
        program = texture = 0;
    }
}
