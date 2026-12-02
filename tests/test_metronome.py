from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class ClickTrackTest {
 static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);}
 public static void main(String[] args){
 for(int bpm:new int[]{40,90,137,240})for(int meter:new int[]{2,3,4,6}){
  for(int beat=0;beat<700;beat++){
   long start=ClickTrack.beatFrame(beat,bpm);
   check(Math.abs(start-beat*48000*60.0/bpm)<=.50001,"no tempo drift");
   check(ClickTrack.sample(start+1000,bpm,meter,1)==0,"silence between clicks");
   check(ClickTrack.sample(start+64,bpm,meter,1)!=0,"beat onset");
   check(ClickTrack.sample(start+64,bpm,meter,0)==0,"zero volume");
  }
  check(ClickTrack.sample(64,bpm,meter,1)!=ClickTrack.sample(ClickTrack.beatFrame(1,bpm)+64,bpm,meter,1),"accent");
 }
 check(ClickTrack.monitor((short)30000,0,90,4,0)==30000,"dry monitor unchanged");
 for(int i=0;i<1000;i++){
  short positive=ClickTrack.monitor((short)32760,i,90,4,1);
  short negative=ClickTrack.monitor((short)-32760,i,90,4,1);
  check(positive>0&&negative<0,"no integer wraparound");
 }
 System.out.println("PASS: 11,200 beat boundaries; fractional BPM drift, accents, silence, level, monitor clipping");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'ClickTrackTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(root/'src/com/jammi/studio/ClickTrack.java'),str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.ClickTrackTest'],check=True)
source=(root/'src/com/jammi/studio/MainActivity.java').read_text()
a=source.index(' Mastering.Renderer mixRenderer(');b=source.index(' void playAll',a)
assert 'ClickTrack' not in source[a:b], 'click must never enter the saved mix'
for n in ['Mastering.java','LiveMixer.java','StudioAudio.java','TruePeakLimiter.java','Wav.java']:
 assert 'ClickTrack' not in (root/'src/com/jammi/studio'/n).read_text(), 'click must never enter the saved mix: '+n
print('PASS: click synthesis isolated from export mix path')
