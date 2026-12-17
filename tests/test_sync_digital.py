# sync1 D2 regression gate (from qa/sync/digital_timeline.py, the 2026-12-17 investigation harness).
# The playback loop's own expressions for the backing sample, the click origin, the click sample and the stage's beat counter are read
# from MainActivity and run against the app's LiveMixer, MonitorMix, ClickTrack and Mastering. Synthetic takes carry one-sample impulses at
# the exact beat frames; for every beat the test checks, in samples, the click onset and the backing impulse against where the beat must be
# heard, and the stage's beat counter 10 ms before and after. Review resume/seek (a play-from position that is not a whole beat) failed on
# 0.11.0-click1: the click kept counting from the warm-up while the takes started at startFrame (up to 657 ms off, 13 of 16 scenarios).
from pathlib import Path
import re,tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def one(pattern,why):
    m=re.findall(pattern,main)
    if len(m)!=1: raise SystemExit('FAIL: expected exactly one '+why+', found '+str(len(m)))
    return m[0]
loop=one(r'while\(playing&&pos<end\)\{.*?monitor\.mix\(','playback loop')
source=re.search(r'long frame=pos\+i,source=([^;]+);',loop).group(1)
origin=one(r'int liveTempo=tempo,liveMeter=meter;long clickOrigin=([^;]+);','click origin')
click=re.search(r'long clickFrame=([^;]+);',loop).group(1)
beat=one(r'void beatTick\(\)\{.*?int beat=\(int\)\((.*?)\);if\(beat!=lastVisualBeat\)','stage beat counter')
if 'transportStartFrame' in beat and 'transportStartFrame=startFrame;' not in main: raise SystemExit('FAIL: the stage beat reads transportStartFrame but startPlayback never sets it')
print('SOURCE|backing sample = '+source);print('SOURCE|click origin = '+origin);print('SOURCE|click sample = '+click);print('SOURCE|stage beat = '+beat)
for f,why in [
 ('final long startFrame=streamingMix?pendingStartMs*RATE/1000:0;pendingStartMs=0;','startFrame = play-from position (streamed mix only)'),
 ('pendingStartMs=Math.max(0,fromMs);holdMs=pendingStartMs;liveMix=true;liveLength=mixLength()+RATE*3;startPlayback(new short[0],metroOn,false,null);','Play all / Review: clicks = metronome on, prefix = warm-up = 0'),
 ('reviewPlayFrom(holdMs>=lengthMs-200?0:holdMs)','Review pause -> play resumes from the held position'),
 ('if(wasPlaying)reviewPlayFrom(b.getProgress());','Review seek while playing restarts from the seek position'),
 ('final long warmup=monitored?RATE/2:0,prefix=warmup+(metroOn&&metroCountIn?ClickTrack.beatFrame(beatsPerBar,bpm):0);','recording: prefix = warm-up + count-in bar'),
 ('if(recording&&monitored){liveMix=true;startPlayback(new short[0],metroOn,true,null,prefix,warmup);}','recording: monitor from position 0 with prefix and warm-up'),
]:
    if f not in main: raise SystemExit('FAIL: source changed, update the test: '+why)
