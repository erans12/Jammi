"""Run the shipping Java mix/WAV methods in a host JVM, without Android UI stubs."""
from pathlib import Path
import subprocess, tempfile, sys
source = Path(__file__).resolve().parents[1] / 'src/com/jammi/studio/MainActivity.java'
s = source.read_text()
def method(prefix):
 start = s.index(prefix); brace=s.index('{',start); level=1; end=brace+1
 while level:
  if s[end]=='{':level+=1
  elif s[end]=='}':level-=1
  end+=1
 return s[start:end]
body='''package com.jammi.studio;import java.util.*;import java.nio.*;
public class AudioChecks {
 static final int RATE=48000; ArrayList<Take> takes=new ArrayList<>();String preset="Dry";float effectMix=1;
 static class Take implements LiveMixer.Source {public short[] pcm(){return data;}public float gain(){return gain;}public boolean muted(){return mute||archived||excluded;}public int offsetMs(){return offset;}float reverb=0;short[] data;float gain=1;int offset=0;boolean mute=false,archived=false,excluded=false;}
 static void check(boolean x,String m){if(!x)throw new AssertionError(m);}
'''+method(' int mixLength(')+method(' short[] mix(')+method(' static byte[] wav(')+'''
 public static void main(String[] args){AudioChecks a=new AudioChecks();
 Take t=new Take();t.data=new short[]{100,-200,300};a.takes.add(t);
 check(Arrays.equals(new short[]{50,50,-100,-100,150,150},a.mix(true)),"dry headroom");
 t.archived=true;check(a.mix(true).length==0,"archived version excluded");t.archived=false;t.excluded=true;check(a.mix(true).length==0,"retake backing excludes old version");t.excluded=false;t.offset=1;short[] x=a.mix(false);check(x.length==102&&x[96]==50,"positive offset");
 t.offset=-1;check(a.mix(false).length==0,"negative trim");t.offset=0;
 t.mute=true;check(a.mix(true)[0]==0,"mute");t.mute=false;t.gain=.5f;
 check(a.mix(false)[0]==25,"gain");t.gain=1;
 for(String preset:new String[]{"Room","Echo","Warm","Hall"}){a.preset=preset;check(a.mix(true).length==288006,"tail "+preset);check(Arrays.equals(t.data,new short[]{100,-200,300}),"source intact");}
 a.preset="Room";a.effectMix=0;check(a.mix(true)[0]==50,"zero effect amount");a.effectMix=1;
 a.preset="Dry";t.data=new short[]{30000,-30000};Take b=new Take();b.data=t.data.clone();a.takes.add(b);x=a.mix(true);check(x[0]==30000&&x[1]==30000&&x[2]==-30000,"overflow protection");
 byte[] wav=wav(x);ByteBuffer buf=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
 check(wav.length==52&&buf.getInt(24)==48000&&buf.getShort(34)==16&&buf.getInt(40)==8&&buf.getShort(22)==2&&buf.getInt(28)==192000,"WAV header");
 System.out.println("PASS: dry PCM, offsets, mute, gain, 4 presets, untouched source, clipping and WAV");
 }
}'''
with tempfile.TemporaryDirectory() as folder:
 f=Path(folder)/'AudioChecks.java';f.write_text(body)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',folder,str(f),str(source.parent/'StudioAudio.java'),str(source.parent/'LiveMixer.java')],check=True)
 subprocess.run(['java','-cp',folder,'com.jammi.studio.AudioChecks'],check=True)
