# Owner, 0.10.0: the export sounds good, the distortion is heard while overdubbing (headphone monitoring of the previous takes).
# Compares the same project through the live monitoring chain (LiveMixer -> MonitorMix) and the export chain
# (LiveMixer -> Mastering) with 1..6 takes, each peaking at the phone's measured take level (17381, -5.5 dBFS).
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code=r'''package com.jammi.studio;
public class MonitorMixTest {
 static final int R=48000;
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 static int[][] NOTES={{82,247,494},{110,330,659},{147,440,880},{196,587,1175},{131,392,784},{165,523,1047}};
 static short[] take(int k,int seconds){short[] s=new short[R*seconds];double[] v=new double[s.length];double peak=0;for(int i=0;i<s.length;i++){double x=0;for(int j=0;j<3;j++)x+=Math.sin(2*Math.PI*NOTES[k][j]*i/R+k)/(j+1);v[i]=x;peak=Math.max(peak,Math.abs(x));}for(int i=0;i<s.length;i++)s[i]=(short)Math.round(v[i]/peak*17381);return s;}
 static class T implements LiveMixer.Source{final short[] d;final boolean smart;double lufs;T(short[] d,boolean smart){this.d=d;this.smart=smart;lufs=SmartMix.loudness(Pcm.of(d));}public short[] pcm(){return d;}public float gain(){return 1;}public boolean muted(){return false;}public int offsetMs(){return 0;}public boolean smart(){return smart;}public double loudnessLufs(){return lufs;}public double noiseFloorDb(){return -90;}}
 static int[] tones(int n){int[] t=new int[n*3];for(int k=0;k<n;k++)for(int j=0;j<3;j++)t[k*3+j]=NOTES[k][j];return t;}
 static float[] live(LiveMixer.Source[] src,int frames,float pre,float[] gr){LiveMixer mixer=new LiveMixer(src);MonitorMix m=new MonitorMix();m.click=0;m.backing=1;m.backingTrim=pre;float[] out=new float[frames];float sum=0;int L=MonitorMix.LATENCY;for(int i=0;i<frames+L;i++){float l=0,r=0;if(i<frames){mixer.render(i,"Dry",0);l=mixer.left;r=mixer.right;}m.mix(l,r,0);if(i>=L){out[i-L]=m.left();sum+=m.gain();}}gr[0]=(float)(20*Math.log10(m.limiterMinGain()));gr[1]=(float)(20*Math.log10(sum/frames));return out;}
 static float[] export(LiveMixer.Source[] src,int frames)throws Exception{Mastering.Renderer r=Mastering.mix(src,frames,"Dry",0,90);PcmStream st=Mastering.render(r,Mastering.analyze(r,()->false));float[] out=new float[frames];short[] b=new short[8192];int pos=0,n;while((n=st.read(b,4096))>0){for(int i=0;i<n;i++)out[pos+i]=b[i*2];pos+=n;}return out;}
 public static void main(String[] a)throws Exception{
  int frames=R*4;
  for(int n=1;n<=6;n++){
   LiveMixer.Source[] src=new LiveMixer.Source[n];double[] l=new double[n];for(int k=0;k<n;k++){T t=new T(take(k,4),false);src[k]=t;l[k]=t.lufs;}
   float[] gr=new float[2];float[] raw=live(src,frames,1,gr);double rawThd=AudioStats.thdN(raw,R*2,R,R,tones(n));float rawMin=gr[0],rawAvg=gr[1];
   float pre=MonitorMix.backingTrim(src);float[] trimmed=live(src,frames,pre,gr);double trimThd=AudioStats.thdN(trimmed,R*2,R,R,tones(n));
   double exp=AudioStats.thdN(export(src,frames),R*2,R,R,tones(n));
   System.out.printf(java.util.Locale.US,"MEASURE|takes=%d|live(before) THD+N %.1f dB, limiter min %.1f dB avg %.1f dB | live(trim %.1f dB) THD+N %.1f dB, limiter min %.1f dB avg %.1f dB | export THD+N %.1f dB%n",n,rawThd,rawMin,rawAvg,20*Math.log10(pre),trimThd,gr[0],gr[1],exp);
   if(n>=3)check(rawThd>-30&&rawMin<-3,n+" takes: root cause reproduced - the untrimmed live sum drives the monitor limiter into audible distortion (THD+N "+String.format(java.util.Locale.US,"%.1f",rawThd)+" dB)");
   check(trimThd<-60,n+" takes: live monitoring stays clean (THD+N < -60 dB) after backing gain staging");
   check(gr[0]>-1.5,n+" takes: the monitor limiter only catches peaks (min gain > -1.5 dB)");
   check(exp<-60,n+" takes: export chain unchanged and clean");
  }
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'MonitorMixTest.java';test.write_text(code)
 src=[str(root/'src/com/jammi/studio'/f) for f in ['AudioStats.java','LiveMixer.java','Loudness.java','Mastering.java','MonitorMix.java','Pcm.java','PcmStream.java','SmartMix.java','StudioAudio.java','TruePeakLimiter.java']]
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.MonitorMixTest'],check=True)
