from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class LiveMixTest {
 static class Track implements LiveMixer.Source {short[] data=new short[30000];float level=1;boolean mute=false;int offset=0;Track(){java.util.Arrays.fill(data,(short)10000);}public short[] pcm(){return data;}public float gain(){return level;}public boolean muted(){return mute;}public int offsetMs(){return offset;}}
 static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
 public static void main(String[] args){Track t=new Track();LiveMixer m=new LiveMixer(new LiveMixer.Source[]{t});float last=m.sample(0,"Dry",0);check(last==10000,"unity initial gain");t.level=.2f;for(int f=1;f<5000;f++){float next=m.sample(f,"Dry",0);check(Math.abs(next-last)<20,"gain is smoothed (unity level: 10000 * .002 per sample)");last=next;}check(Math.abs(last-2000)<1,"gain changed without restarting transport");t.mute=true;for(int f=5000;f<10000;f++)last=m.sample(f,"Dry",0);check(Math.abs(last)<1,"mute is live");t.mute=false;for(int f=10000;f<15000;f++)last=m.sample(f,"Dry",0);check(Math.abs(last-2000)<1,"unmute is live");check(t.data[0]==10000,"source retained");Track shifted=new Track();java.util.Arrays.fill(shifted.data,(short)0);shifted.data[12000]=10000;LiveMixer timeline=new LiveMixer(new LiveMixer.Source[]{shifted});shifted.offset=-100;check(timeline.sample(7200,"Dry",0)==10000,"live negative offset moves transient earlier");shifted.offset=100;check(timeline.sample(16800,"Dry",0)==10000,"live positive offset moves transient later");System.out.println("PASS: live gain, click-free smoothing, mute/unmute without transport restart, original PCM unchanged");}
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'LiveMixTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(test),*[str(root/'src/com/jammi/studio'/n) for n in ['StudioAudio.java','LiveMixer.java','Pcm.java','SmartMix.java','Loudness.java']]],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.LiveMixTest'],check=True)
