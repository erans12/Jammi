package com.jammi.studio;

/**
 * Sync fix D1 (docs/SYNC_INVESTIGATION_2026-12-17.md, docs/SYNC_FIXES_D1_D3.md): which Headphone sync measurement a take may use,
 * and what Jammi says about it before and after recording. Pure Java, JVM-tested (tests/test_musical_alignment.py).
 *
 * Measured on the owner's phone (Redmi Note 15 Pro+, Redmi Buds 6 Play): the earbuds' own delay, which Android's timestamps do not
 * report, is set per Bluetooth stream and changed by up to 48.8 ms between streams. Anything that pauses Jammi restarts the stream.
 * Takes recorded with the previous stream's measurement (STALE) were off by -41.6, +4.5, +33.2 and -27.9 ms, and Jammi applied it
 * silently.
 *
 * Policy: a measurement from an earlier Bluetooth stream is never applied and never shown as current. Such a take gets the
 * timestamps-only trim, exactly like a route that was never measured, and is marked "unverified". For the four measured STALE takes
 * the timestamps alone would have given -8.6, -7.3, +24.6 and -9.9 ms (residual plus the applied value: derived, not measured), so
 * dropping the stale value is also the smaller error. Wired and phone outputs keep their measurement (no Bluetooth stream).
 */
final class SyncTrust {
 enum State {
  /** Measured in the current Bluetooth stream, or on a wired/phone output: the measurement is applied. */
  READY,
  /** Bluetooth without a measurement from the current stream (restarted since, or never measured): nothing is applied. */
  REQUIRED,
  /** Wired or phone output never measured: timestamps only (unchanged behaviour). */
  NOT_MEASURED
 }

 /** The decision for one output at one moment: on the Record screen before a take, and at take start for the trim. */
 static final class Decision {
  final State state;
  /** True only when the stored measurement belongs to this stream (or to a wired/phone output). */
  final boolean apply;
  /** A measurement exists but Bluetooth restarted since it was taken. */
  final boolean stale;
  final boolean bluetooth;

  Decision(State state, boolean apply, boolean stale, boolean bluetooth) { this.state = state; this.apply = apply; this.stale = stale; this.bluetooth = bluetooth; }

  /** Per-take record (session JSON "timing"). */
  String timing() { return state == State.READY ? "verified" : state == State.REQUIRED ? "unverified" : "not measured"; }

  /** Record screen status line before a take whose timing matters (backing or click). Null: nothing to ask. */
  String notice() {
   if (state != State.REQUIRED) return null;
   return stale ? "Quick calibration required · Bluetooth restarted since Headphone sync" : "Quick calibration required · tap Sync before recording";
  }

  /** Title of the question asked when Record is tapped; null: no question. */
  String title() { return state == State.REQUIRED ? "Quick calibration required" : state == State.NOT_MEASURED ? "Calibrate first?" : null; }

  String prompt() {
   if (state == State.NOT_MEASURED) return "This microphone connection needs calibration to help your takes stay in time.";
   return (stale ? "Bluetooth restarted since the last Headphone sync (Jammi left the screen, a system window opened, or the earbuds reconnected). The earbuds' delay changes with every Bluetooth connection, so that measurement is not used."
                 : "This Bluetooth connection has no Headphone sync measurement yet.")
     + "\n\nMeasure now (about 6 seconds), or record anyway: the take is marked \"timing unverified\".";
  }

  /** Status line after the take (null: the usual message). */
  String saved() {
   if (state != State.REQUIRED) return null;
   return stale ? "Saved · timing unverified · Bluetooth restarted since Headphone sync" : "Saved · timing unverified · Headphone sync not measured";
  }
 }

 /**
  * @param bluetooth  the take is heard through a Bluetooth media output (OutputKeepAlive.needed)
  * @param measured   a Headphone sync measurement of this route exists in this app session
  * @param sameStream the measurement was taken in the Bluetooth stream that is still playing (always true for wired and phone outputs)
  */
 static Decision decide(boolean bluetooth, boolean measured, boolean sameStream) {
  if (!measured) return new Decision(bluetooth ? State.REQUIRED : State.NOT_MEASURED, false, false, bluetooth);
  if (bluetooth && !sameStream) return new Decision(State.REQUIRED, false, true, true);
  return new Decision(State.READY, true, false, bluetooth);
 }

 /** Take-saved sheet line for a take's stored timing ("" for takes recorded before this field existed: no claim either way). */
 static String takeNote(String timing) {
  if ("unverified".equals(timing)) return "Timing unverified · no Headphone sync from this Bluetooth connection was applied. For exact timing: Sync → Measure, then Retake. Or adjust this take in Mix → Timing.";
  return null;
 }

 /** Short marker after a take's name in lists ("" when there is nothing to say). */
 static String takeMark(String timing) { return "unverified".equals(timing) ? " · timing unverified" : ""; }
}
