package com.jammi.studio;
/** One output stream owns count-in, backing and click. Capture uses the same monotonic timebase. */
final class TransportTiming {
 static final int RATE=48000;
 static long zeroNs(long frame,long ns){return ns-Math.round(frame*1e9/RATE);}
 static int trimFrames(long inputZero,long outputZero,long prefix){
  return (int)Math.max(0,Math.min(Integer.MAX_VALUE,Math.round((outputZero-inputZero)*RATE/1e9)+prefix));
 }
 /**
  * Output frame at which click phase 0 is heard (sync fix D2, 2026-12-17). The playback loop plays session sample s at output
  * frame prefix+s-startFrame and click phase c at c+clickOrigin, so the click follows the session's beat grid (and its bar
  * accents) only with clickOrigin = warmup-startFrame. Recording starts at startFrame 0 (unchanged: the count-in is whole bars);
  * Review resume, Pause -> Play and seek used the warm-up alone and shifted the click by startFrame mod beat (up to 657 ms).
  */
 static long clickOrigin(long warmup,long startFrame){return warmup-startFrame;}
  /**
  * Audio frame the preview picture follows when the AudioTrack position stops moving (0.10.1). Before the head first
  * advances the route is still starting (Bluetooth/USB can take ~0.5 s): the picture waits at the start instead of running on
  * the wall clock, which made it run ahead by the startup delay and then step back (0.10.0 phone: backsteps up to 489 ms
  * while recording). After a real mid-playback stall of more than 400 ms (an earbud pausing) the picture continues from the
  * stalled position at real time. A head that never moves within 2 s is treated as a broken clock: wall time since play().
  */
 static long followFrame(long frame,boolean advanced,long stalledNs,long sinceBeganNs,int rate){
  if(advanced)return stalledNs>400000000L?frame+Math.round((stalledNs-400000000L)*rate/1e9):frame;
  if(sinceBeganNs>2000000000L)return Math.max(frame,Math.round((sinceBeganNs-2000000000L)*rate/1e9));
  return frame;
 }
/**
  * The picture clock of one playback never runs backwards. AudioTrack can report a lower position after the
  * wall-clock stall fallback ran ahead, or while its timestamp settles at start; each backward step made every
  * decoder seek back to a keyframe (0.10 E2E run 5: a take jumped back to 0 while playing). A new playback
  * (new epoch: restart, play from a position) starts a fresh clock.
  */
 static final class Steady {
  private long epoch=Long.MIN_VALUE,floor=Long.MIN_VALUE;
  int backsteps;long worstBackMs;
  synchronized long next(long epochNs,long ms){
   if(epochNs!=epoch){epoch=epochNs;floor=Long.MIN_VALUE;backsteps=0;worstBackMs=0;}
   if(ms<floor){backsteps++;worstBackMs=Math.max(worstBackMs,floor-ms);return floor;}
   floor=ms;return ms;
  }
 }
 static short monitor(short[] data,long frame,long prefix,long warmup,boolean clicks,int bpm,int meter,float level){
  long index=frame-prefix;
  short dry=index>=0&&index<data.length?data[(int)index]:0;
  return clicks&&frame>=warmup?ClickTrack.monitor((short)(dry*.8f),frame-warmup,bpm,meter,level*.5f):dry;
 }
}
