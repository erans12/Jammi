from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code="""package com.jammi.studio;
public class ExportPlanTest {
 static void ok(boolean c,String m){if(!c)throw new AssertionError(m);}
 public static void main(String[] args){
  ExportPlan full=ExportPlan.full();ok(full.width==1080&&full.height==1920&&!full.watermark&&full.maxMs==Long.MAX_VALUE,"0.9.x export unchanged: "+full);
  // Free: 480p only, 30 s, watermark, whatever was chosen
  ExportPlan f=ExportPlan.choose(ExportPlan.Tier.FREE,"1080p",1920,1920);ok(f.width==480&&f.height==854&&f.watermark&&f.maxMs==30000&&!f.note.isEmpty(),"free "+f);
  ok(f.lengthMs(45000)==30000&&f.lengthMs(12000)==12000,"free length limit");
  // Premium / Developer: chosen quality, no limit, no watermark
  for(ExportPlan.Tier t:new ExportPlan.Tier[]{ExportPlan.Tier.PREMIUM,ExportPlan.Tier.DEVELOPER}){
   ExportPlan p=ExportPlan.choose(t,"720p",1920,1920);ok(p.width==720&&p.height==1280&&!p.watermark&&p.maxMs==Long.MAX_VALUE,"720p "+p);
   ExportPlan k=ExportPlan.choose(t,"4K",1920,3840);ok(k.preset.equals("1080p")&&!k.note.isEmpty(),"4K from 1080p recording never upscales: "+k);
   ExportPlan k4=ExportPlan.choose(t,"4K",3840,3840);ok(k4.width==2160&&k4.height==3840,"4K from 4K recording "+k4);
   ExportPlan cap=ExportPlan.choose(t,"1080p",1920,1280);ok(cap.preset.equals("720p"),"encoder limit falls back gracefully: "+cap);
  }
  ok(ExportPlan.Tier.parse("nonsense")==ExportPlan.Tier.DEVELOPER&&ExportPlan.Tier.parse("FREE")==ExportPlan.Tier.FREE,"tier parse");
  // size estimate: 60 s at 1080p = (16 + 0.32) Mbit/s * 60 s / 8 = 122.4 MB
  ok(ExportPlan.choose(ExportPlan.Tier.DEVELOPER,"1080p",1920,1920).estimateBytes(60000)==122_400_000L,"estimate");
  ok(f.estimateBytes(60000)==(4_000_000L+320_000)*30000/8000,"free estimate uses 30 s");
  // watermark stays in the bottom-right corner, clear of every slot centre (vertical middle of the frame)
  for(int[] s:new int[][]{{480,854},{720,1280},{1080,1920},{2160,3840}}){int[] r=ExportPlan.watermarkRect(s[0],s[1]);ok(r[0]+r[2]<s[0]&&r[1]+r[3]<s[1]&&r[1]>s[1]*0.85,"mark inside frame, bottom band: "+java.util.Arrays.toString(r));}
  // the audio of a Free export is cut at the limit
  short[] pcm=new short[48000*2*40];PcmStream l=PcmStream.limit(PcmStream.of(pcm,2),30000*48);ok(l.frames()==1440000,"limit frames");short[] buf=new short[4096];long got=0;int n;while((n=l.read(buf,2048))>0)got+=n;ok(got==1440000,"read "+got);
  System.out.println("PASS: export plans (Free 480p/30 s/mark, Premium/Developer 720p-1080p, no 4K upscaling, encoder fallback), size estimate, watermark placement, audio limit");
 }
}"""
with tempfile.TemporaryDirectory() as d:
 f=Path(d)/'ExportPlanTest.java';f.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(f),*[str(root/'src/com/jammi/studio'/n) for n in ['ExportPlan.java','VideoSpec.java','PcmStream.java']]],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.ExportPlanTest'],check=True)
