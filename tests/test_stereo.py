from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class StereoTest {
 static class Track implements LiveMixer.Source {short[] data=new short[96000];float p=0,verb=0;boolean mute=false;public short[] pcm(){return data;}public float gain(){return 1;}public boolean muted(){return mute;}public int offsetMs(){return 0;}public float pan(){return p;}public float reverb(){return verb;}}
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 public static void main(String[] args){
  Track t=new Track();java.util.Arrays.fill(t.data,(short)1000);t.p=-1;LiveMixer m=new LiveMixer(new LiveMixer.Source[]{t});m.render(0,"Dry",0);check(m.left>700&&Math.abs(m.right)<.001,"hard left isolates channel");t.p=1;for(int i=1;i<10000;i++)m.render(i,"Dry",0);check(m.right>700&&Math.abs(m.left)<.1,"live pan moves to right");
  Track dry=new Track(),wet=new Track();dry.p=-1;wet.p=1;wet.verb=1;for(int i=0;i<4800;i++){dry.data[i]=wet.data[i]=(short)(10000*Math.sin(i*.08));}m=new LiveMixer(new LiveMixer.Source[]{dry,wet});double leftTail=0,rightTail=0;for(int i=0;i<96000;i++){m.render(i,"Room",0);if(i>6000){leftTail+=m.left*m.left;rightTail+=m.right*m.right;}check(Math.abs(m.left)<=30001&&Math.abs(m.right)<=30001,"stereo peaks bounded");}check(leftTail>1000&&rightTail>1000,"send feeds a stereo reverb return (Natural/Room sound; Dry is dry since the 0.11 sprint)");
  check(dry.data[100]==(short)(10000*Math.sin(100*.08)),"source unchanged");
  float peak=0;for(int i=0;i<720;i++)peak=Math.max(peak,Math.abs(ClickTrack.sample(i,90,4,.8f)));check(peak>17000,"audible default click amplitude");check(30000*.3f+peak/.8f<32767,"click has dedicated headroom");
  System.out.println("PASS: stereo separation, live pan, independent reverb send, bounded peaks, click level/headroom, source preservation");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'StereoTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(test),*[str(root/'src/com/jammi/studio'/f) for f in ['LiveMixer.java','StudioAudio.java','ClickTrack.java','Pcm.java','SmartMix.java','Loudness.java']]],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.StereoTest'],check=True)
