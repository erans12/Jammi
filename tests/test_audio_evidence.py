# Sprint P0, clean audio evidence. The owner's takes peak at exactly -5.5 dBFS with flat tops (clipped inside the
# phone), and the export's processing was only in logcat. This test guards the evidence the app now records:
# - the mastering plan and what the limiter really did go to diagnostics (JVM-measured below);
# - a one-tap comparison of Android input sources (effects off, actual platform source logged) for Dev Test builds;
# - VOICE_PERFORMANCE can be chosen; the default stays UNPROCESSED where offered (no change without device evidence).
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def guard(ok,why):
    if not ok: raise AssertionError(why)
    print('PASS: '+why)
guard('Diag.log("export","mastering-plan","inputLufs",plan.inputLufs' in main,'export: the mastering plan (loudness, true peak, gain) is in diagnostics')
guard('"mastering",mp==null?null:mp+" · "+mp.limiterSummary(),' in main,'export: session-done logs how much the limiter worked')
guard('case "VOICE_PERFORMANCE":return MediaRecorder.AudioSource.VOICE_PERFORMANCE;' in main,'input: Performance source can be chosen')
guard('return raw?(phoneMic()?MediaRecorder.AudioSource.MIC:MediaRecorder.AudioSource.UNPROCESSED):MediaRecorder.AudioSource.VOICE_RECOGNITION;}' in main,'input: Auto = MIC on the built-in phone mic (audio1 measurement), UNPROCESSED for external inputs, VOICE_RECOGNITION without UNPROCESSED')
i=main.index('void compareSources(){');body=main[i:main.index('"Jammi-source-compare").start();}',i)]
guard('if(effect!=null){effect.setEnabled(false);fx.add(effect);}' in body and 'AutomaticGainControl.create' in body and 'NoiseSuppressor.create' in body and 'AcousticEchoCanceler.create' in body,'source comparison: AGC, noise suppression and echo cancelling are switched off like in takes')
guard('InputReport.describe(ar,ids[k])' in body and '"report",report' in body,'source comparison: logs what Android really used for each source')
guard('Diag.log("input","source-compare","source",names[k],"supported",true,"peakDbfs",st.peakDbfs(),"flatTops",st.flatTops' in body,'source comparison: peak and flat tops of each source go to diagnostics')
guard('finally{for(AudioEffect effect:fx)effect.release();if(ar!=null){try{ar.stop();}catch(Exception ignored){}ar.release();}route.close();}' in body,'source comparison: every recorder and route is released, also on failure')
guard('token!=countdownGeneration' in body and 'if(!done){say("Source comparison stopped");return;}' in body,'source comparison: Stop or leaving the screen cancels it')
guard('if(exportTier()!=ExportPlan.Tier.DEVELOPER)return;' in main[main.index('void devSourceRows('):main.index('void devSourceRows(')+200],'source rows and comparison are shown in Dev Test builds only')

code=r'''package com.jammi.studio;
public class EvidenceTest {
 static final int R=48000;
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 static Mastering.Plan run(short[] mono){Mastering.Renderer r=Mastering.take(Pcm.of(mono));try{Mastering.Plan p=Mastering.analyze(r,()->false);PcmStream st=Mastering.render(r,p);short[] b=new short[8192];while(st.read(b,4096)>0){}return p;}catch(Exception e){throw new RuntimeException(e);}}
 public static void main(String[] a){
  // a soft chord (-18 dBFS) with sharp pick attacks every 0.5 s reaching the owner's take ceiling (-5.5 dBFS):
  // the plan raises the quiet chord toward -14 LUFS, so only the pick attacks reach the limiter
  short[] s=new short[R*6];for(int i=0;i<s.length;i++){int age=i%(R/2);double v=4000*(Math.sin(2*Math.PI*196*i/R)*.6+Math.sin(2*Math.PI*294*i/R)*.4);if(age<96)v+=13000*Math.exp(-age/30.0)*Math.sin(2*Math.PI*1500*age/R+1);s[i]=(short)Math.round(Math.max(-17381,Math.min(17381,v)));}
  Mastering.Plan p=run(s);
  System.out.println("MEASURE|"+p+" · "+p.limiterSummary());
  check(p.framesOut==s.length,"every output frame is counted ("+p.framesOut+")");
  check(p.limitedFrames>0&&p.limiterMinGain<0.891f,"a loud dynamic take is limited on its peaks and the log says how much");
  check(p.limitedFrames<s.length*0.2,"limiting stays on the peaks (under 20 % of frames)");
  short[] quiet=new short[R*4];for(int i=0;i<quiet.length;i++)quiet[i]=(short)Math.round(3000*Math.sin(2*Math.PI*220*i/R));
  Mastering.Plan q=run(quiet);
  System.out.println("MEASURE|"+q+" · "+q.limiterSummary());
  check(q.framesOut==quiet.length&&q.limiterSummary().contains("deepest"),"the limiter summary is reported for every export");
 }
}'''
with tempfile.TemporaryDirectory() as d:
    test=Path(d)/'EvidenceTest.java';test.write_text(code)
    src=[str(root/'src/com/jammi/studio'/f) for f in ['LiveMixer.java','Loudness.java','Mastering.java','Pcm.java','PcmStream.java','SmartMix.java','StudioAudio.java','TruePeakLimiter.java']]
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
    subprocess.run(['java','-cp',d,'com.jammi.studio.EvidenceTest'],check=True)
