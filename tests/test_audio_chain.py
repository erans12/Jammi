# P0 audio (0.10.1): where can distortion enter? Measures THD+N stage by stage with controlled signals
# (raw take -> dry take render -> dry mix -> Smart Mix -> master) and proves the flat-top ceiling detector:
# a waveform clamped at 17381 (the identical -5.51 dBFS peak of all six takes in the 0.10.0 phone report)
# is reported as clipping although no sample reaches full scale, while clean audio is not.
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code=r'''package com.jammi.studio;
public class AudioChainTest {
 static final int R=48000;
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 static short[] tones(int seconds,double amp,int... hz){short[] s=new short[R*seconds];for(int i=0;i<s.length;i++){double v=0;for(int f:hz)v+=Math.sin(2*Math.PI*f*i/R)/hz.length;s[i]=(short)Math.max(-32768,Math.min(32767,Math.round(amp*v)));}return s;}
 static short[] clamp(short[] s,int ceiling){short[] o=s.clone();for(int i=0;i<o.length;i++)o[i]=(short)Math.max(-ceiling,Math.min(ceiling,o[i]));return o;}
 static float[] toF(short[] s){float[] f=new float[s.length];for(int i=0;i<s.length;i++)f[i]=s[i];return f;}
 static float[] left(PcmStream st){int ch=st.channels();float[] out=new float[(int)st.frames()];short[] b=new short[4096*ch];int pos=0,n;while((n=st.read(b,4096))>0){for(int i=0;i<n;i++)out[pos+i]=b[i*ch];pos+=n;}return out;}
 static float[] stage(Mastering.Renderer r)throws Exception{return left(Mastering.render(r,Mastering.analyze(r,()->false)));}
 static float[] mixLeft(Mastering.Renderer r){float[] out=new float[(int)r.frames()];float[] st=new float[2];r.start();for(int i=0;i<out.length;i++){r.next(st);out[i]=st[0];}return out;}
 static class T implements LiveMixer.Source{final short[] d;final boolean smart;T(short[] d,boolean smart){this.d=d;this.smart=smart;}public short[] pcm(){return d;}public float gain(){return 1;}public boolean muted(){return false;}public int offsetMs(){return 0;}public boolean smart(){return smart;}public double loudnessLufs(){return SmartMix.loudness(Pcm.of(d));}public double noiseFloorDb(){return SmartMix.levels(Pcm.of(d))[2];}}
 static double thd(float[] x,int... hz){return AudioStats.thdN(x,R*2,R,R,hz);}
 public static void main(String[] a)throws Exception{
  short[] sine=tones(4,16384,1000);
  double raw=thd(toF(sine),1000),take=thd(stage(Mastering.take(Pcm.of(sine))),1000);
  double dry=thd(mixLeft(Mastering.mix(new LiveMixer.Source[]{new T(sine,false)},sine.length,"Dry",0,90)),1000);
  double master=thd(stage(Mastering.mix(new LiveMixer.Source[]{new T(sine,false)},sine.length,"Dry",0,90)),1000);
  double smart=thd(mixLeft(Mastering.mix(new LiveMixer.Source[]{new T(sine,true)},sine.length,"Dry",0,90)),1000);
  short[] multi=tones(4,20000,110,1000,4100);
  double multiRaw=thd(toF(multi),110,1000,4100),multiMaster=thd(stage(Mastering.mix(new LiveMixer.Source[]{new T(multi,false)},multi.length,"Dry",0,90)),110,1000,4100);
  short[] two=tones(4,24000,440);
  double sumMaster=thd(stage(Mastering.mix(new LiveMixer.Source[]{new T(two,false),new T(two,false)},two.length,"Dry",0,90)),440);
  short[] clipped=clamp(tones(4,26000,1000),17381);
  double clippedRaw=thd(toF(clipped),1000);
  System.out.printf(java.util.Locale.US,"MEASURE|thdN dB|raw=%.1f take=%.1f dryMix=%.1f master=%.1f smart=%.1f multiRaw=%.1f multiMaster=%.1f twoTakesSum=%.1f clamped17381=%.1f%n",raw,take,dry,master,smart,multiRaw,multiMaster,sumMaster,clippedRaw);
  check(raw<-90&&dry<-90&&smart<-85,"raw take, dry mix and Smart Mix add no distortion to a -6 dBFS 1 kHz sine (THD+N < -85 dB)");
  float[] m=stage(Mastering.mix(new LiveMixer.Source[]{new T(sine,false)},sine.length,"Dry",0,90));
  check(take<-75&&master<-75&&Math.abs(thd(m,1000,2000,3000,4000,5000)-thd(m,1000))<1,"mastering residual is the dither floor at -14 LUFS, not harmonics (THD+N < -75 dB)");
  check(multiRaw<-85&&multiMaster<-72,"multitone 110/1000/4100 Hz: no intermodulation through mix and master");
  check(sumMaster<-75,"two loud takes summed above full scale are mastered without clipping");
  short[] burst=new short[R*4];for(int k=0;k<8;k++)for(int i=0;i<R/10;i++)burst[k*R/2+i]=(short)Math.round(30000*Math.exp(-i/600.0)*Math.sin(2*Math.PI*2000*i/R));
  float[] bm=stage(Mastering.mix(new LiveMixer.Source[]{new T(burst,false)},burst.length,"Dry",0,90));short[] bs=new short[bm.length];float bp=0;for(int i=0;i<bm.length;i++){bs[i]=(short)bm[i];bp=Math.max(bp,Math.abs(bm[i]));}
  check(bp<=32768*Math.pow(10,-1/20.0)&&AudioStats.of(Pcm.of(bs)).verdict().equals("clean"),"transients: master stays under -1 dBFS and is not flat-topped by the limiter");
  short[] ceiling=clamp(tones(4,26000,1000),17381);AudioStats c=AudioStats.of(Pcm.of(ceiling));
  check(SmartMix.levels(Pcm.of(ceiling))[1]==0,"the 0.10.0 counter (>=32700) sees no clipping in a waveform flattened at 17381 (the blind spot)");
  check(clippedRaw>-25&&c.verdict().equals("ceiling-clip")&&c.peak==17381&&c.fullScale==0&&c.flatTops>=100,"ceiling 17381 (-5.51 dBFS): flat tops detected as clipping: "+c);
  AudioStats mild=AudioStats.of(Pcm.of(clamp(tones(2,20000,220),17381)));check(mild.verdict().equals("ceiling-clip"),"mild clipping (220 Hz, 1.2 dB over the 17381 ceiling) detected: "+mild);
  check(AudioStats.of(Pcm.of(clamp(tones(2,40000,220),32767))).verdict().equals("full-scale-clip"),"full-scale clipping still reported");
  java.util.Random rnd=new java.util.Random(7);short[] noise=new short[R*3];for(int i=0;i<noise.length;i++)noise[i]=(short)Math.max(-32000,Math.min(32000,Math.round(rnd.nextGaussian()*5000)));
  short[][] clean={sine,multi,tones(3,32000,20),tones(3,32000,40),tones(3,8000,60,61),noise,burst,new short[R]};
  for(short[] s0:clean){AudioStats st=AudioStats.of(Pcm.of(s0));check(st.verdict().equals("clean")&&!st.clipped(),"clean signal is not reported as clipped: "+st);}
  for(short[] s0:new short[][]{ceiling,sine,tones(3,32000,20)}){AudioStats.Live live=new AudioStats.Live();for(int i=0;i<s0.length;i+=960){short[] ch=java.util.Arrays.copyOfRange(s0,i,Math.min(s0.length,i+960));live.feed(ch,ch.length);}check(live.clipping()==AudioStats.of(Pcm.of(s0)).clipped(),"live detector during recording agrees with the take analysis");}
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'AudioChainTest.java';test.write_text(code)
 src=[str(root/'src/com/jammi/studio'/f) for f in ['AudioStats.java','LiveMixer.java','Loudness.java','Mastering.java','Pcm.java','PcmStream.java','SmartMix.java','StudioAudio.java','TruePeakLimiter.java']]
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.AudioChainTest'],check=True)
