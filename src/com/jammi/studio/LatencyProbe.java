package com.jammi.studio;
import java.util.Arrays;
/** Acoustic loopback: correlate three known chirps, never infer latency from a musician's performance. */
final class LatencyProbe {
 static final int RATE=48000,STEP=6,LENGTH=1152;
 static final int[] POSITIONS={33600,91200,148800};
 static short[] chirp(){short[] p=new short[LENGTH];double phase=0;for(int i=0;i<p.length;i++){double fraction=i/(double)(p.length-1);phase+=2*Math.PI*(650+2100*fraction)/RATE;p[i]=(short)Math.round(18000*Math.sin(phase)*Math.pow(Math.sin(Math.PI*fraction),2));}return p;}
 static short[] signal(){short[] data=new short[RATE*5],p=chirp();for(int pos:POSITIONS)System.arraycopy(p,0,data,pos,p.length);return data;}
 static float[] reduce(short[] pcm){float[] out=new float[pcm.length/STEP];for(int i=0;i<out.length;i++){float sum=0;for(int j=0;j<STEP;j++)sum+=pcm[i*STEP+j];out[i]=sum/STEP;}return out;}
 static int measure(short[] captured,long predictedZeroFrames){return measureDetailed(captured,predictedZeroFrames).frames;}
 /** Sync fix D3: the evidence behind one measurement, logged per chirp (delay in frames and correlation score, in playing order). */
 static final class Result{
  /** The median chirp delay: the correction (unchanged since 0.8.4). */
  final int frames;final int[] delays;final double[] scores;
  /** Largest minus smallest chirp delay. Accepted up to 384 frames (8 ms) as before; SyncTrust trusts a probe only within AGREE_MS. */
  final int spreadFrames;
  Result(int frames,int[] delays,double[] scores,int spreadFrames){this.frames=frames;this.delays=delays;this.scores=scores;this.spreadFrames=spreadFrames;}
  double ms(){return frames/(RATE/1000.0);}
  double spreadMs(){return spreadFrames/(RATE/1000.0);}
  String delaysMs(){StringBuilder b=new StringBuilder();for(int d:delays)b.append(b.length()==0?"":"/").append(String.format(java.util.Locale.US,"%.2f",d/(RATE/1000.0)));return b.toString();}
  String scoresText(){StringBuilder b=new StringBuilder();for(double v:scores)b.append(b.length()==0?"":"/").append(String.format(java.util.Locale.US,"%.2f",v));return b.toString();}
 }
 static Result measureDetailed(short[] captured,long predictedZeroFrames){float[] data=reduce(captured),probe=reduce(chirp());double probeEnergy=0;for(float v:probe)probeEnergy+=v*v;int[] delays=new int[POSITIONS.length];double[] scores=new double[POSITIONS.length];
  for(int k=0;k<POSITIONS.length;k++){long expected=predictedZeroFrames+POSITIONS[k];int start=(int)Math.max(0,(expected-28800)/STEP),end=(int)Math.min(data.length-probe.length,(expected+28800)/STEP);double best=0;int peak=-1;
   for(int at=start;at<=end;at++){double dot=0,energy=0;for(int j=0;j<probe.length;j++){double value=data[at+j];dot+=value*probe[j];energy+=value*value;}if(energy<probe.length*30*30)continue;double score=Math.abs(dot)/Math.sqrt(energy*probeEnergy);if(score>best){best=score;peak=at;}}
   if(peak<0||best<.40)throw new IllegalArgumentException("Could not hear all three test sounds clearly. Hold an earbud speaker near the selected microphone and retry.");delays[k]=(int)(peak*STEP-expected);scores[k]=best;
  }
  int[] sorted=delays.clone();Arrays.sort(sorted);if(sorted[2]-sorted[0]>384)throw new IllegalArgumentException("Headphone timing changed during the test. Reconnect and retry in a quiet room.");return new Result(sorted[1],delays,scores,sorted[2]-sorted[0]);
 }
}