code=r'''package com.jammi.studio;
import java.util.*;
public class DigitalTimeline {
 static final int R=48000;
 static final class T implements LiveMixer.Source{final short[] d;final double lufs;T(short[] d){this.d=d;lufs=SmartMix.loudness(Pcm.of(d));}public short[] pcm(){return d;}public float gain(){return 1;}public boolean muted(){return false;}public int offsetMs(){return 0;}public double loudnessLufs(){return lufs;}}
 /** Impulses at the exact beat frames of a take timeline (one sample each, plus quiet noise so loudness is defined). */
 static short[] impulses(int bpm,long frames,short v){short[] d=new short[(int)frames];Random r=new Random(bpm);for(int i=0;i<d.length;i++)d[i]=(short)Math.round(r.nextGaussian()*3);for(long k=0;ClickTrack.beatFrame(k,bpm)<frames;k++)d[(int)ClickTrack.beatFrame(k,bpm)]=v;return d;}
 /** The headphone stream exactly as the playback loop renders it (left channel), separately for click only and backing only. */
 static short[] render(LiveMixer.Source[] takes,boolean clicks,boolean backing,int bpm,int meter,long prefix,long warmup,long startFrame,long frames){
  LiveMixer live=new LiveMixer(takes);live.bpm=bpm;MonitorMix m=new MonitorMix();if(takes.length>0)m.backingTrim=MonitorMix.backingTrim(takes);m.backing=backing?1:0;m.click=1;m.master=1;
  short[] out=new short[(int)frames];long clickOrigin='''+origin+r''';
  for(int i=0;i<out.length;i++){long frame=i,source='''+source+r''';float l=0,r=0;if(source>=0&&takes.length>0){live.render(source,"Dry",0);l=live.left;r=live.right;}long clickFrame='''+click+r''';m.mix(l,r,clicks&&clickFrame>=0?ClickTrack.sample(clickFrame,bpm,meter,1f):0);out[i]=m.left();}
  return out;}
 /** Click onsets: ClickTrack is exactly 0 at age 0 and non-zero from age 1, after >= 2000 silent frames. */
 static List<Long> clickOnsets(short[] x){List<Long> o=new ArrayList<>();int quiet=0;for(int i=0;i<x.length;i++){if(x[i]!=0){if(quiet>=2000)o.add((long)i-1);quiet=0;}else quiet++;}return o;}
 /** Impulse positions: the largest sample within +-2000 frames of each expected position. */
 static long peak(short[] x,long around){long best=-1;int bv=-1;for(long i=Math.max(0,around-2000);i<Math.min(x.length,around+2000);i++)if(Math.abs(x[(int)i])>bv){bv=Math.abs(x[(int)i]);best=i;}return best;}
 static int worst=0;
 /** The stage's beat counter (MainActivity.beatTick), with the app's own expression. */
 static long visualBeat(long audible,long transportWarmup,long transportStartFrame,int bpm){final int RATE=R;return (int)('''+beat+r''');}static List<String> fails=new ArrayList<>();
 /** Output frame where the take-timeline beat k is heard: prefix + beatFrame(k) - startFrame. */
 static void scenario(String name,int bpm,int meter,long prefix,long warmup,long startFrame,int layers,long seconds){
  long frames=prefix+R*seconds;
  LiveMixer.Source[] takes=new LiveMixer.Source[layers];for(int k=0;k<layers;k++)takes[k]=new T(impulses(bpm,R*(seconds+30)+startFrame,(short)(9000+k)));
  short[] clickOut=render(takes,true,false,bpm,meter,prefix,warmup,startFrame,frames);
  short[] backOut=layers>0?render(takes,false,true,bpm,meter,prefix,warmup,startFrame,frames):null;
  List<Long> clicks=clickOnsets(clickOut);int visualBad=0;int maxClick=0,maxBack=0,maxCB=0,n=0;
  for(long k=0;;k++){long heardAt=prefix+ClickTrack.beatFrame(k,bpm)-startFrame;if(heardAt<prefix||heardAt<=MonitorMix.LATENCY+1)continue;/* the first look-ahead frames of a playback from 0 are never output (beat 0 cut) */if(heardAt>=frames-2000)break;
   long c=Long.MIN_VALUE;for(long v:clicks)if(Math.abs(v-heardAt)<Math.abs(c==Long.MIN_VALUE?Long.MAX_VALUE:c-heardAt))c=v;int ce=(int)(c-heardAt);
   maxClick=Math.max(maxClick,Math.abs(ce));
   if(backOut!=null){long b=peak(backOut,heardAt);int be=(int)(b-heardAt);maxBack=Math.max(maxBack,Math.abs(be));maxCB=Math.max(maxCB,(int)Math.abs(c-b));}
   long after=visualBeat(heardAt+480,warmup,startFrame,bpm),before=visualBeat(heardAt-480,warmup,startFrame,bpm);long want=(heardAt-warmup+startFrame)>=0?Math.round((heardAt-warmup+startFrame)*bpm/(R*60.0)):0;
   if(after!=want||before!=Math.max(0,want-1))visualBad++; /* the counter is clamped at 0 before the first beat */
   n++;}
  boolean ok=maxClick<=1&&maxBack<=1&&maxCB<=1&&visualBad==0;
  System.out.printf(Locale.US,"DIGITAL|%s|%s|%d BPM|beats %d|visual beat wrong %d|click err max %d smp (%.2f ms)|backing err max %s|click vs backing max %s%n",ok?"PASS":"FAIL",name,bpm,n,visualBad,maxClick,maxClick*1000.0/R,layers>0?maxBack+" smp":"-",layers>0?maxCB+" smp ("+String.format(Locale.US,"%.1f",maxCB*1000.0/R)+" ms)":"-");
  if(!ok)fails.add(name+" "+bpm);}
 /** Overdub, digital loopback: the recorded take is the heard stream itself (zero acoustic delay, trim = prefix). */
 static void overdub(int bpm,int meter,int layers){
  long warm=R/2,prefix=warm+ClickTrack.beatFrame(meter,bpm),sec=20;List<LiveMixer.Source> takes=new ArrayList<>();takes.add(new T(impulses(bpm,R*(sec+30),(short)9000)));
  int maxErr=0;
  for(int layer=2;layer<=layers;layer++){
   short[] heard=render(takes.toArray(new LiveMixer.Source[0]),true,false,bpm,meter,prefix,warm,0,prefix+R*sec);
   short[] take=Arrays.copyOfRange(heard,(int)TransportTiming.trimFrames(0,0,prefix),heard.length); // what a zero-latency microphone hears, trimmed like capture
   List<Long> on=clickOnsets(take);for(long v:on){long k=Math.round(v*bpm/(R*60.0));maxErr=Math.max(maxErr,(int)Math.abs(v-ClickTrack.beatFrame(k,bpm)));}
   takes.add(new T(take));}
  System.out.printf(Locale.US,"DIGITAL|%s|overdub %d layers (recorded click lands on the take timeline)|%d BPM|max err %d smp%n",maxErr<=1?"PASS":"FAIL",layers,bpm,maxErr);
  if(maxErr>1)fails.add("overdub "+bpm);}
 static void export(int bpm)throws Exception{
  long sec=20,frames=R*sec;LiveMixer.Source[] takes={new T(impulses(bpm,frames,(short)9000)),new T(impulses(bpm,frames,(short)9001))};
  Mastering.Renderer r=Mastering.mix(takes,frames,"Dry",0,bpm);PcmStream st=Mastering.render(r,Mastering.analyze(r,()->false));short[] out=new short[(int)frames];short[] b=new short[8192];int pos=0,n;while((n=st.read(b,4096))>0){for(int i=0;i<n&&pos+i<out.length;i++)out[pos+i]=b[i*2];pos+=n;}
  int maxErr=0,beats=0;for(long k=1;ClickTrack.beatFrame(k,bpm)<frames-4000;k++){long at=ClickTrack.beatFrame(k,bpm);maxErr=Math.max(maxErr,(int)Math.abs(peak(out,at)-at));beats++;}
  System.out.printf(Locale.US,"DIGITAL|%s|export (Mastering, 2 takes)|%d BPM|beats %d|max err %d smp%n",maxErr<=1?"PASS":"FAIL",bpm,beats,maxErr);
  if(maxErr>1)fails.add("export "+bpm);}
 public static void main(String[] a)throws Exception{
  for(int bpm:new int[]{77,90,120,137}){
   long warm=R/2,countIn=ClickTrack.beatFrame(4,bpm);
   scenario("play all from zero (Play / Review start)",bpm,4,0,0,0,2,30);
   scenario("recording, count-in on (monitor of take 2)",bpm,4,warm+countIn,warm,0,1,30);
   scenario("recording, count-in off",bpm,4,warm,warm,0,1,30);
   scenario("recording, 3 layers of backing",bpm,4,warm+countIn,warm,0,3,30);
   for(long ms:new long[]{1000,7790,12345,30000}){long sf=ms*R/1000;scenario("Review resume/seek from "+ms+" ms",bpm,4,0,0,sf,2,20);}
   overdub(bpm,4,4);
   export(bpm);
  }
  System.out.println(fails.isEmpty()?"DIGITAL|SUMMARY|all scenarios sample-exact":"DIGITAL|SUMMARY|FAIL in "+fails.size()+": "+fails);
 }
}'''
with tempfile.TemporaryDirectory() as d:
    (Path(d)/'DigitalTimeline.java').write_text(code)
    src=[str(root/'src/com/jammi/studio'/f) for f in ['ClickTrack.java','TransportTiming.java','LiveMixer.java','MonitorMix.java','Mastering.java','Loudness.java','Pcm.java','PcmStream.java','SmartMix.java','StudioAudio.java','TruePeakLimiter.java']]
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(Path(d)/'DigitalTimeline.java')],check=True)
    out=subprocess.run(['java','-Xmx1g','-cp',d,'com.jammi.studio.DigitalTimeline'],check=True,capture_output=True,text=True).stdout
print(out,end='')
lines=[l for l in out.splitlines() if l.startswith('DIGITAL|') and '|SUMMARY|' not in l]
bad=[l for l in lines if not l.startswith('DIGITAL|PASS|')]
if len(lines)!=4*10 or bad: raise SystemExit('FAIL: %d of %d digital scenarios not sample-exact'%(len(bad),len(lines)))
print('sync digital timeline: %d scenarios sample-exact (click, backing, stage beat)'%len(lines))
