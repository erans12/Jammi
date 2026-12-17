# Sync fix D2 (docs/SYNC_INVESTIGATION_2026-12-17.md, section 2): the digital timeline at the PCM level, as a build gate.
# Replaces the investigation harness qa/sync/digital_timeline.py (which now runs this file).
#
# Synthetic takes carry one-sample impulses at the exact beat frames (ClickTrack.beatFrame). The headphone stream is
# rendered with the playback loop's formulas and the app's LiveMixer, MonitorMix and ClickTrack; the export with
# Mastering. Two expressions are not copied by hand: the click origin of the playback loop and the beat index of the
# visual beat (beatTick) are read out of MainActivity.java and compiled into the simulation as they are, so this test
# measures what the app source does today. The remaining loop formulas are guarded by exact text below.
#
# For every beat, in samples (limit: 1 sample, the rounding of ClickTrack.beatFrame):
#   click error      = click onset in the output - where the session beat is heard
#   backing error    = impulse in the output     - where the session beat is heard
#   click vs backing = what a listener hears between the metronome and a take that is exactly on the grid
# and per click: the accent (1760 Hz) falls on the session's bar starts, and the visual beat changes on the click.
# Beats whose click would be rendered before output frame 0 (heard within the limiter look-ahead, e.g. beat 0 of a
# playback from zero) are never output and are skipped, as in the harness.
#
# Must fail on e665e28 (Review resume/seek: click shifted by startFrame mod beat, up to 657 ms) and pass after the fix.
from pathlib import Path
import re,tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def guard(ok,why):
    if not ok: raise AssertionError('SOURCE CHANGED, update the simulation: '+why)
    print('PASS: guard: '+why)
for f,why in [
 ('long frame=pos+i,source=frame-prefix+MonitorMix.LATENCY+startFrame;','playback loop: backing sample = frame - prefix + look-ahead + startFrame'),
 ('long clickFrame=frame+MonitorMix.LATENCY-clickOrigin;','playback loop: click sample = frame + look-ahead - click origin'),
 ('monitor.mix(l,r,clicks&&clickFrame>=0?ClickTrack.sample(clickFrame,liveTempo,liveMeter,1f):0);','playback loop: the click is ClickTrack at the click sample'),
 ('final long startFrame=streamingMix?pendingStartMs*RATE/1000:0;','startFrame = play-from position (streamed mix only)'),
 ('playFromMs=startFrame*1000/RATE;','the stage clock adds the play-from position'),
 ('startPlayback(data,clicks,extend,done,0,0);','Play all / Review: prefix = warm-up = 0'),
 ('pendingStartMs=Math.max(0,fromMs);holdMs=pendingStartMs;liveMix=true;liveLength=mixLength()+RATE*3;startPlayback(new short[0],metroOn,false,null);','Play all / Review: streamed mix from fromMs, clicks = metronome on'),
 ('long raw=(frame-transportPrefix)*1000/RATE+playFromMs;','stage clock: session ms = (audible frame - prefix) + play-from position'),
 ('holdMs=ms;return ms;','stage clock: the held position follows the clock while playing'),
 ('stopOutput();Diag.log("composition","review-pause","ms",holdMs);}else reviewPlayFrom(holdMs>=lengthMs-200?0:holdMs);','Review Pause keeps holdMs, Play resumes from it'),
 ('if(wasPlaying)reviewPlayFrom(b.getProgress());','Review seek while playing restarts from the seek position'),
 ('final long warmup=monitored?RATE/2:0,prefix=warmup+(metroOn&&metroCountIn?ClickTrack.beatFrame(beatsPerBar,bpm):0);','recording: prefix = warm-up + count-in bar'),
 ('if(recording&&monitored){liveMix=true;startPlayback(new short[0],metroOn,true,null,prefix,warmup);}','recording: monitor from position 0 with prefix and warm-up'),
 ('transportPrefix=prefix;transportWarmup=warmup;','beatTick: knows the prefix and warm-up of the playback'),
]:
    guard(f in main,why)
m=re.search(r'long clickOrigin=([^;]+);long renderMaxNs',main)
guard(m is not None,'playback loop: click origin found')
click_origin=m.group(1)
m=re.search(r'int beat=\(int\)\((.+?)\*bpm/\(RATE\*60L\)\);if\(beat!=lastVisualBeat\)',main)
guard(m is not None,'beatTick: visual beat index found')
visual=m.group(1)
if 'transportStart' in visual:
    guard(re.search(r'final long startFrame=streamingMix\?pendingStartMs\*RATE/1000:0;[^\n]*?transportStart=startFrame;',main) is not None,'beatTick: transportStart is the playback\'s startFrame')
