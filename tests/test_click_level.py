# Owner, sprint phone test 2026-12-17 (Redmi + Redmi Buds 6 Play, 77 BPM): "the metronome is very quiet in the headphones; I have to
# turn the volume almost all the way up" and "the first take is too loud while recording the second". The click was set by peak, not
# loudness: the default 80 % click measured -31.6 LUFS through the monitor mix (SmartMix.loudness, 77 BPM), the owner's guitar takes
# -17.9 / -18.7 LUFS (Jammi's take analysis). With the
# click at 100 % and Previous takes at 40 % (about 10 dB in the click's favour) the owner's overdub landed within 7 ms of take 1.
# Gates: the default click is at least 6 dB louder than before, and a louder click on top of a full-level take only lets the
# headphone limiter catch peaks (the 0.10.1 monitoring distortion must not come back).
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code=r'''package com.jammi.studio;
public class ClickLevelTest {
 static final int R=48000;
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 /** Monitor output of the click alone (backing silent), mono, at a click level and tempo. */
 static short[] click(float level,int bpm,int seconds){MonitorMix m=new MonitorMix();m.backing=0;m.click=level;m.master=1;int L=MonitorMix.LATENCY,n=R*seconds;short[] out=new short[n];
  for(int i=0;i<n+L;i++){m.mix(0,0,ClickTrack.sample(i,bpm,4,1));if(i>=L)out[i-L]=m.left();}return out;}
 /** A sustained guitar-like chord at the phone's measured take peak (17381, -5.5 dBFS) under the click. */
 static float[] chord(int n){double[] v=new double[n];double pk=0;int[] f={82,247,494};for(int i=0;i<n;i++){double x=0;for(int j=0;j<3;j++)x+=Math.sin(2*Math.PI*f[j]*i/R)/(j+1);v[i]=x;pk=Math.max(pk,Math.abs(x));}
  float[] s=new float[n];for(int i=0;i<n;i++)s[i]=(float)(v[i]/pk*17381);return s;}
 static double limiterMinDb(float level,int bpm){int n=R*8;float[] t=chord(n);MonitorMix m=new MonitorMix();m.backing=1;m.backingTrim=1;m.click=level;m.master=1;
  for(int i=0;i<n;i++)m.mix(t[i],t[i],ClickTrack.sample(i+MonitorMix.LATENCY,bpm,4,1));return 20*Math.log10(m.limiterMinGain());}
 public static void main(String[] a){
  double before=-31.6; // default 80 % click at 77 BPM through the monitor mix before this fix (CLICK_SCALE 0.5, 7 ms decay), same measure
  for(int bpm:new int[]{77,120}){
   double def=SmartMix.loudness(Pcm.of(click(.8f,bpm,12))),max=SmartMix.loudness(Pcm.of(click(1f,bpm,12)));
   short[] c=click(.8f,bpm,4);int peak=0;for(short v:c)peak=Math.max(peak,Math.abs(v));
   System.out.printf(java.util.Locale.US,"MEASURE|%d BPM|default click %.1f LUFS, peak %.1f dBFS|100%% click %.1f LUFS|limiter min with a full-level take: default %.2f dB, 100%% %.2f dB%n",bpm,def,20*Math.log10(peak/32768.0),max,limiterMinDb(.8f,bpm),limiterMinDb(1f,bpm));
   check(def>=before+6,bpm+" BPM: the default click is at least 6 dB louder than before ("+String.format(java.util.Locale.US,"%.1f",def)+" LUFS, before "+before+")");
   check(max>def+1.5,bpm+" BPM: Click level 100 % is still louder than the default");
   check(peak<32767*0.89,bpm+" BPM: the default click alone stays below -1 dBFS (no limiting without a take)");
   check(limiterMinDb(.8f,bpm)>-1.5,bpm+" BPM: default click over a full-level take: the headphone limiter only catches peaks (min gain > -1.5 dB)");
  }
  boolean ends=true;for(int bpm:new int[]{40,90,240})for(int beat=0;beat<50;beat++)ends&=ClickTrack.sample(ClickTrack.beatFrame(beat,bpm)+960,bpm,4,1)==0;
  check(ends,"the click still ends within 20 ms (silence between clicks)");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'ClickLevelTest.java';test.write_text(code)
 src=[str(root/'src/com/jammi/studio'/f) for f in ['ClickTrack.java','Loudness.java','MonitorMix.java','Pcm.java','SmartMix.java','TruePeakLimiter.java','LiveMixer.java','StudioAudio.java']]
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.ClickLevelTest'],check=True)
