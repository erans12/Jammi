package com.jammi.studio;
import android.app.ActivityManager;import android.graphics.*;import android.media.*;import android.opengl.*;import android.os.*;import android.util.Log;import android.view.*;import android.widget.FrameLayout;import java.io.*;import java.nio.*;import java.util.*;

/** Independent on-device QA harness. Extends MainActivity only to reach package-private engine classes. Logs QA|id|status|details to logcat tag JammiQA. */
public class QaActivity extends MainActivity {
 static final String TAG="JammiQA";static final int R48=48000;
 File out;FrameLayout qaRoot;
 static void log(String id,String status,String msg){Log.i(TAG,"QA|"+id+"|"+status+"|"+msg);}
 static String f(double v){return String.format(Locale.US,"%.2f",v);}
 @Override public void onCreate(Bundle b){super.onCreate(b);out=getExternalFilesDir("qa");out.mkdirs();String mode=getIntent().getStringExtra("mode");if(mode==null)mode="engine";final String m=mode;new Thread(()->{if(m.equals("engine"))runAll();else new Workflow(this).run(m);},"QA").start();}
 @Override public void startActivityForResult(android.content.Intent intent,int code){if(intent.getComponent()!=null&&intent.getComponent().getClassName().equals(QaCover.class.getName())){super.startActivityForResult(intent,code);return;}log("UI-intercept","INFO","app asked to open "+intent.getAction()+" (request "+code+"); the save dialog is skipped in the test");}
 void runAll(){
  try{Thread.sleep(2500);}catch(Exception e){}
  step("memory",this::testMemory);
  step("memory-streaming",this::testStreamingMemory);
  step("synth",this::makeTakes);
  step("capture-encoder",this::testCaptureEncoder);
  step("video-export-single",this::testSingleExport);
  step("session-export",this::testSessionExport);
  step("mastered-export",this::testMasteredExport);
  step("drift-pts",this::testDriftPts);
  step("overlay-preview",this::testOverlay);
  step("camera-capture",this::testCamera);
  log("DONE","INFO","finished");
 }
 interface Body{void run()throws Exception;}
 void step(String name,Body b){long t=System.nanoTime();try{b.run();}catch(Throwable e){StringWriter sw=new StringWriter();e.printStackTrace(new PrintWriter(sw));log("ERR-"+name,"FAIL",e+" | "+sw.toString().replace('\n',' ').substring(0,Math.min(900,sw.toString().length())));}log("STEP-"+name,"INFO","took "+f((System.nanoTime()-t)/1e9)+" s");}

