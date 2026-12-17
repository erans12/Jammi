"""Regression guards for the bugs in the 0.9.6 QA report (B1-B16) that can be checked without a phone.
Numeric proof lives in qa/jvm/QaCompare.java (run by build.sh); these are structural tripwires that stop
an old bug from quietly coming back."""
from pathlib import Path
import subprocess, tempfile, sys
root = Path(__file__).resolve().parents[1]
src = root / 'src/com/jammi/studio'
main = (src / 'MainActivity.java').read_text()
def method(text, prefix):
    a = text.index(prefix); i = text.index('{', a) + 1; depth = 1
    while depth:
        if text[i] == '{': depth += 1
        elif text[i] == '}': depth -= 1
        i += 1
    return text[a:i]
fails = []
def check(ok, msg):
    if not ok: fails.append(msg)
# B1: no fixed -6 dB anywhere in the mix path
check('input*.5f' not in (src / 'StudioAudio.java').read_text(), 'B1: fixed 0.5 dry factor is back in StudioAudio')
check('Mastering.analyze' in main and 'Mastering.render' in main, 'B1: exports must go through Mastering')
# B3: no silent length cap; explicit maximum with a message
check('RATE*2*180' not in main, 'B3: 3-minute capture cap is back')
check('Storage.MAX_TAKE_FRAMES' in main and 'captureNotice' in main, 'B3: maximum take length must stop cleanly with a message')
check('RATE*190L' not in main, 'B3: playback during recording must not stop at 190 s')
# B4: takes are memory-mapped, exports stream
check('readAllBytes' not in method(main, ' boolean load('), 'B4: load() must not read takes into the heap')
check('CaptureJournal.read(' not in main, 'B4: captured take must be mapped, not read into the heap')
check(' short[] mix(' not in main, 'B4: whole-mix array renderer is back')
check('new short[(mixLength()' not in main, 'B4: playAll must not allocate a whole-mix buffer')
# B6: monitor levels are independent
check('float bed=clicks?.3f:1' not in main and 'MonitorMix' in main, 'B6: hard-coded 30 % backing under the click is back')
# B10: storage guard before and during recording
check('Storage.MIN_START_BYTES' in method(main, ' void begin(boolean'), 'B10: begin() must check free space')
check('Storage.MIN_RUNNING_BYTES' in main, 'B10: capture loop must watch free space')
# B14: no fsync on the microphone thread
check('sync()' not in method((src / 'CaptureJournal.java').read_text(), ' void append('), 'B14: fsync is back inside append()')
# B2/B8: AAC priming and drift compensation are wired in
ve = (src / 'VideoExport.java').read_text()
check('aacDelayFrames' in ve and 'videoScale' in ve, 'B2/B8: VideoExport must compensate AAC priming and clock ratio')
check('videoScale' in (src / 'SessionExport.java').read_text() and 'videoScale' in (src / 'SessionVisuals.java').read_text(), 'B8: composite export and live preview must use the clock ratio')
check('drift.add(' in main and 't.videoScale=clockScale' in main, 'B8: capture must measure the clock ratio')
# 0.9.8: 0.9.7 made playAll()/review() pass an empty buffer; startPlayback returned before playing anything
sp = method(main, ' void startPlayback(short[] data,boolean clicks,boolean extend,Runnable done,long prefix,long warmup){')
check('!liveMix' in sp.split('return;')[0], '0.9.8: streamed preview playback must not be skipped as "empty"')
check('playAll(0)' in method(main, ' void playAll(){') and 'liveMix=true' in method(main, ' void playAll(long fromMs){') and 'liveMix=true' in method(main, ' void review(Take t){'), 'preview and single-take review stream the live mix')
# 0.10: the Preview transport starts the streamed mix at a position; the AudioTrack source index must include it
sp10 = method(main, ' void startPlayback(short[] data,boolean clicks,boolean extend,Runnable done,long prefix,long warmup){')
check('source=frame-prefix+MonitorMix.LATENCY+startFrame' in sp10 and 'streamLength-startFrame' in sp10, '0.10: play-from offsets the mix source and shortens the end by the start position')
check('dialog.setCanceledOnTouchOutside(false)' in method(main, ' void reviewSession(boolean cameraReleased){'), '0.10: Preview must not close on a touch outside its window')
if fails:
    print('\n'.join('FAIL ' + f for f in fails)); sys.exit(1)

