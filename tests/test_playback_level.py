# audio1 (2026-12-21, owner): after the phone mic moved to MIC (no -5.5 dBFS clamp), Review sounded "better but much quieter".
# Measured with the real takes, Smart Mix off: Review played MIC takes at -20.5 LUFS, 6.4 dB under the export (-14.1), because
# the monitor trim only ever lowers. Owner's rule: no recording gain, no compression, no per-take normalization; if needed one
# transparent gain on the whole mix with headroom kept. This test guards MonitorMix.playbackTrim and its use in Review/Play only.
# audio3: the phone waited 0.45-0.54 s on the first Play after a mix change while the peak was scanned (per-frame pan trig);
# Dry now scans with precomputed coefficients (bit-exact) and the scan is prefetched in the background.
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def guard(ok,why):
    if not ok: raise AssertionError(why)
    print('PASS: '+why)
i=main.index('void startPlayback(short[] data,boolean clicks,boolean extend,Runnable done,long prefix,long warmup){');sp=main[i:i+4000]
guard('if(streamingMix)monitor.backingTrim=MonitorMix.backingTrim(tracks);final boolean review=streamingMix&&!recording;' in sp,'overdub monitoring keeps the lower-only trim; Review/Play is the non-recording streaming mix')
guard('if(review){' in sp and 'monitor.backingTrim=trim;Diag.log("playback","level","mixLufs"' in sp and 'MonitorMix.playbackTrim(tracks,peak)' in sp,'Review/Play sets one whole-mix gain in the playback thread before audio starts, and logs it')
j=main.index('double mixPeakDb(LiveMixer.Source[] tracks){');mp=main[j:main.index('\n',j)]
guard('MonitorMix.mixPeakDb(tracks,pre,amount,tempo,()->recording||captureWorking)' in mp and 'pre=preset;final float amount=effectMix;final int tempo=bpm;' in mp,'the mix peak is measured with the playback preset, effect amount and tempo, and stops during a capture')
guard('mixPeaks.putIfAbsent(sig,task)' in mp and 'if(known==null){known=task;task.run();}' in mp and 'known.get()' in mp,'one scan per mix signature, shared between the background prefetch and Play (no second scan)')
guard('if(Double.isNaN(db))mixPeaks.remove(sig,known);' in mp and 'return Double.NaN;' in mp,'a stopped or failed scan is not cached and Play falls back to the old trim')
k=main.index('String mixSignature(');ms=main[k:main.index('\n',k)]
guard(all(x in ms for x in ['preset','effectMix','identityHashCode(t.audio())','t.offsetMs()','LiveMixer.targetGain(t)','LiveMixer.targetPan(t)','t.reverb()']),'any change of takes, gains, pans, Smart Mix, offsets or effects measures the peak again')
k=main.index('void prewarmMixPeak(){');pw=main[k:main.index('\n',k)]
guard(pw.startswith('void prewarmMixPeak(){if(recording||takes.isEmpty())return;if(captureWorking){ui.postDelayed(this::prewarmMixPeak,1000);return;}') and 'THREAD_PRIORITY_BACKGROUND' in pw,'the prefetch never runs during a recording or a capture, at background priority')
guard('if(pending.isEmpty()){prewarmMixPeak();return;}' in main,'audio3: a loaded session prefetches its mix peak (audio2 only did when takes were missing measurements)')
guard('ui.post(()->{if(!active())save();prewarmMixPeak();});},"Jammi-measure")' in main,'... and after missing measurements were filled in')
guard('sheet.setOnDismissListener(d->{mixerOpen=false;save();prewarmMixPeak();});' in main,'closing the mixer prefetches the new mix peak')
c=main.index('void channelSheet(Take t){');guard('setOnDismissListener(d->{save();prewarmMixPeak();});' in main[c:main.index('\n',c)],'closing a take channel sheet prefetches the new mix peak')
guard('takes.add(t);if(save())saved.committed();page="Record";screen();prewarmMixPeak();' in main,'a new take prefetches the new mix peak (after the capture finished)')
cap=(root/'src/com/jammi/studio/Mastering.java').read_text()
guard('TARGET_LUFS = -14' in cap,'export target unchanged')

