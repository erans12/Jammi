from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code="""package com.jammi.studio;
public class VideoTimingTest {
 static void eq(long a,long b){if(a!=b)throw new AssertionError(a+" != "+b);}
 public static void main(String[] args){
  eq(VideoTimeline.monotonicNs(12000000L,9000000000L,12000000000L),9000000000L);
  eq(VideoTimeline.leadMs(9000000000L,9100000000L,0),-100);
  eq(VideoTimeline.leadMs(9000000000L,9100000000L,24000),400);
  for(int latency:new int[]{0,30,150,400}){
   long input=9000000000L,video=input+73000000L,output=input+latency*1000000L;
   int trim=TransportTiming.trimFrames(input,output,48000);
   long lead=VideoTimeline.leadMs(input,video,trim);
   eq(video+lead*1000000L,output+1000000000L);
  }
  System.out.println("PASS: camera/audio clock mapping, first-frame lag, count-in and Bluetooth startup offsets");
 }
}"""
with tempfile.TemporaryDirectory() as d:
 f=Path(d)/'VideoTimingTest.java';f.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(f),*[str(root/'src/com/jammi/studio'/n) for n in ['VideoTimeline.java','TransportTiming.java','ClickTrack.java']]],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.VideoTimingTest'],check=True)