# Pure-Java behaviour of the new pieces
code = '''package com.jammi.studio;import java.io.*;import java.nio.file.*;
public class RegressionTest{static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
public static void main(String[] a)throws Exception{
 File dir=Files.createTempDirectory("jammi-reg").toFile();File f=new File(dir,"t.pcm");try(FileOutputStream o=new FileOutputStream(f)){o.write(new byte[]{1,0,2,0,3,0,4,0,5});}
 Pcm p=Pcm.map(f,1);check(p.length()==3&&p.get(0)==2&&p.get(2)==4,"Pcm.map trims and ignores a half sample");check(Pcm.map(f,99).length()==0,"trim beyond end");
 CaptureJournal j=new CaptureJournal(dir,"p.json",0);byte[] blk=new byte[4096];long worst=0;for(int i=0;i<2000;i++){long t=System.nanoTime();j.append(blk,blk.length);worst=Math.max(worst,System.nanoTime()-t);}j.close();check(j.pcm.length()==2000L*4096,"journal length");check(j.syncedBytes==j.bytes,"journal fully synced on close");
 DriftEstimate d=new DriftEstimate();for(int i=0;i<2000;i++){double t=i*.17+.3;d.add(Math.round(t*48000*(1+80e-6)),5_000_000_000L+Math.round(t*1e9));}check(Math.abs(d.videoScale()-1/(1+80e-6))<2e-6,"drift 80 ppm measured: "+d.videoScale());
 DriftEstimate few=new DriftEstimate();for(int i=0;i<10;i++)few.add(12000+i*4800,i*100_000_000L);check(few.videoScale()==1,"too little evidence -> no correction");
 check(DriftEstimate.sane(Double.NaN)==1&&DriftEstimate.sane(1.01)==1&&DriftEstimate.sane(1.0002)==1.0002,"stored ratio sanitised");
 MonitorMix m=new MonitorMix();m.backing=1;m.click=0;m.master=1;for(int i=0;i<200;i++)m.mix(40000,-40000,0);check(Math.abs(m.left())<=29204&&Math.abs(m.right())<=29204,"headphone limiter protects ears");
 check(MonitorMix.clampLevel(9)==1.5f&&MonitorMix.clampLevel(-1)==0&&MonitorMix.clampLevel(Float.NaN)==1,"level clamp");
 // B5: limiter quality measured directly (the headphone path uses it without normalisation)
 {TruePeakLimiter l=new TruePeakLimiter(-1,120);int n=48000*2;double[] y=new double[n];for(int i=0;i<n;i++){float x=(float)(58000*Math.sin(2*Math.PI*1000*i/48000.0));l.process(x,x);y[i]=l.left;}
  double sc=0,ss=0;int a0=48000,mm=48000;for(int i=a0;i<a0+mm;i++){double ph=2*Math.PI*1000*i/48000.0;sc+=y[i]*Math.cos(ph);ss+=y[i]*Math.sin(ph);}sc*=2.0/mm;ss*=2.0/mm;double res=0,fund=0;for(int i=a0;i<a0+mm;i++){double ph=2*Math.PI*1000*i/48000.0;double fv=sc*Math.cos(ph)+ss*Math.sin(ph);fund+=fv*fv;res+=(y[i]-fv)*(y[i]-fv);}double thd=10*Math.log10(res/fund);
  check(thd<-50,"B5 limiter THD+N at +6 dB over the ceiling: "+thd);}
 {TruePeakLimiter l=new TruePeakLimiter(-1,120);int n=48000*3;float[] y=new float[n];for(int i=0;i<n;i++){float x=(float)((i<24000?120000:8000)*Math.sin(2*Math.PI*300*i/48000.0));l.process(x,x);y[i]=l.left;}
  int lat=TruePeakLimiter.LATENCY;int back=-1;for(int i=24000+lat;i+480<n;i+=480){double pk=0;for(int q=i;q<i+480;q++)pk=Math.max(pk,Math.abs(y[q]));if(pk>8000*Math.pow(10,-1/20.0)){back=i-24000-lat;break;}}
  check(back>=0&&back<=48000*.3,"B5 limiter recovers within 300 ms after an overload burst: "+back/48.0+" ms");}
 {java.util.Random r=new java.util.Random(4);double z1=0,z2=0,z3=0,z4=0;TruePeakLimiter l=new TruePeakLimiter(-1.3,120);int n=48000*3;float[] y=new float[n];
  for(int i=0;i<n;i++){double w=r.nextGaussian();z1+=.6*(w-z1);z2+=.6*(z1-z2);z3+=.6*(z2-z3);z4+=.6*(z3-z4);double x=z4*90000+(i%4800<20?150000:0)+(i%9600<2400?60000*Math.sin(2*Math.PI*8000*i/48000.0):0);l.process((float)x,(float)-x);y[i]=l.left;}
  double worstTp=0;for(int i=64;i<n-64;i++){worstTp=Math.max(worstTp,Math.abs(y[i]));for(int k=1;k<16;k++){double t=k/16.0,s2=0;for(int q=-48;q<=48;q++){double dd=t-q;double w=.42+.5*Math.cos(Math.PI*dd/49)+.08*Math.cos(2*Math.PI*dd/49);s2+=y[i+q]*Math.sin(Math.PI*dd)/(Math.PI*dd)*w;}worstTp=Math.max(worstTp,Math.abs(s2));}}
  check(20*Math.log10(worstTp/32768)<=-1.0,"B5 limiter (export ceiling -1.3) true peak on hostile material 15-20 dB over, 16x reference: "+20*Math.log10(worstTp/32768)+" dBTP");}
 // 0.9.8 P0: phone reports SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME, but encoder surfaces get MONOTONIC stamps
 // (documented TIMESTAMP_BASE_DEFAULT behaviour). After 3 h of deep sleep, boot time = monotonic + 3 h.
 {long sleep=3L*3600*1000000000L;long mono=50L*3600*1000000000L,boot=mono+sleep;long requested=mono;int legacy=0,fixed=0;FrameClock fc=new FrameClock();
  for(int i=0;i<150;i++){long frameMono=mono+i*33_333_333L;long nowMono=frameMono+40_000_000L,nowBoot=nowMono+sleep;
   if(FrameClock.legacyAccepts(frameMono,true,nowMono,nowBoot,requested))legacy++;if(fc.toMonotonic(frameMono,nowMono,nowBoot)>=requested)fixed++;}
  check(legacy==0,"reproduction: 0.9.7 predicate must reject every frame in this situation (got "+legacy+")");
  check(fixed==150&&fc.base()==FrameClock.Base.MONOTONIC,"fixed clock accepts all 150 frames as MONOTONIC: "+fixed+" "+fc.base());
  FrameClock fb=new FrameClock();long frameBoot=boot+5_000_000L;check(fb.toMonotonic(frameBoot,mono+45_000_000L,boot+45_000_000L)==mono+5_000_000L&&fb.base()==FrameClock.Base.BOOTTIME,"boot-time stamps are converted");
  FrameClock fs=new FrameClock();check(fs.toMonotonic(mono,mono+30_000_000L,mono+40_000_000L)==mono,"no sleep: either base works");}
 {long t0=System.nanoTime();LiveMixer mx=new LiveMixer(new LiveMixer.Source[0]);mx.render(0,"Hall",1);check((System.nanoTime()-t0)<200_000_000L,"0.9.8: creating the first mixer is instant (0.9.7 blocked the recording thread up to 17 s on the emulator)");
  check(Math.abs(StudioAudio.Reverb.calibrate(false)-StudioAudio.Reverb.ROOM_SCALE)<1e-4&&Math.abs(StudioAudio.Reverb.calibrate(true)-StudioAudio.Reverb.HALL_SCALE)<1e-4,"stored reverb calibration matches a fresh calibration");}
 System.out.println("PASS: 0.9.8 encoder timestamp-base fix (0.9.7 failure reproduced, 150/150 frames now kept); B3/B4/B6/B8/B10/B14 regression guards, B5 limiter THD/recovery/true peak, memory-mapped PCM, async journal sync, drift estimate, headphone limiter");
}}'''
with tempfile.TemporaryDirectory() as d:
    t = Path(d) / 'RegressionTest.java'; t.write_text(code)
    names = ['Pcm', 'CaptureJournal', 'DriftEstimate', 'MonitorMix', 'TruePeakLimiter', 'Loudness', 'FrameClock', 'LiveMixer', 'StudioAudio', 'SmartMix']
    subprocess.run(['java', '-jar', sys.argv[1], '-8', '-nowarn', '-d', d, str(t), *[str(src / (n + '.java')) for n in names]], check=True)
    subprocess.run(['java', '-cp', d, 'com.jammi.studio.RegressionTest'], check=True)
