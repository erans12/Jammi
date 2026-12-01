package com.jammi.studio;
/** Sample-clock click synthesis. Used only by the monitoring path, never by export. */
final class ClickTrack {
 static final int RATE=48000;
 static long beatFrame(long beat,int bpm){return Math.round(beat*RATE*60.0/bpm);}
 static short sample(long frame,int bpm,int beats,float volume){
  long beat=(long)Math.floor(frame*bpm/(RATE*60.0));
  // Rounding can place a boundary one frame before the ideal floating-point beat.
  if(frame>=beatFrame(beat+1,bpm))beat++;
  long age=frame-beatFrame(beat,bpm);if(age<0||age>=960)return 0;
  boolean accent=beat%beats==0;double hz=accent?1760:1100;
  double envelope=Math.min(1,age/24.0)*Math.exp(-age/340.0)*(1-age/960.0);
  return(short)Math.round(Math.sin(2*Math.PI*hz*age/RATE)*envelope*27000*Math.max(0,Math.min(1,volume)));
 }
 static short monitor(short source,long frame,int bpm,int beats,float volume){
  int sum=source+sample(frame,bpm,beats,volume);
  return(short)Math.max(-32768,Math.min(32767,sum));
 }
}
