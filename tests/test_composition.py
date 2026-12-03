"""One coordinate system for live camera, overlay, preview and export (Composition)."""
from pathlib import Path
import subprocess, tempfile, sys
root = Path(__file__).resolve().parents[1]
src = root / 'src/com/jammi/studio'
code = r'''package com.jammi.studio;
public class CompTest{static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
 public static void main(String[] a){
  for(float[] cuts:new float[][]{{0,.5f,1},{0,.3f,.7f,1},{0,.25f,.5f,.75f,1}}){int last=cuts.length-2;
   for(int[] canvas:new int[][]{{1080,1920},{1080,2340},{720,1280},{1440,2560}}){int W=canvas[0],H=canvas[1];
    int covered=0;int prevRight=-1;
    for(int s=0;s<=last;s++){Composition.Placement p=Composition.shared(W,H,cuts,s,false),m=Composition.shared(W,H,cuts,s,true);
     check(p.clipLeft==m.clipLeft&&p.clipRight==m.clipRight&&p.featherStart==m.featherStart,"mirror flips the picture, never the slot");
     check(m.mirror&&!p.mirror,"mirror flag carried");
     check(p.frameW*16==p.frameH*9||Math.abs(p.frameW*16-p.frameH*9)<=16,"full 9:16 frame, not squeezed");
     check(p.clipLeft>=p.frameX&&p.clipRight<=p.frameX+p.frameW,"clip inside the frame");
     if(s>0)check(p.clipLeft<prevRight,"neighbouring slots overlap by the feather (no gap)");
     check(s==0||p.featherWidth>0,"soft seam on every inner edge");prevRight=p.clipRight;}
    Composition.Placement first=Composition.shared(W,H,cuts,0,false),lastP=Composition.shared(W,H,cuts,last,false);
    check(first.clipLeft==first.frameX&&lastP.clipRight==first.frameX+first.frameW,"slots cover the whole frame");}}
  System.out.println("PASS: composition geometry for 2-4 slots on 4 canvas sizes: full-frame, no gaps, feathered seams, mirror flips picture not slots");
 }}'''
with tempfile.TemporaryDirectory() as d:
    t = Path(d) / 'CompTest.java'; t.write_text(code)
    subprocess.run(['java', '-jar', sys.argv[1], '-8', '-nowarn', '-d', d, str(t), str(src / 'Composition.java'), str(src / 'SceneLayout.java')], check=True)
    subprocess.run(['java', '-cp', d, 'com.jammi.studio.CompTest'], check=True)
