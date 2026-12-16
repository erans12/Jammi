package com.jammi.studio;

import java.io.IOException;
import java.io.InputStream;

/**
 * Read-back check for files Jammi hands to other storage (Downloads, a folder the user picked). Plain Java, so the JVM
 * tests can measure it. A save counts as done only when the stored bytes equal the source bytes.
 */
final class FileCheck {
    private FileCheck() {}

    /** Result of comparing the source with what was stored. */
    static final class Result {
        final long expectedBytes, storedBytes, firstDifference;
        Result(long expectedBytes, long storedBytes, long firstDifference) { this.expectedBytes = expectedBytes; this.storedBytes = storedBytes; this.firstDifference = firstDifference; }
        boolean same() { return expectedBytes == storedBytes && firstDifference < 0; }
        /** Null when identical; otherwise a short reason for the user and the log. */
        String problem() {
            if (same()) return null;
            if (storedBytes == 0 && expectedBytes > 0) return "the saved file is empty (0 of " + expectedBytes + " bytes)";
            if (storedBytes != expectedBytes) return "the saved file has " + storedBytes + " of " + expectedBytes + " bytes";
            return "the saved file differs from the report at byte " + firstDifference;
        }
    }

    /** Reads both streams to the end and compares them byte by byte. Does not close the streams. */
    static Result compare(InputStream expected, InputStream stored) throws IOException {
        byte[] a = new byte[1 << 16], b = new byte[1 << 16];
        long posA = 0, posB = 0, diff = -1;
        int na = 0, nb = 0, ia = 0, ib = 0;
        while (true) {
            if (ia == na) { na = expected.read(a); ia = 0; if (na < 0) na = 0; }
            if (ib == nb) { nb = stored.read(b); ib = 0; if (nb < 0) nb = 0; }
            if (na == 0 || nb == 0) break;
            int n = Math.min(na - ia, nb - ib);
            if (diff < 0) for (int k = 0; k < n; k++) if (a[ia + k] != b[ib + k]) { diff = posA + k; break; }
            ia += n; ib += n; posA += n; posB += n;
        }
        // Count whatever is left on either side.
        if (na > ia) posA += na - ia;
        if (nb > ib) posB += nb - ib;
        byte[] rest = new byte[1 << 16];
        for (int n; (n = expected.read(rest)) > 0; ) posA += n;
        for (int n; (n = stored.read(rest)) > 0; ) posB += n;
        if (diff < 0 && posA != posB) diff = Math.min(posA, posB);
        return new Result(posA, posB, diff);
    }
}
