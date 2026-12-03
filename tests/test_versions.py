from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1];src=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def extract(prefix):
 a=src.index(prefix);i=src.index('{',a)+1;depth=1
 while depth:
  if src[i]=='{':depth+=1
  elif src[i]=='}':depth-=1
  i+=1
 return src[a:i]
code='package com.jammi.studio;import java.util.*;public class VersionsTest {ArrayList<Take> takes=new ArrayList<>();boolean sharedStage=true;int sceneSlots=2;'+extract(' static class Take ')+extract(' int activeTakeCount(')+extract(' int nextSceneSlot(')+extract(' void selectVersion(')+'''
static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}public static void main(String[] args){VersionsTest v=new VersionsTest();Take old=new Take(),fresh=new Take(),other=new Take();old.sceneSlot=0;old.data=Pcm.of(new short[]{123});fresh.sceneSlot=0;fresh.data=Pcm.of(new short[]{456});fresh.archived=true;other.sceneSlot=1;other.data=Pcm.of(new short[]{789});v.takes.add(old);v.takes.add(fresh);v.takes.add(other);check(v.activeTakeCount()==2&&v.nextSceneSlot()==-1,"versions do not consume positions");v.selectVersion(fresh);check(old.archived&&!fresh.archived&&!other.archived,"switch affects only one position");check(old.data.get(0)==123&&fresh.data.get(0)==456,"original versions preserved");check(old.muted()&&!fresh.muted(),"archived version cannot sound");fresh.excluded=true;check(fresh.muted(),"retake excluded from backing");fresh.excluded=false;v.selectVersion(old);check(!old.archived&&fresh.archived,"restore original");v.sharedStage=false;check(v.nextSceneSlot()==2,"panel mode gets independent slot");System.out.println("PASS: retake versions, original preservation, selection isolation, excluded backing and independent positions");}}
'''
with tempfile.TemporaryDirectory() as d:
 f=Path(d)/'VersionsTest.java';f.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(f),*[str(root/'src/com/jammi/studio'/n) for n in ['LiveMixer.java','StudioAudio.java','Pcm.java','SmartMix.java','Loudness.java']]],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.VersionsTest'],check=True)
