from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class DSPTest {
 static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
 public static void main(String[] args){
  for(String preset:new String[]{"Dry","Room","Hall","Echo","Warm"}){
   StudioAudio dsp=new StudioAudio();double early=0,late=0;int tailSamples=0;
   for(int i=0;i<48000*6;i++){float input=i<4800?(float)(12000*Math.sin(i*.1)):0;float out=dsp.process(input,preset,.7f);check(Float.isFinite(out)&&Math.abs(out)<=4*12000,"bounded "+preset);if(i>4800&&i<48000&&Math.abs(out)>.01)tailSamples++;if(i>=48000&&i<96000)early+=out*out;if(i>=240000)late+=out*out;}
   if(preset.equals("Room")||preset.equals("Hall")){check(tailSamples>20000,"dense reverb tail "+preset);check(late<early*.02,"reverb decays "+preset);}
  }
  TruePeakLimiter overload=new TruePeakLimiter(-1,120);float ceiling=(float)(32768*Math.pow(10,-1/20.0));for(int i=0;i<100000;i++){overload.process(i%2==0?400000:-400000,i%2==0?400000:-400000);check(Math.abs(overload.left)<=ceiling&&Math.abs(overload.right)<=ceiling,"12-track overload limited, never wraps");}
  StudioAudio dry=new StudioAudio();check(dry.process(1000,"Dry",0)==1000,"unity gain: no fixed -6 dB, no boost");
  StudioAudio zero=new StudioAudio();for(int i=0;i<10000;i++)check(zero.process(1000,"Room",0)==1000,"zero wet is dry");
  System.out.println("PASS: DSP stability, dense decaying room/hall tails, limiter overload protection, unity dry, zero-wet bypass");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'DSPTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(test),str(root/'src/com/jammi/studio/StudioAudio.java'),str(root/'src/com/jammi/studio/TruePeakLimiter.java'),str(root/'src/com/jammi/studio/Loudness.java')],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.DSPTest'],check=True)
