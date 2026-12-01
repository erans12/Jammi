package com.jammi.studio;
/** One output stream owns count-in, backing and click. Capture uses the same monotonic timebase. */
final class TransportTiming {
 static final int RATE=48000;
 static long zeroNs(long frame,long ns){return ns-Math.round(frame*1e9/RATE);}
 static int trimFrames(long inputZero,long outputZero,long prefix){
  return (int)Math.max(0,Math.min(Integer.MAX_VALUE,Math.round((outputZero-inputZero)*RATE/1e9)+prefix));
 }
 static short monitor(short[] data,long frame,long prefix,long warmup,boolean clicks,int bpm,int meter,float level){
  long index=frame-prefix;
  short dry=index>=0&&index<data.length?data[(int)index]:0;
  return clicks&&frame>=warmup?ClickTrack.monitor((short)(dry*.8f),frame-warmup,bpm,meter,level*.5f):dry;
 }
}