code=r'''package com.jammi.studio;
import java.util.*;
public class PlaybackLevelTest {
 static final int R=48000;
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 static class T implements LiveMixer.Source{final Pcm d;final double lufs;boolean mute,smartOn;float g=1,pan,sPan,sDb;int off;T(short[] s){d=Pcm.of(s);lufs=SmartMix.loudness(d);}public Pcm audio(){return d;}public float gain(){return g;}public boolean muted(){return mute;}public int offsetMs(){return off;}public float pan(){return pan;}public boolean smart(){return smartOn;}public float smartPan(){return sPan;}public float smartGainDb(){return sDb;}public double loudnessLufs(){return lufs;}}
 /* a picked-string-like take: a 3 ms pick transient and a softer decaying chord, notes at random times per seed, scaled to the
    given sample peak (crest about 15 dB like the owner's MIC takes, 50 ms RMS p95 vs peak) */
 static short[] take(double peakDb,int seed,int seconds){Random r=new Random(seed);double[] v=new double[R*seconds];double[] f={110,165,220,330,440};int s=r.nextInt(R/2);while(s<v.length){double base=f[r.nextInt(f.length)];for(int i=0;i<R&&s+i<v.length;i++){double pick=i<144?Math.exp(-i/40.0)*Math.sin(2*Math.PI*2500*i/R):0;double e=Math.exp(-i/(R*0.4))*0.18;v[s+i]+=pick+e*(Math.sin(2*Math.PI*base*i/R)+.5*Math.sin(2*Math.PI*base*2.01*i/R));}s+=R/2+r.nextInt(R/2);}double pk=0;for(double x:v)pk=Math.max(pk,Math.abs(x));short[] o=new short[v.length];double g=32768*Math.pow(10,peakDb/20)/pk;for(int i=0;i<v.length;i++)o[i]=(short)Math.round(v[i]*g);return o;}
 static double peakDb(LiveMixer.Source[] src,int frames){LiveMixer m=new LiveMixer(src);float p=0;for(int i=0;i<frames;i++){m.render(i,"Dry",0);p=Math.max(p,Math.max(Math.abs(m.left),Math.abs(m.right)));}return 20*Math.log10(p/32768);}
 /* the app's headphone chain with the given trim, click off: output loudness, output peak, limiter min gain (dB) */
 static double[] play(LiveMixer.Source[] src,float trim,int frames){LiveMixer m=new LiveMixer(src);MonitorMix mm=new MonitorMix();mm.click=0;mm.backingTrim=trim;Loudness out=new Loudness();int L=MonitorMix.LATENCY;float pk=0;for(int i=0;i<frames+L;i++){float l=0,r=0;if(i<frames){m.render(i,"Dry",0);l=m.left;r=m.right;}mm.mix(l,r,0);if(i>=L){out.add(mm.left(),mm.right());pk=Math.max(pk,Math.abs(mm.left()));}}return new double[]{out.integrated(),20*Math.log10(pk/32768),20*Math.log10(mm.limiterMinGain())};}
 static String f(double v){return String.format(Locale.US,"%.2f",v);}
 public static void main(String[] a){
  int frames=R*12;
  // 1) the owner's MIC situation: two layers peaking -5.3 / -8.3 dBFS, quiet in loudness
  T t1=new T(take(-5.3,1,12)),t2=new T(take(-8.3,2,12));LiveMixer.Source[] both={t1,t2};
  double pk=peakDb(both,frames),mix=MonitorMix.mixLufs(both);float old=MonitorMix.backingTrim(both),trim=MonitorMix.playbackTrim(both,pk);
  double[] before=play(both,old,frames),after=play(both,trim,frames);
  System.out.println("MEASURE|quiet MIC-like mix: est "+f(mix)+" LUFS, peak "+f(pk)+" dBFS | old trim "+f(20*Math.log10(old))+" dB -> "+f(before[0])+" LUFS | new trim "+f(20*Math.log10(trim))+" dB -> "+f(after[0])+" LUFS, peak "+f(after[1])+" dBFS, limiter min "+f(after[2])+" dB");
  check(old==1f,"before: the quiet mix was never raised (Review under the export)");
  check(trim>1f&&Math.abs(20*Math.log10(trim)-Math.min(-14-mix,-2-pk))<0.01,"one gain lifts the whole mix to the nearer of -14 LUFS and the -2 dBFS peak");
  check(after[1]<=-2+0.05,"the mix peak stays at or below -2 dBFS (headroom kept)");
  check(after[2]>-0.01,"the limiter does not engage: the gain is transparent");
  check(Math.abs((after[0]-before[0])-20*Math.log10(trim))<0.05,"output loudness rises by exactly the gain (no processing beyond it)");
  // 2) balance between layers is unchanged: each take alone through the same trim keeps its level difference
  double[] a1=play(new LiveMixer.Source[]{t1},trim,frames),a2=play(new LiveMixer.Source[]{t2},trim,frames),b1=play(new LiveMixer.Source[]{t1},1,frames),b2=play(new LiveMixer.Source[]{t2},1,frames);
  check(Math.abs((a1[0]-a2[0])-(b1[0]-b2[0]))<0.01,"the level difference between layers is unchanged (no per-take normalization)");
  // 3) loud mixes keep the old lower-only trim
  T l1=new T(take(-1.0,3,12)),l2=new T(take(-1.5,4,12));LiveMixer.Source[] loud={l1,l2};
  check(MonitorMix.playbackTrim(loud,peakDb(loud,frames))==MonitorMix.backingTrim(loud),"a mix at or above -14 LUFS is trimmed exactly as before");
  // 4) no headroom: peaks already at -2 dBFS or above -> no boost
  T p1=new T(take(-1.0,5,12));LiveMixer.Source[] hot={p1};
  if(MonitorMix.backingTrim(hot)==1f)check(MonitorMix.playbackTrim(hot,peakDb(hot,frames))==1f,"no boost when the peak leaves no headroom");
  // 5) unknown peak -> old behaviour
  check(MonitorMix.playbackTrim(both,Double.NaN)==old,"without a measured peak the old trim is used");
  // 6) boost is capped
  T q=new T(take(-40,6,12));LiveMixer.Source[] faint={q};
  check(20*Math.log10(MonitorMix.playbackTrim(faint,peakDb(faint,frames)))<=MonitorMix.MAX_PLAYBACK_BOOST_DB+1e-4,"the boost is capped at "+MonitorMix.MAX_PLAYBACK_BOOST_DB+" dB");
  // 8) audio3: the fast Dry scan is exactly the LiveMixer render (gains, manual and Smart pans, offsets, muted takes)
  {T c1=new T(take(-6,11,12)),c2=new T(take(-3,12,9)),c3=new T(take(-9,13,10)),c4=new T(take(-1,14,12));c2.g=0.7f;c2.pan=-0.6f;c2.off=1250;c3.smartOn=true;c3.sPan=0.8f;c3.sDb=3f;c3.off=333;c4.mute=true;
   LiveMixer.Source[] s={c1,c2,c3,c4};long fr=0;for(T t:new T[]{c1,c2,c3})fr=Math.max(fr,t.d.length()+t.off*48L);
   LiveMixer m=new LiveMixer(s);float p=0;for(long f=0;f<fr;f++){m.render(f,"Dry",0.5f);p=Math.max(p,Math.max(Math.abs(m.left),Math.abs(m.right)));}double full=20*Math.log10(Math.max(1,p)/32768.0);
   long s0=System.nanoTime();double fast=MonitorMix.mixPeakDb(s,"Dry",0.5f,90,()->false);long s1=System.nanoTime();
   System.out.println("MEASURE|Dry peak full render "+f(full)+" dBFS, fast "+f(fast)+" dBFS, fast scan "+f((s1-s0)/1e6)+" ms for "+fr+" frames x 3 layers");
   check(fast==full,"the fast Dry scan equals the LiveMixer render bit for bit");
   for(String pre:new String[]{"Room","Hall","Echo","Warm"}){LiveMixer e=new LiveMixer(s);e.bpm=90;float pq=0;for(long f=0;f<fr+48000*3;f++){e.render(f,pre,0.7f);pq=Math.max(pq,Math.max(Math.abs(e.left),Math.abs(e.right)));}check(MonitorMix.mixPeakDb(s,pre,0.7f,90,()->false)==20*Math.log10(Math.max(1,pq)/32768.0),"preset "+pre+" is measured through LiveMixer including the 3 s effect tail");}
   check(Double.isNaN(MonitorMix.mixPeakDb(s,"Dry",0.5f,90,()->true))&&Double.isNaN(MonitorMix.mixPeakDb(s,"Hall",0.5f,90,()->true)),"a scan stopped by a capture returns NaN (not cached)");
   check(Double.isNaN(MonitorMix.mixPeakDb(new LiveMixer.Source[]{c4},"Dry",0,90,()->false)),"only muted takes: no peak");}
  // 7) muted / history takes do not count
  T m=new T(take(-3,7,12));m.mute=true;LiveMixer.Source[] withMuted={t1,t2,m};
  check(MonitorMix.playbackTrim(withMuted,peakDb(withMuted,frames))==trim,"muted and history takes do not change the gain");
 }
}'''
with tempfile.TemporaryDirectory() as d:
    test=Path(d)/'PlaybackLevelTest.java';test.write_text(code)
    src=[str(root/'src/com/jammi/studio'/f) for f in ['LiveMixer.java','Loudness.java','MonitorMix.java','Pcm.java','PcmStream.java','SmartMix.java','StudioAudio.java','TruePeakLimiter.java']]
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
    subprocess.run(['java','-cp',d,'com.jammi.studio.PlaybackLevelTest'],check=True)
