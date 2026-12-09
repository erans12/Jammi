package com.jammi.studio;
import android.graphics.SurfaceTexture;import android.media.*;import android.opengl.*;import android.os.*;import android.view.Surface;import java.io.*;import java.nio.*;import java.util.*;
/** Sequential decode -> GPU composition -> encoder surface. No per-frame seeking or pixel readback. */
final class SessionExport {
 interface Progress {void update(int percent);default boolean cancelled(){return false;}/** 0.10.1: a named export stage begins (per-stage timing). */default void stage(String name,int videoFrames){}}
 static final int W=1080,H=1920,FPS=30;
 static void write(File dir,ArrayList<MainActivity.Take> takes,short[] audio,File result,boolean shared,float[] cuts,Progress progress)throws Exception{
  write(dir,takes,audio,result,shared,cuts,false,progress);
 }
 static void write(File dir,ArrayList<MainActivity.Take> takes,short[] audio,File result,boolean shared,float[] cuts,boolean blend,Progress progress)throws Exception{
  write(dir,takes,PcmStream.of(audio,2),result,shared,cuts,blend,progress);
 }
 /** Audio is streamed (mastered mix); video frames are timed by each take's lead and measured clock ratio. */
 static void write(File dir,ArrayList<MainActivity.Take> takes,PcmStream audio,File result,boolean shared,float[] cuts,boolean blend,Progress progress)throws Exception{
  write(dir,takes,audio,result,shared,cuts,blend,false,progress);
 }
 /** Uses {@link Composition} so placement, clipping, feathering and mirroring match the on-screen preview. */
 static void write(File dir,ArrayList<MainActivity.Take> takes,PcmStream audio,File result,boolean shared,float[] cuts,boolean blend,boolean mirror,Progress progress)throws Exception{
  write(dir,takes,audio,result,shared,cuts,blend,mirror,ExportPlan.full(),progress);
 }
 /** 0.10: frame size, length limit and watermark come from the {@link ExportPlan}. */
 static void write(File dir,ArrayList<MainActivity.Take> takes,PcmStream fullAudio,File result,boolean shared,float[] cuts,boolean blend,boolean mirror,ExportPlan plan,Progress progress)throws Exception{
  final int W=plan.width,H=plan.height;PcmStream audio=plan.maxMs==Long.MAX_VALUE?fullAudio:PcmStream.limit(fullAudio,plan.maxMs*48);Watermark mark=null;long startedNs=System.nanoTime();
  File silent=new File(result.getParentFile(),"session-silent.mp4");ArrayList<Clip> clips=new ArrayList<>();Encoder encoder=null;GL gl=null;HandlerThread callbacks=new HandlerThread("Jammi-video-frames");callbacks.start();boolean success=false;
  try{progress.stage("open-clips",0);encoder=new Encoder(silent,W,H);gl=new GL(encoder.surface);if(plan.watermark)mark=new Watermark(gl,W,H);Diag.log("export","plan","plan",plan.toString(),"encoder",encoder.description);StringBuilder skipped=new StringBuilder();int active=0;for(MainActivity.Take take:takes){if(take.archived||take.excluded)continue;active++;if(take.video.isEmpty()){skipped.append(take.name).append(": no video recorded; ");continue;}File vf=new File(dir,take.video);if(!vf.exists()){skipped.append(take.name).append(": video file missing; ");continue;}Clip clip=new Clip();clips.add(clip);clip.open(vf,take,new Handler(callbacks.getLooper()));}Diag.log("export","composition","activeTakes",active,"videoClips",clips.size(),"skipped",skipped.toString(),"mirror",mirror,"shared",shared);if(clips.isEmpty())throw new IOException(active==0?"No takes to export.":"None of the "+active+" takes has a usable video ("+skipped+")");
   Collections.sort(clips,(a,b)->Integer.compare(a.take.sceneSlot,b.take.sceneSlot));
   if(blend&&shared){progress.stage("blend-sample",0);float[] reference=null;for(Clip clip:clips){if(progress.cancelled())throw new IOException("Export cancelled.");float[] sample=BlendColor.sample(new File(dir,clip.take.video),clip.take.videoLeadMs);if(reference==null)reference=sample;clip.gain=BlendColor.gains(reference,sample);}}
   int frames=(int)Math.ceil(audio.frames()/48000.0*FPS),lastPercent=-1;progress.stage("video-frames",frames);
   for(int frame=0;frame<frames;frame++){if(progress.cancelled())throw new IOException("Export cancelled.");encoder.drain(false);GLES20.glViewport(0,0,W,H);GLES20.glClearColor(BACKDROP[0],BACKDROP[1],BACKDROP[2],1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);long ms=frame*1000L/FPS;
    for(int i=0;i<clips.size();i++){Clip clip=clips.get(i);long time=clip.take.videoLeadMs+Math.round((ms-clip.take.offset)*DriftEstimate.sane(clip.take.videoScale));if(ms<clip.take.offset||time<0)continue;clip.advance(Math.min(time*1000,Math.max(0,clip.duration-40000)),progress);if(clip.hasImage)drawClip(gl,clip,0,0,W,H,shared,cuts,mirror,i,clips.size(),false);}if(mark!=null)mark.draw(W,H);
    gl.present(frame*1000000000L/FPS);int percent=(frame+1)*95/Math.max(1,frames);if(percent!=lastPercent){progress.update(percent);lastPercent=percent;}
   }
   progress.stage("video-finish",frames);encoder.codec.signalEndOfInputStream();encoder.drain(true);encoder.finish();if(progress.cancelled())throw new IOException("Export cancelled.");progress.stage("audio-render-mux",frames);VideoExport.write(silent,audio,0,1.0,result,progress::cancelled);progress.stage("verify",frames);MediaExtractor verify=new MediaExtractor();try{verify.setDataSource(result.getAbsolutePath());boolean v=false,a=false;for(int i=0;i<verify.getTrackCount();i++){String mime=verify.getTrackFormat(i).getString(MediaFormat.KEY_MIME);v|=mime.startsWith("video/");a|=mime.startsWith("audio/");}if(!v||!a)throw new IOException("Export is missing audio or video");}finally{verify.release();}progress.update(100);success=true;Diag.log("export","performance","plan",plan.preset,"frames",frames,"clips",clips.size(),"seconds",(System.nanoTime()-startedNs)/1e9,"realtime",frames/(double)FPS/Math.max(1e-3,(System.nanoTime()-startedNs)/1e9),"bytes",result.length());
  }finally{for(Clip clip:clips)clip.close();if(mark!=null)mark.close();if(gl!=null)gl.close();if(encoder!=null)encoder.close();callbacks.quitSafely();silent.delete();if(!success)result.delete();}
 }
 static final float[] BACKDROP={.055f,.065f,.07f};
 /** One take drawn into a canvas of w x h pixels whose lower-left corner is (x0,y0) in GL window coordinates.
  * Shared by export and the live preview (StageCompositor), so both show the same composition. Premultiplied
  * output alpha (blend separate) keeps feathered edges correct over a transparent overlay; on an opaque canvas
  * the colours are the same as plain SRC_ALPHA blending. strip: legacy panel overlay as one row of tiles. */
 static void drawClip(GL gl,Clip clip,int x0,int y0,int W,int H,boolean shared,float[] cuts,boolean mirror,int i,int count,boolean strip){
  if(shared){Composition.Placement p=Composition.shared(W,H,cuts,clip.take.sceneSlot,mirror);
   GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
   GLES20.glScissor(x0+p.clipLeft,y0+H-p.frameY-p.frameH,Math.max(1,p.clipRight-p.clipLeft),p.frameH);
   float fit=Math.min(p.frameW/(float)clip.width,p.frameH/(float)clip.height);
   int fw=Math.round(clip.width*fit),fh=Math.round(clip.height*fit);
   GLES20.glViewport(x0+p.frameX+(p.frameW-fw)/2,y0+H-p.frameY-p.frameH+(p.frameH-fh)/2,fw,fh);
   GLES20.glEnable(GLES20.GL_BLEND);
   GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE_MINUS_SRC_ALPHA,GLES20.GL_ONE,GLES20.GL_ONE_MINUS_SRC_ALPHA);
   gl.mirror=mirror;
   gl.draw(clip,p.featherWidth>0?x0+p.featherStart:-1,p.featherWidth);
   GLES20.glDisable(GLES20.GL_BLEND);
   GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
   return;}
  int cols=strip?Math.max(1,Math.min(4,count)):Math.max(1,(int)Math.ceil(Math.sqrt(count*9.0/16))),rows=(count+cols-1)/cols;int cw=W/cols,ch=H/rows;
  int dw=clip.width,dh=clip.height;float scale=Math.min((cw-12)/(float)dw,(ch-12)/(float)dh);int width=Math.round(dw*scale),height=Math.round(dh*scale);GLES20.glViewport(x0+i%cols*cw+(cw-width)/2,y0+H-(i/cols+1)*ch+(ch-height)/2,width,height);gl.mirror=mirror;gl.draw(clip);
 }
 static final class Encoder {
  MediaCodec codec;MediaMuxer mux;Surface surface;int track=-1;boolean started=false,finished=false;final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
  String description="";Encoder(File file)throws Exception{this(file,W,H);}
  Encoder(File file,int W,int H)throws Exception{try{EncoderSetup setup=EncoderSetup.create("export",W,H,VideoSpec.bitrate(W,H),FPS,true);codec=setup.codec;surface=setup.surface;description=setup.description;codec.start();mux=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);}catch(Exception e){close();throw e;}}
  void drain(boolean eos)throws Exception{long deadline=System.nanoTime()+30000000000L;while(true){int index=codec.dequeueOutputBuffer(info,eos?10000:0);if(index==MediaCodec.INFO_TRY_AGAIN_LATER){if(!eos)return;if(System.nanoTime()>deadline)throw new IOException("Encoder timed out.");}else if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){if(started)throw new IOException("Encoder changed format twice.");track=mux.addTrack(codec.getOutputFormat());mux.start();started=true;}else if(index>=0){ByteBuffer b=codec.getOutputBuffer(index);if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){if(!started)throw new IOException("Encoder missing format.");b.position(info.offset);b.limit(info.offset+info.size);mux.writeSampleData(track,b,info);}boolean end=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(index,false);if(end)return;deadline=System.nanoTime()+30000000000L;}}}
  void finish(){if(started){mux.stop();started=false;}finished=true;}
  void close(){if(codec!=null){try{codec.stop();}catch(Exception ignored){}codec.release();}if(surface!=null)surface.release();if(mux!=null){if(started)try{mux.stop();}catch(Exception ignored){}mux.release();}}
 }
 static final class Clip {
  MediaExtractor extractor;MediaCodec decoder;SurfaceTexture texture;Surface surface;MainActivity.Take take;float[] gain={1,1,1};int id,width,height;long duration,pts=-1;boolean inputEnd=false,outputEnd=false,hasImage=false,available=false;final Object frameLock=new Object();final float[] matrix=new float[16];final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
  void open(File file,MainActivity.Take value,Handler handler)throws Exception{take=value;extractor=new MediaExtractor();extractor.setDataSource(file.getAbsolutePath());MediaFormat format=null;for(int i=0;i<extractor.getTrackCount();i++){MediaFormat f=extractor.getTrackFormat(i);if(f.getString(MediaFormat.KEY_MIME).startsWith("video/")){format=f;extractor.selectTrack(i);break;}}if(format==null)throw new IOException("Missing video in "+take.name);width=format.getInteger(MediaFormat.KEY_WIDTH);height=format.getInteger(MediaFormat.KEY_HEIGHT);duration=format.containsKey(MediaFormat.KEY_DURATION)?format.getLong(MediaFormat.KEY_DURATION):Long.MAX_VALUE;int rotation=format.containsKey(MediaFormat.KEY_ROTATION)?format.getInteger(MediaFormat.KEY_ROTATION):0;if(rotation%180!=0){int temp=width;width=height;height=temp;}
   // Surface decoder applies rotation metadata; SurfaceTexture's transform carries its crop/flip.
   int[] ids=new int[1];GLES20.glGenTextures(1,ids,0);id=ids[0];GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,id);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);texture=new SurfaceTexture(id);texture.setOnFrameAvailableListener(t->{synchronized(frameLock){available=true;frameLock.notifyAll();}},handler);surface=new Surface(texture);trackFormat=format;decoder=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));decoder.configure(format,surface,null,0);decoder.start();}
  void advance(long target,Progress progress)throws Exception{long deadline=System.nanoTime()+15000000000L;while(!outputEnd&&pts<target){if(progress.cancelled())throw new IOException("Export cancelled.");if(!inputEnd){int index=decoder.dequeueInputBuffer(0);if(index>=0){ByteBuffer input=decoder.getInputBuffer(index);int size=extractor.readSampleData(input,0);if(size<0){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}else{decoder.queueInputBuffer(index,0,size,extractor.getSampleTime(),extractor.getSampleFlags());extractor.advance();}}}int index=decoder.dequeueOutputBuffer(info,10000);if(index>=0){boolean image=info.size>0;pts=info.presentationTimeUs;outputEnd=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;decoder.releaseOutputBuffer(index,image);if(image){synchronized(frameLock){long until=System.currentTimeMillis()+5000;while(!available){long remain=until-System.currentTimeMillis();if(remain<=0)throw new IOException("Video frame timed out: "+take.name);frameLock.wait(remain);}available=false;}texture.updateTexImage();texture.getTransformMatrix(matrix);hasImage=true;}deadline=System.nanoTime()+15000000000L;}else if(System.nanoTime()>deadline)throw new IOException("Decoder stalled: "+take.name);}}
  // ---- live preview (StageCompositor): audio clock drives the target; frames before it go onto the texture without a screen draw, a future frame is held.
  int held=-1;long heldPts=-1,shownPts=-1,seekedTo=-1,shownNs=0,seekNs=0;int lateShown=0,dropped=0,latchWaits=0;long pendingPts=-1;boolean fed=false,outputSeen=false;MediaFormat trackFormat;
  // A flush before the decoder's first output drops its codec-specific data (MediaCodec docs); 0.10 E2E run 8: the
  // idle overlay seeked right after start() and its decoder never produced a frame. Nothing fed yet: no flush needed;
  // fed but no output yet: flush and resubmit csd-0/csd-1.
  void seekLive(long us){seekedTo=Math.max(0,us);seekNs=System.nanoTime();held=-1;heldPts=-1;extractor.seekTo(Math.max(0,us),MediaExtractor.SEEK_TO_PREVIOUS_SYNC);if(fed){decoder.flush();if(!outputSeen)queueCsd();}inputEnd=false;outputEnd=false;}
  void queueCsd(){for(String key:new String[]{"csd-0","csd-1"}){ByteBuffer csd=trackFormat==null?null:trackFormat.getByteBuffer(key);if(csd==null)continue;int index=decoder.dequeueInputBuffer(20000);if(index<0)return;ByteBuffer input=decoder.getInputBuffer(index);ByteBuffer b=csd.duplicate();b.position(0);input.put(b);decoder.queueInputBuffer(index,0,b.limit(),0,MediaCodec.BUFFER_FLAG_CODEC_CONFIG);}}
  void feedLive(){while(!inputEnd){int index=decoder.dequeueInputBuffer(0);if(index<0)return;fed=true;ByteBuffer input=decoder.getInputBuffer(index);int size=extractor.readSampleData(input,0);if(size<0){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}else{decoder.queueInputBuffer(index,0,size,extractor.getSampleTime(),extractor.getSampleFlags());extractor.advance();}}}
  /** Renders a decoded frame to the texture. At most one frame is in flight: if the frame-available signal is late
   *  (busy device: camera + encoder + decoders), the frame stays pending and is latched on the next pass instead of
   *  being lost; 0.10 E2E run 7: a 250 ms limit with the flag reset per frame left the idle overlay empty for 28 s. */
  void showLive(int index,long p)throws Exception{synchronized(frameLock){available=false;}decoder.releaseOutputBuffer(index,true);pendingPts=p;latchLive(250);}
  boolean latchLive(long waitMs)throws Exception{if(pendingPts<0)return false;synchronized(frameLock){long until=System.currentTimeMillis()+waitMs;while(!available){long remain=until-System.currentTimeMillis();if(remain<=0){latchWaits++;return false;}frameLock.wait(remain);}available=false;}texture.updateTexImage();texture.getTransformMatrix(matrix);hasImage=true;shownPts=pendingPts;pendingPts=-1;seekedTo=-1;shownNs=System.nanoTime();return true;}
  /** Brings the picture to {@code target} µs within about {@code budgetMs}; returns true when a new frame is on the texture. */
  boolean advanceLive(long target,long budgetMs)throws Exception{
   if(pendingPts>=0)return latchLive(budgetMs);
   long t=Math.min(target,Math.max(0,duration-40000));
   // A seek takes several frames to reach its first picture (decode from the previous keyframe). Until then the
   // jump test is measured from the seek target, not from the stale picture, or every frame would seek again (0.10 E2E).
   long ref=seekedTo>=0?seekedTo:shownPts;
   // Backwards: always (restart, scrubbing). Forwards: at most every 3 s, so a decoder slower than real time keeps
   // decoding instead of jumping to the same keyframe over and over (0.10 E2E, 4 takes on a software decoder).
   boolean forwardOk=System.nanoTime()-seekNs>3000000000L;
   if(ref>=0&&(t<ref-100000||t>ref+2000000&&forwardOk)||ref<0&&held<0&&pts<0&&t>1000000&&forwardOk){seekLive(t);pts=-1;}
   if(held>=0){if(heldPts<=t+20000){int h=held;held=-1;showLive(h,heldPts);return pendingPts<0;}return false;}
   long deadline=System.nanoTime()+budgetMs*1000000L;boolean shown=false;
   while(!outputEnd&&System.nanoTime()<deadline){feedLive();int index=decoder.dequeueOutputBuffer(info,2000);if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)outputSeen=true;if(index<0)continue;outputSeen=true;boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;if(eos)outputEnd=true;if(info.size<=0){decoder.releaseOutputBuffer(index,false);continue;}long p=info.presentationTimeUs;pts=p;
    // Late frame: it goes onto the texture (not the screen) and decoding continues toward the target, so the picture
    // is always the last frame at or before it. 0.10 E2E run 6: a dropped late frame plus a held future frame left a
    // paused preview 0.8 s behind its target, because a held frame waits for a clock that does not move.
    // A forward seek decodes from the previous keyframe: frames older than the picture on screen can never be the right
    // one, and showing them flashed the picture backwards on slow decoders (0.10 E2E run 9: 70 -> 0 ms while playing).
    if(hasImage&&p<shownPts&&t>shownPts&&!eos){decoder.releaseOutputBuffer(index,false);dropped++;continue;}
    if(p<t-40000&&!eos){showLive(index,p);lateShown++;if(pendingPts>=0)return shown;shown=true;continue;}
    // The first picture of a clip is shown even when it lies after the target (idle overlay: nothing on screen yet).
    if(p<=t+20000||eos||!hasImage){showLive(index,p);return pendingPts<0;}
    held=index;heldPts=p;return shown;}
   return shown;}
  void close(){if(decoder!=null){try{decoder.stop();}catch(Exception ignored){}decoder.release();}if(extractor!=null)extractor.release();if(surface!=null)surface.release();if(texture!=null)texture.release();if(id!=0)GLES20.glDeleteTextures(1,new int[]{id},0);}
 }
 static final class GL {
  boolean mirror;EGLDisplay display=EGL14.EGL_NO_DISPLAY;EGLContext context=EGL14.EGL_NO_CONTEXT;EGLSurface window=EGL14.EGL_NO_SURFACE;int program;final FloatBuffer quad=ByteBuffer.allocateDirect(16*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
  GL(Surface surface)throws Exception{try{display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] v=new int[2];if(!EGL14.eglInitialize(display,v,0,v,1))throw new IOException("EGL initialization failed.");int[] attrs={EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,0x3142,1,EGL14.EGL_NONE};EGLConfig[] configs=new EGLConfig[1];int[] count=new int[1];if(!EGL14.eglChooseConfig(display,attrs,0,configs,0,1,count,0)||count[0]==0)throw new IOException("No recordable GPU configuration.");context=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);window=EGL14.eglCreateWindowSurface(display,configs[0],surface,new int[]{EGL14.EGL_NONE},0);if(!EGL14.eglMakeCurrent(display,window,window,context))throw new IOException("Cannot activate export GPU surface.");
   int vs=shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 position; attribute vec2 uv; uniform mat4 transform; uniform float mirror; varying vec2 tex; void main(){gl_Position=vec4(position,0.0,1.0);vec2 u=mirror>0.5?vec2(1.0-uv.x,uv.y):uv;tex=(transform*vec4(u,0.0,1.0)).xy;}");int fs=shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float;uniform samplerExternalOES image;uniform vec3 colorGain;uniform float featherStart;uniform float featherWidth;varying vec2 tex;void main(){vec4 c=texture2D(image,tex);c.rgb=clamp(c.rgb*colorGain,0.0,1.0);if(featherWidth>0.0)c.a*=smoothstep(0.0,1.0,(gl_FragCoord.x-featherStart)/featherWidth);gl_FragColor=c;}");program=GLES20.glCreateProgram();GLES20.glAttachShader(program,vs);GLES20.glAttachShader(program,fs);GLES20.glLinkProgram(program);GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);int[] ok=new int[1];GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,ok,0);if(ok[0]==0)throw new IOException(GLES20.glGetProgramInfoLog(program));quad.put(new float[]{-1,-1,0,0,1,-1,1,0,-1,1,0,1,1,1,1,1}).position(0);
  }catch(Exception e){close();throw e;}}
  int shader(int type,String source)throws IOException{int id=GLES20.glCreateShader(type);GLES20.glShaderSource(id,source);GLES20.glCompileShader(id);int[] ok=new int[1];GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,ok,0);if(ok[0]==0){String error=GLES20.glGetShaderInfoLog(id);GLES20.glDeleteShader(id);throw new IOException(error);}return id;}
  void draw(Clip clip){draw(clip,-1,0);}
  void draw(Clip clip,float featherStart,float featherWidth){GLES20.glUseProgram(program);GLES20.glUniform3fv(GLES20.glGetUniformLocation(program,"colorGain"),1,clip.gain,0);GLES20.glUniform1f(GLES20.glGetUniformLocation(program,"featherStart"),featherStart);GLES20.glUniform1f(GLES20.glGetUniformLocation(program,"featherWidth"),featherWidth);GLES20.glUniform1f(GLES20.glGetUniformLocation(program,"mirror"),mirror?1f:0f);int p=GLES20.glGetAttribLocation(program,"position"),uv=GLES20.glGetAttribLocation(program,"uv");quad.position(0);GLES20.glVertexAttribPointer(p,2,GLES20.GL_FLOAT,false,16,quad);GLES20.glEnableVertexAttribArray(p);quad.position(2);GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,16,quad);GLES20.glEnableVertexAttribArray(uv);GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"transform"),1,false,clip.matrix,0);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,clip.id);GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"image"),0);GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);}
  void swap()throws IOException{if(!EGL14.eglSwapBuffers(display,window))throw new IOException("Preview frame submission failed.");}
  void present(long ns)throws IOException{if(!EGLExt.eglPresentationTimeANDROID(display,window,ns)||!EGL14.eglSwapBuffers(display,window))throw new IOException("GPU video frame submission failed.");}
  void close(){if(display!=EGL14.EGL_NO_DISPLAY){if(program!=0)GLES20.glDeleteProgram(program);EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);if(window!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,window);if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context);EGL14.eglReleaseThread();EGL14.eglTerminate(display);}}
 }
}
