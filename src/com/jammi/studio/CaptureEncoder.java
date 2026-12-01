package com.jammi.studio;
import android.media.*;import android.os.SystemClock;import android.view.Surface;import java.io.*;import java.nio.ByteBuffer;
/** Preserve the camera's presentation timestamps; normalize only the saved file. */
final class CaptureEncoder {
 MediaCodec codec;MediaMuxer mux;Surface surface;Thread worker;
 volatile boolean accepting=false,ending=false;volatile long firstFrameNs=0;volatile String failure;
 final boolean realtime;long clockOffset;long requestedNs,firstPts=-1,lastPts=-1;int track=-1;boolean muxStarted=false;
 CaptureEncoder(File file,int w,int h,int rotation,boolean real)throws Exception{
  realtime=real;clockOffset=System.nanoTime()-SystemClock.elapsedRealtimeNanos();
  try{MediaFormat format=MediaFormat.createVideoFormat("video/avc",w,h);format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);format.setInteger(MediaFormat.KEY_BIT_RATE,w*h>=1920*1080?16000000:8000000);format.setInteger(MediaFormat.KEY_FRAME_RATE,30);format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
  codec=MediaCodec.createEncoderByType("video/avc");codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);surface=codec.createInputSurface();mux=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);mux.setOrientationHint(rotation);codec.start();worker=new Thread(this::drain,"Jammi-camera-encode");worker.start();}catch(Exception e){if(codec!=null){try{codec.release();}catch(Exception ignored){}}if(surface!=null)surface.release();if(mux!=null)mux.release();throw e;}
 }
 void start(){clockOffset=System.nanoTime()-SystemClock.elapsedRealtimeNanos();requestedNs=System.nanoTime();accepting=true;android.os.Bundle b=new android.os.Bundle();b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);codec.setParameters(b);}
 void drain(){MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long endDeadline=0;try{while(true){if(ending&&endDeadline==0)endDeadline=System.nanoTime()+5000000000L;int index=codec.dequeueOutputBuffer(info,10000);if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=mux.addTrack(codec.getOutputFormat());mux.start();muxStarted=true;}else if(index>=0){boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;boolean key=(info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0;long frameNs=info.presentationTimeUs*1000+(realtime?clockOffset:0);boolean afterStart=!realtime||frameNs>=requestedNs;
   if(accepting&&afterStart&&info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0&&(firstPts>=0||key)){
    if(firstPts<0){firstPts=info.presentationTimeUs;firstFrameNs=realtime?frameNs:System.nanoTime();}
    long pts=info.presentationTimeUs-firstPts;if(pts>lastPts&&muxStarted){ByteBuffer buffer=codec.getOutputBuffer(index);buffer.position(info.offset);buffer.limit(info.offset+info.size);info.presentationTimeUs=pts;mux.writeSampleData(track,buffer,info);lastPts=pts;}
   }codec.releaseOutputBuffer(index,false);if(eos)break;}
   if(endDeadline!=0&&System.nanoTime()>endDeadline)throw new IOException("Camera encoder did not finish.");
  }}catch(Exception e){failure=e.toString();}}
 boolean finish(){ending=true;try{codec.signalEndOfInputStream();}catch(Exception e){failure=e.toString();}try{worker.join(6000);}catch(InterruptedException e){Thread.currentThread().interrupt();}if(worker.isAlive())failure="Camera encoder timeout";try{codec.stop();}catch(Exception ignored){}try{worker.join(1000);}catch(InterruptedException e){Thread.currentThread().interrupt();}codec.release();surface.release();try{if(muxStarted)mux.stop();}catch(Exception e){failure=e.toString();}mux.release();return firstPts>=0&&failure==null;}
}
