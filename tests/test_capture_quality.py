# Sprint P1: genuine 4K recording where the hardware permits, camera processing evidence, preview steady-state fps.
# The owner's report: front camera, 1920x1080, encoder max height 3840 - "Do not advertise upscaled 1080p footage as
# native 4K" and "If native 4K capture is unsupported on a camera, clearly explain the limitation".
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
src_dir=root/'src/com/jammi/studio'
main=(src_dir/'MainActivity.java').read_text();cap=(src_dir/'VideoCapture.java').read_text();rep=(src_dir/'DiagReport.java').read_text();comp=(src_dir/'StageCompositor.java').read_text()
def guard(ok,why):
    if not ok: raise AssertionError(why)
    print('PASS: '+why)
guard('choice=CaptureSize.choose(offered,quality,encoder4k);width=choice.width;height=choice.height;' in cap,'camera: the recording size comes from CaptureSize (what the camera streams for video)')
guard('boolean encoder4k="4K".equals(quality)&&EncoderSetup.encoderFor(3840,2160)!=null;' in cap,'camera: 4K needs an H.264 encoder that accepts 3840x2160 at 30 fps')
guard('preview.getSurfaceTexture().setDefaultBufferSize(pv[0],pv[1]);' in cap and 'CaptureSize.previewFor(choice,' in cap,'camera: a 4K recording keeps a 1080p preview stream (guaranteed PREVIEW + RECORD pair)')
guard('Diag.log("camera","capture-size","choice",choice.toString(),"genuine",choice.genuine' in cap,'camera: the chosen size, and whether it is the quality asked for, is in diagnostics')
guard('Diag.log("camera","processing","state",processingState()' in cap and 'CaptureResult.NOISE_REDUCTION_MODE' in cap and 'CaptureResult.EDGE_MODE' in cap and 'CaptureResult.SCALER_CROP_REGION' in cap,'camera: the processing the camera really applied (noise reduction, edge, crop, focus) is logged per take')
guard('if(hqProcessing)highQualityProcessing();restoreLook();' in cap and 'videoCapture.hqProcessing=exportTier()==ExportPlan.Tier.DEVELOPER&&' in main,'camera: high-quality processing is a Dev Test A/B only; default requests are unchanged')
guard('videoCapture=new VideoCapture(this,p,frontCamera,template);videoCapture.quality=captureQuality();' in main,'recording quality is passed to the camera')
guard('return java.util.Arrays.asList(CaptureSize.QUALITIES).contains(q)?q:"1080p";' in main,'recording quality defaults to 1080p (as before)')
guard('boolean blocked=option.equals("4K")&&missing!=null;' in main and 'say("4K not available on the "+(frontCamera?"front":"rear")+" camera: "+missing);' in main,'Scene sheet: 4K cannot be chosen where the camera cannot record it, and says why')
guard('4K recording: ").append(missing == null ? "available (3840x2160 at 30 fps)" : "not available: " + missing)' in rep,'diagnostics: per camera video sizes and 4K availability with the reason')
guard('NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES' in rep and 'EDGE_AVAILABLE_EDGE_MODES' in rep,'diagnostics: per camera processing modes')
guard('"steadyFps", steadyFps(), "lateFrames", lateFrames, "worstLateMs", worstLateMs, "worstGapMs", worstGapMs,' in comp,'preview: steady-state fps (start-up excluded), late frames and the longest frame gap are logged')

