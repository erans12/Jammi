# sync1 (owner-approved steps 1-4 of docs/SYNC_INVESTIGATION_2026-12-17.md).
# D1: the earbuds' own delay belongs to one Bluetooth stream; a take must never be recorded silently with a calibration of another
#     stream (owner's Redmi Buds 6 Play: -5.9 / +77.7 ms in two streams 23 s apart).
# D3: inside one stream the delay keeps moving for about two minutes after the stream starts (up to 14 ms/min), so one probe is not
#     enough: two probes at least 20 s apart must agree within 1 ms.
# Step 2: a trusted calibration later in the same stream re-times the takes of that stream (trim + video lead only, originals kept).
# Step 3: Jammi's own save picker / share sheet must not end the stream.
# Gates: SyncState unit checks, a simulated Headphone sync on settling and unsettled streams, the re-timing equals a capture made
# with the right correction (audio and video), and source guards for the app wiring.
from pathlib import Path
import re,tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def guard(ok,why):
    if not ok: raise AssertionError(why)
    print('PASS: '+why)
code=r'''package com.jammi.studio;
import java.util.*;
public class SyncStateTest {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 /** Earbud delay (frames) at time t (ms) after the stream started: drifts at rate frames/ms until settleMs, then steady; +-noise. */
 static int delay(long t,double start,double ratePerMs,long settleMs,double noise,Random rnd){double d=start+ratePerMs*Math.min(t,settleMs);return (int)Math.round(d+(rnd.nextDouble()*2-1)*noise);}
 /** The app's probe loop (MainActivity.calibrate): probe, wait until 20 s after the newest probe, until settled or MAX_PROBES. */
 static Object[] headphoneSync(long startMs,double start,double ratePerMs,long settleMs,double noise,long seed){Random rnd=new Random(seed);List<SyncState.Probe> probes=new ArrayList<>();long now=startMs;
  for(int n=1;;n++){if(n>1)now+=SyncState.waitBeforeNextMs(probes,now);now+=7000;/* one probe: 7 s of recording */int c=delay(now,start,ratePerMs,settleMs,noise,rnd);probes.add(new SyncState.Probe(now,c));Integer s=SyncState.settled(probes);
   if(s!=null)return new Object[]{s,n,now};if(n>=SyncState.MAX_PROBES)return new Object[]{null,n,now};}}
 public static void main(String[] a){
  // settled(): needs two probes, 20 s apart, within 1 ms.
  List<SyncState.Probe> p=new ArrayList<>();check(SyncState.settled(p)==null,"no probe: not settled");
  p.add(new SyncState.Probe(0,1000));check(SyncState.settled(p)==null,"one probe is never trusted on Bluetooth");
  p.add(new SyncState.Probe(19_999,1000));check(SyncState.settled(p)==null,"two equal probes less than 20 s apart are not trusted");
  p.add(new SyncState.Probe(20_000,1048));check(SyncState.settled(p)==1048,"two probes 20 s apart within 1 ms (48 frames): the newest correction is trusted");
  p.clear();p.add(new SyncState.Probe(0,1000));p.add(new SyncState.Probe(20_000,1049));check(SyncState.settled(p)==null,"two probes 1.02 ms apart are not trusted");
  p.clear();p.add(new SyncState.Probe(0,1000));p.add(new SyncState.Probe(20_000,1300));p.add(new SyncState.Probe(40_000,1310));check(SyncState.settled(p)==1310,"the newest probe settles against any earlier one at least 20 s before it");
  check(SyncState.waitBeforeNextMs(new ArrayList<>(),5)==0,"first probe: no wait");
  check(SyncState.waitBeforeNextMs(p,45_000)==15_000&&SyncState.waitBeforeNextMs(p,90_000)==0,"next probe: 20 s after the newest one");
  // state() / reason(): the four states shown to the musician.
  check(SyncState.state(true,true,true,false,false).equals(SyncState.READY),"settled in this stream: Ready to record");
  check(SyncState.state(true,true,true,true,false).equals(SyncState.CHECKING),"a Headphone sync is running: Checking synchronization");
  check(SyncState.state(false,false,false,false,false).equals(SyncState.REQUIRED),"never measured: Quick calibration required");
  check(SyncState.state(true,false,false,false,false).equals(SyncState.REQUIRED),"measured in another stream (D1): Quick calibration required");
  check(SyncState.state(true,true,false,false,false).equals(SyncState.REQUIRED),"one probe only (not settled, D3): Quick calibration required");
  check(SyncState.state(true,true,false,false,true).equals(SyncState.UNSTABLE),"probes never agreed in this stream: Connection unstable");
  check(SyncState.state(true,false,false,false,true).equals(SyncState.REQUIRED),"an unstable result of an older stream does not stick");
  check(SyncState.reason(true,false,false,false).contains("Bluetooth restarted")&&SyncState.reason(false,false,false,false).contains("not been measured")&&SyncState.reason(true,true,false,true).contains("kept changing")&&SyncState.reason(true,true,true,false).isEmpty(),"each state explains itself");
  // Simulated Headphone sync on the owner's measured behaviour (D3: up to 14 ms/min for ~2 min after the stream starts).
  double r14=14*48/60000.0;
  for(long seed=1;seed<=50;seed++){Object[] o=headphoneSync(0,4000,r14,120_000,10,seed);check(o[0]!=null,"settling stream (seed "+seed+"): trusted within "+SyncState.MAX_PROBES+" probes (took "+o[1]+", "+((long)o[2]/1000)+" s)");
   int truth=(int)Math.round(4000+r14*120_000);check(Math.abs((Integer)o[0]-truth)<=48,"settling stream (seed "+seed+"): trusted value within 1 ms of the settled delay ("+((Integer)o[0]-truth)/48.0+" ms)");
   check((long)o[2]>=120_000-20_000,"settling stream (seed "+seed+"): never trusted while the delay still moved more than 1 ms per 20 s");}
  Object[] warm=headphoneSync(600_000,4000,r14,120_000,10,7);check(warm[0]!=null&&(int)warm[1]==2&&(long)warm[2]-600_000<40_000,"stream already settled: Ready after two probes ("+((long)warm[2]-600_000)/1000+" s)");
  Object[] never=headphoneSync(0,4000,r14,10_000_000,10,3);check(never[0]==null&&(int)never[1]==SyncState.MAX_PROBES,"a stream that keeps drifting: no correction is trusted (Connection unstable after "+never[1]+" probes)");
  // retimeDelta(): only takes of the same stream and route.
  String route="route-v5:mic->buds:media",s1="p:3",s2="p:4";
  check(SyncState.retimeDelta(route,s1,-280,route,s1,3730)==3730+280,"same stream and route: the take moves by new - old correction");
  check(SyncState.retimeDelta(route,s1,3730,route,s1,3730)==0,"a take that already uses this correction is not moved");
  check(SyncState.retimeDelta(route,s1,-280,route,s2,3730)==0,"a take of another Bluetooth stream (D1) is never moved");
  check(SyncState.retimeDelta(route,"",-280,route,s1,3730)==0&&SyncState.retimeDelta(null,null,0,route,s1,3730)==0,"legacy takes, wired takes and takes whose stream restarted are never moved");
  check(SyncState.retimeDelta("route-v5:usb->buds:media",s1,-280,route,s1,3730)==0,"a take of another microphone route is never moved");
  check(SyncState.clampedDelta(100,-500,48000)==-100&&SyncState.clampedDelta(47990,500,48000)==9&&SyncState.clampedDelta(100,300,48000)==300,"the trim stays inside the recording");
  // Re-timing equals a capture made with the trusted correction: audio trim and video lead (VideoTimeline formula).
  Random rnd=new Random(11);int worstLead=0;
  for(int i=0;i<2000;i++){long inputZero=rnd.nextInt(1_000_000_000),outputZero=inputZero+rnd.nextInt(400_000_000),prefix=24000+rnd.nextInt(150_000);int c0=rnd.nextInt(8000)-2000,c1=rnd.nextInt(8000)-2000;
   int base=TransportTiming.trimFrames(inputZero,outputZero,prefix);int trim0=Math.max(0,base+c0);long audioZero=inputZero+rnd.nextInt(50_000_000),firstVideo=audioZero-rnd.nextInt(900_000_000);
   long lead0=VideoTimeline.leadMs(audioZero,firstVideo,trim0);long frames=trim0+48000L*20;int applied=SyncState.clampedDelta(trim0,SyncState.retimeDelta(route,s1,c0,route,s1,c1),frames);
   int want=Math.max(0,base+c1);if(trim0+applied!=want)throw new AssertionError("re-timed trim "+(trim0+applied)+" != capture with the trusted correction "+want);
   long lead=SyncState.leadAfter(lead0,applied),direct=VideoTimeline.leadMs(audioZero,firstVideo,want);worstLead=Math.max(worstLead,(int)Math.abs(lead-direct));}
  check(true,"2000 random takes: re-timed trim == the trim a capture with the trusted correction gets (frame-exact)");
  check(worstLead<=1,"2000 random takes: re-timed video lead within 1 ms of the capture formula (worst "+worstLead+" ms), so the picture stays on its sound");
  // The owner's case (test_musical_alignment, "bluetooth stream restarted"): take 2 recorded with -5.83 ms, the stream's delay is +77.54 ms.
  int c0=(int)Math.round(-5.83*48),c1=(int)Math.round(77.54*48);int d=SyncState.retimeDelta(route,s1,c0,route,s1,c1);
  check(Math.abs(d/48.0-83.37)<0.05,"owner's case: Headphone sync after the take moves it by "+String.format(Locale.US,"%.2f",d/48.0)+" ms, the 83.5 ms error measured on the phone");
 }
}'''
with tempfile.TemporaryDirectory() as d:
    test=Path(d)/'SyncStateTest.java';test.write_text(code)
    src=[str(root/'src/com/jammi/studio'/f) for f in ['SyncState.java','TransportTiming.java','VideoTimeline.java','ClickTrack.java']]
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
    subprocess.run(['java','-cp',d,'com.jammi.studio.SyncStateTest'],check=True)

