from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class SceneTest {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 public static void main(String[] args){for(int slots=2;slots<=5;slots++)for(int[] size:new int[][]{{720,1280},{640,700},{1080,1920}}){float[] cuts=SceneLayout.equal(slots);int[] fit=SceneLayout.fit(size[0],size[1]);int previous=fit[0],sum=0;for(int i=0;i<slots;i++){int[] zone=SceneLayout.region(size[0],size[1],cuts[i],cuts[i+1]);check(zone[0]==previous,"adjacent zones have no gaps or overlaps");check(zone[1]==fit[1]&&zone[3]==fit[3],"full scene height retained");previous=zone[0]+zone[2];sum+=zone[2];}check(sum==fit[2],"all pixels covered");check(Math.abs(fit[2]*16.0/9-fit[3])<2,"portrait aspect preserved");}int[] left=SceneLayout.region(720,1280,0,.42f),right=SceneLayout.region(720,1280,.42f,1);check(left[2]+right[2]==720,"edited boundary preserves coverage");System.out.println("PASS: shared-scene full-frame geometry, portrait fit, mask coverage and editable boundaries");}
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'SceneTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(test),str(root/'src/com/jammi/studio/SceneLayout.java')],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.SceneTest'],check=True)
