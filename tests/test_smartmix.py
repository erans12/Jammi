"""Measured behaviour of Jammi Smart Mix (non-destructive per-take chain inside LiveMixer)."""
from pathlib import Path
import subprocess, tempfile, sys
root = Path(__file__).resolve().parents[1]
src = root / 'src/com/jammi/studio'
code = r'''package com.jammi.studio;import java.util.*;
public class SmartTest{static final int R=48000;static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);System.out.println("  ok: "+m);}
 static class T implements LiveMixer.Source{short[] d;boolean smart;float sp;double g,l=Double.NaN,nf=Double.NaN;float pan;T(short[] d){this.d=d;}
  public short[] pcm(){return d;}public float gain(){return 1;}public boolean muted(){return false;}public int offsetMs(){return 0;}public float pan(){return pan;}
  public boolean smart(){return smart;}public float smartPan(){return sp;}public float smartGainDb(){return (float)g;}public double loudnessLufs(){return l;}public double noiseFloorDb(){return nf;}}
 static double db(double x){return 20*Math.log10(Math.max(1e-12,x));}
 static double[] render(T[] ts,int n,int from,int to){LiveMixer m=new LiveMixer(ts);double l=0,r=0;for(int i=0;i<n;i++){m.render(i,"Dry",0);if(i>=from&&i<to){l+=m.left*m.left;r+=m.right*m.right;}}return new double[]{Math.sqrt(l/(to-from)),Math.sqrt(r/(to-from))};}
 static short[] tone(double amp,double hz,int n){short[] s=new short[n];for(int i=0;i<n;i++)s[i]=(short)Math.round(amp*Math.sin(2*Math.PI*hz*i/R));return s;}
 public static void main(String[] a){
  // position pan follows the slot centre: 2 slots -> +-15 %, 3 slots -> +-20 %, never more than 30 %
  float[] two={0,.5f,1},three={0,1/3f,2/3f,1};
  check(Math.abs(SmartMix.pan(two,0,true,2)+.15f)<1e-4&&Math.abs(SmartMix.pan(two,1,true,2)-.15f)<1e-4,"2 slots pan -15 % / +15 %");
  check(Math.abs(SmartMix.pan(three,0,true,3)+.2f)<1e-3&&Math.abs(SmartMix.pan(three,1,true,3))<1e-4,"3 slots pan -20 % / 0");
  check(Math.abs(SmartMix.pan(new float[]{0,.9f,1},1,true,2))<=.3f,"pan never beyond 30 %");
  short[] x=tone(8000,440,R*2);T left=new T(x);left.smart=true;left.sp=SmartMix.pan(two,0,true,2);double[] lr=render(new T[]{left},R*2,R,R*2);
  check(db(lr[0]/lr[1])>1.5&&db(lr[0]/lr[1])<4,"left performer is gently left in the mix: L/R "+String.format("%.2f",db(lr[0]/lr[1]))+" dB");
  T manual=new T(x);manual.smart=true;manual.sp=-.15f;manual.pan=.8f;lr=render(new T[]{manual},R*2,R,R*2);check(lr[1]>lr[0]*3,"manual pan overrides smart pan");
  // balance toward the median, capped at 6 dB
  double[] g=SmartMix.balance(new double[]{-30,-18,Double.NaN});check(Math.abs(g[0]-6)<1e-9&&Math.abs(g[1]+6)<1e-9&&g[2]==0,"balance -30/-18 LUFS -> +6/-6 dB");
  double[] g2=SmartMix.balance(new double[]{-22,-20});check(Math.abs(g2[0]-1)<1e-9&&Math.abs(g2[1]+1)<1e-9,"balance -22/-20 -> +1/-1 dB");
  // loudness measurement of a take
  double lu=SmartMix.loudness(Pcm.of(tone(10000,1000,R*5)));check(Math.abs(lu-(-10.0))<1.2,"1 kHz sine at -10.3 dBFS peak measures "+String.format("%.2f",lu)+" LUFS (as stereo)");
  // high-pass: 30 Hz rumble down, 200 Hz untouched
  for(double[] c:new double[][]{{30,-40,-9},{200,-.5,.5},{1000,-.2,.2}}){short[] t=tone(8000,c[0],R*3);SmartMix.Chain chn=new SmartMix.Chain(-20,-90);double a2=0,b2=0;for(int i=0;i<t.length;i++){float y=chn.process(t[i]);if(i>R){a2+=y*y;b2+=(double)t[i]*t[i];}}double ch=10*Math.log10(a2/b2);
   check(ch>=c[1]&&ch<=c[2],String.format("high-pass: %.0f Hz changes by %.2f dB",c[0],ch));}
  // noisy take: hiss between phrases is lowered by 3..6 dB, phrases themselves change < 0.5 dB, no gate
  Random r=new Random(3);int n=R*8;short[] noisy=new short[n];for(int i=0;i<n;i++){double hiss=r.nextGaussian()*60;double phrase=(i/R)%2==0?6000*Math.sin(2*Math.PI*330*i/R):0;noisy[i]=(short)Math.round(hiss+phrase);}
  double[] st=SmartMix.levels(Pcm.of(noisy));double loud=SmartMix.loudness(Pcm.of(noisy));
  T sm=new T(noisy);sm.smart=true;sm.l=loud;sm.nf=st[2];T raw=new T(noisy);
  LiveMixer a1=new LiveMixer(new T[]{sm}),a2=new LiveMixer(new T[]{raw});double gapS=0,gapR=0,phS=0,phR=0;for(int i=0;i<n;i++){a1.render(i,"Dry",0);a2.render(i,"Dry",0);int sec=i/R;int off=i%R;if(sec>=2&&sec%2==1&&off>R/2){gapS+=a1.left*a1.left;gapR+=a2.left*a2.left;}if(sec>=2&&sec%2==0&&off>R/4&&off<R*3/4){phS+=a1.left*a1.left;phR+=a2.left*a2.left;}}
  double gapCut=db(Math.sqrt(gapS/gapR)),phCut=db(Math.sqrt(phS/phR));
  check(new SmartMix.Chain(loud,st[2]).expanding(),"noisy take detected: floor "+String.format("%.1f",st[2])+" dBFS, music "+String.format("%.1f",loud)+" LUFS");
  check(gapCut<=-3&&gapCut>=-6.5,"hiss between phrases lowered "+String.format("%.2f",gapCut)+" dB (soft, no gate)");
  check(Math.abs(phCut)<0.5,"phrases change "+String.format("%.2f",phCut)+" dB");
  // clean take: no expansion at all
  short[] clean=tone(6000,330,R*4);T c=new T(clean);c.smart=true;c.l=SmartMix.loudness(Pcm.of(clean));c.nf=SmartMix.levels(Pcm.of(clean))[2];check(!new SmartMix.Chain(c.l,c.nf).expanding(),"clean take is not expanded");
  // transients: strummed decays keep their crest factor
  short[] strum=new short[R*4];for(int i=0;i<strum.length;i++){double t=i/(double)R;strum[i]=(short)Math.round(14000*Math.exp(-((t*2)%1)*6)*Math.sin(2*Math.PI*196*t));}
  T s1=new T(strum);s1.smart=true;s1.l=SmartMix.loudness(Pcm.of(strum));s1.nf=SmartMix.levels(Pcm.of(strum))[2];T s2=new T(strum);LiveMixer m1=new LiveMixer(new T[]{s1}),m2=new LiveMixer(new T[]{s2});double p1=0,p2=0,e1=0,e2=0;for(int i=0;i<strum.length;i++){m1.render(i,"Dry",0);m2.render(i,"Dry",0);if(i>R){p1=Math.max(p1,Math.abs(m1.left));p2=Math.max(p2,Math.abs(m2.left));e1+=m1.left*m1.left;e2+=m2.left*m2.left;}}
  double crestS=db(p1/Math.sqrt(e1/(strum.length-R))),crestR=db(p2/Math.sqrt(e2/(strum.length-R)));check(crestR-crestS<1.5,"strum crest factor "+String.format("%.2f -> %.2f dB",crestR,crestS));
  // bypass is bit-exact
  T b1=new T(x),b2=new T(x);b1.smart=false;b1.sp=.3f;b1.g=5;LiveMixer q1=new LiveMixer(new T[]{b1}),q2=new LiveMixer(new T[]{b2});boolean same=true;for(int i=0;i<R;i++){q1.render(i,"Room",.5f);q2.render(i,"Room",.5f);same&=q1.left==q2.left&&q1.right==q2.right;}check(same,"Smart Mix off is bit-identical to 0.9.7 mixing");
  // preview and export use the same mixer: renderer output equals live mixer output
  T e=new T(noisy);e.smart=true;e.l=loud;e.nf=st[2];e.sp=-.15f;e.g=2;Mastering.Renderer rr=Mastering.mix(new LiveMixer.Source[]{e},R*2,"Room",.4f,90);rr.start();LiveMixer live=new LiveMixer(new LiveMixer.Source[]{e});float[] fr=new float[2];boolean eq=true;for(int i=0;i<R*2;i++){rr.next(fr);live.render(i,"Room",.4f);eq&=fr[0]==live.left&&fr[1]==live.right;}check(eq,"export renderer and live preview produce identical Smart Mix samples");
  System.out.println("PASS: Smart Mix position pan, balance, loudness, 70 Hz high-pass, soft noise expansion, transient preservation, bypass, preview==export");
 }}'''
with tempfile.TemporaryDirectory() as d:
    t = Path(d) / 'SmartTest.java'; t.write_text(code)
    names = ['SmartMix', 'LiveMixer', 'StudioAudio', 'Pcm', 'Loudness', 'Mastering', 'PcmStream', 'TruePeakLimiter']
    subprocess.run(['java', '-jar', sys.argv[1], '-8', '-nowarn', '-d', d, str(t), *[str(src / (n + '.java')) for n in names]], check=True)
    subprocess.run(['java', '-cp', d, 'com.jammi.studio.SmartTest'], check=True)
