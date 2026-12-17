package com.jammi.studio;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Sync fixes D1 and D3 (docs/SYNC_INVESTIGATION_2026-12-17.md, docs/SYNC_FIXES_D1_D3.md): which Headphone sync measurement a take may
 * use, and what Jammi says about it before and after recording. Pure Java, JVM-tested (tests/test_musical_alignment.py).
 *
 * Measured on the owner's phone (Redmi Note 15 Pro+, Redmi Buds 6 Play): the earbuds' own delay, which Android's timestamps do not
 * report, is set per Bluetooth stream and changed by up to 48.8 ms between streams. Anything that pauses Jammi restarts the stream.
 * Takes recorded with the previous stream's measurement (STALE) were off by -41.6, +4.5, +33.2 and -27.9 ms, and Jammi applied it
 * silently.
 *
 * D1 policy: a measurement from an earlier Bluetooth stream is never applied and never shown as current. Such a take gets the
 * timestamps-only trim, exactly like a route that was never measured, and is marked "unverified". For the four measured STALE takes
 * the timestamps alone would have given -8.6, -7.3, +24.6 and -9.9 ms (residual plus the applied value: derived, not measured), so
 * dropping the stale value is also the smaller error. Wired and phone outputs keep their measurement (no Bluetooth stream).
 *
 * D3 policy: early in a stream the delay can still move (4 of 5 fresh takes 77-123 s after a stream start drifted 3.4-14.1 ms/min;
 * the owner's measurements 9/43/85 s after a start gave +0.04/-3.98/-8.75 ms; streams >= 7 min old drifted <= 0.22 ms/min). The
 * cause is not proven and Android's timestamps do not see it. So one measurement is applied (it is the best estimate for its stream)
 * but not trusted: "Checking synchronization" until a later measurement in the same stream shows that the delay holds still. There is
 * no waiting time and nothing device-specific: the rule only compares measurements, with limits taken from the engineering targets
 * (drift <= 2 ms/min inside a take, investigation section 7).
 */
final class SyncTrust {
 /** Two measurements agree within this (also the most a single measurement's three test sounds may differ to count as precise). */
 static final double AGREE_MS = 1.0;
 /** Engineering target for drift (investigation section 7). */
 static final double DRIFT_TARGET_MS_PER_MIN = 2.0;
 /** Agreement can show a drift below the target only once AGREE_MS / target has passed between the two measurements: 30 s. */
 static final long CONFIRM_APART_MS = Math.round(AGREE_MS / DRIFT_TARGET_MS_PER_MIN * 60000);

 enum State {
  /** Measured in the current Bluetooth stream and confirmed by a later agreeing measurement, or measured on a wired/phone output. */
  READY,
  /** Measured in the current Bluetooth stream, not yet confirmed (one measurement, still changing, or imprecise): applied, not trusted. */
  CHECKING,
  /** Bluetooth without a measurement from the current stream (restarted since, or never measured): nothing is applied. */
  REQUIRED,
  /** Wired or phone output never measured: timestamps only (unchanged behaviour). */
  NOT_MEASURED
 }

 /** One Headphone sync measurement: the stream epoch it was measured in (-1: no Bluetooth stream), when (monotonic ms), value, chirp spread. */
 static final class Probe {
  final int stream; final long atMs; final int frames; final int spreadFrames;
  Probe(int stream, long atMs, int frames, int spreadFrames) { this.stream = stream; this.atMs = atMs; this.frames = frames; this.spreadFrames = spreadFrames; }
  double ms() { return frames / 48.0; }
  double spreadMs() { return spreadFrames / 48.0; }
  boolean precise() { return spreadMs() <= AGREE_MS; }
 }

 enum Settle {
  /** No measurement in this stream. */ NONE,
  /** No earlier precise measurement at least CONFIRM_APART_MS before the latest one: not confirmed yet. */ SINGLE,
  /** The latest measurement agrees with the previous one and with one at least CONFIRM_APART_MS earlier. */ CONFIRMED,
  /** The delay changed faster than the target allows between two measurements of this stream. */ MOVING,
  /** The latest measurement's test sounds differed by more than AGREE_MS. */ IMPRECISE
 }

 /** The latest measurement of a stream compared with the earlier ones. */
 static final class Verdict {
  final Settle settle; final double deltaMs; final long apartMs; final double spreadMs; final int probes;
  Verdict(Settle settle, double deltaMs, long apartMs, double spreadMs, int probes) { this.settle = settle; this.deltaMs = deltaMs; this.apartMs = apartMs; this.spreadMs = spreadMs; this.probes = probes; }
  double ratePerMin() { return apartMs > 0 ? deltaMs / (apartMs / 60000.0) : Double.NaN; }
  /** Why the measurement is not trusted yet (Record screen, Headphone sync sheet). */
  String hint() {
   switch (settle) {
    case MOVING: return String.format(Locale.US, "delay changed %.1f ms in %d s · measure again", Math.abs(deltaMs), Math.round(apartMs / 1000.0));
    case IMPRECISE: return String.format(Locale.US, "test sounds differed by %.1f ms · measure again", spreadMs);
    default: return "measure once more in Sync (" + CONFIRM_APART_MS / 1000 + " s or more later) to confirm";
   }
  }
  /** One sentence for the "Headphone delay measured" dialog. */
  String result() {
   switch (settle) {
    case CONFIRMED: return String.format(Locale.US, "Confirmed: matches the measurement %d s ago within %.1f ms. Ready to record.", Math.round(apartMs / 1000.0), Math.abs(deltaMs));
    case MOVING: return String.format(Locale.US, "The delay changed by %.1f ms in %d s: Bluetooth is still settling. Measure again in a little while (%d s or more apart) until two measurements agree.", Math.abs(deltaMs), Math.round(apartMs / 1000.0), CONFIRM_APART_MS / 1000);
    case IMPRECISE: return String.format(Locale.US, "The three test sounds differed by %.1f ms. Keep the earbud still and measure again.", spreadMs);
    default: return "Bluetooth delays can keep changing for a while after the connection starts. Measure once more, " + CONFIRM_APART_MS / 1000 + " s or more from now, to confirm. Until then Jammi shows \"Checking synchronization\".";
   }
  }
 }

 /** Two measurements are consistent with a settled delay when they differ by no more than the target drift over their distance (at least AGREE_MS). */
 static boolean agree(Probe a, Probe b) {
  double apartMin = Math.abs(b.atMs - a.atMs) / 60000.0;
  return Math.abs(b.ms() - a.ms()) <= Math.max(AGREE_MS, DRIFT_TARGET_MS_PER_MIN * apartMin) + 1e-9;
 }

 /** Measurements of one route key. Only the newest stream's measurements are kept: a new stream starts over. */
 static final class Ledger {
  private final ArrayList<Probe> probes = new ArrayList<>();

  synchronized Verdict add(Probe p) {
   if (!probes.isEmpty() && probes.get(probes.size() - 1).stream != p.stream) probes.clear();
   probes.add(p);
   return verdict();
  }

  synchronized int size() { return probes.size(); }

  synchronized Verdict verdict() {
   int n = probes.size();
   if (n == 0) return new Verdict(Settle.NONE, Double.NaN, 0, Double.NaN, 0);
   Probe last = probes.get(n - 1);
   if (!last.precise()) return new Verdict(Settle.IMPRECISE, Double.NaN, 0, last.spreadMs(), n);
   if (n >= 2) {
    Probe prev = probes.get(n - 2);
    if (!agree(prev, last)) return new Verdict(Settle.MOVING, last.ms() - prev.ms(), last.atMs - prev.atMs, last.spreadMs(), n);
   }
   for (int i = n - 2; i >= 0; i--) {
    Probe ref = probes.get(i);
    if (last.atMs - ref.atMs < CONFIRM_APART_MS || !ref.precise()) continue;
    return new Verdict(agree(ref, last) ? Settle.CONFIRMED : Settle.MOVING, last.ms() - ref.ms(), last.atMs - ref.atMs, last.spreadMs(), n);
   }
   return new Verdict(Settle.SINGLE, n >= 2 ? last.ms() - probes.get(n - 2).ms() : Double.NaN, n >= 2 ? last.atMs - probes.get(n - 2).atMs : 0, last.spreadMs(), n);
  }
 }

 /** The decision for one output at one moment: on the Record screen before a take, and at take start for the trim. */
 static final class Decision {
  final State state;
  /** True only when the stored measurement belongs to this stream (or to a wired/phone output). */
  final boolean apply;
  /** A measurement exists but Bluetooth restarted since it was taken. */
  final boolean stale;
  final boolean bluetooth;
  /** Same-stream comparison (null when not Bluetooth or not measured in this stream). */
  final Verdict verdict;

  Decision(State state, boolean apply, boolean stale, boolean bluetooth, Verdict verdict) { this.state = state; this.apply = apply; this.stale = stale; this.bluetooth = bluetooth; this.verdict = verdict; }

  /** Per-take record (session JSON "timing"). */
  String timing() { return state == State.READY ? "verified" : state == State.CHECKING ? "unconfirmed" : state == State.REQUIRED ? "unverified" : "not measured"; }

  /** Record screen status line before a take whose timing matters (backing or click). Null: nothing to ask. */
  String notice() {
   if (state == State.CHECKING) return "Checking synchronization · " + (verdict == null ? "measure once more in Sync to confirm" : verdict.hint());
   if (state != State.REQUIRED) return null;
   return stale ? "Quick calibration required · Bluetooth restarted since Headphone sync" : "Quick calibration required · tap Sync before recording";
  }

  /** Title of the question asked when Record is tapped; null: no question (a CHECKING state is shown on the Record screen, not asked). */
  String title() { return state == State.REQUIRED ? "Quick calibration required" : state == State.NOT_MEASURED ? "Calibrate first?" : null; }

  String prompt() {
   if (state == State.NOT_MEASURED) return "This microphone connection needs calibration to help your takes stay in time.";
   return (stale ? "Bluetooth restarted since the last Headphone sync (Jammi left the screen, a system window opened, or the earbuds reconnected). The earbuds' delay changes with every Bluetooth connection, so that measurement is not used."
                 : "This Bluetooth connection has no Headphone sync measurement yet.")
     + "\n\nMeasure now (about 6 seconds), or record anyway: the take is marked \"timing unverified\".";
  }

  /** Status line after the take (null: the usual message). */
  String saved() {
   if (state == State.CHECKING) return "Saved · timing not confirmed · measure again in Sync";
   if (state != State.REQUIRED) return null;
   return stale ? "Saved · timing unverified · Bluetooth restarted since Headphone sync" : "Saved · timing unverified · Headphone sync not measured";
  }
 }

 /**
  * @param bluetooth  the take is heard through a Bluetooth media output (OutputKeepAlive.needed)
  * @param measured   a Headphone sync measurement of this route exists in this app session
  * @param sameStream the measurement was taken in the Bluetooth stream that is still playing (always true for wired and phone outputs)
  * @param verdict    the same-stream comparison of this route's measurements (null: none)
  */
 static Decision decide(boolean bluetooth, boolean measured, boolean sameStream, Verdict verdict) {
  if (!measured) return new Decision(bluetooth ? State.REQUIRED : State.NOT_MEASURED, false, false, bluetooth, null);
  if (!bluetooth) return new Decision(State.READY, true, false, false, null);
  if (!sameStream) return new Decision(State.REQUIRED, false, true, true, null);
  boolean confirmed = verdict != null && verdict.settle == Settle.CONFIRMED;
  return new Decision(confirmed ? State.READY : State.CHECKING, true, false, true, verdict);
 }

 /** Take-saved sheet line for a take's stored timing ("" for takes recorded before this field existed: no claim either way). */
 static String takeNote(String timing) {
  if ("unverified".equals(timing)) return "Timing unverified · no Headphone sync from this Bluetooth connection was applied. For exact timing: Sync → Measure, then Retake. Or adjust this take in Mix → Timing.";
  if ("unconfirmed".equals(timing)) return "Timing not confirmed · the Bluetooth delay was measured once in this connection and may still have been changing. Measure again in Sync to confirm; Retake if the measurements differ.";
  return null;
 }

 /** Short marker after a take's name in lists ("" when there is nothing to say). */
 static String takeMark(String timing) { return "unverified".equals(timing) ? " · timing unverified" : "unconfirmed".equals(timing) ? " · timing not confirmed" : ""; }
}
