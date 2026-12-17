from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class LatencyTest {
 static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
 static short[] recording(int base,int[] delays,boolean noise){short[] result=new short[48000*6],chirp=LatencyProbe.chirp();java.util.Random random=new java.util.Random(42);for(int i=0;i<result.length;i++)result[i]=(short)(noise?random.nextInt(101)-50:0);for(int k=0;k<3;k++){int pos=base+LatencyProbe.POSITIONS[k]+delays[k];for(int i=0;i<chirp.length;i++)result[pos+i]+=(short)(chirp[i]*.35);}return result;}
 public static void main(String[] args){
  for(int delay:new int[]{-4800,0,4800,12000,24000}){int found=LatencyProbe.measure(recording(9600,new int[]{delay,delay,delay},true),9600);check(Math.abs(found-delay)<=6,"measured acoustic residual "+delay+" got "+found);}
  boolean refused=false;try{LatencyProbe.measure(new short[48000*6],9600);}catch(IllegalArgumentException e){refused=true;}check(refused,"silence must not save calibration");
  refused=false;try{LatencyProbe.measure(recording(9600,new int[]{0,1200,2400},true),9600);}catch(IllegalArgumentException e){refused=true;}check(refused,"unstable route must be rejected");
  ClockEstimate clock=new ClockEstimate();clock.add(0,1000000000L,0,1200000000L);check(!clock.ready(),"startup timestamps rejected");for(int i=0;i<12;i++){long f=24000+i*2048;long jitter=i==2?80000000L:0;clock.add(f,TransportTiming.zeroNs(0,1000000000L)+Math.round(f*1e9/48000),f,1200000000L+Math.round(f*1e9/48000)+jitter);}check(clock.ready(),"multiple advancing timestamps");check(clock.outputZero()-clock.inputZero()==200000000L,"median rejects timestamp outlier");check(clock.offsetMs()==200&&clock.spreadMs()<1,"alignment confidence ignores one outlier: spread "+clock.spreadMs());ClockEstimate wobbly=new ClockEstimate();for(int i=0;i<12;i++){long f=24000+i*2048;wobbly.add(f,TransportTiming.zeroNs(0,1000000000L)+Math.round(f*1e9/48000),f,1200000000L+Math.round(f*1e9/48000)+(i%2)*30000000L);}check(wobbly.spreadMs()>=29,"unstable route reports a wide spread: "+wobbly.spreadMs());check(Double.isNaN(new ClockEstimate().spreadMs()),"no confidence before enough samples");
  int base=TransportTiming.trimFrames(clock.inputZero(),clock.outputZero(),24000);check(base+12000==45600,"positive residual moves captured performance earlier");
  // Sync fix D3: the per-chirp evidence is reported; the correction itself (median) is unchanged.
  for(int[] d:new int[][]{{4800,4830,4860},{-2400,-2400,-2400},{12000,11952,12036}}){LatencyProbe.Result r=LatencyProbe.measureDetailed(recording(9600,d,true),9600);int[] sorted=d.clone();java.util.Arrays.sort(sorted);
   check(r.frames==LatencyProbe.measure(recording(9600,d,true),9600),"D3: measureDetailed returns the same correction as measure");
   for(int k=0;k<3;k++)check(Math.abs(r.delays[k]-d[k])<=6&&r.scores[k]>.4&&r.scores[k]<=1.0001,"D3: chirp "+k+" delay "+d[k]+" reported in playing order with its correlation score, got "+r.delays[k]+" score "+r.scores[k]);
   check(Math.abs(r.frames-sorted[1])<=6&&Math.abs(r.spreadFrames-(sorted[2]-sorted[0]))<=12&&r.delaysMs().split("/").length==3&&r.scoresText().split("/").length==3,"D3: median and spread (largest - smallest chirp) reported, got "+r.frames+" / "+r.spreadFrames);}
  System.out.println("PASS: D3 per-chirp delays, correlation scores and spread reported; correction unchanged");
  System.out.println("PASS: acoustic residual ±100–500 ms with noise, silent/unstable rejection, timestamp warmup/median, correction direction");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'LatencyTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(test),*[str(root/'src/com/jammi/studio'/f) for f in ['LatencyProbe.java','ClockEstimate.java','TransportTiming.java','ClickTrack.java']]],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.LatencyTest'],check=True)
