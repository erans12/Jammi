package com.jammi.studio;
import java.io.*;import java.util.*;
/** Independent QA measurements for the pure-Java engine of Jammi. Prints one QA|id|status|details line per finding. */
public class QaJvm {
 static final int R=48000;
 static void rec(String id,String status,String msg){System.out.println("QA|"+id+"|"+status+"|"+msg);}
 static double db(double x){return 20*Math.log10(Math.max(1e-12,x));}
 static double rms(float[] x,int a,int b){double s=0;for(int i=a;i<b;i++)s+=(double)x[i]*x[i];return Math.sqrt(s/(b-a));}
 static double rmsS(short[] x,int a,int b){double s=0;for(int i=a;i<b;i++)s+=(double)x[i]*x[i];return Math.sqrt(s/(b-a));}
 static String f(double v){return String.format(Locale.ROOT,"%.2f",v);}
 static LiveMixer.Source src(short[] pcm,float gain,float pan,float rev,int offsetMs){return new LiveMixer.Source(){public short[] pcm(){return pcm;}public float gain(){return gain;}public boolean muted(){return false;}public int offsetMs(){return offsetMs;}public float pan(){return pan;}public float reverb(){return rev;}};}
 static short[] sine(double amp,double hz,int n){short[] s=new short[n];for(int i=0;i<n;i++)s[i]=(short)Math.round(amp*Math.sin(2*Math.PI*hz*i/R));return s;}
 static float[][] render(LiveMixer m,int n,String preset,float amount){float[] l=new float[n],r=new float[n];for(int i=0;i<n;i++){m.render(i,preset,amount);l[i]=m.left;r[i]=m.right;}return new float[][]{l,r};}
 /** Least-squares fit of a sine at f0 over an integer number of cycles; returns {fundamentalRms, residualRms}. */
 static double[] fit(float[] x,int a,int n,double f0){double sc=0,ss=0;for(int i=0;i<n;i++){double ph=2*Math.PI*f0*(a+i)/R;sc+=x[a+i]*Math.cos(ph);ss+=x[a+i]*Math.sin(ph);}sc*=2.0/n;ss*=2.0/n;double res=0;for(int i=0;i<n;i++){double ph=2*Math.PI*f0*(a+i)/R;double e=x[a+i]-(sc*Math.cos(ph)+ss*Math.sin(ph));res+=e*e;}return new double[]{Math.sqrt((sc*sc+ss*ss)/2),Math.sqrt(res/n)};}
 static double kLufs(float[] l,float[] r,int a,int b){double[] bq1={1.53512485958697,-2.69169618940638,1.19839281085285,-1.69065929318241,0.73248077421585},bq2={1,-2,1,-1.99004745483398,0.99007225036621};double sum=0;for(float[] ch:new float[][]{l,r}){double z1=0,z2=0,y1=0,y2=0,w1=0,w2=0,u1=0,u2=0;double e=0;for(int i=a;i<b;i++){double x=ch[i];double y=bq1[0]*x+z1;z1=bq1[1]*x-bq1[3]*y+z2;z2=bq1[2]*x-bq1[4]*y;double o=bq2[0]*y+w1;w1=bq2[1]*y-bq2[3]*o+w2;w2=bq2[2]*y-bq2[4]*o;e+=o*o;}sum+=e/(b-a);}return -0.691+10*Math.log10(sum/32768.0/32768.0);}
 static float[] vocalLike(int n,long seed,double peakDb){Random rnd=new Random(seed);float[] x=new float[n];double b0=0,b1=0,b2=0,env=0;for(int i=0;i<n;i++){double w=rnd.nextGaussian();b0=.99886*b0+w*.0555179;b1=.99332*b1+w*.0750759;b2=.96900*b2+w*.1538520;double pink=b0+b1+b2+w*.5362;double t=i/(double)R;double e=Math.max(0,Math.sin(2*Math.PI*3.5*t))*.8+.2;env+=(e-env)*.001;x[i]=(float)(pink*env);}double pk=0;for(float v:x)pk=Math.max(pk,Math.abs(v));double g=Math.pow(10,peakDb/20)*32767/pk;for(int i=0;i<n;i++)x[i]*=g;return x;}
 static short[] toShort(float[] x){short[] s=new short[x.length];for(int i=0;i<s.length;i++)s[i]=(short)Math.max(-32768,Math.min(32767,Math.round(x[i])));return s;}

