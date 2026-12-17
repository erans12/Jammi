# Sprint P0, musical alignment: metronome, takes, overdubs and export on one sample timeline.
# A JVM simulation with the app's own timing classes (ClockEstimate, LatencyProbe, TransportTiming, ClickTrack,
# LiveMixer, MonitorMix, Mastering) and the playback loop's formulas (source-guarded below). A simulated performer
# plays a sharp transient on every onset they hear in the headphone stream; the device maps output frame F to input
# frame F + (outputZero-inputZero)*R + X, where X is the delay Android does not report (earbud buffer, converters).
# Measured: where every recorded transient lands on the session timeline relative to the click grid and earlier takes.
#
# Owner's phone (design8b, Redmi Buds 6 Play): two Headphone sync measurements 23 s apart gave -5.9 ms and +77.7 ms.
# The simulation shows the consequence: a calibration measured in an earlier Bluetooth stream shifts every overdub by
# exactly the change of X (83.6 ms here), and a calibration from the same stream aligns to well under 1 ms. The app
# therefore keeps one Bluetooth stream running while on screen (OutputKeepAlive) and, since sync fix D1 (2026-12-17),
# never applies a measurement from an earlier stream: SyncTrust refuses it, the take keeps the timestamps-only trim and is
# marked "unverified" (the simulation below asks SyncTrust, the app's own decision class).
from pathlib import Path
import re,tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
keep=(root/'src/com/jammi/studio/OutputKeepAlive.java').read_text()
def guard(ok,why):
    if not ok: raise AssertionError(why)
    print('PASS: '+why)
# The simulation below repeats these exact formulas; if the app changes them the simulation must change too.
for f,why in [
 ('long frame=pos+i,source=frame-prefix+MonitorMix.LATENCY+startFrame;','playback loop: backing sample = output frame - prefix (+ limiter look-ahead)'),
 ('long clickOrigin=TransportTiming.clickOrigin(warmup,startFrame);','playback loop: the click grid starts after the warm-up (minus the play-from position, D2)'),
 ('long clickFrame=frame+MonitorMix.LATENCY-clickOrigin;','playback loop: click sample = output frame - warm-up (+ look-ahead)'),
 ('final long warmup=monitored?RATE/2:0,prefix=warmup+(metroOn&&metroCountIn?ClickTrack.beatFrame(beatsPerBar,bpm):0);','capture: prefix = warm-up + one count-in bar'),
 ('trim=Math.max(0,TransportTiming.trimFrames(inputZero,outputZero,prefix)+correction);','capture: trim = (outputZero-inputZero)*R + prefix + correction'),
 ('completed=Pcm.map(journal.pcm,trim);','capture: the take starts at the trim (original PCM untouched)'),
 ('long predicted=Math.round((estimate.outputZero()-estimate.inputZero())*RATE/1e9);correction=LatencyProbe.measure(recorded,predicted);','calibration: correction = acoustic delay beyond the timestamps'),
 ('sync=syncDecision(heard,key);','capture: SyncTrust decides at take start (D1)'),
 ('if(sync.apply)correction=getPreferences(0).getInt(key,0);','capture: a correction is applied only when SyncTrust allows it (same Bluetooth stream, or wired/phone)'),
 ('return SyncTrust.decide(OutputKeepAlive.needed(d),verifiedCalibrations.contains(k),calibrationWarm(d,k));','decision inputs: Bluetooth output, measured in this app session, measured in the stream that is still playing'),
]:
    guard(f in main,why)
