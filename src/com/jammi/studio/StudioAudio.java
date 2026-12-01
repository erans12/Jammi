package com.jammi.studio;
/** Streaming DSP shared by live mixing and export. Input originals are never modified. */
final class StudioAudio {
 static final int RATE=48000;
 final float[][] comb=new float[8][],allpass=new float[4][];
 final int[] cp=new int[8],ap=new int[4];final float[] damp=new float[8];
 final float[] echo=new float[24960];int ep;float low,wet=0,limit=1,roomWeight=0,echoWeight=0,warmWeight=0;
 StudioAudio(){this(0);}
 StudioAudio(int spread){int[] c={1557,1617,1491,1422,1277,1356,1188,1116},a={225,556,441,341};for(int i=0;i<8;i++)comb[i]=new float[c[i]*48000/44100+spread];for(int i=0;i<4;i++)allpass[i]=new float[a[i]*48000/44100];}
 float process(float input,String preset,float amount){
  float dry=input*.5f; // 6 dB of summing headroom; no auto gain on quiet material.
  wet+=(Math.max(0,Math.min(1,amount))-wet)*.002f;
  boolean hall="Hall".equals(preset);float feedback=hall?.84f:.69f;
  float reverbed=0;for(int i=0;i<8;i++){float out=comb[i][cp[i]];damp[i]+=.25f*(out-damp[i]);comb[i][cp[i]]=dry*.10f+damp[i]*feedback;cp[i]=(cp[i]+1)%comb[i].length;reverbed+=out*.125f;}
  for(int i=0;i<4;i++){float old=allpass[i][ap[i]];float next=old-reverbed;allpass[i][ap[i]]=reverbed+old*.5f;ap[i]=(ap[i]+1)%allpass[i].length;reverbed=next;}
  float delayed=echo[ep];echo[ep]=dry+delayed*.28f;ep=(ep+1)%echo.length;low+=.2f*(dry-low);
  roomWeight+=(("Room".equals(preset)||hall?1:0)-roomWeight)*.002f;echoWeight+=(("Echo".equals(preset)?1:0)-echoWeight)*.002f;warmWeight+=(("Warm".equals(preset)?1:0)-warmWeight)*.002f;float value=dry+wet*(reverbed*.7f*roomWeight+delayed*.3f*echoWeight+(low-dry)*.25f*warmWeight);
  float target=Math.min(1,30000f/Math.max(1,Math.abs(value)));if(target<limit)limit=target;else limit+=(target-limit)*.00015f;
  return value*limit;
 }
}