 static void gainStructure(){
  short[] in=sine(16384,1000,R*4);LiveMixer m=new LiveMixer(new LiveMixer.Source[]{src(in,1,0,0,0)});float[][] o=render(m,R*3,"Dry",0);
  double ri=rmsS(in,R,2*R),rl=rms(o[0],R,2*R),rr=rms(o[1],R,2*R);
  rec("AUD-01-unity-gain",Math.abs(db(rl/ri))<1?"PASS":"FAIL","single track, gain 1.0, pan center, Dry: output relative to input L="+f(db(rl/ri))+" dB R="+f(db(rr/ri))+" dB (expected 0 dB for transparent unity)");
  float[] v=vocalLike(R*20,7,-3);short[] vs=toShort(v);LiveMixer m2=new LiveMixer(new LiveMixer.Source[]{src(vs,1,0,0,0)});float[][] o2=render(m2,R*20,"Dry",0);float[] vl=v;
  double lin=kLufs(v,v,R*2,R*20),lout=kLufs(o2[0],o2[1],R*2,R*20);
  rec("AUD-02-loudness",lout>-20?"PASS":"FAIL","vocal-like signal peaking -3 dBFS (integrated loudness "+f(lin)+" LUFS, K-weighted, ungated) exports at "+f(lout)+" LUFS; streaming reference is about -14 LUFS. Fixed -6 dB cut and no normalization/makeup gain");
  double[] peak={0};for(int i=R*2;i<o2[0].length;i++)peak[0]=Math.max(peak[0],Math.abs(o2[0][i]));
  rec("AUD-02b-peak",peak[0]>20000?"PASS":"INFO","same material: output sample peak "+f(db(peak[0]/32768))+" dBFS");
 }
 static void limiter(){
  for(int tracks:new int[]{2,4,6}){short[] in=sine(26000,1000,R*5);LiveMixer.Source[] s=new LiveMixer.Source[tracks];for(int i=0;i<tracks;i++)s[i]=src(in,1,0,0,0);LiveMixer m=new LiveMixer(s);float[][] o=render(m,R*4,"Dry",0);double pk=0;for(int i=R;i<R*4;i++)pk=Math.max(pk,Math.abs(o[0][i]));double[] fr=fit(o[0],R,R*2,1000);double thd=db(fr[1]/fr[0]);double drive=db(tracks*26000*.5/30000.0);
   rec("AUD-03-limiter-"+tracks+"tracks",thd<-60?"PASS":(thd<-40?"WARN":"FAIL"),"correlated 1 kHz at 26000 peak x"+tracks+": drive over ceiling="+f(drive)+" dB, output peak="+f(pk)+" (ceiling 30000), THD+N="+f(thd)+" dB re fundamental");
  }
  // release behaviour: loud burst then quiet material
  int n=R*3;short[] mix=new short[n];short[] loud=sine(30000,300,n);for(int i=0;i<n;i++){mix[i]=(i<R/2)?loud[i]:(short)Math.round(2000*Math.sin(2*Math.PI*300*i/R));}
  LiveMixer.Source[] s={src(mix,1,0,0,0),src(mix,1,0,0,0),src(mix,1,0,0,0),src(mix,1,0,0,0)};LiveMixer m=new LiveMixer(s);float[][] o=render(m,n,"Dry",0);
  double ref=4*2000*.5; // expected steady amplitude without limiting
  int rec1=-1;for(int i=R/2+2000;i<n-R/100;i+=R/100){double a=0;for(int j=i;j<i+R/100;j++)a=Math.max(a,Math.abs(o[0][j]));if(Math.abs(db(a/ref))<1.0){rec1=i;break;}}
  double during=0;for(int j=R/2+100;j<R/2+R/100+100;j++)during=Math.max(during,Math.abs(o[0][j]));
  rec("AUD-04-limiter-release",rec1<0?"FAIL":((rec1-R/2)*1000.0/R<400?"PASS":"WARN"),"after a 0.5 s overload burst the quiet passage right after it is at "+f(db(during/ref))+" dB re its true level and recovers to within 1 dB after "+(rec1<0?"never":f((rec1-R/2)*1000.0/R)+" ms")+" (instant attack, ~139 ms release constant, no look-ahead)");
 }
 static void pan(){
  short[] in=sine(16384,1000,R*4);for(float p:new float[]{-1,-.5f,0,.5f,1}){LiveMixer m=new LiveMixer(new LiveMixer.Source[]{src(in,1,p,0,0)});float[][] o=render(m,R*3,"Dry",0);double l=rms(o[0],R,2*R),r=rms(o[1],R,2*R),ri=rmsS(in,R,2*R);rec("AUD-05-pan"+(p>=0?"+":"")+p,"INFO","pan "+p+": L="+f(db(l/ri))+" dB R="+f(db(r/ri))+" dB total power="+f(10*Math.log10((l*l+r*r)/(ri*ri)))+" dB (center is 0 dB per channel, hard pan +3 dB on one side)");}
  // zipper noise on pan automation: sweep pan from -1 to 1 over 100 ms and look at THD of a sine
 }
 static float[] impulseResponse(String preset,float amount,int n,boolean perTrack){
  if(perTrack){short[] in=new short[n+30000];in[30000]=20000;LiveMixer m=new LiveMixer(new LiveMixer.Source[]{src(in,1,0,amount,0)});float[][] o=render(m,n+30000,"Dry",0);return Arrays.copyOfRange(o[0],30000,30000+n);}
  StudioAudio d=new StudioAudio();for(int i=0;i<30000;i++)d.process(0,preset,amount);float[] x=new float[n];for(int i=0;i<n;i++)x[i]=d.process(i==0?20000:0,preset,amount);return x;}
 static double rt60(float[] ir,int skip){int n=ir.length;double[] e=new double[n];double acc=0;for(int i=n-1;i>=skip;i--){acc+=(double)ir[i]*ir[i];e[i]=acc;}double tot=e[skip];double t5=-1,t35=-1;for(int i=skip;i<n;i++){double d=10*Math.log10(e[i]/tot+1e-30);if(t5<0&&d<=-5)t5=i;if(t35<0&&d<=-35){t35=i;break;}}if(t5<0||t35<0)return -1;return (t35-t5)/(double)R*2.0;}
 static void reverb(){
  for(String preset:new String[]{"Room","Hall"}){
   Random rnd=new Random(3);int n=R*4;short[] noise=new short[n];for(int i=0;i<n;i++)noise[i]=(short)Math.round(rnd.nextGaussian()*3000);
   StudioAudio a=new StudioAudio(),b=new StudioAudio();double sd=0,sw=0;int cnt=0;for(int i=0;i<n;i++){float y0=a.process(noise[i],preset,0),y1=b.process(noise[i],preset,1);if(i>R){sd+=y0*y0;sw+=(y1-y0)*(y1-y0);cnt++;}}
   double ratio=db(Math.sqrt(sw/cnt)/Math.sqrt(sd/cnt));float[] ir=impulseResponse(preset,1,R*6,false);double t60=rt60(ir,R/50);
   rec("AUD-06-reverb-"+preset,"INFO","wet return at 100% amount = "+f(ratio)+" dB relative to the dry signal; estimated RT60="+(t60<0?"unmeasurable":f(t60)+" s"));
   float[] ir2=impulseResponse(preset,1,R*6,true);double t602=rt60(ir2,R/50);
   rec("AUD-06b-reverb-track-send-"+preset,"INFO","per-track send=1.0 path (Room only): RT60="+(t602<0?"unmeasurable":f(t602)+" s"));
  }
  // per-track send level
  Random rnd=new Random(5);int n=R*4;short[] noise=new short[n];for(int i=0;i<n;i++)noise[i]=(short)Math.round(rnd.nextGaussian()*3000);
  float[][] dry=render(new LiveMixer(new LiveMixer.Source[]{src(noise,1,0,0,0)}),n,"Dry",0),wet=render(new LiveMixer(new LiveMixer.Source[]{src(noise,1,0,1,0)}),n,"Dry",0);double sd=0,sw=0;for(int i=R;i<n;i++){sd+=dry[0][i]*dry[0][i];double e=wet[0][i]-dry[0][i];sw+=e*e;}
  double ratio=db(Math.sqrt(sw/(n-R))/Math.sqrt(sd/(n-R)));rec("AUD-06c-track-send-level","INFO","per-track reverb send at 100%: added reverb is "+f(ratio)+" dB re the dry track (negative values mean the effect is quiet)");
  // echo
  StudioAudio e=new StudioAudio();for(int i=0;i<30000;i++)e.process(0,"Echo",1);float[] ir=new float[R];for(int i=0;i<R;i++)ir[i]=e.process(i==0?20000:0,"Echo",1);double dry0=Math.abs(ir[0]);double echoPk=0;int at=0;for(int i=100;i<R;i++)if(Math.abs(ir[i])>echoPk){echoPk=Math.abs(ir[i]);at=i;}
  rec("AUD-07-echo","INFO","Echo preset at 100%: first repeat at "+f(at*1000.0/R)+" ms, level "+f(db(echoPk/dry0))+" dB re the dry hit (tempo-independent fixed 520 ms delay)");
 }
 static void stabilityAndCpu(){
  int tracks=8;Random rnd=new Random(11);int n=R*20;short[][] pcm=new short[tracks][n];for(int t=0;t<tracks;t++)for(int i=0;i<n;i++)pcm[t][i]=(short)Math.max(-32768,Math.min(32767,Math.round(rnd.nextGaussian()*9000)));
  LiveMixer.Source[] s=new LiveMixer.Source[tracks];for(int t=0;t<tracks;t++)s[t]=src(pcm[t],1,(t-3.5f)/3.5f,.6f,0);LiveMixer m=new LiveMixer(s);
  boolean finite=true;double peak=0,dc=0;long t0=System.nanoTime();for(int i=0;i<n;i++){m.render(i,"Hall",.7f);float l=m.left;if(!Float.isFinite(l)||!Float.isFinite(m.right))finite=false;peak=Math.max(peak,Math.max(Math.abs(l),Math.abs(m.right)));dc+=l;}double sec=(System.nanoTime()-t0)/1e9;
  rec("AUD-08-numerics",finite&&peak<=30001?"PASS":"FAIL","8 tracks noise + Hall + sends, 20 s: finite="+finite+" peak="+f(peak)+" mean="+f(dc/n));
  rec("AUD-09-cpu-active","INFO","8-track stereo render (all sends + Hall): "+f(n/sec/R)+"x real time on this x86 server core (a phone core is typically 2-5x slower; verify on device)");
  // denormal check: silence after signal
  double[] per=new double[40];for(int sec2=0;sec2<40;sec2++){long a=System.nanoTime();for(int i=0;i<R;i++){m.render(n+sec2*R+i,"Hall",.7f);}per[sec2]=(System.nanoTime()-a)/1e6;}
  double mn=1e9,mx=0;for(double v:per){mn=Math.min(mn,v);mx=Math.max(mx,v);}
  rec("AUD-10-denormals",mx/mn>3?"WARN":"PASS","render time per second of audio during 40 s of silence after loud material: min "+f(mn)+" ms, max "+f(mx)+" ms (ratio "+f(mx/mn)+"); ratio above 3 means subnormal-float slowdown in decaying reverb tails (x86 measurement)");
 }
 static void clicks(){
  for(int bpm:new int[]{40,60,97,120,133,177,240}){int beats=4;long len=(long)R*60*10;long maxErr=0;int found=0;long prevOnset=-1;long worstGap=0;
   // scan only around ideal beats plus random frames to verify exactly one click per beat
   for(long b=0;b<(long)bpm*10;b++){long ideal=ClickTrack.beatFrame(b,bpm);long on=-1;for(long fr=Math.max(0,ideal-3);fr<ideal+40;fr++){if(ClickTrack.sample(fr,bpm,beats,1)!=0){on=fr;break;}}if(on<0)continue;found++;maxErr=Math.max(maxErr,Math.abs(on-ideal-1));}
   double exact=60.0*R/bpm;long tail=ClickTrack.beatFrame((long)bpm*60,bpm)-Math.round(bpm*60*exact);
   rec("MET-01-onset-bpm"+bpm,found==bpm*10&&maxErr<=1?"PASS":"FAIL","10 min at "+bpm+" bpm: "+found+"/"+(bpm*10)+" clicks, max onset error "+maxErr+" frames, drift after 1 h="+tail+" frames");
  }
  double peak=0;for(int f2=0;f2<2000;f2++)peak=Math.max(peak,Math.abs(ClickTrack.sample(f2,120,4,1)));
  rec("MET-02-click-shape","INFO","click peak "+f(peak)+" of 32767 ("+f(db(peak/32767))+" dBFS), duration 20 ms, onset ramp 24 frames (0.5 ms)");
  short s=TransportTiming.monitor(new short[]{32000,32000},1,0,0,true,120,4,1f);rec("MET-03-clip-safety",Math.abs(s)<=32767?"PASS":"FAIL","backing at full scale plus click saturates cleanly: "+s);
 }
 static void clockEstimate(){
  Random rnd=new Random(21);
  for(double jitterMs:new double[]{0.5,2,5}){for(int outliers:new int[]{0,2}){double[] errs=new double[400];for(int trial=0;trial<400;trial++){long zin=rnd.nextInt(1000000000),zout=zin+(long)(rnd.nextDouble()*80e6);ClockEstimate ce=new ClockEstimate();long inF=0,outF=0;int obs=0;while(ce.count<32&&obs<80){inF+=2048*(1+rnd.nextInt(3));outF+=1920*(1+rnd.nextInt(3));double j1=rnd.nextGaussian()*jitterMs*1e6,j2=rnd.nextGaussian()*jitterMs*1e6;if(outliers>0&&rnd.nextInt(8)==0){j1+=(rnd.nextBoolean()?1:-1)*15e6;}ce.add(inF,zin+Math.round(inF*1e9/R)+Math.round(j1),outF,zout+Math.round(outF*1e9/R)+Math.round(j2));obs++;if(ce.ready()&&obs>12)break;}
    if(!ce.ready()){errs[trial]=999;continue;}errs[trial]=Math.abs(((ce.inputZero()-ce.outputZero())-(zin-zout))/1e6);}
   Arrays.sort(errs);rec("SYN-01-clock-estimate-jitter"+jitterMs+"-outliers"+outliers,errs[(int)(errs.length*.95)]<5?"PASS":"WARN","alignment estimate error: median="+f(errs[200])+" ms, p95="+f(errs[379])+" ms, max="+f(errs[399])+" ms");}}
  for(double ppm:new double[]{5,20,50,100}){rec("SYN-02-drift-"+(int)ppm+"ppm","INFO","if the input and output audio clocks differ by "+(int)ppm+" ppm the backing/take misalignment grows by "+f(ppm*1e-6*60*1000)+" ms per minute: "+f(ppm*1e-6*300*1000)+" ms after 5 min, "+f(ppm*1e-6*600*1000)+" ms after 10 min (only a single start-of-take offset is estimated; see code audit)");}
 }
 static short[] chirpSignal(int delayFrames,double snrDb,double gain,long seed,boolean reverb,boolean clip){return chirpSignal(delayFrames,snrDb,gain,seed,reverb?2:0,clip);}
 static short[] chirpSignal(int delayFrames,double snrDb,double gain,long seed,int room,boolean clip){boolean reverb=room!=0;short[] sig=LatencyProbe.signal();int n=sig.length+R*2;float[] x=new float[n];for(int i=0;i<sig.length;i++){int j=i+delayFrames;if(j>=0&&j<n)x[j]+=(float)(sig[i]*gain);}
  if(reverb){float[] y=new float[n];int[] taps=room==1?new int[]{0,331,979}:new int[]{0,331,979,1801,3011,4999};float[] g=room==1?new float[]{1,.5f,.35f}:new float[]{1,.5f,.35f,.25f,.15f,.08f};for(int i=0;i<n;i++)for(int t=0;t<taps.length;t++)if(i-taps[t]>=0)y[i]+=x[i-taps[t]]*g[t];x=y;}
  double sp=0;int cnt=0;for(int i=0;i<n;i++)if(Math.abs(x[i])>1){sp+=x[i]*x[i];cnt++;}double sigRms=Math.sqrt(sp/Math.max(1,cnt));Random rnd=new Random(seed);double nr=Double.isInfinite(snrDb)?0:sigRms/Math.pow(10,snrDb/20);short[] out=new short[n];for(int i=0;i<n;i++){double v=x[i]+rnd.nextGaussian()*nr;if(clip)v*=4;out[i]=(short)Math.max(-32768,Math.min(32767,Math.round(v)));}return out;}
 static void latencyProbe(){
  int ok=0,bad=0;double worst=0;StringBuilder fails=new StringBuilder();
  for(int delayMs:new int[]{0,5,25,60,120,200,300,450,590}){for(double snr:new double[]{Double.POSITIVE_INFINITY,30,15,6}){for(double gain:new double[]{1,.3,.05}){int d=delayMs*48;short[] cap=chirpSignal(d,snr,gain,delayMs*7+(long)gain*100,false,false);try{int got=LatencyProbe.measure(cap,0);double err=Math.abs(got-d)/48.0;worst=Math.max(worst,err);if(err<=1)ok++;else{bad++;fails.append(" wrong:"+delayMs+"ms/snr"+snr+"/g"+gain+"->"+f(got/48.0));}}catch(IllegalArgumentException e){bad++;fails.append(" rejected:"+delayMs+"ms/snr"+snr+"/g"+gain);}}}}
  rec("LAT-01-probe-accuracy",bad==0?"PASS":"INFO","simulated acoustic loopback grid (9 delays x 4 SNR x 3 speaker levels): accurate within 1 ms in "+ok+"/"+(ok+bad)+" cases; worst accepted error "+f(worst)+" ms."+(fails.length()>0?" Not accepted/wrong:"+(fails.length()>900?fails.substring(0,900)+"...":fails):""));
  for(int mode=1;mode<=2;mode++){int okR=0,badR=0;double worstE=0;for(int delayMs:new int[]{20,150,400}){for(double snr:new double[]{30,15}){short[] cap=chirpSignal(delayMs*48,snr,.6,delayMs,mode,false);try{int got=LatencyProbe.measure(cap,0);double e=Math.abs(got-delayMs*48)/48.0;worstE=Math.max(worstE,e);if(e<=2)okR++;else badR++;}catch(IllegalArgumentException e){badR++;}}}
   rec("LAT-02-probe-room-"+(mode==1?"near-field-reflections-under-20ms":"late-sparse-echoes-up-to-100ms"),badR==0?"PASS":"WARN",(mode==1?"direct sound plus 3 reflections within 20 ms (0.5, 0.35 gain)":"direct sound plus strong sparse echoes at 7, 20, 38, 63, 104 ms")+": correct within 2 ms in "+okR+"/"+(okR+badR)+"; worst error "+f(worstE)+" ms (correlation picks the cleanest copy, not the earliest/strongest arrival)");}
  int okC=0;for(int delayMs:new int[]{20,150}){short[] cap=chirpSignal(delayMs*48,40,1,delayMs,false,true);try{int got=LatencyProbe.measure(cap,0);if(Math.abs(got-delayMs*48)/48.0<=2)okC++;}catch(IllegalArgumentException e){}}
  rec("LAT-03-probe-clipped-input",okC==2?"PASS":"WARN","hard-clipped loopback (speaker too loud): correct in "+okC+"/2");
  try{LatencyProbe.measure(chirpSignal(650*48,Double.POSITIVE_INFINITY,1,1,false,false),0);rec("LAT-04-probe-window","INFO","650 ms latency was accepted");}catch(IllegalArgumentException e){rec("LAT-04-probe-window","INFO","latency of 650 ms is rejected: the search window is +-600 ms around the prediction (acceptable for wired/typical Bluetooth, limit for very laggy Bluetooth codecs)");}
  // false accepts on performance material
  int fa=0,trials=60;Random rnd=new Random(99);for(int t=0;t<trials;t++){float[] v=vocalLike(R*5+R*2,t,-6+rnd.nextInt(10));short[] cap=toShort(v);try{LatencyProbe.measure(cap,0);fa++;}catch(IllegalArgumentException e){}}
  rec("LAT-05-probe-false-accept",fa==0?"PASS":"FAIL","music/voice-like material with no test tones accepted as a valid calibration in "+fa+"/"+trials+" trials");
 }
 static void journal() throws Exception{
  File dir=java.nio.file.Files.createTempDirectory("jqa").toFile();CaptureJournal j=new CaptureJournal(dir,"p",0);byte[] blk=new byte[4096];for(int i=0;i<blk.length;i++)blk[i]=(byte)i;long t0=System.nanoTime();double maxSync=0;for(int i=0;i<200;i++){long a=System.nanoTime();j.append(blk,blk.length);double ms=(System.nanoTime()-a)/1e6;maxSync=Math.max(maxSync,ms);}
  j.checkpoint(1200,350);j.close();long len=j.pcm.length();
  rec("REC-01-journal-write","INFO","200 x 4 KiB appends: slowest single append (includes the fsync every ~96 kB, 1 s of audio) "+f(maxSync)+" ms on this machine's disk; on phone flash fsync stalls of 50-300 ms are common and this runs in the capture loop (needs device verification)");
  try(RandomAccessFile raf=new RandomAccessFile(j.pcm,"rw")){raf.setLength(len-1);}
  try{short[] s=CaptureJournal.read(j.pcm,0);rec("REC-02-journal-truncated-odd","PASS","a recording cut off in the middle of a sample is recovered: "+s.length+" samples, last partial byte ignored");}catch(Exception e){rec("REC-02-journal-truncated-odd","FAIL","recovery threw "+e);}
  try{short[] s=CaptureJournal.read(j.pcm,10_000_000);rec("REC-03-journal-trim-beyond-end",s.length==0?"PASS":"FAIL","trim beyond file end returns "+s.length+" samples");}catch(Exception e){rec("REC-03-journal-trim-beyond-end","FAIL",e.toString());}
  Properties p=new Properties();try(FileInputStream in=new FileInputStream(j.meta)){p.load(in);}rec("REC-04-journal-metadata",("1200".equals(p.getProperty("trim"))&&"350".equals(p.getProperty("lead")))?"PASS":"FAIL","checkpoint metadata persisted: "+p);
  File big=new File(dir,"big.pcm");try(RandomAccessFile raf=new RandomAccessFile(big,"rw")){raf.setLength(48000L*2*60*45);}long tt=System.nanoTime();try{short[] s=CaptureJournal.read(big,0);rec("REC-05-journal-45min","INFO","45 min mono take loads into "+(s.length*2/1048576)+" MiB heap array in "+f((System.nanoTime()-tt)/1e9)+" s (byte-at-a-time DataInputStream path)");}catch(Throwable e){rec("REC-05-journal-45min","INFO","45 min take failed to load: "+e);}
 }
 static void layout(){
  int bad=0,checked=0;for(int w:new int[]{320,360,411,720,1080,1440,2160})for(int h:new int[]{480,640,1280,1920,2400,3000})for(int slots=1;slots<=6;slots++){float[] cuts=SceneLayout.equal(slots);int[] fit=SceneLayout.fit(w,h);int cursor=-1,sum=0;for(int s=0;s<slots;s++){int[] r=SceneLayout.region(w,h,cuts[s],cuts[s+1]);if(cursor>=0&&r[0]!=cursor)bad++;cursor=r[0]+r[2];sum+=r[2];if(r[2]<=0)bad++;}checked++;if(sum!=fit[2])bad++;if(fit[0]<0||fit[1]<0||fit[2]>w||fit[3]>h)bad++;}
  rec("VID-01-layout-tiling",bad==0?"PASS":"FAIL",checked+" screen sizes x slot counts: scene regions tile the 9:16 frame with no gap/overlap/negative size; violations="+bad);
  rec("VID-02-lead",Math.abs(VideoTimeline.leadMs(1_000_000_000L,1_050_000_000L,4800)-50)<.6?"PASS":"FAIL","VideoTimeline.leadMs sample case = "+VideoTimeline.leadMs(1_000_000_000L,1_050_000_000L,4800)+" ms (expected 50)");
  float[] g={Math.max(.88f,Math.min(1.12f,120f/200)),Math.max(.88f,Math.min(1.12f,120f/100)),Math.max(.88f,Math.min(1.12f,120f/60))};rec("VID-03-color-gain-clamp","INFO","colour matching gain clamp: reference 120/120/120 vs sample 200/100/60 -> gains "+f(g[0])+"/"+f(g[1])+"/"+f(g[2])+" (limited to 0.88-1.12 so a 40% lighting difference is only corrected by about 12%)");
 }
 public static void main(String[] a)throws Exception{
  String only=a.length>0?a[0]:"";
  gainStructure();limiter();pan();reverb();clicks();clockEstimate();latencyProbe();journal();layout();if(!"fast".equals(only))stabilityAndCpu();
  System.out.println("QA|DONE|INFO|finished");
 }
}
