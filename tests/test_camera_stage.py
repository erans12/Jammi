# 0.11 design8 (owner brief "Camera-first stage + bold controls"): the record stage is the largest complete 9:16 frame,
# full width whenever the height allows, and the camera preview, the previous-take overlay, the scene guides and the
# exported 1080x1920 frame keep one set of composition coordinates. Foregrounds on the solid function colours are chosen
# by measured WCAG contrast (labels >= 4.5:1, icons >= 3:1).
from pathlib import Path
import re,tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
cols={k:int(v,16) for k,v in re.findall(r'\b(REC|PLAYC|MIXC|SCENEC|TEMPOC|SYNCC|MICC|OKC)=0x([0-9a-f]{8})',main)}
want={'REC':0xffff453a,'PLAYC':0xff3478f6,'MIXC':0xff8957e5,'SCENEC':0xff0891b2,'TEMPOC':0xfff9bf36,'SYNCC':0xfff97316,'MICC':0xffec4899,'OKC':0xff20b981}
for k,v in want.items():
    if cols.get(k)!=v:print('FAIL: owner colour %s is not #%06X'%(k,v&0xffffff));sys.exit(1)
code=r'''package com.jammi.studio;
public class CameraStageTest {
 static int fails=0;static void check(boolean ok,String why){if(!ok){fails++;System.out.println("FAIL: "+why);}}
 static int camW(int vw,int vh){float fit=Math.min(vw/1080f,vh/1920f);return Math.round(1080*fit);} // VideoCapture.transform: fit the 1080x1920 (rotated) buffer, keep proportions
 static int camH(int vw,int vh){float fit=Math.min(vw/1080f,vh/1920f);return Math.round(1920*fit);}
 public static void main(String[] a){
  // measured from the owner's 709 px screenshots (Redmi Note 15 Pro+): before, Jammi's camera image was 472 px wide (67%);
  // usable height between the status bar (~90 px) and the 3-button bar (~86 px) is ~1360 px; header 52 dp ~ 94 px
  int[] r=StageFrame.place(709,1360,94);
  System.out.println("MEASURE|redmi-screenshot-viewport|before 472/709 px = 66.6%|after "+r[2]+"x"+r[3]+" at y="+r[1]+" = "+String.format(java.util.Locale.US,"%.1f",100.0*r[2]/709)+"% of the width, header above the frame: "+(r[1]>=94));
  check(r[2]==709&&r[3]==1260,"Redmi screenshot viewport: the camera frame is the full 709 px width (needs 1260 px of height)");
  int n=0;
  for(int w=300;w<=1600;w+=7)for(int h=400;h<=3400;h+=13)for(int head:new int[]{0,94,150}){
   int[] f=StageFrame.place(w,h,head);int x=f[0],y=f[1],fw=f[2],fh=f[3];n++;
   String at=" ("+w+"x"+h+" header "+head+": "+fw+"x"+fh+" at "+x+","+y+")";
   check(x>=0&&y>=0&&x+fw<=w&&y+fh<=h,"frame inside the area"+at);
   check(Math.abs(fw*16L-fh*9L)<=16,"frame is 9:16 within 1 px, never stretched"+at);
   if(Math.round(w*16f/9)<=h)check(fw==w&&x==0,"full width whenever the height allows"+at);else check(fh==h,"shorter area: limited by its height, as large as possible"+at);
   check(y==Math.max(0,Math.min(head,h-fh)),"header above the frame when there is room, over its top edge otherwise"+at);
   int[] s=SceneLayout.fit(fw,fh);check(Math.abs(s[0])<=1&&Math.abs(s[1])<=1&&Math.abs(s[2]-fw)<=1&&Math.abs(s[3]-fh)<=1,"scene guides and overlay span the whole stage: no bars"+at);
   check(Math.abs(camW(fw,fh)-fw)<=1&&Math.abs(camH(fw,fh)-fh)<=1,"camera preview fills the stage without crop or bars"+at);
   float[] cuts={0,1/3f,2/3f,1};
   for(int slot=0;slot<3;slot++){Composition.Placement p=Composition.shared(fw,fh,cuts,slot,false),e=Composition.shared(1080,1920,cuts,slot,false);
    check(Math.abs((p.clipLeft-p.frameX)/(float)p.frameW-(e.clipLeft-e.frameX)/1080f)<=1.5f/p.frameW+1f/1080&&Math.abs((p.clipRight-p.frameX)/(float)p.frameW-(e.clipRight-e.frameX)/1080f)<=1.5f/p.frameW+1f/1080,"slot "+(slot+1)+" boundaries on stage = export 1080x1920"+at);}
   if(fails>20){System.out.println("too many failures");System.exit(1);}
  }
  System.out.println("checked "+n+" viewports");
  String[] names={"REC","PLAYC","MIXC","SCENEC","TEMPOC","SYNCC","MICC","OKC"};int[] fills={0xffff453a,0xff3478f6,0xff8957e5,0xff0891b2,0xfff9bf36,0xfff97316,0xffec4899,0xff20b981};
  String iconWhite="REC PLAYC MIXC SCENEC MICC",textWhite="MIXC";
  for(int i=0;i<fills.length;i++){int icon=Ink.icon(fills[i]),text=Ink.text(fills[i]);double ri=Ink.ratio(icon,fills[i]),rt=Ink.ratio(text,fills[i]),other=Ink.ratio(text==Ink.WHITE?Ink.DARK:Ink.WHITE,fills[i]);
   System.out.println(String.format(java.util.Locale.US,"MEASURE|%s #%06X|icon %s %.2f:1|label %s %.2f:1 (other %.2f:1)",names[i],fills[i]&0xffffff,icon==Ink.WHITE?"white":"dark",ri,text==Ink.WHITE?"white":"dark",rt,other));
   check(ri>=3,names[i]+": icon contrast >= 3:1");
   check(rt>=4.5||rt>=other,names[i]+": label contrast >= 4.5:1, or the best of white and dark where neither reaches it");
   check((icon==Ink.WHITE)==iconWhite.contains(names[i]),names[i]+": icon ink white/dark as measured");
   check((text==Ink.WHITE)==(" "+textWhite+" ").contains(" "+names[i]+" "),names[i]+": label ink white/dark as measured");
  }
  check(Ink.ratio(Ink.text(0xff3478f6),0xff3478f6)<4.5,"play blue: no foreground reaches 4.5:1 (reported limitation)");
  if(fails>0)System.exit(1);System.out.println("PASS: camera-first stage geometry and measured control contrast");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'CameraStageTest.java';test.write_text(code)
 src=[str(root/'src/com/jammi/studio'/f) for f in ['StageFrame.java','Ink.java','SceneLayout.java','Composition.java']]
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.CameraStageTest'],check=True)