# Bluetooth stream continuity (OutputKeepAlive) wiring.
guard('keepAlive.stop("Jammi left the screen");super.onPause();' in main,'keep-alive: released when Jammi leaves the screen')
guard('foreground=true;keepOutputWarm("resume");' in main,'keep-alive: started when Jammi returns')
guard('keepOutputWarm("devices added");' in main and 'keepOutputWarm("devices removed");' in main,'keep-alive: follows Bluetooth connects and disconnects')
guard('keepOutputWarm("headphones chosen");' in main and 'keepOutputWarm("microphone changed");' in main,'keep-alive: follows the chosen headphones and microphone')
guard('if(!foreground||headsetMic){keepAlive.stop(' in main,'keep-alive: never runs with the headset (call) microphone')
guard('calibrationEpochs.put(measuredRoute,measuredEpoch);' in main and 'keepAlive.holds(device,streamEpoch)?streamEpoch:-1' in main,'calibration: records the Bluetooth stream it was measured in (only if the stream lasted the whole measurement)')
guard('calibrationState=calibrationState(heard,key);' in main and '"calibration",calibrationState,"trimMs"' in main and '"calibration",calibrationState,"syncState",sync==null?null:sync.state,"syncApplied"' in main and 'Diag.log("capture","sync-decision","state",sync.state,"applied",sync.apply,"stale",sync.stale' in main,'capture: logs the calibration state and the sync decision of every take')
guard(':!timed?"Saved · check timing":syncSaved!=null?syncSaved:"Saved · ready for another layer");' in main and 'sync.saved();' in main,'take saved: says when the timing is unverified (D1)')
guard('t.timing=timing;' in main and 'final String timing=!monitored?"unmonitored":sync==null?"":streamChanged?"unverified":sync.timing();' in main,'take: records its timing state (D1)')
guard('Measure again for exact timing.",14,TALLY)' in main,'Headphone sync sheet: flags a stale Bluetooth measurement')
guard('"offsetDriftMs",offsetLastMs-timingClock.offsetMs()' in main and 'Diag.log("capture","clock-moved"' in main,'capture: logs whether the reported output-input offset moved during the take')
guard('return running && d != null && d.getId() == deviceId && calibrationEpoch == epoch && epoch > 0;' in keep,'keep-alive: a measurement is current only in the same running stream to the same device')
guard('setUsage(AudioAttributes.USAGE_MEDIA)' in keep and 'short[] silence = new short[' in keep and 'requestAudioFocus' not in keep,'keep-alive: silent media stream, never takes audio focus')
guard(re.search(r'synchronized void ensureNow', keep) and 'worker.execute(() -> ensureNow(out, why))' in keep,'keep-alive: starts and stops off the main thread')

