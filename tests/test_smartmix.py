"""Measured behaviour of Jammi Smart Mix inside LiveMixer: since the 0.11 sprint static position pan and balance gain
only (no noise reduction, filter, dynamics or automatic room), and a Dry master that is bit-exact with reverb sends set."""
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
  // 0.11 sprint: Smart Mix is static gain and pan only. No noise reduction (the expander lowered hiss between
  // phrases by 3..6 dB and pumped decaying notes), no high-pass, no compressor, no automatic room send.
  Random r=new Random(3);int n=R*8;short[] noisy=new short[n];for(int i=0;i<n;i++){double hiss=r.nextGaussian()*60;double phrase=(i/R)%2==0?6000*Math.sin(2*Math.PI*330*i/R):0;noisy[i]=(short)Math.round(hiss+phrase);}
  double[] st=SmartMix.levels(Pcm.of(noisy));double loud=SmartMix.loudness(Pcm.of(noisy));
  T sm=new T(noisy);sm.smart=true;sm.l=loud;sm.nf=st[2];T raw=new T(noisy);
  LiveMixer a1=new LiveMixer(new T[]{sm}),a2=new LiveMixer(new T[]{raw});double gapS=0,gapR=0;boolean identical=true;for(int i=0;i<n;i++){a1.render(i,"Dry",0);a2.render(i,"Dry",0);identical&=a1.left==a2.left&&a1.right==a2.right;int sec=i/R;int off=i%R;if(sec>=2&&sec%2==1&&off>R/2){gapS+=a1.left*a1.left;gapR+=a2.left*a2.left;}}
  double gapCut=db(Math.sqrt(gapS/gapR));
  check(identical,"noisy take with Smart Mix (no balance or position change) is bit-identical to the raw take: hiss between phrases changes "+String.format("%.3f",gapCut)+" dB (design8b: -3..-6 dB)");
  // with balance and position: every output sample is the raw sample times one static gain per channel
  T moved=new T(noisy);moved.smart=true;moved.l=loud;moved.nf=st[2];moved.sp=-.15f;moved.g=-4;LiveMixer mv=new LiveMixer(new T[]{moved});double kl=0,kr=0;double worst=0;
  for(int i=0;i<n;i++){mv.render(i,"Dry",0);if(i==R*3+1){kl=mv.left/noisy[i];kr=mv.right/noisy[i];}if(i>R*3&&noisy[i]!=0)worst=Math.max(worst,Math.max(Math.abs(mv.left-kl*noisy[i]),Math.abs(mv.right-kr*noisy[i])));}
  check(worst<0.05,"Smart Mix balance/position is a static gain per channel after the 40 ms glide (largest deviation "+String.format("%.4f",worst)+" of 16-bit units): no filter, no dynamics");
  // transients: strummed decays keep their exact shape
  short[] strum=new short[R*4];for(int i=0;i<strum.length;i++){double t=i/(double)R;strum[i]=(short)Math.round(14000*Math.exp(-((t*2)%1)*6)*Math.sin(2*Math.PI*196*t));}
  T s1=new T(strum);s1.smart=true;s1.l=SmartMix.loudness(Pcm.of(strum));s1.nf=SmartMix.levels(Pcm.of(strum))[2];T s2=new T(strum);LiveMixer m1=new LiveMixer(new T[]{s1}),m2=new LiveMixer(new T[]{s2});boolean sameStrum=true;for(int i=0;i<strum.length;i++){m1.render(i,"Dry",0);m2.render(i,"Dry",0);sameStrum&=m1.left==m2.left;}
  check(sameStrum,"strummed decays are untouched by Smart Mix (no compressor, no expander)");
  // no automatic room: a Smart Mix take without its own reverb adds no reverb in a space preset either
  T roomS=new T(strum);roomS.smart=true;T roomR=new T(strum);LiveMixer r1=new LiveMixer(new T[]{roomS}),r2=new LiveMixer(new T[]{roomR});boolean noRoom=true;for(int i=0;i<strum.length+R;i++){r1.render(i,"Room",0);r2.render(i,"Room",0);noRoom&=r1.left==r2.left&&r1.right==r2.right;}
  check(noRoom,"Smart Mix adds no reverb send of its own (design8b: 12 % room on every take)");
  // Dry is dry: a take's own reverb send is silent in Dry (bit-exact, no tail) and heard with Room
  T wetT=new T(strum){public float reverb(){return .26f;}};T dryT=new T(strum);LiveMixer w1=new LiveMixer(new T[]{wetT}),w2=new LiveMixer(new T[]{dryT});boolean dryExact=true;double tail=0;
  for(int i=0;i<strum.length+R;i++){w1.render(i,"Dry",.5f);w2.render(i,"Dry",0);dryExact&=w1.left==w2.left&&w1.right==w2.right;}
  LiveMixer w3=new LiveMixer(new T[]{wetT});for(int i=0;i<strum.length+R;i++){w3.render(i,"Room",0);if(i>=strum.length+R/10)tail+=w3.left*w3.left;}
  check(dryExact,"Dry with take reverb 26 % and effect 50 % is bit-identical to the dry take, including after it ends (design8b fed the sends into the Room reverb)");
  check(tail>1,"the same take reverb is heard with the Natural (Room) sound: tail energy "+String.format("%.0f",tail));
  // bypass is bit-exact
  T b1=new T(x),b2=new T(x);b1.smart=false;b1.sp=.3f;b1.g=5;LiveMixer q1=new LiveMixer(new T[]{b1}),q2=new LiveMixer(new T[]{b2});boolean same=true;for(int i=0;i<R;i++){q1.render(i,"Room",.5f);q2.render(i,"Room",.5f);same&=q1.left==q2.left&&q1.right==q2.right;}check(same,"Smart Mix off is bit-identical to 0.9.7 mixing");
  // preview and export use the same mixer: renderer output equals live mixer output
  T e=new T(noisy){public float reverb(){return .3f;}};e.smart=true;e.l=loud;e.nf=st[2];e.sp=-.15f;e.g=2;Mastering.Renderer rr=Mastering.mix(new LiveMixer.Source[]{e},R*2,"Room",.4f,90);rr.start();LiveMixer live=new LiveMixer(new LiveMixer.Source[]{e});float[] fr=new float[2];boolean eq=true;for(int i=0;i<R*2;i++){rr.next(fr);live.render(i,"Room",.4f);eq&=fr[0]==live.left&&fr[1]==live.right;}check(eq,"export renderer and live preview produce identical Smart Mix samples");
  System.out.println("PASS: Smart Mix is position pan and static balance only (no noise reduction, filter, dynamics or automatic room); Dry is bit-exact with reverb sends set; bypass; preview==export");
 }}'''
with tempfile.TemporaryDirectory() as d:
    t = Path(d) / 'SmartTest.java'; t.write_text(code)
    names = ['SmartMix', 'LiveMixer', 'StudioAudio', 'Pcm', 'Loudness', 'Mastering', 'PcmStream', 'TruePeakLimiter']
    subprocess.run(['java', '-jar', sys.argv[1], '-8', '-nowarn', '-d', d, str(t), *[str(src / (n + '.java')) for n in names]], check=True)
    subprocess.run(['java', '-cp', d, 'com.jammi.studio.SmartTest'], check=True)
