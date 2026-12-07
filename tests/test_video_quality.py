from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code="""package com.jammi.studio;
public class VideoQualityTest {
 static void ok(boolean c,String m){if(!c)throw new AssertionError(m);}
 public static void main(String[] args){
  ok(VideoSpec.bitrate(1080,1920)==16000000,"1080p portrait 16 Mbit/s");
  ok(VideoSpec.bitrate(1920,1080)==16000000,"1080p landscape 16 Mbit/s");
  ok(VideoSpec.bitrate(720,1280)==8000000,"720p 8 Mbit/s");
  ok(VideoSpec.bitrate(480,854)==4000000,"480p 4 Mbit/s");
  ok(VideoSpec.bitrate(2160,3840)==45000000,"4K 45 Mbit/s");
  // 10 s at 30 fps, 16 Mbit/s: 66,667 bytes a frame
  long[] pts=new long[300];for(int i=0;i<300;i++)pts[i]=i*33333L;
  VideoSpec.Stats s=VideoSpec.measure(pts,300,300L*66667);
  ok(Math.abs(s.fps-30)<0.01,"fps "+s.fps);ok(Math.abs(s.mbps-16)<0.05,"mbps "+s.mbps);ok(s.dropped==0,"no drops "+s.dropped);
  // the owner's 0.9.8 export: 1359 frames, 45.3 s, 3.84 Mbit/s average
  long[] o=new long[1359];for(int i=0;i<1359;i++)o[i]=i*33333L;
  VideoSpec.Stats owner=VideoSpec.measure(o,1359,(long)(3.84e6/8*45.3));ok(owner.mbps<4&&owner.mbps>3.7,"owner rate "+owner.mbps);
  // 3 frames missing after frame 100 (one gap of 4 intervals) and 1 after frame 200; unsorted input
  long[] d=new long[296];int n=0;for(int i=0;i<300;i++){if(i>100&&i<=103)continue;if(i==201)continue;d[n++]=i*33333L;}
  long t=d[5];d[5]=d[250];d[250]=t;
  VideoSpec.Stats g=VideoSpec.measure(d,n,1000);ok(g.dropped==4,"dropped "+g.dropped);ok(Math.round(g.maxGapMs)==133,"max gap "+g.maxGapMs);
  // variable frame rate camera in a dim room: 15 fps is not 'dropped' when every interval is the same
  long[] v=new long[150];for(int i=0;i<150;i++)v[i]=i*66667L;VideoSpec.Stats vs=VideoSpec.measure(v,150,1);ok(vs.dropped==0&&Math.abs(vs.fps-15)<0.01,"15 fps "+vs);
  ok(VideoSpec.measure(new long[1],1,10).frames==1,"single frame");
  // 4-take live preview with decoders slower than real time: each pass only 2 takes get a new frame (33 ms of video
  // each) while the clock moves 33 ms. A fixed 0..3 order froze takes 3 and 4 (0.10 E2E run 12); lag-first must not.
  for(int mode=0;mode<2;mode++){
   long[] shown={0,0,0,0};long clock=0;long[] want=new long[4];
   for(int pass=0;pass<300;pass++){clock+=33333;for(int i=0;i<4;i++)want[i]=clock;
    int[] ord=mode==0?new int[]{0,1,2,3}:VideoSpec.decodeOrder(want,shown);
    for(int k=0;k<2;k++){int i=ord[k];if(shown[i]<want[i])shown[i]+=33333;}}
   long min=Long.MAX_VALUE,max=0;for(long x:shown){min=Math.min(min,x);max=Math.max(max,x);}
   if(mode==0)ok(min==0,"fixed order reproduces the frozen takes "+java.util.Arrays.toString(shown));
   else ok(min>4000000&&max-min<=33333,"lag-first: every take advances and stays within one frame of the others "+java.util.Arrays.toString(shown));
  }
  long N=Long.MIN_VALUE;
  ok(java.util.Arrays.equals(VideoSpec.decodeOrder(new long[]{5000000,5000000,5000000,5000000},new long[]{4900000,-1,3000000,4000000}),new int[]{1,2,3,0}),"no picture first, then largest lag");
  ok(java.util.Arrays.equals(VideoSpec.decodeOrder(new long[]{N,1000000,1000000},new long[]{0,900000,900000}),new int[]{1,2,0}),"takes without a target last, ties keep take order");
  System.out.println("PASS: 4-take live preview decode order keeps every take moving when decoders are slower than real time");
  System.out.println("PASS: video targets 4/8/16/45 Mbit/s, measured bitrate, fps and dropped frames (owner's 3.84 Mbit/s export reproduced)");
 }
}"""
with tempfile.TemporaryDirectory() as d:
 f=Path(d)/'VideoQualityTest.java';f.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(f),str(root/'src/com/jammi/studio/VideoSpec.java')],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.VideoQualityTest'],check=True)
main=(root/'src/com/jammi/studio/SessionExport.java').read_text()+(root/'src/com/jammi/studio/CaptureEncoder.java').read_text()
setup=(root/'src/com/jammi/studio/EncoderSetup.java').read_text()
cap=(root/'src/com/jammi/studio/VideoCapture.java').read_text()
assert 'EncoderSetup.create("export"' in main and 'EncoderSetup.create("capture"' in main, 'capture and export use EncoderSetup'
assert 'BITRATE_MODE_CBR' in setup and 'AVCProfileHigh' in setup and 'COLOR_STANDARD_BT709' in setup and 'tuned-format-refused' in setup, 'explicit bitrate mode, High profile, BT.709 with logged fallback'
assert 'CONTROL_AE_TARGET_FPS_RANGE' in cap and 'fixedFps();' in cap, 'camera asks for a fixed 30 fps range'
print('PASS: encoders use explicit bitrate mode / High profile / BT.709 export tags with fallback; camera fixed 30 fps')
