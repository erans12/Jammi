from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;
public class LatencyTest {
 static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
 static short[] recording(int base,int[] delays,boolean noise){short[] result=new short[48000*7],chirp=LatencyProbe.chirp();java.util.Random random=new java.util.Random(42);for(int i=0;i<result.length;i++)result[i]=(short)(noise?random.nextInt(101)-50:0);for(int k=0;k<LatencyProbe.POSITIONS.length;k++){if(delays[k]==Integer.MIN_VALUE)continue;int pos=base+LatencyProbe.POSITIONS[k]+delays[k];for(int i=0;i<chirp.length;i++)result[pos+i]+=(short)(chirp[i]*.35);}return result;}
 static int[] same(int d){int[] a=new int[LatencyProbe.POSITIONS.length];java.util.Arrays.fill(a,d);return a;}
 static boolean refused(int[] delays,boolean wantUnstable){try{LatencyProbe.analyze(recording(9600,delays,true),9600);return false;}catch(LatencyProbe.Rejected e){check(e.unstable==wantUnstable,"rejection kind for "+java.util.Arrays.toString(delays)+": "+e.getMessage());check(e.result!=null,"a rejection keeps what was heard");return true;}}
 public static void main(String[] args){
  check(LatencyProbe.POSITIONS.length==8&&LatencyProbe.MIN_HEARD==6&&LatencyProbe.MAX_SPREAD_FRAMES==48,"sync1: 8 chirps, at least 6 heard, spread <= 1 ms");
  for(int delay:new int[]{-4800,0,4800,4801,4803,12000,12005,24000}){LatencyProbe.Result r=LatencyProbe.analyze(recording(9600,same(delay),true),9600);check(Math.abs(r.correction-delay)<=1,"measured acoustic residual "+delay+" got "+r.correction+" (sub-sample refinement, was +-6)");check(r.heard==8&&r.spreadFrames<=2,"all 8 chirps heard and agreeing: "+r.delaysMs());check(r.delaysMs().split(" ").length==8&&r.scoresText().split(" ").length==8,"per-chirp delays and scores reported");}
  boolean refused=false;try{LatencyProbe.measure(new short[48000*7],9600);}catch(IllegalArgumentException e){refused=true;}check(refused,"silence must not save calibration");
  check(refused(new int[]{0,1200,2400,1200,0,1200,2400,0},true),"unstable route must be rejected");
  check(refused(new int[]{0,0,0,0,96,96,96,96},true),"2 ms of movement during the test is rejected as unstable");
  int[] small={0,0,0,0,24,24,24,24};LatencyProbe.Result ok=LatencyProbe.analyze(recording(9600,small,true),9600);check(ok.spreadFrames>=20&&ok.spreadFrames<=28&&ok.driftMsPerS>0,"0.5 ms of movement is accepted and reported: spread "+ok.spreadMs()+" drift "+ok.driftMsPerS);
  int[] oneLost=same(4800);oneLost[5]=Integer.MIN_VALUE;LatencyProbe.Result r7=LatencyProbe.analyze(recording(9600,oneLost,true),9600);check(r7.heard==7&&Double.isNaN(r7.delays[5])&&r7.correction==4800,"one chirp lost: 7 heard, still measured");
  int[] threeLost=same(4800);threeLost[2]=threeLost[4]=threeLost[6]=Integer.MIN_VALUE;check(refused(threeLost,false),"three chirps lost: too few heard");
  ClockEstimate clock=new ClockEstimate();clock.add(0,1000000000L,0,1200000000L);check(!clock.ready(),"startup timestamps rejected");for(int i=0;i<12;i++){long f=24000+i*2048;long jitter=i==2?80000000L:0;clock.add(f,TransportTiming.zeroNs(0,1000000000L)+Math.round(f*1e9/48000),f,1200000000L+Math.round(f*1e9/48000)+jitter);}check(clock.ready(),"multiple advancing timestamps");check(clock.outputZero()-clock.inputZero()==200000000L,"median rejects timestamp outlier");check(clock.offsetMs()==200&&clock.spreadMs()<1,"alignment confidence ignores one outlier: spread "+clock.spreadMs());ClockEstimate wobbly=new ClockEstimate();for(int i=0;i<12;i++){long f=24000+i*2048;wobbly.add(f,TransportTiming.zeroNs(0,1000000000L)+Math.round(f*1e9/48000),f,1200000000L+Math.round(f*1e9/48000)+(i%2)*30000000L);}check(wobbly.spreadMs()>=29,"unstable route reports a wide spread: "+wobbly.spreadMs());check(Double.isNaN(new ClockEstimate().spreadMs()),"no confidence before enough samples");
  int base=TransportTiming.trimFrames(clock.inputZero(),clock.outputZero(),24000);check(base+12000==45600,"positive residual moves captured performance earlier");
  System.out.println("PASS: 8-chirp probe (sub-sample, per-chirp report, 1 ms spread gate, too-few-heard refusal); acoustic residual ±100–500 ms with noise, silent/unstable rejection, timestamp warmup/median, correction direction");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'LatencyTest.java';test.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(test),*[str(root/'src/com/jammi/studio'/f) for f in ['LatencyProbe.java','ClockEstimate.java','TransportTiming.java','ClickTrack.java']]],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.LatencyTest'],check=True)