# App wiring (source guards; the behaviour above is the gate).
def body(sig):
    i=main.index(sig);depth=0
    for j in range(main.index('{',i),len(main)):
        depth+= {'{':1,'}':-1}.get(main[j],0)
        if depth==0: return main[i:j+1]
    raise AssertionError(sig)
cal=body('void calibrate(AudioDeviceInfo device){')
guard('Integer settled=SyncState.settled(probes);' in cal and 'if(n>=SyncState.MAX_PROBES){unstable=true;break;}' in cal,'calibration: Bluetooth media keeps probing until two probes 20 s apart agree, at most MAX_PROBES (step 4)')
guard('waitForProbe(Math.max(probes.isEmpty()?10000:0,SyncState.waitBeforeNextMs(probes,System.nanoTime()/1000000)),token,targetOutput,streamEpoch);' in cal,'calibration: waits between probes, cancellable, and stops if the stream restarts')
guard('trusted=checked&&result!=null&&!unsteady' in cal and 'if(trusted&&measuredEpoch>0){settledEpochs.put(measuredRoute,measuredEpoch);' in cal,'calibration: only a settled measurement marks the stream Ready')
guard('int retimed=trusted&&measuredEpoch>0?retimeTakes(measuredRoute,OutputKeepAlive.PROCESS+":"+measuredEpoch,result):0;' in cal,'calibration: only a trusted Bluetooth measurement re-times takes, and only those of its own stream (step 2)')
guard('final Integer result=failure!=null&&!unstable?null:correction;' in cal,'calibration: a cancelled run or a restarted stream leaves no correction behind')
rt=body('int retimeTakes(String route,String stream,int correction){')
guard('Pcm.map(pcm,t.trimFrames+applied)' in rt and 'SyncState.leadAfter(t.videoLeadMs,applied)' in rt and 'save();' in rt,'re-timing: moves the take\'s trim and video lead together and saves the project')
guard(not re.search(r'FileOutputStream|RandomAccessFile|\.delete\(|Wav\.|renameTo',rt),'re-timing: never writes or deletes the original recordings')
beg=body('void begin(boolean skipSync){')
guard('btSync(syncOutput)&&!syncReady(syncOutput)' in beg and 'setPositiveButton("Measure now",(d,w)->syncSheet())' in beg and 'setNegativeButton("Record anyway"' in beg,'record: Bluetooth without a settled calibration of this stream asks first (step 1)')
guard('stream.isEmpty()||!stream.equals(recordAnywayStream)' in beg,'record: "Record anyway" is remembered for this stream only')
guard('captureSyncVerified=monitored&&(btHeard?calibrationWarm(heard,key)&&keepAlive.holds(heard,settledEpochs.getOrDefault(key,-1)):verifiedCalibrations.contains(key));' in main,'capture: a Bluetooth take is verified only with a settled calibration of its own stream')
guard('t.syncVerified=captureSyncVerified&&(captureSyncStream.isEmpty()||syncStreamKept);' in main and 't.syncStream=syncStreamKept?captureSyncStream:"";' in main,'capture: a stream that restarted during the take leaves it unverified and not re-timable')
for k,opt in [('syncStream','optString("syncStream","")'),('syncRoute','optString("syncRoute","")'),('syncCorrection','optInt("syncCorrection",0)'),('syncVerified','optBoolean("syncVerified",false)'),('retimedFrames','optInt("retimedFrames",0)')]:
    guard(f'.put("{k}",' in main and opt in main,f'project file: {k} saved and loaded with a default (older projects load unchanged)')
# Step 3: the stream survives Jammi's own pickers and share sheets.
starts=re.findall(r'(.{0,40})(?:startActivityForResult\(|startActivity\(Intent\.createChooser)',main)
guard(len(starts)==8 and all(re.search(r'ownUi\("[^"]+"\);$',s) for s in starts),'keep-alive: every save picker and share sheet Jammi opens is marked as Jammi\'s own screen (8 of 8)')
pause=body('protected void onPause(){')
guard('keepAlive.stop' not in pause,'keep-alive: onPause no longer ends the Bluetooth stream (a save picker pauses Jammi too)')
stop=body('protected void onStop(){')
guard('if(left<=0){keepAlive.stop("Jammi left the screen");return;}' in stop and 'if(!foreground&&ownUiUntilMs==until)keepAlive.stop(' in stop,'keep-alive: onStop ends it when Jammi really leaves, or when Jammi does not come back from its own screen in time')
guard('foreground=true;ownUiUntilMs=0;' in main and 'static final long OWN_UI_MS=10*60_000L;' in main,'keep-alive: returning to Jammi clears the own-screen mark; the mark lasts at most 10 min')
