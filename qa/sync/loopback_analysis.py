# Precision sync investigation, phase 2: acoustic loopback analysis.
# One earbud rests at the phone microphone; Jammi records normal takes with the metronome on. Every click that comes back
# through the earbud is located in the ORIGINAL (untrimmed) take audio by matched filtering against the exact ClickTrack
# waveform (in-phase + quadrature, so the 1100/1760 Hz carrier cannot cause one-cycle slips). Per click k:
#   expected  E_k = trimFrames + beatFrame(k)            where Jammi's compensation puts the beat on the take timeline
#   arrival   A_k = matched-filter peak in the raw take
#   residual  r_k = A_k - E_k  (ms; what a perfectly timed performer would be shifted by, + = late on the timeline)
#   round trip L_k = A_k - prefix - beatFrame(k)          (output frame written -> input frame captured, like calibration totalMs)
#   applied   C   = trimFrames - prefix                   (timestamps offset + Headphone sync correction)
# Usage:
#   python3 qa/sync/loopback_analysis.py <ecj.jar> selftest
#   python3 qa/sync/loopback_analysis.py <ecj.jar> take <wav> <trimFrames> <prefixFrames> <bpm> <meter> <label>
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[2]
code=r'''package com.jammi.studio;
import java.io.*;import java.util.*;
public class LoopbackAnalysis {
 static final int R=48000,LEN=960;
 static double env(int age){return Math.min(1,age/24.0)*Math.exp(-age/1200.0)*(1-age/960.0);}
 static double[][] template(boolean accent){double hz=accent?1760:1100;double[] i=new double[LEN],q=new double[LEN];for(int a=0;a<LEN;a++){i[a]=Math.sin(2*Math.PI*hz*a/R)*env(a);q[a]=Math.cos(2*Math.PI*hz*a/R)*env(a);}return new double[][]{i,q};}
 static short[] wav(File f)throws IOException{byte[] b=java.nio.file.Files.readAllBytes(f.toPath());int p=12;while(p+8<b.length){String id=new String(b,p,4,"US-ASCII");int sz=(b[p+4]&255)|(b[p+5]&255)<<8|(b[p+6]&255)<<16|(b[p+7]&255)<<24;if(id.equals("data")){short[] s=new short[sz/2];for(int k=0;k<s.length;k++)s[k]=(short)((b[p+8+2*k]&255)|(b[p+9+2*k]<<8));return s;}p+=8+sz+(sz&1);}throw new IOException("no data chunk");}
 /** Matched filter around an expected frame: returns {arrival (fractional frame), confidence 0..1}. */
 static double[] locate(short[] x,long expected,boolean accent,int search){double[][] t=template(accent);double et=0;for(double v:t[0])et+=v*v;
  long from=Math.max(0,expected-search),to=Math.min(x.length-LEN-1,expected+search);if(to<=from)return null;double best=-1;long at=-1;double[] mag=new double[(int)(to-from+1)];
  for(long s=from;s<=to;s++){double I=0,Q=0;for(int a=0;a<LEN;a++){double v=x[(int)(s+a)];I+=v*t[0][a];Q+=v*t[1][a];}double m=Math.sqrt(I*I+Q*Q);mag[(int)(s-from)]=m;if(m>best){best=m;at=s;}}
  int k=(int)(at-from);double frac=0;if(k>0&&k<mag.length-1){double a=mag[k-1],b=mag[k],c=mag[k+1];double den=a-2*b+c;if(den!=0)frac=.5*(a-c)/den;}
  double ew=0;for(int a=0;a<LEN;a++){double v=x[(int)(at+a)];ew+=v*v;}double conf=ew>0?best/Math.sqrt(et*ew):0;
  return new double[]{at+frac,conf};}
 static double pct(double[] v,double p){double[] c=v.clone();Arrays.sort(c);if(c.length==0)return Double.NaN;double i=p*(c.length-1);int lo=(int)Math.floor(i),hi=(int)Math.ceil(i);return c[lo]+(c[hi]-c[lo])*(i-lo);}
 static String analyse(short[] x,long trim,long prefix,int bpm,int meter,String label){
  long countIn=prefix>0?Math.max(0,prefix-R/2):0;List<double[]> rows=new ArrayList<>();List<Double> confs=new ArrayList<>();int missed=0;
  for(long k=-(countIn>0?meter:0);;k++){long beat=k>=0?ClickTrack.beatFrame(k,bpm):-(ClickTrack.beatFrame(-k,bpm));long expected=trim+beat;if(expected+LEN+R*0.2>=x.length)break;if(expected<0)continue;
   boolean accent=Math.floorMod(k,meter)==0;double[] f=locate(x,expected,accent,(int)(0.15*R));if(f==null)break;confs.add(f[1]);
   if(f[1]<0.35){missed++;continue;}
   double r=(f[0]-expected)*1000.0/R,L=(f[0]-prefix-beat)*1000.0/R;rows.add(new double[]{k,beat*1.0/R,r,L,f[1]});}
  List<double[]> main=new ArrayList<>();for(double[] r:rows)if(r[0]>=0)main.add(r);
  double[] res=new double[main.size()],abs=new double[main.size()];for(int i=0;i<res.length;i++){res[i]=main.get(i)[2];abs[i]=Math.abs(res[i]);}
  double mean=0;for(double v:res)mean+=v;mean/=Math.max(1,res.length);double sd=0;for(double v:res)sd+=(v-mean)*(v-mean);sd=Math.sqrt(sd/Math.max(1,res.length));
  double sx=0,sy=0,sxx=0,sxy=0;for(double[] r:main){double t=r[1]/60;sx+=t;sy+=r[2];sxx+=t*t;sxy+=t*r[2];}int n=main.size();double slope=n>2?(n*sxy-sx*sy)/(n*sxx-sx*sx):Double.NaN;
  double dur=main.isEmpty()?0:main.get(main.size()-1)[1];
  List<Double> b=new ArrayList<>(),m=new ArrayList<>(),e=new ArrayList<>(),ci=new ArrayList<>();for(double[] r:rows){if(r[0]<0)ci.add(r[2]);else if(r[1]<10)b.add(r[2]);else if(Math.abs(r[1]-dur/2)<5)m.add(r[2]);else if(r[1]>dur-10)e.add(r[2]);}
  double[] Ls=new double[main.size()];for(int i=0;i<Ls.length;i++)Ls[i]=main.get(i)[3];double[] cf=new double[confs.size()];for(int i=0;i<cf.length;i++)cf[i]=confs.get(i);
  return String.format(Locale.US,"LOOPBACK|%s|clicks %d (missed %d)|dur %.0f s|roundTrip median %.2f ms|applied %.2f ms|residual median %+.2f mean %+.2f sd %.2f|medAbs %.2f p95Abs %.2f maxAbs %.2f|drift %+.2f ms/min|begin %+.2f mid %+.2f end %+.2f|countIn %+.2f|conf median %.2f min %.2f",
   label,main.size(),missed,dur,pct(Ls,.5),(trim-prefix)*1000.0/R,pct(res,.5),mean,sd,pct(abs,.5),pct(abs,.95),pct(abs,1),slope,med(b),med(m),med(e),med(ci),pct(cf,.5),pct(cf,0));}
 static double med(List<Double> v){double[] a=new double[v.size()];for(int i=0;i<a.length;i++)a[i]=v.get(i);return pct(a,.5);}
 /** Synthetic take with a known residual: constant, drift, jitter, earbud/mic band-limiting, noise and a few loud bumps. */
 static void selftest(){int bpm=77,meter=4;long prefix=R/2+ClickTrack.beatFrame(meter,bpm),trim=prefix+31200;Random rnd=new Random(1);int secs=62;
  double[] y=new double[(int)(trim+R*secs+R)];double constMs=-3.4,driftPerMin=1.5;
  for(long k=-meter;ClickTrack.beatFrame(Math.max(k,0),bpm)<R*secs;k++){long beat=k>=0?ClickTrack.beatFrame(k,bpm):-ClickTrack.beatFrame(-k,bpm);double truth=constMs+driftPerMin*(beat/(double)R/60)+rnd.nextGaussian()*0.3;double pos=trim+beat+truth*R/1000.0;
   for(int a=0;a<LEN;a++){double s=ClickTrack.sample(Math.max(0,ClickTrack.beatFrame(Math.floorMod(k,meter)==0?0:1,bpm))+a,bpm,meter,1);int i0=(int)Math.floor(pos+a);double fr=pos+a-i0;if(i0+1<y.length&&i0>=0){y[i0]+=s*(1-fr)*.25;y[i0+1]+=s*fr*.25;}}}
  double hp=0,lp=0,prev=0;short[] x=new short[y.length];for(int i=0;i<y.length;i++){double v=y[i];hp=.96*(hp+v-prev);prev=v;lp+=.55*(hp-lp);double bump=(i%(R*7)<240)?8000*Math.sin(i*.05):0;x[i]=(short)Math.max(-32768,Math.min(32767,Math.round(lp+bump+rnd.nextGaussian()*150)));}
  System.out.println("SELFTEST truth: constant "+constMs+" ms, drift "+driftPerMin+" ms/min, jitter sd 0.3 ms, band-limited, noise -47 dBFS");
  System.out.println(analyse(x,trim,prefix,bpm,meter,"selftest"));}
 public static void main(String[] a)throws Exception{
  if(a[0].equals("selftest")){selftest();return;}
  System.out.println(analyse(wav(new File(a[1])),Long.parseLong(a[2]),Long.parseLong(a[3]),Integer.parseInt(a[4]),Integer.parseInt(a[5]),a[6]));}
}'''
with tempfile.TemporaryDirectory() as d:
    (Path(d)/'LoopbackAnalysis.java').write_text(code)
    subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(root/'src/com/jammi/studio/ClickTrack.java'),str(Path(d)/'LoopbackAnalysis.java')],check=True)
    subprocess.run(['java','-Xmx1g','-cp',d,'com.jammi.studio.LoopbackAnalysis',*sys.argv[2:]],check=True)
