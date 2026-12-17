package com.jammi.studio;
import java.util.Arrays;
/** Acoustic loopback: correlate known chirps, never infer latency from a musician's performance.
 * sync1 (calibration confidence): eight chirps instead of three. The first stands alone and is found in a +-600 ms window around the
 * timestamp prediction; the other seven follow 0.5 s apart and are found within +-100 ms of the first one's delay. Every chirp gets a
 * sub-sample delay (full-rate correlation around the coarse peak, parabolic interpolation) and a correlation score; the measurement is
 * accepted only when at least six are heard and all heard chirps agree within 1 ms. Every value is reported for the diagnostics. */
final class LatencyProbe {
 static final int RATE=48000,STEP=6,LENGTH=1152,WIDE=28800,NARROW=4800,MIN_HEARD=6;
 static final double MIN_SCORE=.40,MAX_SPREAD_FRAMES=48; // 1 ms at 48 kHz
 static final int[] POSITIONS={33600,91200,115200,139200,163200,187200,211200,235200};
 static short[] chirp(){short[] p=new short[LENGTH];double phase=0;for(int i=0;i<p.length;i++){double fraction=i/(double)(p.length-1);phase+=2*Math.PI*(650+2100*fraction)/RATE;p[i]=(short)Math.round(18000*Math.sin(phase)*Math.pow(Math.sin(Math.PI*fraction),2));}return p;}
 static short[] signal(){short[] data=new short[RATE*5],p=chirp();for(int pos:POSITIONS)System.arraycopy(p,0,data,pos,p.length);return data;}
 static float[] reduce(short[] pcm){float[] out=new float[pcm.length/STEP];for(int i=0;i<out.length;i++){float sum=0;for(int j=0;j<STEP;j++)sum+=pcm[i*STEP+j];out[i]=sum/STEP;}return out;}
 /** What one measurement heard: per chirp the delay beyond the prediction (frames, NaN when not heard) and the correlation score. */
 static final class Result {
  final double[] delays=new double[POSITIONS.length],scores=new double[POSITIONS.length];int heard;double spreadFrames=Double.NaN,driftMsPerS=Double.NaN;int correction;
  String delaysMs(){StringBuilder b=new StringBuilder();for(double d:delays)b.append(b.length()==0?"":" ").append(Double.isNaN(d)?"-":String.format(java.util.Locale.US,"%.2f",d/48.0));return b.toString();}
  String scoresText(){StringBuilder b=new StringBuilder();for(double s:scores)b.append(b.length()==0?"":" ").append(String.format(java.util.Locale.US,"%.2f",s));return b.toString();}
  double spreadMs(){return spreadFrames/48.0;}
 }
 /** A refused measurement keeps what was heard, so the diagnostics show why. */
 static final class Rejected extends IllegalArgumentException {
  final Result result;final boolean unstable;
  Rejected(String message,Result result,boolean unstable){super(message);this.result=result;this.unstable=unstable;}
 }
 static int measure(short[] captured,long predictedZeroFrames){return analyze(captured,predictedZeroFrames).correction;}
 static Result analyze(short[] captured,long predictedZeroFrames){
  float[] data=reduce(captured),probe=reduce(chirp());double probeEnergy=0;for(float v:probe)probeEnergy+=v*v;short[] full=chirp();double fullEnergy=0;for(short v:full)fullEnergy+=(double)v*v;
  Result r=new Result();Arrays.fill(r.delays,Double.NaN);double anchor=0;
  for(int k=0;k<POSITIONS.length;k++){
   double expected=predictedZeroFrames+POSITIONS[k]+(k==0?0:anchor);int half=k==0?WIDE:NARROW;
   int start=(int)Math.max(0,Math.floor((expected-half)/STEP)),end=(int)Math.min(data.length-probe.length,Math.ceil((expected+half)/STEP));double best=0;int peak=-1;
   for(int at=start;at<=end;at++){double dot=0,energy=0;for(int j=0;j<probe.length;j++){double value=data[at+j];dot+=value*probe[j];energy+=value*value;}if(energy<probe.length*30*30)continue;double score=Math.abs(dot)/Math.sqrt(energy*probeEnergy);if(score>best){best=score;peak=at;}}
   r.scores[k]=best;
   if(peak<0||best<MIN_SCORE){if(k==0)throw new Rejected("Could not hear the test sounds clearly. Hold an earbud speaker near the selected microphone and retry.",r,false);continue;}
   double at=refine(captured,full,fullEnergy,peak*STEP);r.delays[k]=at-predictedZeroFrames-POSITIONS[k];if(k==0)anchor=r.delays[0];r.heard++;
  }
  double[] heard=new double[r.heard];double[] times=new double[r.heard];int n=0;for(int k=0;k<POSITIONS.length;k++)if(!Double.isNaN(r.delays[k])){heard[n]=r.delays[k];times[n]=POSITIONS[k];n++;}
  double[] sorted=heard.clone();Arrays.sort(sorted);r.spreadFrames=sorted[n-1]-sorted[0];r.correction=(int)Math.round(n%2==1?sorted[n/2]:(sorted[n/2-1]+sorted[n/2])/2);
  if(n>=2){double mt=0,md=0;for(int i=0;i<n;i++){mt+=times[i];md+=heard[i];}mt/=n;md/=n;double num=0,den=0;for(int i=0;i<n;i++){num+=(times[i]-mt)*(heard[i]-md);den+=(times[i]-mt)*(times[i]-mt);}r.driftMsPerS=den>0?num/den*1000.0:Double.NaN;}
  if(r.heard<MIN_HEARD)throw new Rejected("Heard only "+r.heard+" of "+POSITIONS.length+" test sounds. Hold an earbud speaker near the selected microphone and retry in a quiet room.",r,false);
  if(r.spreadFrames>MAX_SPREAD_FRAMES)throw new Rejected(String.format(java.util.Locale.US,"Headphone timing moved by %.1f ms during the test. Keep the earbud still and measure again.",r.spreadMs()),r,true);
  return r;
 }
 /** Quadrature copy of the chirp (same phase law, cosine): with the chirp it gives the correlation envelope, which has one peak per arrival
  * instead of a carrier oscillation every ~14 samples (a rectified correlation peak can land on the neighbouring carrier cycle). */
 static short[] chirpQuadrature(){short[] p=new short[LENGTH];double phase=0;for(int i=0;i<p.length;i++){double fraction=i/(double)(p.length-1);phase+=2*Math.PI*(650+2100*fraction)/RATE;p[i]=(short)Math.round(-18000*Math.cos(phase)*Math.pow(Math.sin(Math.PI*fraction),2));}return p;}
 /** Sub-sample position of a chirp: correlation envelope (I/Q) at full rate within +-30 frames of the coarse peak, parabolic interpolation. */
 static double refine(short[] x,short[] p,double pEnergy,int around){
  short[] q=chirpQuadrature();int lo=Math.max(0,around-30),hi=Math.min(x.length-p.length,around+30);if(hi<lo)return around;double[] s=new double[hi-lo+1];int best=0;
  for(int at=lo;at<=hi;at++){double di=0,dq=0;for(int j=0;j<p.length;j++){double v=x[at+j];di+=v*p[j];dq+=v*q[j];}s[at-lo]=Math.sqrt(di*di+dq*dq);if(s[at-lo]>s[best])best=at-lo;}
  double offset=0;if(best>0&&best<s.length-1){double a=s[best-1],b=s[best],c=s[best+1],den=a-2*b+c;if(den<0)offset=Math.max(-.5,Math.min(.5,.5*(a-c)/den));}
  return lo+best+offset;
 }
}
