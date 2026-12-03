"""Run the shipping Java mix / mastering / WAV path in a host JVM, without Android UI stubs."""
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
body='''package com.jammi.studio;import java.util.*;import java.nio.*;import java.io.*;
public class AudioChecks {
 static final int RATE=48000; ArrayList<Take> takes=new ArrayList<>();String preset="Dry";float effectMix=1;int bpm=90;
 static class Take implements LiveMixer.Source {public Pcm audio(){return data;}public float gain(){return gain;}public boolean muted(){return mute||archived||excluded;}public int offsetMs(){return offset;}float reverb=0;Pcm data;float gain=1;int offset=0;boolean mute=false,archived=false,excluded=false;public float reverb(){return reverb;}}
 static void check(boolean x,String m){if(!x)throw new AssertionError(m);}
 void applySmartMix(){} // Smart Mix is measured in test_smartmix.py; here takes are plain sources
 short[] raw(){Mastering.Renderer r=mixRenderer(takes);r.start();short[] out=new short[(int)r.frames()*2];float[] f=new float[2];for(int i=0;i<r.frames();i++){r.next(f);out[i*2]=(short)Math.round(f[0]);out[i*2+1]=(short)Math.round(f[1]);}return out;}
'''+method(' int mixLength(')+method(' Mastering.Renderer mixRenderer(')+'''
 public static void main(String[] args)throws Exception{AudioChecks a=new AudioChecks();
 short[] src={100,-200,300};Take t=new Take();t.data=Pcm.of(src);a.takes.add(t);
 check(Arrays.equals(new short[]{100,100,-200,-200,300,300},a.raw()),"dry unity gain, both channels");
 t.archived=true;check(a.raw().length==0,"archived version excluded");t.archived=false;t.excluded=true;check(a.raw().length==0,"retake backing excludes old version");t.excluded=false;t.offset=1;short[] x=a.raw();check(x.length==102&&x[96]==100,"positive offset");
 t.offset=-1;check(a.raw().length==0,"negative trim");t.offset=0;
 t.mute=true;check(a.raw()[0]==0,"mute");t.mute=false;t.gain=.5f;
 check(a.raw()[0]==50,"gain");t.gain=1;
 for(String preset:new String[]{"Room","Echo","Warm","Hall"}){a.preset=preset;check(a.raw().length==288006,"tail "+preset);check(src[0]==100&&src[1]==-200&&src[2]==300,"source intact");}
 a.preset="Room";a.effectMix=0;check(a.raw()[0]==100,"zero effect amount");a.effectMix=1;
 a.preset="Dry";Take b=new Take();short[] loud=new short[48000*3];for(int i=0;i<loud.length;i++)loud[i]=(short)(i%96<48?30000:-30000);t.data=Pcm.of(loud);b.data=Pcm.of(loud.clone());a.takes.add(b);
 Mastering.Renderer r=a.mixRenderer(a.takes);PcmStream m=Mastering.render(r,Mastering.analyze(r,()->false));ByteArrayOutputStream bytes=new ByteArrayOutputStream();Wav.write(m,bytes);byte[] wav=bytes.toByteArray();ByteBuffer buf=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
 check(wav.length==44+loud.length*4&&buf.getInt(24)==48000&&buf.getShort(34)==16&&buf.getInt(40)==loud.length*4&&buf.getShort(22)==2&&buf.getInt(28)==192000,"streamed WAV header and length");
 int peak=0;boolean sign=true;for(int i=44;i<wav.length;i+=2){int v=buf.getShort(i);peak=Math.max(peak,Math.abs(v));}check(peak<=32768*Math.pow(10,-1/20.0),"two full-scale tracks never wrap; peak "+peak);
 System.out.println("PASS: unity dry PCM, offsets, mute, gain, 4 presets with tails, untouched source, overload limiting and streamed WAV");
 }
}'''
with tempfile.TemporaryDirectory() as folder:
 f=Path(folder)/'AudioChecks.java';f.write_text(body)
 names=['SmartMix.java','StudioAudio.java','LiveMixer.java','Pcm.java','PcmStream.java','Mastering.java','Loudness.java','TruePeakLimiter.java','Wav.java']
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',folder,str(f),*[str(source.parent/n) for n in names]],check=True)
 subprocess.run(['java','-cp',folder,'com.jammi.studio.AudioChecks'],check=True)
