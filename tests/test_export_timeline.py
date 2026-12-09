# P0 export (0.10.1): per-stage export timing, so a slow or vanished export shows which stage took the time.
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code=r'''package com.jammi.studio;
public class ExportTimelineTest {
 static long now=1000;
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 public static void main(String[] a){
  ExportTimeline t=new ExportTimeline(()->now);
  check(t.current().isEmpty()&&t.summary().equals("total 0.0s"),"empty timeline");
  t.stage("analysis");now+=9100;t.stage("video-frames");now+=80200;t.videoFrames=2055;
  check(t.current().equals("video-frames")&&t.ms("video-frames")==80200,"running stage counts up to now");
  t.stage("audio-mux");now+=6000;t.stage("verify");now+=100;t.finish();now+=5000;
  check(t.ms("analysis")==9100&&t.ms("audio-mux")==6000&&t.ms("verify")==100,"each stage ends when the next starts");
  check(t.ms("verify")==100,"finish() closes the last stage");
  String s=t.summary();
  check(s.startsWith("analysis 9.1s · video-frames 80.2s (25.6 fps) · audio-mux 6.0s · verify 0.1s · total"),"summary names every stage with video fps: "+s);
  t.stage("analysis");now+=900;t.finish();check(t.ms("analysis")==10000,"a repeated stage adds up");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'ExportTimelineTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(root/'src/com/jammi/studio/ExportTimeline.java'),str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.ExportTimelineTest'],check=True)