code=r'''package com.jammi.studio;
import java.util.*;
public class AlignTest {
 static final int R=48000;
 static final Random rnd=new Random(77);
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 static final class T implements LiveMixer.Source{final short[] d;final double lufs;T(short[] d){this.d=d;lufs=SmartMix.loudness(Pcm.of(d));}public short[] pcm(){return d;}public float gain(){return 1;}public boolean muted(){return false;}public int offsetMs(){return 0;}public double loudnessLufs(){return lufs;}}
 static long jitter(){return (long)((rnd.nextDouble()-.5)*1e6);} // +-0.5 ms per timestamp
 /** Timestamp pairs as the capture/calibration loops read them, median-filtered by the app's ClockEstimate. */
 static ClockEstimate clock(long inZ,long outZ){ClockEstimate e=new ClockEstimate();long inF=0,outF=0;for(int k=0;k<60&&e.count<32;k++){inF+=1024+rnd.nextInt(1024);outF+=1024+rnd.nextInt(1024);e.add(inF,inZ+Math.round(inF*1e9/R)+jitter(),outF,outZ+Math.round(outF*1e9/R)+jitter());}return e;}
 static short noise(){return (short)(rnd.nextGaussian()*20);}
 /** Headphone sync: the app's test signal through a device whose unreported delay is x frames. */
 static int calibrate(double x){long inZ=1_000_000_000L+rnd.nextInt(1_000_000_000),outZ=inZ+150_000_000L+rnd.nextInt(600_000_000);ClockEstimate e=clock(inZ,outZ);check(e.ready(),"calibration clock ready");long predicted=Math.round((e.outputZero()-e.inputZero())*R/1e9);short[] sig=LatencyProbe.signal();short[] rec=new short[R*6];double at=(outZ-inZ)*R/1e9+x;double lp=0;for(int i=0;i<rec.length;i++){long f=(long)Math.floor(i-at);double v=f>=0&&f<sig.length?sig[(int)f]*.3:0;lp+=.6*(v-lp);rec[i]=(short)Math.round(lp+noise());}return LatencyProbe.measure(rec,predicted);}
 /** The headphone stream exactly as MainActivity's playback loop renders it (left channel). */
 static short[] heard(LiveMixer.Source[] takes,boolean clicks,int bpm,int meter,long prefix,long warmup,long frames){LiveMixer live=new LiveMixer(takes);live.bpm=bpm;MonitorMix monitor=new MonitorMix();if(takes.length>0)monitor.backingTrim=MonitorMix.backingTrim(takes);short[] out=new short[(int)(prefix+frames)];long startFrame=0,clickOrigin=TransportTiming.clickOrigin(warmup,startFrame);for(int i=0;i<out.length;i++){long frame=i,source=frame-prefix+MonitorMix.LATENCY+startFrame;float l=0,r=0;if(source>=0&&takes.length>0){live.render(source,"Dry",0);l=live.left;r=live.right;}long clickFrame=frame+MonitorMix.LATENCY-clickOrigin;monitor.mix(l,r,clicks&&clickFrame>=0?ClickTrack.sample(clickFrame,bpm,meter,1f):0);out[i]=monitor.left();}return out;}
 static List<Long> onsets(short[] x,int threshold){List<Long> o=new ArrayList<>();int quiet=2400;int run=quiet;for(int i=0;i<x.length;i++){if(Math.abs(x[i])>=threshold){if(run>=quiet)o.add((long)i);run=0;}else run++;}return o;}
 static final class Take{short[] pcm;int trim;List<Long> heardOnsets;long prefix;}
 /** The performer plays a pluck (sharp attack) on every onset heard; the app trims the capture like MainActivity. */
 static Take record(short[] heard,long prefix,double x,int correction){Take t=new Take();t.prefix=prefix;long inZ=2_000_000_000L+rnd.nextInt(1_000_000_000),outZ=inZ+100_000_000L+rnd.nextInt(700_000_000);ClockEstimate e=clock(inZ,outZ);check(e.ready(),"capture clock ready");t.trim=Math.max(0,TransportTiming.trimFrames(e.inputZero(),e.outputZero(),prefix)+correction);double at=(outZ-inZ)*R/1e9+x;t.heardOnsets=onsets(heard,600);double[] rec=new double[(int)(heard.length+at+R)];for(long f:t.heardOnsets){int i0=(int)Math.ceil(f+at);for(int a=0;a<4800&&i0+a<rec.length;a++)rec[i0+a]+=12000*Math.exp(-a/600.0)*Math.cos(2*Math.PI*196*a/R);}short[] full=new short[rec.length];for(int i=0;i<rec.length;i++)full[i]=(short)Math.max(-32768,Math.min(32767,Math.round(rec[i]+noise())));t.pcm=Arrays.copyOfRange(full,Math.min(t.trim,full.length),full.length);return t;}
 /** Largest distance (frames) from each onset in a to the nearest in b. */
 static long worst(List<Long> a,List<Long> b,long[] sum){long w=0,s=0;int n=0;for(long v:a){long best=Long.MAX_VALUE;for(long u:b)if(Math.abs(v-u)<Math.abs(best))best=v-u;if(Math.abs(best)>Math.abs(w))w=best;s+=best;n++;}if(sum!=null){sum[0]=s;sum[1]=n;}return w;}
 static List<Long> session(List<Long> heard,long prefix){List<Long> o=new ArrayList<>();for(long f:heard)if(f-prefix>=0)o.add(f-prefix);return o;}
 static List<Long> grid(int bpm,long frames){List<Long> o=new ArrayList<>();for(long k=0;ClickTrack.beatFrame(k,bpm)<frames;k++)o.add(ClickTrack.beatFrame(k,bpm));return o;}
 static double ms(long frames){return frames*1000.0/R;}
 static List<Long> within(List<Long> a,long limit){List<Long> o=new ArrayList<>();for(long v:a)if(v<limit)o.add(v);return o;}
 static List<Long> exportOnsets(LiveMixer.Source[] takes,long frames,int bpm)throws Exception{Mastering.Renderer r=Mastering.mix(takes,frames,"Dry",0,bpm);PcmStream st=Mastering.render(r,Mastering.analyze(r,()->false));short[] out=new short[(int)frames];short[] b=new short[8192];int pos=0,n;while((n=st.read(b,4096))>0){for(int i=0;i<n&&pos+i<out.length;i++)out[pos+i]=b[i*2];pos+=n;}return onsets(out,600);}
 /** One session: take 1 on the click, take 2 over take 1 + click, take 3 over both without click and count-in. */
 /** restarted: the Bluetooth stream restarted between take 1 and take 2 (the measurement of take 1 is from the old stream). */
 static void session(String name,int bpm,int meter,int[] seconds,double xCal,double[] xTake,boolean restarted,boolean recalibrate,double expectShiftMs)throws Exception{
  int correction=calibrate(xCal);
  System.out.printf(Locale.US,"MEASURE|%s|calibration: unreported delay %.2f ms, measured %.2f ms%n",name,ms(Math.round(xCal)),ms(correction));
  check(Math.abs(correction-xCal)<24,name+": Headphone sync measures the unreported delay within 0.5 ms (timestamps jitter +-0.5 ms, probe step 6 frames)");
  long warmup=R/2,countIn=ClickTrack.beatFrame(meter,bpm);
  // take 1: metronome only, count-in on
  long len1=(long)R*seconds[0],p1=warmup+countIn;short[] h1=heard(new LiveMixer.Source[0],true,bpm,meter,p1,warmup,len1);
  Take t1=record(h1,p1,xTake[0],correction);List<Long> clickHeard=session(t1.heardOnsets,p1);
  long gridErr=worst(clickHeard,grid(bpm,len1),null);
  List<Long> s1=onsets(t1.pcm,1500);long[] sum=new long[2];long e1=worst(s1,clickHeard,sum);
  System.out.printf(Locale.US,"MEASURE|%s|take 1 (%d BPM, %d s, %d onsets): click vs musical grid %.3f ms, take vs heard click worst %.3f ms mean %.3f ms%n",name,bpm,seconds[0],s1.size(),ms(gridErr),ms(e1),ms(sum[0])/Math.max(1,sum[1]));
  check(Math.abs(gridErr)<=10,name+": the heard click sits on the session's beat grid (<= 0.21 ms, onset detection only)");
  check(s1.size()>=clickHeard.size()-1&&s1.size()>=2,name+": take 1 kept every played beat after the count-in");
  check(Math.abs(e1)<48,name+": take 1 lands on the click within 1 ms");
  // take 2: over take 1 and the click
  T a=new T(t1.pcm);long len2=(long)R*seconds[1];short[] h2=heard(new LiveMixer.Source[]{a},true,bpm,meter,p1,warmup,len2);
  int c2fresh=recalibrate?calibrate(xTake[1]):correction;SyncTrust.Decision d2=SyncTrust.decide(true,true,!restarted||recalibrate);int c2=d2.apply?c2fresh:0;
  if(restarted&&!recalibrate)check(d2.state==SyncTrust.State.REQUIRED&&!d2.apply&&d2.stale&&d2.timing().equals("unverified")&&d2.notice().startsWith("Quick calibration required")&&d2.saved().contains("timing unverified"),name+": a measurement from an earlier Bluetooth stream is refused: not applied, never 'Ready', take marked unverified");
  else check(d2.state==SyncTrust.State.READY&&d2.apply&&d2.notice()==null&&d2.timing().equals("verified"),name+": a measurement from the current stream is applied");
  Take t2=record(h2,p1,xTake[1],c2);long w2=Math.min(len1,len2)-R/4;List<Long> s2=within(onsets(t2.pcm,1500),w2);
  List<Long> s1in2=within(s1,w2);
  long e2=worst(s2,s1in2,sum);double mean2=ms(sum[0])/Math.max(1,sum[1]);
  System.out.printf(Locale.US,"MEASURE|%s|take 2 (%d s, unreported %.2f ms, correction %.2f ms): vs take 1 worst %.3f ms mean %.3f ms%n",name,seconds[1],ms(Math.round(xTake[1])),ms(c2),ms(e2),mean2);
  if(expectShiftMs!=0){check(Math.abs(mean2-expectShiftMs)<1,name+": the unverified take lands where the timestamps alone put it: shifted by the new stream's unreported delay ("+String.format(Locale.US,"%.1f",expectShiftMs)+" ms), not by the stale value ("+String.format(Locale.US,"%.1f",ms(Math.round(xTake[1]-xCal)))+" ms before D1)");return;}
  check(Math.abs(e2)<48&&s2.size()==s1in2.size(),name+": take 2 lands on take 1 within 1 ms (every beat, none extra)");
  // take 3: over takes 1+2, metronome off, no count-in (prefix = warm-up only)
  T b=new T(t2.pcm);long len3=(long)R*seconds[2];long p3=warmup;short[] h3=heard(new LiveMixer.Source[]{a,b},false,bpm,meter,p3,warmup,len3);
  Take t3=record(h3,p3,xTake[2],c2);long w3=Math.min(len1,Math.min(len2,len3))-R/4;List<Long> s3=within(onsets(t3.pcm,1500),w3);List<Long> ref=within(s1,w3);
  long e3=worst(s3,ref,sum);
  System.out.printf(Locale.US,"MEASURE|%s|take 3 (%d s, no click, no count-in): vs take 1 worst %.3f ms mean %.3f ms%n",name,seconds[2],ms(e3),ms(sum[0])/Math.max(1,sum[1]));
  check(Math.abs(e3)<48&&s3.size()==ref.size(),name+": take 3 (backing only) lands on take 1 within 1 ms (every beat, none extra)");
  // export: the mastered mix keeps every take where the session put it (limiter look-ahead compensated)
  long len=Math.min(len1,Math.min(len2,len3));List<Long> ex=within(exportOnsets(new LiveMixer.Source[]{a,b,new T(t3.pcm)},len,bpm),len-R/4);List<Long> ref1=within(s1,len-R/4);
  long ee=worst(ex,ref1,null);
  System.out.printf(Locale.US,"MEASURE|%s|export (3 takes): onsets vs take 1 worst %.3f ms%n",name,ms(ee));
  check(Math.abs(ee)<48&&ex.size()==ref1.size(),name+": the export puts the aligned takes on the same frames");
 }
 public static void main(String[] args)throws Exception{
  double wired=3*48;            // phone/wired output: small, stable unreported delay
  double bt=-5.9*48,bt2=77.7*48; // the owner's two Bluetooth measurements
  for(int bpm:new int[]{60,77,120,180})session("wired "+bpm,bpm,4,new int[]{12,10,8},wired,new double[]{wired,wired,wired},false,false,0);
  session("bluetooth same stream 77 long",77,4,new int[]{95,60,120},bt,new double[]{bt,bt,bt},false,false,0);
  session("bluetooth same stream 77 3/4",77,3,new int[]{14,20,9},bt,new double[]{bt,bt,bt},false,false,0);
  session("bluetooth stream restarted, stale sync",77,4,new int[]{12,12,12},bt,new double[]{bt,bt2,bt2},true,false,ms(Math.round(bt2)));
  session("bluetooth stream restarted, measured again",77,4,new int[]{12,12,12},bt,new double[]{bt,bt2,bt2},true,true,0);
  // D1, measured STALE takes (investigation section 3): the stale value is refused whatever its size; the decision does not depend on it.
  for(double[] st:new double[][]{{33.00,-11.81},{-11.81,-8.54},{-8.54,17.94},{17.94,-10.79}}){SyncTrust.Decision d=SyncTrust.decide(true,true,false);check(!d.apply&&d.state==SyncTrust.State.REQUIRED,String.format(Locale.US,"stale %+.2f ms measurement in a stream whose delay is now %+.2f ms: refused",st[0],st[1]));}
  check(SyncTrust.decide(false,true,true).state==SyncTrust.State.READY&&SyncTrust.decide(false,false,true).state==SyncTrust.State.NOT_MEASURED&&!SyncTrust.decide(false,false,true).apply&&SyncTrust.decide(false,false,true).notice()==null,"wired/phone outputs: unchanged (a measurement is kept; none = timestamps only, no new warning)");
  check(SyncTrust.decide(true,false,false).state==SyncTrust.State.REQUIRED&&!SyncTrust.decide(true,false,false).stale&&SyncTrust.decide(true,false,false).notice().equals("Quick calibration required · tap Sync before recording"),"Bluetooth never measured: Quick calibration required, take unverified");
 }
}'''
with tempfile.TemporaryDirectory() as d:
    test=Path(d)/'AlignTest.java';test.write_text(code)
    src=[str(root/'src/com/jammi/studio'/f) for f in ['ClickTrack.java','ClockEstimate.java','LatencyProbe.java','SyncTrust.java','TransportTiming.java','LiveMixer.java','MonitorMix.java','Mastering.java','Loudness.java','Pcm.java','PcmStream.java','SmartMix.java','StudioAudio.java','TruePeakLimiter.java']]
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
    subprocess.run(['java','-Xmx1g','-cp',d,'com.jammi.studio.AlignTest'],check=True)