# 0.10 Solo: opt key, never renamed; audio thread reads a flag, not the take list; single-take export copies stay audible
main10 = (root / 'src/com/jammi/studio/MainActivity.java').read_text()
assert 'public boolean muted(){return mute||archived||excluded||soloActive&&!solo;}' in main10, 'Solo mutes the other takes in preview, monitoring and export alike'
assert 't.solo=o.optBoolean("solo",false);' in main10 and '.put("mute",t.mute).put("solo",t.solo)' in main10, 'Solo is an optional JSON key (old projects load with solo off)'
assert 'c.solo=true;return c;}' in main10, 'single-take export copy is not silenced by another take\'s solo'
print('PASS: Solo semantics and backward-compatible persistence')
# 0.10 E2E findings (runs 47825817747 / 47831750222)
stage10 = (root / 'src/com/jammi/studio/StageCompositor.java').read_text()
export10 = (root / 'src/com/jammi/studio/SessionExport.java').read_text()
assert 'if (ms == IDLE) ms = lastHeld;' in stage10 and '% loopMs' not in stage10, 'idle overlay holds its pictures (no decoding while the camera waits)'
assert 'if (!changed && framesDrawn > 0)' in stage10, 'unchanged frames are not redrawn'
assert 'long ref=seekedTo>=0?seekedTo:shownPts;' in export10, 'a pending seek is not repeated every frame'
assert 'forwardOk=System.nanoTime()-seekNs>3000000000L' in export10, 'forward seeks are rate limited for slow decoders'
assert 'if(p<t-40000&&!eos){showLive(index,p);lateShown++;if(pendingPts>=0)return shown;shown=true;continue;}' in export10, 'late frames go onto the texture and decoding continues (never dropped: 0.10 E2E run 6 paused seek 0.8 s behind)'
assert "if(p<=t+20000||eos||!hasImage){showLive(index,p);return pendingPts<0;}" in export10, 'first picture of a clip is shown even after the target (idle overlay stayed empty)'
live=export10[export10.index('boolean advanceLive'):export10.index('boolean advanceLive')+3600]
assert live.count('dropped++')==1 and 'if(hasImage&&p<shownPts&&t>shownPts&&!eos){decoder.releaseOutputBuffer(index,false);dropped++;continue;}' in live, 'only frames older than the shown picture during a forward catch-up are discarded (no backwards flash, 0.10 E2E run 9)'
assert 'final boolean hadOverlay=visualsOn();final boolean hadCamera=videoCapture!=null||cameraOpening;closeCamera();' in main10, 'session export releases the camera, its encoder and the preview decoders (0.10 E2E runs 4, 10)'
print('PASS: compositor idle hold, no redundant redraw, seek loop and late-frame guards, export releases previews')
assert 'Math.min(1, host.getChildCount())' in stage10, 'overlay on a stage without a camera view must not throw (0.10 engine harness crash)'
print('PASS: overlay insertion index is safe on an empty stage')
# 0.10 E2E run 4: Preview closed -> camera reopened asynchronously -> its ready() built the overlay while the export ran -> "Decoder stalled: Take 2".
ready=main10[main10.index('public void ready(){'):]; ready=ready[:ready.index('say(')]
assert 'if(exporting){overlayDeferred=true;' in ready and 'else prepareVisuals(stage,true)' in ready, 'camera ready must not start the overlay during an export'
assert 'if(exporting){overlayDeferred=true;Diag.log("camera","open-deferred"' in main10, 'the camera may not reopen during an export'
assert 'if(!cameraReady)prepareCamera();else if(sharedStage' in main10, 'the camera (and with it the overlay) comes back when the export ends'
assert '"close-timeout"' in stage10, 'a compositor that outlives close() is logged'
print('PASS: overlay is deferred while an export runs')
assert 'long ms=steadyClock.next(playbackBeganNs,raw);' in main10, 'preview clock must be monotonic within one playback (0.10 E2E run 5: take jumped back to 0)'
assert 'void playAll(long fromMs){if(playbackWorking)return;playbackBeganNs=0;' in main10, 'a new playback must not run on the previous playback clock epoch'
print('PASS: preview picture clock never steps back during playback')
# 0.10 E2E run 7: the idle overlay stayed empty for 28 s while the camera and encoder loaded the device: the 250 ms
# frame-available wait timed out and the next frame reset the flag. A late frame now stays pending and is latched next pass.
assert 'if(pendingPts>=0)return latchLive(budgetMs);' in export10, 'a pending frame is latched before any new frame is released'
assert 'if(remain<=0){latchWaits++;return false;}' in export10, 'a late frame-available signal leaves the frame pending (not lost)'
assert '"first-frame-slow"' in stage10 and '"latchWaits", latchWaits' in stage10, 'slow first frames and latch waits are logged'
print('PASS: live preview keeps a late-signalled frame pending instead of losing it')
# 0.10 E2E run 8: first-frame-slow showed decodedPts=-1 - the idle overlay seeked right after start(); flushing before
# the first output loses the codec-specific data, so the decoder never produced a frame.
assert 'if(fed){decoder.flush();if(!outputSeen)queueCsd();}' in export10, 'no flush before feeding; csd resubmitted after an early flush'
assert 'BUFFER_FLAG_CODEC_CONFIG' in export10[export10.index('void queueCsd'):export10.index('void queueCsd')+600], 'csd queued as codec config'
print('PASS: an early preview seek keeps the decoder able to decode')
# Owner, 0.10: 4-take Preview with only 2 takes moving is a functional failure. App: lag-first decode order
# (simulated in test_video_quality.py). Harness: the movement check is mandatory and never downgraded to INFO.
assert 'for (int i : VideoSpec.decodeOrder(wantUs, shownUs)) {' in stage10, 'live preview decodes the take furthest behind first'
wf=(root/'qa/android/Workflow.java').read_text()
assert 'log("E2E-16-four-take-moving", ready && moving == 4 ? "PASS" : "FAIL"' in wf, 'E2E: all 4 takes must advance (mandatory)'
assert 'log("E2E-16-four-take-preview", !ready || moving < 4 ? "FAIL"' in wf, 'E2E: 4-take preview fails whenever a take is frozen'
print('PASS: 4-take Preview keeps every take moving (decode order + mandatory E2E check)')
# 0.10.0 phone report (P0 audio): six takes, all with the identical peak 17381 (-5.51 dBFS) and "0 clipped samples".
# A ceiling below full scale is clipping too: the take analysis, the live input warning and the load-time analysis
# use AudioStats (flat tops at the extreme), proven in test_audio_chain.py; the originals can be exported untouched.
assert 'final AudioStats inputStats=completed==null?null:AudioStats.of(completed);' in main10 and 'overloaded=clipped||inputStats!=null&&inputStats.clipped(),' in main10, 'a take flattened below full scale is reported as distorted'
assert 'liveInput.feed(chunk,n);if(!inputFlat&&liveInput.clipping())' in main10 and '"ceiling-detected"' in main10, 'flat-top input warns while recording'
assert 'measureMissing();analyzeInputs();' in main10 and '"input-analysis"' in main10, 'every loaded take is analysed for a ceiling (old projects too)'
raw=main10[main10.index('void exportRawTakes(){'):]; raw=raw[:raw.index('\n')]
assert 'Pcm.map(pcmFile,0)' in raw and 'monoStream(raw)' in raw and 'masteredMix' not in raw and 'Smart' not in raw.replace('Smart Mix or mastering',''), 'raw export writes the untouched, untrimmed original PCM'
assert 'if(exportTier()==ExportPlan.Tier.DEVELOPER){space(box,10);action(box,"Developer · original take audio · ZIP"' in main10, 'raw export is offered only in Developer test mode'
print('PASS: input ceiling (flat-top below full scale) detected, warned, logged and exportable raw')
# 0.10.0 phone report (P0 sync): takes 3/4 logged playbackWorking=false and outputHead 0/-1 with aligned=true. Root cause:
# stopAll() sets recording=false and flushes the AudioTrack before the capture thread writes its summary, so those values
# described the state after Stop. Monitoring is now sampled while recording, and the alignment method is always named.
assert '"monitorHeadMaxWhileRecording",monitorHeadMax' in main10 and '"outputHeadAfterStop",outPos,"playbackAfterStop",playbackWorking' in main10, 'monitor health is measured during the take, after-stop values are labelled as such'
assert '"FALLBACK start times (monitor clock unavailable)"' in main10 and '"alignSpreadMs",timingClock.spreadMs()' in main10, 'alignment method and confidence are logged, never a bare aligned=true'
assert 'Diag.log("capture","aligned","method","audio-timestamps"' in main10, 'the moment of alignment is logged with offset, spread and trim components'
# Calibration cancelled by onPause was dropped silently (return before any message).
assert 'protected void onPause(){stopReason="Jammi left the screen";' in main10 and 'if(token!=countdownGeneration){String why=' in main10, 'a cancelled calibration records and shows why'
assert 'Diag.log("calibration","failed"' in main10 and 'Diag.log("playback","failed","error",String.valueOf(e));}finally{if(input==ar)' not in main10, 'calibration errors are logged as calibration, not playback'
assert 'getPreferences(0).getString("syncStatus:"+key,"")' in main10, 'the sync sheet shows the last calibration status'
print('PASS: sync diagnostics name the alignment method; calibration cancellation is explained')
# 0.10.0 phone: preview clock backsteps up to 489 ms while recording. The stall fallback measured wall time from play(),
# which includes the route startup delay; before the head first moved the picture ran ahead and later stepped back.
assert 'frame=TransportTiming.followFrame(frame,clockAdvanced,now-clockStallSince,now-playbackBeganNs,RATE);' in main10 and 'long wall=Math.round((now-playbackBeganNs)*RATE/1e9);if(wall>frame)frame=wall;}' not in main10, 'the picture waits for the audio to start; stalls extrapolate from the stalled frame'
print('PASS: preview clock does not run ahead during route startup')
# Owner, 0.10.0: the export sounds good; distortion is heard while overdubbing. Root cause (measured in test_monitor_mix.py):
# the live headphone mix fed the raw sum of the previous takes into the monitor limiter; with 3+ takes at -5.5 dBFS it
# limited by 4-7 dB continuously (THD+N -12..-23 dB) while the export lowers the mix to -14 LUFS first (THD+N ~-80 dB).
assert 'if(streamingMix)monitor.backingTrim=MonitorMix.backingTrim(tracks);' in main10, 'the headphone mix is gain-staged like the export before its limiter'
assert 'float t = backingTrim;' in (root/'src/com/jammi/studio/MonitorMix.java').read_text(), 'the monitor applies the backing trim before the limiter'
assert 'PLAYBACK_BUFFER_MS*RATE/1000*channels*2' in main10 and 'static final int PLAYBACK_BUFFER_MS=160;' in main10, 'headphone playback keeps >=160 ms of buffer against camera/GL/GC pauses'
assert 'Diag.log("playback","underrun"' in main10 and '"audio-health"' in main10, 'underruns, render time, limiter gain and the output device are logged per playback'
print('PASS: live monitoring is gain-staged like the export, underruns are measured')
# 0.10.0 phone: clip-stalled was logged with inputEnd/outputEnd true - a take shorter than the session that reached its end.
st=(root/'src/com/jammi/studio/StageCompositor.java').read_text()
assert 'c.hasImage && c.outputEnd && !stallReported[i]) { stallReported[i] = true; Diag.log("composition", "clip-ended"' in st and 'c.hasImage && !c.outputEnd && ms - lastMoveMs[i] > 2000' in st, 'end of stream is reported as clip-ended, never as a stall'
assert '"activeFps", activeFps()' in st, 'active and idle overlay rendering are measured separately'
print('PASS: preview end of a shorter take is not a stall; idle vs active fps')
# Owner, 0.10.0 P1: the metronome is auditioned inside its sheet (play/stop) and tempo/meter/level change while it plays.
assert 'if(metroPreview&&!recording&&(bpm!=liveTempo||beatsPerBar!=liveMeter)){liveTempo=bpm;liveMeter=beatsPerBar;clickOrigin=frame+MonitorMix.LATENCY;}' in main10, 'audition follows tempo/meter live, restarting on a downbeat (recording keeps its fixed tempo)'
assert '"▶  Play click"' in main10 and 'volatile int bpm=90,beatsPerBar=4;' in main10, 'play/stop inside the metronome sheet'
print('PASS: metronome audition with live tempo')
# 0.10.0 phone: video too dark with a green cast. The scene look (exposure, ISO, WB gains) was stored from whatever frame
# was latest when the first take started, without checking AE/AWB convergence, then reused with AE/AWB off for every take.
vc=(root/'src/com/jammi/studio/VideoCapture.java').read_text()
assert 'if(!converged()){Diag.log("camera","look-not-stored"' in vc, 'a look is stored only after AE and AWB settled'
assert 'while(!converged()&&System.nanoTime()<settle)' in vc and 'Diag.log("camera","look","settled",converged(),"storedLook",stored,"sensor",sensorState());' in vc, 'take start waits briefly for AE/AWB and logs exposure, ISO, AE/AWB state, compensation, gains'
assert 'request.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,ev);' in vc and main10[main10.index(' void sceneSheet(){'):].split('\n',1)[0].count('cameraLookRows(')==1, 'brightness is real AE compensation, with reset and re-measure'
print('PASS: camera look stored only after AE/AWB convergence; sensor values logged; brightness control')
assert 'setAudioSource(captureSource(route.communication,raw))' in main10 and 'exportTier()==ExportPlan.Tier.DEVELOPER?getPreferences(0).getString("devAudioSource","auto"):"auto"' in main10, 'only Developer test mode can force an audio source; normal builds keep UNPROCESSED/VOICE_RECOGNITION'
print('PASS: developer audio source A/B for the take ceiling')
# 0.11 camfix: input ANR (QA run 48799726535) - onPause -> stopAll -> closeCamera -> VideoCapture.close() -> CameraDeviceImpl.close()
# blocked the main thread 5.3-5.4 s. Releases now run on VideoCapture.closer; opens, Preview and export wait until it is idle.
vc11=(src/'VideoCapture.java').read_text();main11=(src/'MainActivity.java').read_text()
assert 'videoCapture.closeAsync(caller())' in method(main11,' void closeCamera(){') and 'videoCapture.close()' not in main11 and 'mine.close()' not in main11, 'MainActivity never releases a camera on the main thread'
assert 'mine.closeAsync("stale-ready")' in main11 and 'mine.closeAsync("failed")' in main11, 'stale and failed cameras are released asynchronously'
pc=method(main11,' void prepareCamera(boolean afterCloseTimeout){')
assert pc.index('closeCamera();if(!afterCloseTimeout&&!VideoCapture.closer.idle())')<pc.index('cameraOpening=true;') and 'VideoCapture.closer.whenIdle("open",' in pc and 'if(!openWaiting){openWaiting=true;' in pc, 'a camera opens only after every earlier camera was released (no reopen race), one waiter at a time'
rs=method(main11,' void reviewSession(boolean cameraReleased){')
assert rs.index('VideoCapture.closer.whenIdle("review",')<rs.index('reviewOpen=true;') and 'wait==cameraWaitGeneration' in rs and 'cameraWaitGeneration++' in method(main11,'void stopAll(){'), 'Preview opens its decoders after the camera release; leaving the screen cancels a waiting Preview'
ex=main11[main11.index('void exportSession(boolean blend){'):];ex=ex[:ex.index('SessionExport.Progress report=')]
assert 'VideoCapture.closer.awaitIdle(10000)' in ex, 'a session export starts after the camera and its encoder are released'
assert 'synchronized void close()' not in vc11 and ' void close(){closed=true;if(releaseClaimed.compareAndSet(false,true))closer.closeHere(' in vc11 and ' void closeAsync(String why){closed=true;if(releaseClaimed.compareAndSet(false,true))closer.close(why,this::release);}' in vc11, 'one release per capture: async from main, counted closeHere from the capture thread'
dev=vc11[vc11.index('cm.openCamera('):vc11.index('},handler);}catch')]
assert 'd.close()' not in dev and 'closer.close("disconnected",()->closeDevice(d))' in dev and 'closer.close("opened-after-close",()->closeDevice(d))' in dev, 'device callbacks never close a CameraDevice on the main thread'
tex=vc11[vc11.index('public boolean onSurfaceTextureDestroyed'):];tex=tex[:tex.index('public void onSurfaceTextureUpdated')]
assert 'if(tornDown)return true;heldTexture=s;' in tex and 'return false;' in tex and 'stop();else close();' not in tex and 'closer.close("surface-destroyed-recording",()->stop())' in tex, 'a destroyed preview texture is kept until its camera was released off the main thread'
assert 'if(held!=null)handler.post(held::release);' in vc11, 'the kept texture is released on the main thread after the camera release'
rel=vc11[vc11.index(' private void release(){'):vc11.index(' static void closeDevice(')]
order=[rel.index(k) for k in ('s.close()','closeDevice(d)','e.finish()','v.release()','file.delete()')]
assert order==sorted(order), 'release order as before 0.11: session, device, encoder, preview surface, unfinished file'
print('PASS: 0.11 camera release off the main thread (async close, waits before open/Preview/export, texture kept until released)')
# 0.11 camfix harness: the emulator checks that prove the fix may not quietly disappear.
qa=(root/'qa/android/QaActivity.java').read_text();wf=(root/'qa/android/Workflow.java').read_text();emu=(root/'qa/android/run-emulator.sh').read_text()
assert 'boolean flash=started&&sinceStart>=1.5&&flashFrames<3;' in qa and 'sinceStart>=1.5&&sinceStart<1.6;if(flash&&flashNs==0)' not in qa and '"CAP-05-flash-after-stall"' in qa and 'double seen=flashPts(file,3.6);' in qa and 'Math.abs(seen-expected)<0.08?"PASS"' in qa, 'CAP-03: the flash is drawn on frames, not in a 100 ms window a stall can skip; same 80 ms pass rule; stall reproduction CAP-05'
assert 'log("D-06-preview-open", call < 1000 && worst < 2000 ? "PASS" : "FAIL"' in wf, 'D-06 gates the main thread while Preview opens'
for k in ('"L-01-background-foreground"','"L-01b-burst"','"L-02-recording-interrupted"','"L-03-rapid-reopen"','"L-04b-camera-after-preview"','"L-05-no-leaks"'):
    assert k in wf, 'lifecycle QA check missing: '+k
