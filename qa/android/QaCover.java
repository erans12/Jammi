package com.jammi.studio;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;

/**
 * 0.11 camfix lifecycle QA: an opaque full-screen activity of the harness. Starting it sends QaActivity through onPause and
 * onStop exactly like leaving Jammi for another app; finishing it brings Jammi back (onStart, onResume).
 */
public class QaCover extends Activity {
    static volatile QaCover resumed;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        View v = new View(this);
        v.setBackgroundColor(0xff203040);
        setContentView(v);
    }

    @Override protected void onResume() { super.onResume(); resumed = this; }

    @Override protected void onPause() { if (resumed == this) resumed = null; super.onPause(); }
}