code=r'''package com.jammi.studio;
import java.util.*;
public class CaptureTest {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 static final int F30=33_333_333,F60=16_666_666,F15=66_666_666;
 // 0.9-0.11 selection, kept verbatim for the comparison
 static int[] old(int[][] sizes){int[] sel=null;for(int[] c:sizes){int longer=Math.max(c[0],c[1]),shorter=Math.min(c[0],c[1]);if(longer>1920||shorter>1080)continue;if(Math.abs(longer*9-shorter*16)>longer/20)continue;if(sel==null||c[0]*c[1]>sel[0]*sel[1])sel=c;}if(sel==null)for(int[] c:sizes)if(c[0]==1280&&c[1]==720)sel=c;if(sel==null)sel=sizes[0];return new int[]{sel[0],sel[1]};}
 public static void main(String[] a){
  int[][] rear={{4000,3000,F30},{3840,2160,F30},{3264,2448,F30},{2560,1440,F30},{1920,1440,F30},{1920,1080,F60},{1600,1200,F30},{1280,720,F60},{640,480,F30}};
  int[][] front={{4000,3000,F30},{3264,2448,F30},{1920,1440,F30},{1920,1080,F30},{1280,720,F30},{720,480,F30}};
  int[][] slow4k={{3840,2160,F15},{1920,1080,F30},{1280,720,F30}};
  int[][] view={{3840,2160,F30},{2560,1440,F30},{1920,1080,F60},{1440,1080,F60},{1280,720,F60}};
  CaptureSize.Choice c=CaptureSize.choose(rear,"4K",true);
  System.out.println("MEASURE|rear 4K: "+c+" preview "+Arrays.toString(CaptureSize.previewFor(c,view)));
  check(c.genuine&&c.width==3840&&c.height==2160&&c.quality().equals("4K"),"rear camera with a 3840x2160 30 fps stream and a 4K encoder records genuine 4K");
  check(Arrays.equals(CaptureSize.previewFor(c,view),new int[]{1920,1080}),"a 4K recording previews at 1920x1080 (not a second 4K stream)");
  CaptureSize.Choice f=CaptureSize.choose(front,"4K",true);
  System.out.println("MEASURE|front 4K asked: "+f);
  check(!f.genuine&&f.width==1920&&f.height==1080&&f.quality().equals("1080p")&&f.note.contains("no 3840x2160 stream"),"front camera without a 4K stream records 1080p and says why (never called 4K)");
  CaptureSize.Choice s=CaptureSize.choose(slow4k,"4K",true);
  check(!s.genuine&&s.height==1080&&s.note.contains("below 30 fps"),"a 4K stream below 30 fps is not used (timing and stability first)");
  CaptureSize.Choice e=CaptureSize.choose(rear,"4K",false);
  check(!e.genuine&&e.height==1080&&e.note.contains("encoder"),"without a 4K-capable encoder the take is 1080p and the reason names the encoder");
  check(CaptureSize.why4kMissing(rear,true)==null&&CaptureSize.genuine4k(rear,true)&&!CaptureSize.genuine4k(front,true),"4K availability per camera");
  check(Arrays.equals(CaptureSize.previewFor(CaptureSize.choose(rear,"1080p",true),view),new int[]{1920,1080}),"1080p keeps preview = recording size (unchanged)");
  CaptureSize.Choice hd=CaptureSize.choose(rear,"720p",true);
  check(hd.width==1280&&hd.height==720&&hd.genuine,"720p records 1280x720");
  // 1080p must equal the old selection on every table, including odd ones
  Random r=new Random(5);int[][] pool={{3840,2160},{2560,1440},{1920,1080},{1920,1088},{1920,1440},{1600,900},{1440,1080},{1280,720},{1280,960},{960,540},{800,600},{720,480},{640,360},{352,288},{176,144}};
  for(int k=0;k<500;k++){List<int[]> t=new ArrayList<>();for(int[] z:pool)if(r.nextInt(3)>0)t.add(new int[]{z[0],z[1],r.nextBoolean()?F30:F15});if(t.isEmpty())continue;Collections.shuffle(t,r);int[][] tab=t.toArray(new int[0][]);CaptureSize.Choice n=CaptureSize.choose(tab,"1080p",r.nextBoolean());int[] o=old(tab);if(n.width!=o[0]||n.height!=o[1])throw new AssertionError("1080p differs from 0.11 on "+Arrays.deepToString(tab)+": "+n+" vs "+Arrays.toString(o));}
  check(true,"1080p picks exactly what 0.9-0.11 picked (500 random camera size tables)");
  check(!ExportPlan.available("4K",1920,3840)&&ExportPlan.available("4K",3840,3840),"export offers 4K only for 4K recordings (a 1080p take is never upscaled and called 4K)");
 }
}'''
with tempfile.TemporaryDirectory() as d:
    test=Path(d)/'CaptureTest.java';test.write_text(code)
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(src_dir/'CaptureSize.java'),str(src_dir/'ExportPlan.java'),str(src_dir/'VideoSpec.java'),str(test)],check=True)
    subprocess.run(['java','-cp',d,'com.jammi.studio.CaptureTest'],check=True)