assert 't.data.length() + (long) t.trimFrames == pcmSamples && pcmSamples >= beforeCover && live' in wf and 't.data.length() >= 48000' not in wf, 'L-02 checks that no audio read before the interruption is lost (not a fixed minimum length)'
assert 'recordTake(1, 7000);' in wf[wf.index('void lifecycle()'):] and 'recordTake(3, 7000);' in wf and 'recordTake(4, 7000);' in wf and ', 4000);' not in wf, 'lifecycle takes are long enough for the emulator camera to record (A/B: 4 s takes lose video on design8b too)'
assert '--- take endings ($1) ---' in emu, 'the emulator log names every take ending (capture error, encoder result, video verdict)'
assert 'static void slowRelease()' in wf and 'getClassName().equals(QaCover.class.getName())){super.startActivityForResult' in qa and 'run_mode lifecycle' in emu and 'QA|L-00-no-anr|' in emu and '.QaCover' in (root/'qa/android/AndroidManifest.xml').read_text() and 'QaCover.java' in (root/'qa/android/build-qa.sh').read_text(), 'the lifecycle mode runs on the emulator with its cover activity'
print('PASS: camfix harness checks (CAP flash on frames + stall reproduction, D-06 gate, lifecycle mode)')

# Sync fix D1 (docs/SYNC_INVESTIGATION_2026-12-17.md): a Headphone sync measurement from an earlier Bluetooth stream was applied
# silently (4/4 STALE takes off by 4.5-41.6 ms on the owner's phone) and the Record screen still said "Ready".
cap=method(main,' void capture(')
assert 'if(verifiedCalibrations.contains(key))correction=' not in main, 'D1: capture applies a measurement only because it exists (stale Bluetooth value applied silently)'
assert 'sync=syncDecision(heard,key);' in cap and 'if(sync.apply)correction=getPreferences(0).getInt(key,0);' in cap and 'Diag.log("capture","sync-decision"' in cap, 'D1: the take start asks SyncTrust and logs the decision'
assert 'return SyncTrust.decide(OutputKeepAlive.needed(d),verifiedCalibrations.contains(k),calibrationWarm(d,k),l==null?null:l.verdict());' in main, 'D1: the decision uses the stream the measurement was taken in'
assert 'final String timing=!monitored?"unmonitored":sync==null?"":streamChanged?"unverified":sync.timing();' in cap and 't.timing=timing;' in cap and '"timing",t.timing' in cap, 'D1: every take records and logs its timing state'
assert 'keepAlive.epoch!=syncEpoch' in cap and 'Diag.log("capture","sync-stream-changed"' in cap, 'D1: a Bluetooth stream restart during the take leaves it unverified'
assert 'syncSaved!=null?syncSaved:"Saved · ready for another layer"' in cap, 'D1: the message after the take says when the timing is unverified'
assert 'staleSync' not in main, 'D1: the old after-the-fact stale message is gone (replaced by the decision)'
# never "Ready" over an untrusted measurement; the same rule for the status line, the Sync caption and the Record button
assert 'say(lastReady=readyText());' in main and main.count('"Ready for another layer"')==1 and main.count('"Ready when you are"')==1 and '"Ready for another layer"' in method(main,'String readyText('), 'D1: the ready text exists only in readyText(), which asks SyncTrust first'
assert 'String n=s==null?null:s.notice();if(n!=null)return n;' in method(main,'String readyText('), 'D1: readyText() returns the sync notice first'
assert 'tool(footer,"sync","Headphone timing calibration",syncCaption(),SYNCC,this::syncSheet);' in main and '!calibrated(headphones())' not in main, 'D1: the Sync caption follows the same decision (stale shows "Sync !")'
beg=method(main,' void begin(boolean skipSync)')
assert 'preSync.title()!=null' in beg and '!calibrated(syncOutput)' not in beg and '.setTitle(preSync.title()).setMessage(preSync.prompt())' in beg and '(d,w)->begin(true)' in beg, 'D1: Record asks "Quick calibration required" for a stale or missing Bluetooth measurement (Record anyway stays possible)'
assert 'keepAlive.onChange=()->ui.post(this::refreshSyncState);' in main and 'refreshSyncState();SyncTrust.Decision now=syncDecision(device);' in main, 'D1: stream restarts and new measurements refresh the Record screen'
keep=(src/'OutputKeepAlive.java').read_text()
assert keep.count('changed();')==3, 'D1: the keep-alive reports start, stop and loss'
assert 'staleMeasure?"Last measurement: "+Math.round(frames/48f)+" ms · not used"' in main, 'D1: the Headphone sync sheet never shows a stale value as the current correction'
assert 'SyncTrust.takeNote(t.timing)' in method(main,' void takeFinished(') and 'SyncTrust.takeMark(t.timing)' in method(main,' void versionsSheet(') and 'SyncTrust.takeMark(t.timing)' in method(main,' void renderTakes('), 'D1: an unverified take is marked where takes are shown (Take saved, versions, Mix)'
# persistence: additive keys with defaults, old keys untouched (old projects load)
assert '.put("timing",t.timing).put("timingCorrection",t.timingCorrection).put("timingStream",t.timingStream)' in method(main,' boolean save(') and '.put("trimFrames",t.trimFrames)' in method(main,' boolean save(')
ld=method(main,' boolean load(')
assert 't.timing=o.optString("timing","");t.timingCorrection=o.optInt("timingCorrection",0);t.timingStream=o.optString("timingStream","");' in ld and 't.trimFrames=o.optInt("trimFrames",0);' in ld, 'D1: new per-take fields are read with opt* defaults'
st=(src/'SyncTrust.java').read_text()
assert 'if (!bluetooth) return new Decision(State.READY, true, false, false, null);\n  if (!sameStream) return new Decision(State.REQUIRED, false, true, true, null);' in st, 'D1: a stale Bluetooth measurement is never applied'
print('PASS: sync fix D1 (no stale Bluetooth measurement applied or shown as ready; unverified takes marked and logged; additive JSON)')
# Sync fix D3: the earbud delay can still move for minutes after a Bluetooth stream starts (4 of 5 fresh takes drifted 3.4-14.1 ms/min).
# Measurement-based state only: per-chirp evidence and stream age are logged, a single measurement is "Checking synchronization", and
# nothing waits a fixed time.
cal=method(main,' void calibrate(AudioDeviceInfo device)')
assert 'LatencyProbe.Result probe=LatencyProbe.measureDetailed(recorded,predicted);correction=probe.frames;' in cal and '"chirpDelaysMs",probe.delaysMs(),"chirpScores",probe.scoresText(),"chirpSpreadMs",probe.spreadMs(),"streamAgeMs",streamAgeMs' in cal, 'D3: every measurement logs its per-chirp delays, correlation scores, spread and the stream age'
assert 'calibrationLedgers.computeIfAbsent(measuredRoute,k->new SyncTrust.Ledger()).add(new SyncTrust.Probe(measuredEpoch,SystemClock.elapsedRealtime(),result,spread));' in cal and 'Diag.log("calibration","settle","verdict",settle.settle' in cal, 'D3: every measurement is compared with the earlier ones of its stream and the verdict is logged'
assert 'setMessage(!now.apply?"This measurement could not be tied to the current Bluetooth connection' in cal and '(now.bluetooth?"\\n\\n"+settle.result():"")' in cal, 'D3: the result dialog says whether new takes use it and whether it is confirmed'
assert '"settle",sync.verdict==null?null:sync.verdict.settle,"streamAgeMs",syncStream.isEmpty()?null:System.currentTimeMillis()-keepAlive.startedMs' in method(main,' void capture('), 'D3: every take logs the stream age and the same-stream verdict at its start'
assert main.count('verifiedCalibrations.clear();calibrationLedgers.clear();')==main.count('verifiedCalibrations.clear();') and 'calibrationLedgers.remove(actualKey);' in main, 'D3: clearing a measurement also clears its comparison history'
for clock in ('currentTimeMillis','nanoTime','elapsedRealtime','sleep(','postDelayed'):
    assert clock not in st, 'D3: SyncTrust must not read clocks or wait: trust comes only from comparing measurements ('+clock+')'
assert 'final boolean streamChanged=monitored&&sync!=null&&sync.apply&&sync.bluetooth&&keepAlive.epoch!=syncEpoch;' in main, 'D1/D3: a stream restart during a take that used a same-stream measurement leaves it unverified'
print('PASS: sync fix D3 (per-chirp and stream-age evidence logged; one measurement is Checking synchronization until a later one agrees; no fixed wait)')
