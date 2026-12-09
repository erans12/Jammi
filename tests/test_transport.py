from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class TransportTest {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 public static void main(String[] args){
  for(int bpm:new int[]{40,90,137,240})for(int meter:new int[]{2,3,4,6}){
   long warm=24000,prefix=warm+ClickTrack.beatFrame(meter,bpm);
   short[] backing=new short[]{1234,2345,3456};
   check(TransportTiming.monitor(backing,warm-1,prefix,warm,true,bpm,meter,1)==0,"silent warmup");
   check(TransportTiming.monitor(backing,prefix-1,prefix,warm,false,bpm,meter,1)==0,"backing waits for downbeat");
   for(int i=0;i<3;i++)check(TransportTiming.monitor(backing,prefix+i,prefix,warm,false,bpm,meter,1)==backing[i],"exact backing onset");
   for(long f=prefix-1500;f<prefix+1500;f++){
    short dry=f>=prefix&&f<prefix+3?backing[(int)(f-prefix)]:0;
    check(TransportTiming.monitor(backing,f,prefix,warm,true,bpm,meter,1)==ClickTrack.monitor((short)(dry*.8f),f-warm,bpm,meter,.5f),"unbroken click phase across count-in boundary");
   }
   for(int delayMs:new int[]{0,25,100,250,500}){
    long inputZero=1000000000L,outputZero=inputZero+delayMs*1000000L;
    int trim=TransportTiming.trimFrames(inputZero,outputZero,prefix);
    check(trim==prefix+delayMs*48,"startup/route latency compensation");
    check((prefix+delayMs*48+4800)-trim==4800,"performed sound lands at same session frame");
    check(TransportTiming.zeroNs(48000,inputZero+1000000000L)==inputZero,"capture timestamp origin");
   }
  }
  TransportTiming.Steady st=new TransportTiming.Steady();
  check(st.next(1,0)==0&&st.next(1,40)==40,"clock follows forward steps");
  check(st.next(1,700)==700,"wall-clock fallback may run ahead");
  check(st.next(1,520)==700&&st.backsteps==1&&st.worstBackMs==180,"a lower AudioTrack position holds the picture, never seeks back");
  check(st.next(1,690)==700&&st.next(1,733)==733,"resumes once audio catches up");
  check(st.next(2,3000)==3000&&st.next(2,0)==3000,"new playback starts a fresh clock, then is monotonic");
  check(st.next(3,0)==0&&st.backsteps==0,"restart from 0 is a new epoch, not a backstep");
  long ms=1000000L;
  check(TransportTiming.followFrame(0,false,490*ms,490*ms,48000)==0,"route still starting: picture waits at the start (no run-ahead, so no later backstep)");
  check(TransportTiming.followFrame(0,false,2500*ms,2500*ms,48000)==24000,"a head that never moves within 2 s falls back to wall time, continuously from 0");
  check(TransportTiming.followFrame(96000,true,300*ms,5000*ms,48000)==96000,"short stall after start: hold");
  check(TransportTiming.followFrame(96000,true,900*ms,5000*ms,48000)==96000+24000,"mid-playback stall: continue from the stalled frame, not from play() time");
  long prev=96000;boolean mono=true;for(long t=0;t<4000;t+=10){long f=TransportTiming.followFrame(96000,true,t*ms,5000*ms,48000);mono&=f>=prev&&f-prev<=480;prev=f;}check(mono,"stall fallback is continuous (no jump at the 400 ms threshold)");
  System.out.println("PASS: preview clock is monotonic within a playback, fresh per playback");
  System.out.println("PASS: continuous count-in/backing boundary, 16 tempo/meter combinations, 5 startup delays, timestamp mapping");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'TransportTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*[str(root/'src/com/jammi/studio'/f) for f in ['ClickTrack.java','TransportTiming.java']],str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.TransportTest'],check=True)
