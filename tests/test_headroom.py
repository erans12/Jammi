# audio1: the controlled source comparison (HeadroomTest) must measure what it claims before its phone results decide anything.
# Synthetic "recordings" of the stimulus with a known latency, gain, noise, a hard clamp at +-17381 (the owner's UNPROCESSED
# ceiling) or an AGC-like compressor; the analysis has to report each of them and nothing else.
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def guard(ok,why):
    if not ok: raise AssertionError(why)
    print('PASS: '+why)
i=main.index('void headroomTest(){');body=main[i:main.index('"Jammi-headroom").start();}',i)]
guard('if(exportTier()!=ExportPlan.Tier.DEVELOPER)return;' in main[main.index('void devSourceRows('):main.index('void devSourceRows(')+200] and 'headroomTest();' in main[main.index('void devSourceRows('):main.index('static String sourceLabel(')],'headroom test is offered in Developer builds only')
guard('effect.setEnabled(false)' in body and 'AutomaticGainControl.create' in body,'headroom test: AGC, NS and AEC off like in takes')
guard('at.setPreferredDevice(spk)' in body and 'TYPE_BUILTIN_SPEAKER' in body and '"routedOutput",routedTo' in body,'headroom test: stimulus on the phone speaker, the real output route is logged')
guard('finally{for(AudioEffect effect:fx)effect.release();if(at!=null){try{at.stop();}catch(Exception ignored){}at.release();}if(ar!=null){try{ar.stop();}catch(Exception ignored){}ar.release();}route.close();}' in body,'headroom test: recorder, track and route released on every path')
guard('"UNPROCESSED","MIC","CAMCORDER","VOICE_PERFORMANCE","VOICE_RECOGNITION","UNPROCESSED"' in body,'headroom test: UNPROCESSED first and last (repeatability)')
guard('devAudioSource' not in body and 'projectFile' not in body,'headroom test changes no source preference and touches no project')

code=r'''package com.jammi.studio;
import java.util.*;
public class HeadroomJvm {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 interface Path{double apply(double x,int i);}
 static short[] record(int delay,Path p,long seed){short[] st=HeadroomTest.stimulus();short[] r=new short[48000+st.length+48000];Random rnd=new Random(seed);for(int i=0;i<r.length;i++){int k=i-delay;double x=k>=0&&k<st.length?st[k]:0;double y=p.apply(x+rnd.nextGaussian()*20,i);/* noise enters before the path: the phone clamp is its last stage */r[i]=(short)Math.max(-32768,Math.min(32767,Math.round(y)));}return r;}
 public static void main(String[] a){
  double g=Math.pow(10,-8/20.0);
  // 1) clean linear path, -8 dB, latency 23456 samples
  HeadroomTest.Result lin=HeadroomTest.analyze("lin",record(23456,(x,i)->x*g,1),48000+HeadroomTest.length()+48000);
  System.out.print(lin.summary());
  check(Math.abs(lin.offset-23456)<=48,"stimulus located within 1 ms ("+lin.offset+")");
  check(Math.abs(lin.gainDb()+8)<0.1,"gain measured to 0.1 dB ("+lin.gainDb()+")");
  boolean flat=true;for(int k=0;k<HeadroomTest.STEPS_DB.length;k++)flat&=Math.abs(lin.compressionDb(k))<0.1;
  check(flat,"a linear path shows no compression at any step");
  check(Double.isNaN(lin.firstFlatDb())&&Math.abs(lin.pumpDb())<0.1,"a linear path has no flat tops and no pumping");
  check(lin.thdDb[HeadroomTest.index(-12)]<-40,"THD+N of the clean -12 dBFS step is below -40 dB ("+lin.thdDb[HeadroomTest.index(-12)]+")");
  check(lin.noiseDbfs<-60&&lin.noiseDbfs>-80,"noise floor measured in the silence ("+lin.noiseDbfs+")");
  // 2) the owner's UNPROCESSED signature: +4 dB, then a hard clamp at +-17381
  double g2=Math.pow(10,4/20.0);
  HeadroomTest.Result clip=HeadroomTest.analyze("clamp",record(30000,(x,i)->Math.max(-17381,Math.min(17381,x*g2)),2),48000+HeadroomTest.length()+48000);
  System.out.print(clip.summary());
  // a 1 kHz sine hits 17381 when 32767*10^((s+4)/20) > 17381 -> s > -9.5 dBFS. At -9 each peak stays on the clamp ~5 samples
  // (under AudioStats.FLAT_RUN = 8), so flat tops start at -6; THD+N already shows the -9 step.
  check(clip.firstFlatDb()==-6,"flat tops from the -6 dBFS step ("+clip.firstFlatDb()+")");
  check(clip.thdDb[HeadroomTest.index(-9)]>-35&&clip.thdDb[HeadroomTest.index(-12)]<-40,"THD+N shows the first clamped step (-9) that flat tops miss ("+clip.thdDb[HeadroomTest.index(-9)]+")");
  check(clip.whole.positivePeak==17381&&clip.whole.verdict().equals("ceiling-clip"),"whole-recording verdict is ceiling-clip at 17381");
  check(clip.thdDb[HeadroomTest.index(0)]>-20&&clip.thdDb[HeadroomTest.index(-12)]<-40,"THD+N rises only on clamped steps");
  check(Math.abs(clip.gainDb()-4)<0.1,"gain below the clamp still measured ("+clip.gainDb()+")");
  // 3) an AGC-like compressor: slow gain that drops when the level is high and recovers in 300 ms, no flat tops
  final double[] env={0};
  HeadroomTest.Result agc=HeadroomTest.analyze("agc",record(12000,(x,i)->{double lvl=Math.abs(x)/32768;env[0]=lvl>env[0]?env[0]+(lvl-env[0])*0.01:env[0]*(1-1.0/14400);double gain=env[0]>0.1?0.1/env[0]:1;return x*gain;},3),48000+HeadroomTest.length()+48000);
  System.out.print(agc.summary());
  check(Double.isNaN(agc.firstFlatDb()),"the compressor has no flat tops (it would pass the old peak/flat-top comparison)");
  check(agc.compressionDb(HeadroomTest.index(0))>3,"its compression at 0 dBFS is reported ("+agc.compressionDb(HeadroomTest.index(0))+" dB)");
  check(agc.pumpDb()<-3,"its gain pumping after the burst is reported ("+agc.pumpDb()+" dB)");
 }
}'''
with tempfile.TemporaryDirectory() as d:
    test=Path(d)/'HeadroomJvm.java';test.write_text(code)
    src=[str(root/'src/com/jammi/studio'/f) for f in ['HeadroomTest.java','AudioStats.java','Pcm.java']]
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
    subprocess.run(['java','-cp',d,'com.jammi.studio.HeadroomJvm'],check=True)
