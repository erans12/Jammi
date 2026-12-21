import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * Where a performer's layers sit against the metronome grid they were played to (2026-12-21 sync audit).
 * Reads original take WAVs (Developer · original take audio · ZIP), drops trimFrames (the take as the mix plays it, so
 * beat k is at k*60/bpm s), builds an onset function (1 ms hop: first difference, 5 ms energy, rising log energy) and
 * reports each onset peak's distance to the nearest eighth note and to the nearest beat (- = ahead of the click).
 * Human playing, not a click: use it to compare layers and sessions, not as an absolute latency.
 *
 * Usage (JDK 11+, no build step):
 *   java qa/sync/GridTiming.java <bpm> <label> <wav> <trimFrames> [<label> <wav> <trimFrames> ...]
 */
public class GridTiming {
  static double[] wav(String p, int trim) throws Exception {
    byte[] b = Files.readAllBytes(Paths.get(p));
    int pos = 12;
    while (pos < b.length) {
      String id = new String(b, pos, 4, "US-ASCII");
      int n = ByteBuffer.wrap(b, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
      if (id.equals("data")) {
        ShortBuffer s = ByteBuffer.wrap(b, pos + 8, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        double[] x = new double[n / 2 - trim];
        for (int i = 0; i < x.length; i++) x[i] = s.get(trim + i);
        return x;
      }
      pos += 8 + n + (n & 1);
    }
    throw new Exception("no data chunk in " + p);
  }

  static double[] onset(double[] x) {
    int hop = 48, win = 240, m = x.length / hop;
    double[] y = new double[x.length];
    double prev = 0;
    for (int i = 0; i < x.length; i++) { y[i] = x[i] - prev; prev = x[i]; }
    double[] cum = new double[y.length + 1];
    for (int i = 0; i < y.length; i++) cum[i + 1] = cum[i] + y[i] * y[i];
    double[] l = new double[m];
    for (int k = 0; k < m; k++) {
      int c = k * hop, a = Math.max(0, c - win / 2), b = Math.min(y.length, c + win / 2);
      l[k] = 10 * Math.log10((cum[b] - cum[a]) / (b - a) + 1e-3);
    }
    double[] d = new double[m];
    for (int k = 1; k < m; k++) d[k] = Math.max(0, l[k] - l[k - 1]);
    return d;
  }

  static double q(List<Double> v, double p) {
    if (v.isEmpty()) return Double.NaN;
    double i = p * (v.size() - 1);
    int lo = (int) Math.floor(i), hi = (int) Math.ceil(i);
    return v.get(lo) + (v.get(hi) - v.get(lo)) * (i - lo);
  }

  public static void main(String[] a) throws Exception {
    double bpm = Double.parseDouble(a[0]), beatMs = 60000 / bpm, sub = beatMs / 2;
    for (int i = 1; i + 2 < a.length; i += 3) {
      double[] o = onset(wav(a[i + 1], Integer.parseInt(a[i + 2])));
      double[] s = o.clone();
      Arrays.sort(s);
      double thr = Math.max(3, s[(int) (s.length * .97)]);
      List<Double> offs = new ArrayList<>(), onBeat = new ArrayList<>();
      for (int k = 40; k < o.length - 40; k++) {
        if (o[k] < thr) continue;
        boolean peak = true;
        for (int j = k - 40; j <= k + 40; j++) if (o[j] > o[k] || (o[j] == o[k] && j < k)) { peak = false; break; }
        if (!peak) continue;
        double d = k - Math.round(k / sub) * sub;
        if (Math.abs(d) <= 70) {
          offs.add(d);
          double gb = k - Math.round(k / beatMs) * beatMs;
          if (Math.abs(gb) <= 70) onBeat.add(gb);
        }
      }
      Collections.sort(offs);
      Collections.sort(onBeat);
      System.out.printf(Locale.US, "GRID|%s|onsets %d|eighth median %+.1f ms (IQR %+.1f..%+.1f)|on-beat n=%d median %+.1f ms%n",
          a[i], offs.size(), q(offs, .5), q(offs, .25), q(offs, .75), onBeat.size(), q(onBeat, .5));
    }
  }
}