print('APP|click origin = '+click_origin)
print('APP|visual beat  = ('+visual+')*bpm/(RATE*60L)')
code=r'''package com.jammi.studio;
import java.util.*;
public class SyncDigital {
 static final int R=48000,RATE=48000;
 static final class T implements LiveMixer.Source{final short[] d;final double lufs;T(short[] d){this.d=d;lufs=SmartMix.loudness(Pcm.of(d));}public short[] pcm(){return d;}public float gain(){return 1;}public boolean muted(){return false;}public int offsetMs(){return 0;}public double loudnessLufs(){return lufs;}}
 /** MainActivity playback loop: output frame at which click phase 0 is heard (expression taken from the app source). */
 static long clickOrigin(long prefix,long warmup,long startFrame){return %CLICK_ORIGIN%;}
 /** MainActivity.beatTick: beat index shown at the audible output frame (expression taken from the app source). */
 static int visualBeat(long audible,long transportPrefix,long transportWarmup,long transportStart,int bpm){return (int)((%VISUAL%)*bpm/(RATE*60L));}
 /** Impulses at the exact beat frames of a take timeline (one sample each, plus quiet noise so loudness is defined). */
 static short[] impulses(int bpm,long frames,short v){short[] d=new short[(int)frames];Random r=new Random(bpm);for(int i=0;i<d.length;i++)d[i]=(short)Math.round(r.nextGaussian()*3);for(long k=0;ClickTrack.beatFrame(k,bpm)<frames;k++)d[(int)ClickTrack.beatFrame(k,bpm)]=v;return d;}
 /** The headphone stream exactly as the playback loop renders it (left channel), separately for click only and backing only. */
 static short[] render(LiveMixer.Source[] takes,boolean clicks,boolean backing,int bpm,int meter,long prefix,long warmup,long startFrame,long frames){
  LiveMixer live=new LiveMixer(takes);live.bpm=bpm;MonitorMix m=new MonitorMix();if(takes.length>0)m.backingTrim=MonitorMix.backingTrim(takes);m.backing=backing?1:0;m.click=1;m.master=1;
  short[] out=new short[(int)frames];long clickOrigin=clickOrigin(prefix,warmup,startFrame);
  for(int i=0;i<out.length;i++){long frame=i,source=frame-prefix+MonitorMix.LATENCY+startFrame;float l=0,r=0;if(source>=0&&takes.length>0){live.render(source,"Dry",0);l=live.left;r=live.right;}long clickFrame=frame+MonitorMix.LATENCY-clickOrigin;m.mix(l,r,clicks&&clickFrame>=0?ClickTrack.sample(clickFrame,bpm,meter,1f):0);out[i]=m.left();}
  return out;}
 static final long NONE=Long.MIN_VALUE;
 /** Onset of the click expected at h: the frame before the first non-zero sample in [h-gap, h+2000]. The gap stays clear of
  *  the previous click's 960-frame tail, so a click that is on time is the first sound in the window. NONE: no click. */
 static long clickAt(short[] x,long h,int bpm){long beat=ClickTrack.beatFrame(1,bpm);long from=Math.max(0,h-Math.min(2000,beat-960-2)),to=Math.min(x.length-1,h+2000);for(long i=from;i<=to;i++)if(x[(int)i]!=0)return i-1;return NONE;}
 /** All click onsets (after >= 2000 silent frames), to report how far a click is from where it belongs. */
 static List<Long> onsets(short[] x){List<Long> o=new ArrayList<>();int quiet=0;for(int i=0;i<x.length;i++){if(x[i]!=0){if(quiet>=2000)o.add((long)i-1);quiet=0;}else quiet++;}return o;}
 static long nearest(List<Long> o,long h){long best=h+Integer.MAX_VALUE;for(long v:o)if(Math.abs(v-h)<Math.abs(best-h))best=v;return best;}
 static double goertzel(short[] x,long from,int n,double hz){double c=2*Math.cos(2*Math.PI*hz/R),s1=0,s2=0;for(int i=0;i<n&&from+i<x.length;i++){double s0=x[(int)(from+i)]+c*s1-s2;s2=s1;s1=s0;}return s1*s1+s2*s2-c*s1*s2;}
 /** ClickTrack accents the first beat of a bar at 1760 Hz, the others at 1100 Hz. */
 static boolean accented(short[] x,long onset){return goertzel(x,onset+1,900,1760)>goertzel(x,onset+1,900,1100);}
 /** Impulse positions: the largest sample within +-2000 frames of each expected position. */
 static long peak(short[] x,long around){long best=-1;int bv=-1;for(long i=Math.max(0,around-2000);i<Math.min(x.length,around+2000);i++)if(Math.abs(x[(int)i])>bv){bv=Math.abs(x[(int)i]);best=i;}return best;}
 static List<String> fails=new ArrayList<>();static int scenarios=0;
 /** Output frame where session beat k is heard: prefix + beat position - startFrame (count-in beats: k < 0, before position 0). */
 static void scenario(String name,int bpm,int meter,long prefix,long warmup,long startFrame,int layers,long seconds,boolean countIn){
  long frames=prefix+R*seconds;
  LiveMixer.Source[] takes=new LiveMixer.Source[layers];for(int k=0;k<layers;k++)takes[k]=new T(impulses(bpm,R*(seconds+30)+startFrame,(short)(9000+k)));
  short[] clickOut=render(takes,true,false,bpm,meter,prefix,warmup,startFrame,frames);
  short[] backOut=layers>0?render(takes,false,true,bpm,meter,prefix,warmup,startFrame,frames):null;
  long maxClick=0,maxBack=0,maxCB=0;int n=0,accentBad=0,visualBad=0,cut=0;String firstBad=null;List<Long> onsets=onsets(clickOut);
  for(long k=countIn?-meter:0;;k++){
   long session=k>=0?ClickTrack.beatFrame(k,bpm):-ClickTrack.beatFrame(-k,bpm);long heardAt=prefix+session-startFrame;
   if(heardAt<0)continue;                                     // before this playback's start position
   if(heardAt<=MonitorMix.LATENCY+1){cut++;continue;}           // rendered before output frame 0: the look-ahead cuts it (beat 0 of a play from zero)
   if(heardAt>=frames-2000)break;
   long c=clickAt(clickOut,heardAt,bpm);long ce=c==NONE?nearest(onsets,heardAt)-heardAt:c-heardAt;
   if(Math.abs(ce)>Math.abs(maxClick))maxClick=ce;
   if(c!=NONE){
    boolean bar=Math.floorMod(k,meter)==0;if(accented(clickOut,c)!=bar){accentBad++;if(firstBad==null)firstBad="beat "+k+" accent "+(bar?"missing":"on a weak beat");}
    int after=visualBeat(c+3,prefix,warmup,startFrame,bpm),before=visualBeat(c-3,prefix,warmup,startFrame,bpm);
    if(Math.floorMod(after,meter)!=Math.floorMod(k,meter)||(after!=0&&after-before!=1)){visualBad++;if(firstBad==null)firstBad="beat "+k+" visual beat "+before+"->"+after;}
   }
   if(backOut!=null&&k>=0){long b=peak(backOut,heardAt);if(Math.abs(b-heardAt)>Math.abs(maxBack))maxBack=b-heardAt;if(c!=NONE&&Math.abs(c-b)>Math.abs(maxCB))maxCB=c-b;}
   n++;}
  long expectBeats=seconds*bpm/60-3;
  boolean ok=Math.abs(maxClick)<=1&&Math.abs(maxBack)<=1&&Math.abs(maxCB)<=1&&accentBad==0&&visualBad==0&&n>=expectBeats;
  scenarios++;
  System.out.printf(Locale.US,"SYNC|%s|%s|%d BPM|start %d ms|beats %d (cut by look-ahead %d)|click err max %d smp (%.2f ms)|backing err max %s|click vs backing max %s|accent errors %d|visual beat errors %d%s%n",
   ok?"PASS":"FAIL",name,bpm,startFrame*1000/R,n,cut,maxClick,maxClick*1000.0/R,layers>0?maxBack+" smp":"-",layers>0?maxCB+" smp ("+String.format(Locale.US,"%.1f",maxCB*1000.0/R)+" ms)":"-",accentBad,visualBad,firstBad==null?"":"|first: "+firstBad);
  if(!ok)fails.add(name+" "+bpm);}
 /** Review: Play from 0, Pause at an audible frame (holdMs = the stage clock there), Play from holdMs; twice. */
 static void pauseResume(int bpm,int meter){
  long[] pauseAt={R*4L+4321,R*6L+777};long startMs=0;
  for(int seg=0;seg<3;seg++){
   long startFrame=startMs*RATE/1000;long playFromMs=startFrame*1000/RATE;   // startPlayback
   scenario("Review pause/resume, part "+(seg+1),bpm,meter,0,0,startFrame,2,10,false);
   if(seg<2){long frame=pauseAt[seg],transportPrefix=0;startMs=(frame-transportPrefix)*1000/RATE+playFromMs;}   // stageClockMs at Pause -> holdMs -> Play
  }}
 /** Overdub, digital loopback: the recorded take is the heard stream itself (zero acoustic delay, trim = prefix). */
 static void overdub(int bpm,int meter,int layers){
  long warm=R/2,prefix=warm+ClickTrack.beatFrame(meter,bpm),sec=20;List<LiveMixer.Source> takes=new ArrayList<>();takes.add(new T(impulses(bpm,R*(sec+30),(short)9000)));
  long maxErr=0;int checked=0;
  for(int layer=2;layer<=layers;layer++){
   short[] heard=render(takes.toArray(new LiveMixer.Source[0]),true,false,bpm,meter,prefix,warm,0,prefix+R*sec);
   short[] take=Arrays.copyOfRange(heard,(int)TransportTiming.trimFrames(0,0,prefix),heard.length); // what a zero-latency microphone hears, trimmed like capture
   for(long k=1;ClickTrack.beatFrame(k,bpm)<take.length-2000;k++){long at=ClickTrack.beatFrame(k,bpm),c=clickAt(take,at,bpm);long e=c==NONE?Integer.MAX_VALUE:c-at;if(Math.abs(e)>Math.abs(maxErr))maxErr=e;checked++;}
   takes.add(new T(take));}
  boolean ok=Math.abs(maxErr)<=1&&checked>0;scenarios++;
  System.out.printf(Locale.US,"SYNC|%s|overdub %d layers (recorded click lands on the take timeline)|%d BPM|clicks %d|max err %d smp%n",ok?"PASS":"FAIL",layers,bpm,checked,maxErr);
  if(!ok)fails.add("overdub "+bpm);}
 static void export(int bpm)throws Exception{
  long sec=20,frames=R*sec;LiveMixer.Source[] takes={new T(impulses(bpm,frames,(short)9000)),new T(impulses(bpm,frames,(short)9001))};
  Mastering.Renderer r=Mastering.mix(takes,frames,"Dry",0,bpm);PcmStream st=Mastering.render(r,Mastering.analyze(r,()->false));short[] out=new short[(int)frames];short[] b=new short[8192];int pos=0,n;while((n=st.read(b,4096))>0){for(int i=0;i<n&&pos+i<out.length;i++)out[pos+i]=b[i*2];pos+=n;}
  long maxErr=0;int beats=0;for(long k=1;ClickTrack.beatFrame(k,bpm)<frames-4000;k++){long at=ClickTrack.beatFrame(k,bpm),e=peak(out,at)-at;if(Math.abs(e)>Math.abs(maxErr))maxErr=e;beats++;}
  boolean ok=Math.abs(maxErr)<=1&&beats>0;scenarios++;
  System.out.printf(Locale.US,"SYNC|%s|export (Mastering, 2 takes)|%d BPM|beats %d|max err %d smp%n",ok?"PASS":"FAIL",bpm,beats,maxErr);
  if(!ok)fails.add("export "+bpm);}
 public static void main(String[] a)throws Exception{
  for(int bpm:new int[]{77,90,120,137}){
   long warm=R/2,countIn=ClickTrack.beatFrame(4,bpm);
   scenario("play all from zero (Play / Review start)",bpm,4,0,0,0,2,30,false);
   scenario("recording, count-in on (monitor of take 2)",bpm,4,warm+countIn,warm,0,1,30,true);
   scenario("recording, count-in off",bpm,4,warm,warm,0,1,30,false);
   scenario("recording, 3 layers of backing",bpm,4,warm+countIn,warm,0,3,30,true);
   for(long ms:new long[]{1000,7790,12345,30000})scenario("Review resume/seek from "+ms+" ms",bpm,4,0,0,ms*RATE/1000,2,20,false);
   pauseResume(bpm,4);
   overdub(bpm,4,4);
   export(bpm);
  }
  scenario("Review seek, 3/4",90,3,0,0,7790L*RATE/1000,2,20,false);
  scenario("recording, count-in on, 3/4",90,3,R/2+ClickTrack.beatFrame(3,90),R/2,0,1,20,true);
  System.out.println(fails.isEmpty()?"SYNC|SUMMARY|all "+scenarios+" scenarios sample-exact":"SYNC|SUMMARY|FAIL in "+fails.size()+" of "+scenarios+": "+fails);
  if(!fails.isEmpty())System.exit(1);
 }
}'''
code=code.replace('%CLICK_ORIGIN%',click_origin).replace('%VISUAL%',visual)
with tempfile.TemporaryDirectory() as d:
    (Path(d)/'SyncDigital.java').write_text(code)
    src=[str(root/'src/com/jammi/studio'/f) for f in ['ClickTrack.java','TransportTiming.java','LiveMixer.java','MonitorMix.java','Mastering.java','Loudness.java','Pcm.java','PcmStream.java','SmartMix.java','StudioAudio.java','TruePeakLimiter.java']]
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(Path(d)/'SyncDigital.java')],check=True)
    subprocess.run(['java','-Xmx1g','-cp',d,'com.jammi.studio.SyncDigital'],check=True)
print('PASS: digital timeline: metronome, takes, overdub and export are sample-exact (D2)')