 // ---------- EGL helper ----------
 static final class Egl{EGLDisplay d;EGLContext c;EGLSurface s;
  Egl(Surface surface)throws Exception{d=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] v=new int[2];if(!EGL14.eglInitialize(d,v,0,v,1))throw new IOException("egl init");int[] attrs={EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,0x3142,1,EGL14.EGL_NONE};EGLConfig[] cfg=new EGLConfig[1];int[] n=new int[1];if(!EGL14.eglChooseConfig(d,attrs,0,cfg,0,1,n,0)||n[0]==0)throw new IOException("egl config");c=EGL14.eglCreateContext(d,cfg[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);s=EGL14.eglCreateWindowSurface(d,cfg[0],surface,new int[]{EGL14.EGL_NONE},0);if(!EGL14.eglMakeCurrent(d,s,s,c))throw new IOException("egl current");}
  void swap(long ns){EGLExt.eglPresentationTimeANDROID(d,s,ns);EGL14.eglSwapBuffers(d,s);}
  void close(){EGL14.eglMakeCurrent(d,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);EGL14.eglDestroySurface(d,s);EGL14.eglDestroyContext(d,c);EGL14.eglReleaseThread();EGL14.eglTerminate(d);}
 }
 /** Draws in "displayed" coordinates (after the rotation hint). */
 static final class Pen{final int rawW,rawH,rot,dispW,dispH;Pen(int w,int h,int rot){rawW=w;rawH=h;this.rot=rot;dispW=rot==90?h:w;dispH=rot==90?w:h;GLES20.glViewport(0,0,w,h);}
  void clear(int r,int g,int b){GLES20.glDisable(GLES20.GL_SCISSOR_TEST);GLES20.glClearColor(r/255f,g/255f,b/255f,1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);}
  void rect(int x0,int y0,int x1,int y1,int r,int g,int b){int rx0,rx1,ry0,ry1;if(rot==90){rx0=y0;rx1=y1;ry0=rawH-x1;ry1=rawH-x0;}else{rx0=x0;rx1=x1;ry0=y0;ry1=y1;}GLES20.glEnable(GLES20.GL_SCISSOR_TEST);GLES20.glScissor(rx0,rawH-ry1,Math.max(1,rx1-rx0),Math.max(1,ry1-ry0));GLES20.glClearColor(r/255f,g/255f,b/255f,1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);}
 }
 interface Drawer{void draw(int frame,Pen pen);}
 /** Encodes exact-timestamp synthetic video through MediaCodec + EGL. */
 static void synth(File file,int w,int h,int rot,int frames,Drawer drawer)throws Exception{
  MediaFormat fmt=MediaFormat.createVideoFormat("video/avc",w,h);fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);fmt.setInteger(MediaFormat.KEY_BIT_RATE,8000000);fmt.setInteger(MediaFormat.KEY_FRAME_RATE,30);fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
  final MediaCodec codec=MediaCodec.createEncoderByType("video/avc");codec.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);Surface surface=codec.createInputSurface();codec.start();final MediaMuxer mux=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);mux.setOrientationHint(rot);
  final Throwable[] err=new Throwable[1];Thread drain=new Thread(()->{try{MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int track=-1;boolean started=false;while(true){int i=codec.dequeueOutputBuffer(info,10000);if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=mux.addTrack(codec.getOutputFormat());mux.start();started=true;}else if(i>=0){if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0&&started){ByteBuffer bb=codec.getOutputBuffer(i);bb.position(info.offset);bb.limit(info.offset+info.size);mux.writeSampleData(track,bb,info);}boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(i,false);if(eos)break;}}mux.stop();}catch(Throwable e){err[0]=e;}});drain.start();
  Egl egl=new Egl(surface);Pen pen=new Pen(w,h,rot);for(int i=0;i<frames;i++){drawer.draw(i,pen);egl.swap(i*1000000000L/30);}codec.signalEndOfInputStream();drain.join(60000);egl.close();codec.stop();codec.release();surface.release();mux.release();if(err[0]!=null)throw new IOException("synth encoder: "+err[0]);
 }
 static void scene(Pen p,boolean flash,int wall0,int wall1,int wall2,int fl0,int fl1,int fl2,int boxX,int frame){
  if(flash){p.clear(255,255,255);return;}
  p.clear(fl0,fl1,fl2);p.rect(0,0,p.dispW,320,wall0,wall1,wall2);p.rect(boxX,500,boxX+200,1100,200,40,200);p.rect(boxX+30,20,boxX+170,70,255,140,0);p.rect(boxX,100,boxX+30,130,0,255,0);p.rect(boxX+30,1200,boxX+170,1250,0,255,255);
  int bx=(frame*12)%(p.dispW-60);p.rect(bx,1260,bx+60,1275,255,255,255); // moving marker proves frames advance
 }
 void makeTakes()throws Exception{
  File dir=getFilesDir();
  synth(new File(dir,"qa-take0.mp4"),1280,720,90,180,(i,p)->scene(p,i>=60&&i<63,150,140,130,60,70,80,100,i));
  synth(new File(dir,"qa-take1.mp4"),1280,720,90,120,(i,p)->scene(p,false,125,117,108,30,45,60,420,i));
  log("SYN-01-synthetic-takes","INFO","created two landscape 1280x720 takes with rotation hint 90 (take0 6.0 s with a white flash at 2.000 s, take1 4.0 s, darker wall/floor)");
 }

 // ---------- Memory model ----------
 void testMemory(){
  Runtime rt=Runtime.getRuntime();ActivityManager am=(ActivityManager)getSystemService(ACTIVITY_SERVICE);log("MEM-01-heap","INFO","heap limit "+(rt.maxMemory()>>20)+" MiB, memoryClass "+am.getMemoryClass()+" MB, largeMemoryClass "+am.getLargeMemoryClass()+" MB; manifest does not request largeHeap");
  for(int n:new int[]{4,8,12}){ArrayList<short[]> held=new ArrayList<>();boolean ok=true;String what="";try{for(int i=0;i<n;i++)held.add(new short[R48*180]);what="takes";short[] play=new short[(R48*180+R48*3)*2];what="playAll buffer";short[] mix=new short[(R48*180+R48*3)*2];what="mix result";ByteBuffer wav=ByteBuffer.allocate(44+mix.length*2);what="wav";}catch(OutOfMemoryError e){ok=false;}held.clear();System.gc();log("MEM-02-legacy-model-"+n,"INFO","0.9.6 allocation model (no longer used by the app): "+(ok?"fits":"does not fit")+" - "+n+" takes of 180 s (the in-app maximum length) plus the playAll buffer, the stereo mix and the WAV buffer needed to export: "+(ok?"fits":"OutOfMemoryError while allocating "+what)+" with this heap");}
 }

 // ---------- Capture encoder timing ----------
 static double lum(Bitmap b,int x,int y){int c=b.getPixel(Math.min(b.getWidth()-1,x),Math.min(b.getHeight()-1,y));return (Color.red(c)+Color.green(c)+Color.blue(c))/3.0;}
 /** Presentation time (s) of the first stored frame whose centre is white, read at each frame's own pts (exact, no sampling grid). -1 if none. */
 static double flashPts(File video,double toS)throws Exception{MediaExtractor ex=new MediaExtractor();ArrayList<Long> pts=new ArrayList<>();try{ex.setDataSource(video.getAbsolutePath());for(int i=0;i<ex.getTrackCount();i++)if(ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("video/")){ex.selectTrack(i);break;}while(true){long t=ex.getSampleTime();if(t<0)break;pts.add(t);ex.advance();}}finally{ex.release();}Collections.sort(pts);MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(video.getAbsolutePath());for(long t:pts){if(t>toS*1e6)break;Bitmap b=r.getFrameAtTime(t,MediaMetadataRetriever.OPTION_CLOSEST);if(b==null)continue;double v=lum(b,b.getWidth()/2,b.getHeight()/2);b.recycle();if(v>200)return t/1e6;}}finally{r.release();}return -1;}
 static double flashTime(File video,double fromS,double toS)throws Exception{return flashTime(video,fromS,toS,-1,-1);}
 static double flashTime(File video,double fromS,double toS,int px,int py)throws Exception{MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(video.getAbsolutePath());for(double t=fromS;t<=toS;t+=1.0/60){Bitmap b=r.getFrameAtTime((long)(t*1e6),MediaMetadataRetriever.OPTION_CLOSEST);if(b==null)continue;double v=lum(b,px<0?b.getWidth()/2:px,py<0?b.getHeight()/2:py);b.recycle();if(v>200)return t;}}finally{r.release();}return -1;}
 /** 0.11 camfix (CAP-03 FAIL in design8b run 48799726535): the flash used to be a 100 ms time window (1.5-1.6 s after start). That run's
  * largest frame gap was 169.79 ms: this drawing thread stalled across the whole window, no flash frame was drawn, flashNs stayed 0
  * and "expected" became minus the encoder's first frame time, i.e. minus the emulator's uptime (-96689 ms; the step ran ~95-97 s after
  * boot), and the file rightly held no white frame. The encoder was not at fault. The flash is now the first 3 frames drawn from 1.5 s
  * on, whatever the timing, and its expected file time comes from the first flash frame's own presentation time. The pass rule is
  * unchanged (found, |error| < 80 ms). CAP-05 repeats the run with a forced stall across the old window. The flash is found at each
  * stored frame's own pts (flashPts): the 1/60 s scan with OPTION_CLOSEST returns the frame NEAREST to t, so after a long gap it
  * reports the flash half a gap early (camfix run 49015898711: -94 ms after a 195 ms gap, expected matched the flash frame's pts). */
 void testCaptureEncoder()throws Exception{
  Object[] r=encoderRun(new File(out,"capture-encoder.mp4"),false);CaptureEncoder enc=(CaptureEncoder)r[0];long startNs=(Long)r[1];
  log("CAP-01-encoder-finish",(Boolean)r[2]?"PASS":"FAIL","CaptureEncoder.finish()="+r[2]+" failure="+enc.failure+" frames submitted="+r[3]+" file="+(((File)r[4]).length()/1024)+" KiB");
  double startupMs=(enc.firstFrameNs-startNs)/1e6;log("CAP-02-first-frame-latency",startupMs<=1100?"PASS":"WARN","start() to first stored frame (waits for a keyframe): "+f(startupMs)+" ms; the take's video begins this long after audio started (compensated by videoLeadMs, but the first moments of the performance have no picture)");
  log("CAP-03-flash-time",(String)r[5],(String)r[6]);
  MediaExtractor ex=new MediaExtractor();ex.setDataSource(((File)r[4]).getAbsolutePath());ex.selectTrack(0);int count=0,keys=0;long last=-1,maxGap=0;long firstT=-1;while(true){long tm=ex.getSampleTime();if(tm<0)break;if(firstT<0)firstT=tm;if(last>=0)maxGap=Math.max(maxGap,tm-last);last=tm;count++;if((ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0)keys++;ex.advance();}ex.release();
  log("CAP-04-file-structure","INFO","stored frames="+count+" keyframes="+keys+" first pts="+firstT+" us, last pts="+last+" us, largest gap="+f(maxGap/1000.0)+" ms (live camera submitted every ~25-30 ms)");
  Object[] st=encoderRun(new File(out,"capture-encoder-stall.mp4"),true);
  log("CAP-05-flash-after-stall",(String)st[5],"forced stall of this drawing thread across the old 100 ms flash window; "+st[6]);
 }
 /** One encoder take of synthetic frames: {encoder, startNs, finished, frames drawn, file, CAP status, CAP detail}. */
 Object[] encoderRun(File file,boolean stall)throws Exception{
  CaptureEncoder enc=new CaptureEncoder(file,1280,720,90,true);Egl egl=new Egl(enc.surface);Pen pen=new Pen(1280,720,90);
  long loopStart=System.nanoTime(),startNs=0,flashNs=0,lastSwap=0,maxSubmitGap=0,stallMs=0;boolean started=false,stalled=false;int drawn=0,flashFrames=0,oldRuleFrames=0;
  long offsetMs=(SystemClock.elapsedRealtimeNanos()-System.nanoTime())/1000000;
  while(true){long nowNs=System.nanoTime();double t=(nowNs-loopStart)/1e9;if(!started&&t>=0.6){startNs=System.nanoTime();enc.start();started=true;}double sinceStart=started?(nowNs-startNs)/1e9:-1;if(sinceStart>=3.6)break;
   if(started&&sinceStart>=1.5&&sinceStart<1.6)oldRuleFrames++; // frames the 100 ms window rule (design8b and earlier) would have drawn white
   boolean flash=started&&sinceStart>=1.5&&flashFrames<3;if(flash)pen.clear(255,255,255);else scene(pen,false,150,140,130,60,70,80,100,drawn);
   long boot=SystemClock.elapsedRealtimeNanos(),mono=System.nanoTime();egl.swap(boot);if(flash){if(flashFrames==0)flashNs=mono;flashFrames++;}
   if(lastSwap!=0)maxSubmitGap=Math.max(maxSubmitGap,mono-lastSwap);lastSwap=mono;drawn++;
   if(stall&&!stalled&&sinceStart>=1.40&&sinceStart<1.5){stalled=true;long until=startNs+1620000000L;stallMs=Math.max(0,(until-System.nanoTime())/1000000);if(stallMs>0)Thread.sleep(stallMs);}else try{Thread.sleep(25);}catch(Exception e){}}
  egl.close();boolean ok=enc.finish();
  double expected=flashNs==0?Double.NaN:(flashNs-enc.firstFrameNs)/1e9;double seen=flashPts(file,3.6);
  String status=flashFrames==0||seen<0?"FAIL":Math.abs(seen-expected)<0.08?"PASS":stall?"FAIL":"WARN";
  String detail=(flashFrames==0?"the test drew no flash frame; ":"flash expected at "+f(expected*1000)+" ms after the stored first frame, found in file at "+f(seen*1000)+" ms (error "+f((seen-expected)*1000)+" ms, one frame = 33 ms); ")
   +"flash frames drawn "+flashFrames+" (the old 100 ms window rule: "+oldRuleFrames+")"+(stall?", stall "+stallMs+" ms, design8b failure reproduced by the old rule: "+(stalled&&oldRuleFrames==0?"yes":"no"):"")
   +"; largest submit gap "+f(maxSubmitGap/1e6)+" ms; frames drawn "+drawn+"; encoder clock base "+enc.clock.base()+", boot-monotonic offset "+offsetMs+" ms, first stored frame "+f((enc.firstFrameNs-startNs)/1e6)+" ms from start()";
  return new Object[]{enc,startNs,ok,drawn,file,status,detail};
 }

 // ---------- Decoding helpers ----------
 static double lastOnsetMs=-1;
 static short[] decodeAudio(File file,int[] info)throws Exception{
  MediaExtractor ex=new MediaExtractor();ex.setDataSource(file.getAbsolutePath());int track=-1;MediaFormat fmt=null;for(int i=0;i<ex.getTrackCount();i++){MediaFormat tf=ex.getTrackFormat(i);if(tf.getString(MediaFormat.KEY_MIME).startsWith("audio/")){track=i;fmt=tf;break;}}if(track<0)throw new IOException("no audio track");ex.selectTrack(track);
  MediaCodec dec=MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));dec.configure(fmt,null,null,0);dec.start();ByteArrayOutputStream bos=new ByteArrayOutputStream();MediaCodec.BufferInfo bi=new MediaCodec.BufferInfo();boolean inDone=false,outDone=false;int channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
  while(!outDone){if(!inDone){int ii=dec.dequeueInputBuffer(10000);if(ii>=0){ByteBuffer ib=dec.getInputBuffer(ii);int n=ex.readSampleData(ib,0);if(n<0){dec.queueInputBuffer(ii,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inDone=true;}else{dec.queueInputBuffer(ii,0,n,ex.getSampleTime(),0);ex.advance();}}}int oi=dec.dequeueOutputBuffer(bi,10000);if(oi>=0){ByteBuffer ob=dec.getOutputBuffer(oi);byte[] chunk=new byte[bi.size];ob.position(bi.offset);ob.get(chunk);bos.write(chunk);outDone=(bi.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;dec.releaseOutputBuffer(oi,false);}else if(oi==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){MediaFormat of=dec.getOutputFormat();channels=of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);}}
  dec.stop();dec.release();ex.release();byte[] raw=bos.toByteArray();short[] s=new short[raw.length/2];ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);info[0]=channels;info[1]=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);return s;
 }
 static double amp(short[] x,int ch,int chs,int start,int n,double hz,int rate){double re=0,im=0;for(int i=0;i<n;i++){double v=x[(start+i)*chs+ch];double ph=2*Math.PI*hz*i/rate;re+=v*Math.cos(ph);im+=v*Math.sin(ph);}return 2*Math.hypot(re,im)/n;}
 static double db(double v){return 20*Math.log10(Math.max(1e-9,v));}
 static short[] testAudio(boolean stereo){int n=R48*6,ch=stereo?2:1;short[] a=new short[n*ch];for(int i=0;i<n;i++){double t=i/(double)R48;double l=0,r=0;if(t>=2.0&&t<2.01){l=r=20000*Math.sin(2*Math.PI*1000*(t-2.0));}if(t>=3.0&&t<3.5){l=8000*Math.sin(2*Math.PI*440*t);r=8000*Math.sin(2*Math.PI*1760*t);}if(stereo){a[i*2]=(short)Math.round(l);a[i*2+1]=(short)Math.round(r);}else a[i]=(short)Math.round(l!=0?l:0);}return a;}
 void analyseAudio(String tag,File file,boolean stereo)throws Exception{
  int[] info=new int[2];short[] d=decodeAudio(file,info);int chs=info[0];int frames=d.length/chs;int onset=-1;for(int i=0;i<frames;i++){if(Math.abs(d[i*chs])>6000){onset=i;break;}}lastOnsetMs=onset<0?-1:onset*1000.0/info[1];
  log(tag+"-audio-onset","INFO","decoded "+frames+" frames, "+chs+" ch @"+info[1]+" Hz; 1 kHz click that was placed at 2000.00 ms is at "+(onset<0?"NOT FOUND":f(onset*1000.0/info[1])+" ms (AAC encoder delay / priming = "+f(onset*1000.0/info[1]-2000)+" ms)"));
  int start=(int)(3.1*R48),len=(int)(0.3*R48);double l440=amp(d,0,chs,start,len,440,R48),l1760=amp(d,0,chs,start,len,1760,R48);
  if(stereo&&chs==2){double r1760=amp(d,1,chs,start,len,1760,R48),r440=amp(d,1,chs,start,len,440,R48);log(tag+"-audio-tone-level","INFO","channel levels vs the source tones (8000): L 440 Hz "+f(db(l440/8000))+" dB, R 1760 Hz "+f(db(r1760/8000))+" dB; crosstalk L->R(440) "+f(db(r440/Math.max(1,l440)))+" dB, R->L(1760) "+f(db(l1760/Math.max(1,r1760)))+" dB");}
  else log(tag+"-audio-tone-level","INFO","L 440 Hz level vs source "+f(db(l440/8000))+" dB");
  double floor=0;int fs=(int)(4.2*R48),fl=(int)(0.8*R48);for(int i=0;i<fl;i++){double v=d[(fs+i)*chs];floor+=v*v;}log(tag+"-audio-silence-floor","INFO","noise floor in the silent section: "+f(db(Math.sqrt(floor/fl)/32768))+" dBFS");
 }
 void testSingleExport()throws Exception{
  File video=new File(getFilesDir(),"qa-take0.mp4");File result=new File(out,"single-export.mp4");long t=System.nanoTime();VideoExport.write(video,PcmStream.of(testAudio(true),2),0,1.0,result,()->false);log("EXP-00-aac-delay","INFO","device AAC encoder priming measured by the app: "+VideoExport.aacDelayFrames(2)+" frames");log("EXP-01-single-export","INFO","VideoExport.write (copy video, AAC 320 kbps) took "+f((System.nanoTime()-t)/1e9)+" s, "+(result.length()/1024)+" KiB");
  analyseAudio("EXP-02-single",result,true);double flash=flashTime(result,1.5,2.6);log("EXP-03-single-av-offset",(flash>=0&&lastOnsetMs>=0&&Math.abs(lastOnsetMs-2000)<=2)?"PASS":"FAIL","audio click onset "+f(lastOnsetMs)+" ms vs placed 2000 ms (error "+f(lastOnsetMs-2000)+" ms; video frame grid 33.3 ms). ");log("EXP-03-single-flash","INFO","video flash that was drawn at 2000 ms appears at "+(flash<0?"NOT FOUND":f(flash*1000)+" ms")+" in the exported file; the audio click appears per the previous line. A/V offset = audio onset minus this flash time.");
 }

 // ---------- Session export (GPU composition) ----------
 static int[] px(Bitmap b,int x,int y){int c=b.getPixel(Math.max(0,Math.min(b.getWidth()-1,x)),Math.max(0,Math.min(b.getHeight()-1,y)));return new int[]{Color.red(c),Color.green(c),Color.blue(c)};}
 static String rgb(int[] c){return c[0]+"/"+c[1]+"/"+c[2];}
 static boolean near(int[] c,int r,int g,int b,int tol){return Math.abs(c[0]-r)<=tol&&Math.abs(c[1]-g)<=tol&&Math.abs(c[2]-b)<=tol;}
 ArrayList<Take> qaTakes(){ArrayList<Take> list=new ArrayList<>();for(int i=0;i<2;i++){Take t=new Take();t.name="QA "+i;t.video="qa-take"+i+".mp4";t.sceneSlot=i;t.videoLeadMs=0;t.offset=0;t.data=Pcm.of(new short[R48*(i==0?6:4)]);list.add(t);}return list;}
 void saveFrame(Bitmap b,String name)throws Exception{try(FileOutputStream o=new FileOutputStream(new File(out,name))){b.compress(Bitmap.CompressFormat.PNG,100,o);}}
 void testSessionExport()throws Exception{
  ArrayList<Take> takes=qaTakes();short[] audio=testAudio(true);float[] cuts=SceneLayout.equal(2);File dir=getFilesDir();
  for(boolean blend:new boolean[]{true,false}){File result=new File(out,blend?"session-blend.mp4":"session-plain.mp4");long t=System.nanoTime();final int[] lastPct={0};SessionExport.write(dir,takes,audio,result,true,cuts,blend,new SessionExport.Progress(){public void update(int p){lastPct[0]=p;}});double sec=(System.nanoTime()-t)/1e9;
   log("EXP-10-session-export-"+(blend?"blend":"plain"),"INFO","6 s, 2 takes, 1080x1920@30: export took "+f(sec)+" s ("+f(sec/6)+"x duration) on this software-codec emulator; "+(result.length()/1024)+" KiB ("+f(result.length()*8/6.0/1e6)+" Mbps)");
   MediaMetadataRetriever r=new MediaMetadataRetriever();r.setDataSource(result.getAbsolutePath());Bitmap b=r.getFrameAtTime(1000000L,MediaMetadataRetriever.OPTION_CLOSEST);
   if(b==null){log("EXP-11-frame","FAIL","could not decode frame at 1.0 s");r.release();continue;}saveFrame(b,"frame-"+(blend?"blend":"plain")+"-1s.png");
   String tag="EXP-12-"+(blend?"blend":"plain");
   if(blend){
    int[] orange=px(b,300,67),cyan=px(b,300,1837),green=px(b,172,172),magenta=px(b,300,1200),magenta1=px(b,780,1200);
    boolean upright=near(orange,255,140,0,60)&&near(cyan,0,255,255,60);boolean notMirrored=near(green,0,255,0,60);
    log("EXP-12-orientation",upright?"PASS":"FAIL","portrait-rotation hint 90: top marker (orange expected) sampled "+rgb(orange)+", bottom marker (cyan expected) "+rgb(cyan)+" -> "+(upright?"upright":"ROTATED/FLIPPED"));
    log("EXP-13-mirror",notMirrored?"PASS":"FAIL","left-side tick (green expected at left) sampled "+rgb(green)+" -> "+(notMirrored?"not mirrored":"MIRRORED"));
    log("EXP-14-slot-placement",(near(magenta,200,40,200,50)&&near(magenta1,200,40,200,50))?"PASS":"FAIL","performer boxes: slot0 "+rgb(magenta)+" slot1 "+rgb(magenta1)+" (magenta expected inside each half)");
    StringBuilder prof=new StringBuilder();int[] a=px(b,420,1750),c2=px(b,660,1750);double hi=a[0],lo=c2[0];int x10=-1,x90=-1;double minLum=1e9;for(int x=420;x<=660;x+=2){int[] p=px(b,x,1750);double frac=(p[0]-lo)/(hi-lo);if(x90<0&&frac<=.9)x90=x;if(x10<0&&frac<=.1)x10=x;minLum=Math.min(minLum,(p[0]+p[1]+p[2])/3.0);}
    log("EXP-15-seam-profile","INFO","floor colour left of seam "+rgb(a)+", right of seam "+rgb(c2)+"; 90%->10% transition spans "+(x90<0||x10<0?"n/a":(x10-x90)+" px")+" of 1080 (blend feather); darkest sample across the seam "+f(minLum)+" (no black gap if >= right-side level "+f((c2[0]+c2[1]+c2[2])/3.0)+")");
   }
   int[] w0=px(b,270,150),w1=px(b,810,150);log("EXP-16-wall-colour-"+(blend?"blend":"plain"),"INFO","upper wall: slot0 "+rgb(w0)+" slot1 "+rgb(w1)+" -> right/left brightness ratio "+f((w1[0]+w1[1]+w1[2])/(double)Math.max(1,w0[0]+w0[1]+w0[2]))+" (source takes were 0.83)");
   Bitmap late=r.getFrameAtTime(5000000L,MediaMetadataRetriever.OPTION_CLOSEST);if(late!=null){int[] s1=px(late,810,1200);saveFrame(late,"frame-"+(blend?"blend":"plain")+"-5s.png");log("EXP-17-clip-end-behaviour-"+(blend?"blend":"plain"),"INFO","take 1 ends at 4.0 s; at 5.0 s its slot shows "+rgb(s1)+" ("+(near(s1,200,40,200,40)?"last frame is frozen on screen":"slot goes blank/background")+")");}
   r.release();
   if(blend){analyseAudio("EXP-18-session",result,true);log("EXP-18b-session-av-offset",Math.abs(lastOnsetMs-2000)<=2?"PASS":"FAIL","session export: click onset "+f(lastOnsetMs)+" ms vs 2000 ms placed");double flash=flashTime(result,1.5,2.6,270,900);log("EXP-19-session-flash","INFO","take0 flash (drawn at 2000 ms) appears in the composited video at "+(flash<0?"NOT FOUND":f(flash*1000)+" ms"));
    MediaExtractor ex=new MediaExtractor();ex.setDataSource(result.getAbsolutePath());int vt=-1,at=-1;long vdur=0,adur=0;for(int i=0;i<ex.getTrackCount();i++){MediaFormat tf=ex.getTrackFormat(i);String m=tf.getString(MediaFormat.KEY_MIME);if(m.startsWith("video/")){vt=i;vdur=tf.getLong(MediaFormat.KEY_DURATION);}if(m.startsWith("audio/")){at=i;adur=tf.getLong(MediaFormat.KEY_DURATION);}}ex.selectTrack(vt);int n=0;long last=-1,minGap=Long.MAX_VALUE,maxGap=0;while(true){long tm=ex.getSampleTime();if(tm<0)break;if(last>=0){minGap=Math.min(minGap,tm-last);maxGap=Math.max(maxGap,tm-last);}last=tm;n++;ex.advance();}ex.release();
    log("EXP-20-container","INFO","video frames "+n+" (180 expected), frame gap min/max "+f(minGap/1000.0)+"/"+f(maxGap/1000.0)+" ms, video duration "+f(vdur/1000.0)+" ms, audio duration "+f(adur/1000.0)+" ms");}
  }
 }

 // ---------- Live overlay preview (screenshot is taken by the shell) ----------
 void testOverlay()throws Exception{
  final ArrayList<Take> list=qaTakes();final Object lock=new Object();
  runOnUiThread(()->{takes.clear();takes.addAll(list);sharedStage=true;sceneSlots=2;sceneCuts=SceneLayout.equal(2);qaRoot=new FrameLayout(this);qaRoot.setBackgroundColor(0xff000000);FeatherStage s=new FeatherStage(this);s.setBackgroundColor(0xff0b0d0c);qaRoot.addView(s,new FrameLayout.LayoutParams(-1,-1));setContentView(qaRoot);qaRoot.post(()->prepareVisuals(s,true));});
  Thread.sleep(9000);log("SHOT","READY","overlay preview should be visible now");Thread.sleep(9000);runOnUiThread(()->{closeVisuals();takes.clear();});Thread.sleep(500);
 }

 // ---------- Real camera + encoder ----------
 void testCamera()throws Exception{
  final TextureView[] tv=new TextureView[1];final Object ready=new Object();final String[] state={"wait"};
  runOnUiThread(()->{qaRoot=new FrameLayout(this);qaRoot.setBackgroundColor(0xff000000);tv[0]=new TextureView(this);qaRoot.addView(tv[0],new FrameLayout.LayoutParams(-1,-1));setContentView(qaRoot);});Thread.sleep(800);
  final VideoCapture vc=new VideoCapture(this,tv[0],false,"");
  runOnUiThread(()->vc.prepare(new VideoCapture.Ready(){public void ready(){synchronized(ready){state[0]="ready";ready.notifyAll();}}public void failed(String m){synchronized(ready){state[0]="failed: "+m;ready.notifyAll();}}}));
  long until=System.currentTimeMillis()+20000;synchronized(ready){while(state[0].equals("wait")&&System.currentTimeMillis()<until)ready.wait(500);}
  if(!state[0].equals("ready")){log("CAM-01-open","FAIL","camera did not open: "+state[0]+" (emulator camera may be unavailable)");return;}
  log("CAM-01-open","PASS","camera opened, recording size "+vc.width+"x"+vc.height+", orientation "+vc.orientation);
  Thread.sleep(1500);long n0=System.nanoTime();long started=vc.start();Thread.sleep(4000);boolean ok=vc.stop();File file=vc.file;
  log("CAM-02-record",ok?"PASS":"FAIL","stop() returned "+ok+"; start()->first stored frame "+f((vc.startedNs-n0)/1e6)+" ms; file "+(file==null?"missing":(file.length()/1024)+" KiB"));
  if(file!=null&&file.exists()){File copy=new File(out,"camera-take.mp4");copy(file,copy);MediaExtractor ex=new MediaExtractor();ex.setDataSource(file.getAbsolutePath());ex.selectTrack(0);MediaFormat tf=ex.getTrackFormat(0);int n=0,keys=0;long last=-1,maxGap=0,first=-1;while(true){long tm=ex.getSampleTime();if(tm<0)break;if(first<0)first=tm;if(last>=0)maxGap=Math.max(maxGap,tm-last);last=tm;n++;if((ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0)keys++;ex.advance();}ex.release();double dur=(last-first)/1e6;
   log("CAM-03-file","INFO","frames "+n+" over "+f(dur)+" s = "+f(n/Math.max(.1,dur))+" fps, keyframes "+keys+", largest gap "+f(maxGap/1000.0)+" ms, format "+tf.getInteger(MediaFormat.KEY_WIDTH)+"x"+tf.getInteger(MediaFormat.KEY_HEIGHT));}
 }
 static void copy(File a,File b)throws IOException{try(FileInputStream i=new FileInputStream(a);FileOutputStream o=new FileOutputStream(b)){byte[] buf=new byte[65536];int n;while((n=i.read(buf))>0)o.write(buf,0,n);}}

 // ---------- 0.9.7 regression: memory streaming ----------
 void testStreamingMemory()throws Exception{
  Runtime rt=Runtime.getRuntime();System.gc();long base=rt.totalMemory()-rt.freeMemory();
  File dir=new File(getFilesDir(),"qa-mem");dir.mkdirs();ArrayList<LiveMixer.Source> list=new ArrayList<>();byte[] block=new byte[96000];for(int i=0;i<block.length;i+=2){short v=(short)(3000*Math.sin(i*.01));block[i]=(byte)v;block[i+1]=(byte)(v>>8);}
  for(int t=0;t<12;t++){File f=new File(dir,"take"+t+".pcm");try(FileOutputStream o=new FileOutputStream(f)){for(int s2=0;s2<180;s2++)o.write(block);}final Pcm p=Pcm.map(f,0);final float pan=(t-5.5f)/6;list.add(new LiveMixer.Source(){public Pcm audio(){return p;}public float gain(){return .5f;}public boolean muted(){return false;}public int offsetMs(){return 0;}public float pan(){return pan;}public float reverb(){return .2f;}});}
  final long[] peak={0};final boolean[] run={true};Thread probe=new Thread(()->{while(run[0]){peak[0]=Math.max(peak[0],rt.totalMemory()-rt.freeMemory());try{Thread.sleep(20);}catch(Exception e){}}});probe.start();
  long t0=System.nanoTime();Mastering.Renderer r=Mastering.mix(list.toArray(new LiveMixer.Source[0]),48000L*183,"Hall",.5f,100);Mastering.Plan plan=Mastering.analyze(r,()->false);File wav=new File(dir,"mix.wav");try(FileOutputStream o=new FileOutputStream(wav)){Wav.write(Mastering.render(r,plan),new BufferedOutputStream(o,1<<16));}double sec=(System.nanoTime()-t0)/1e9;run[0]=false;probe.join();
  double usedMb=(peak[0]-base)/1048576.0;
  log("MEM-10-12x3min-streamed-export",usedMb<64?"PASS":"FAIL","12 takes x 180 s memory-mapped + Hall + sends, mastered and written to WAV ("+(wav.length()>>20)+" MiB): extra Java heap during export "+f(usedMb)+" MiB (0.9.6 needed ~300 MiB and failed); "+plan+"; took "+f(sec)+" s for 183 s of audio on this emulator");
  File longTake=new File(dir,"long.pcm");try(FileOutputStream o=new FileOutputStream(longTake)){for(int s2=0;s2<1800;s2++)o.write(block);}System.gc();base=rt.totalMemory()-rt.freeMemory();Pcm lp=Pcm.map(longTake,0);long acc=0;for(int i=0;i<lp.length();i+=4800)acc+=lp.get(i);long after=rt.totalMemory()-rt.freeMemory();
  log("MEM-11-30min-take",lp.length()==48000*1800?"PASS":"FAIL","30-minute take ("+(longTake.length()>>20)+" MiB) opened by memory map: "+lp.length()+" samples, heap change "+f((after-base)/1048576.0)+" MiB");
  for(File f:dir.listFiles())f.delete();dir.delete();
 }

 // ---------- 0.9.7 regression: mastered export loudness on device codecs ----------
 static double[] lufsTp(short[] x,int chs){double[][] bq={{1.53512485958697,-2.69169618940638,1.19839281085285,-1.69065929318241,0.73248077421585},{1,-2,1,-1.99004745483398,0.99007225036621}};int n=x.length/chs;double[][] st=new double[chs*2][2];double[] e=new double[chs];ArrayList<Double> blocks=new ArrayList<>();double[] hops=new double[4];int h=0,fill=0;double hop=0;double tp=0;
  for(int i=0;i<n;i++){double sum=0;for(int c=0;c<chs;c++){double v=x[i*chs+c]/32768.0;for(int k=0;k<2;k++){double[] b=bq[k];double[] z=st[c*2+k];double y=b[0]*v+z[0];z[0]=b[1]*v-b[3]*y+z[1];z[1]=b[2]*v-b[4]*y;v=y;}sum+=v*v;
    if(i>0){double a0=x[(i-1)*chs+c],a1=x[i*chs+c];for(int k=1;k<16;k++){double t=k/16.0;double s2=0;for(int j=-8;j<=8;j++){int idx=i-1+j;if(idx<0||idx>=n)continue;double d=t-j;double sinc=Math.abs(d)<1e-9?1:Math.sin(Math.PI*d)/(Math.PI*d);double w=.5+.5*Math.cos(Math.PI*d/9);s2+=x[idx*chs+c]*sinc*w;}tp=Math.max(tp,Math.abs(s2));}tp=Math.max(tp,Math.abs(a1));}}
   hop+=sum;if(++fill==4800){hops[h%4]=hop/4800;h++;hop=0;fill=0;if(h>=4)blocks.add((hops[0]+hops[1]+hops[2]+hops[3])/4);}}
  double s=0;int c=0;for(double z:blocks)if(-0.691+10*Math.log10(z)>-70){s+=z;c++;}double gate=-0.691+10*Math.log10(s/c)-10;s=0;c=0;for(double z:blocks){double l=-0.691+10*Math.log10(z);if(l>-70&&l>gate){s+=z;c++;}}
  return new double[]{-0.691+10*Math.log10(s/c),20*Math.log10(tp/32768)};}
 void testMasteredExport()throws Exception{
  // 20 s vocal-like take peaking at -3 dBFS, exported through the app's mastering and AAC path
  int n=R48*20;short[] v=new short[n];Random rnd=new Random(7);double b0=0,env=0;double pk=0;float[] tmp=new float[n];for(int i=0;i<n;i++){double w=rnd.nextGaussian();b0=.995*b0+w*.1;double syl=Math.max(0,Math.sin(2*Math.PI*i/(R48*.35)));env+=(syl-env)*.002;tmp[i]=(float)(b0*env*(1+.5*Math.sin(2*Math.PI*180*i/R48)));pk=Math.max(pk,Math.abs(tmp[i]));}double sc=32768*Math.pow(10,-3/20.0)/pk;for(int i=0;i<n;i++)v[i]=(short)Math.round(tmp[i]*sc);
  final Pcm p=Pcm.of(v);Mastering.Renderer r=Mastering.take(p);Mastering.Plan plan=Mastering.analyze(r,()->false);File video=new File(getFilesDir(),"qa-take0.mp4");File result=new File(out,"mastered-take.mp4");
  VideoExport.write(video,Mastering.render(r,plan),0,1.0,result,()->false);int[] info=new int[2];short[] d=decodeAudio(result,info);double[] m=lufsTp(d,info[0]);
  log("B1-export-loudness",m[0]>=-18&&m[0]<=-13?"PASS":"FAIL","very dynamic raw vocal-like take (about 20 dB peak-to-loudness) peaking -3 dBFS; by design dynamics are kept (accept -18..-13 LUFS, typical material reaches -14 in the JVM suite); exported to MP4/AAC and decoded on device: "+f(m[0])+" LUFS (target -14 +-1; 0.9.6 measured -26.8). Plan: "+plan);
  log("B1-export-true-peak",m[1]<=-1.0?"PASS":"FAIL","true peak after AAC decode (16x sinc): "+f(m[1])+" dBTP (ceiling -1.0)");
 }

 // ---------- 0.9.7 regression: drift correction is applied to video timestamps ----------
 void testDriftPts()throws Exception{
  File video=new File(getFilesDir(),"qa-take0.mp4");File result=new File(out,"drift.mp4");double scale=1.0004;long lead=120;
  VideoExport.write(video,PcmStream.of(new short[R48*6*2],2),lead,scale,result,()->false);
  MediaExtractor a=new MediaExtractor();a.setDataSource(video.getAbsolutePath());a.selectTrack(0);MediaExtractor b=new MediaExtractor();b.setDataSource(result.getAbsolutePath());int vt=0;for(int i=0;i<b.getTrackCount();i++)if(b.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("video/"))vt=i;b.selectTrack(vt);
  double worst=0;int frames=0;while(true){long ta=a.getSampleTime(),tb=b.getSampleTime();if(ta<0||tb<0)break;double expected=lead*1000+(ta-lead*1000)/scale;worst=Math.max(worst,Math.abs(tb-expected));frames++;a.advance();b.advance();}a.release();b.release();
  double applied=(6000000-lead*1000)*(1-1/scale);log("B8-drift-video-rescale",worst<=1000&&applied>2*worst?"PASS":"FAIL",frames+" frames re-timed for a measured clock ratio of "+scale+" (400 ppm, correction reaches "+f(applied/1000)+" ms at the end): worst deviation from the expected timestamp "+f(worst)+" us (MP4 timescale rounding; limit 1 ms)");
 }
}
