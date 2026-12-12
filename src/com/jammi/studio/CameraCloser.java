package com.jammi.studio;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** 0.11 camfix: releases cameras on one background thread. CameraDevice.close() blocks until the camera service has
 * disconnected the device: 5.3-5.4 s on the API 34 emulator (QA run 48799726535: the main thread sat in
 * CameraDeviceImpl.close() from onPause -> stopAll -> closeCamera and Android raised an input ANR).
 * Closes run one at a time in request order. whenIdle() lets the main thread open the next camera (or start the
 * Preview/export decoders) only after every close has returned, so a new device never races one that is still being
 * released. A close that throws is logged and counted; it never wedges the queue. Pure Java: tests/test_camera_lifecycle.py. */
final class CameraCloser {
 interface Main{void post(Runnable r);void postDelayed(Runnable r,long delayMs);}
 interface Log{void log(String event,Object... keyValues);}
 interface Waiter{void run(boolean timedOut);}
 final Main main;final Log log;final long timeoutMs;
 private final ArrayDeque<Object[]> queue=new ArrayDeque<>();
 private final ArrayList<Runnable> waiters=new ArrayList<>();
 private int pending;private long done,failed,timeouts,longestMs,currentSinceNs;private String current;private Thread worker;
 CameraCloser(Main main,Log log,long timeoutMs){this.main=main;this.log=log;this.timeoutMs=timeoutMs;}

 /** Any thread, never blocks: queues the release. It counts as pending until teardown returns or throws. */
 void close(String why,Runnable teardown){synchronized(this){pending++;queue.add(new Object[]{why,teardown,System.nanoTime()});if(worker==null){worker=new Thread(this::loop,"JammiCameraClose");worker.setDaemon(true);worker.start();}notifyAll();}}
 /** Releases on the calling thread (the capture thread's stop()), counted as pending like a queued close. */
 void closeHere(String why,Runnable teardown){long now=System.nanoTime();synchronized(this){pending++;}run(why,teardown,now);}
 private void loop(){while(true){Object[] job;synchronized(this){while(queue.isEmpty())try{wait();}catch(InterruptedException ignored){}job=queue.poll();}run((String)job[0],(Runnable)job[1],(Long)job[2]);}}
 private void run(String why,Runnable teardown,long queuedNs){
  long t0=System.nanoTime();synchronized(this){current=why;currentSinceNs=t0;}
  Throwable error=null;try{teardown.run();}catch(Throwable t){error=t;}
  long ms=(System.nanoTime()-t0)/1000000,queuedMs=(t0-queuedNs)/1000000;List<Runnable> ready=null;int left;
  synchronized(this){pending--;done++;if(error!=null)failed++;longestMs=Math.max(longestMs,ms);current=null;left=pending;if(pending==0){ready=new ArrayList<>(waiters);waiters.clear();notifyAll();}}
  try{log.log(error==null?"close-done":"close-failed","why",why,"ms",ms,"queuedMs",queuedMs,"pending",left,"thread",Thread.currentThread().getName(),"error",error==null?"":String.valueOf(error));}catch(Throwable ignored){}
  if(ready!=null)for(Runnable r:ready)main.post(r);
 }
 /** Main thread: runs w (always posted, never inline) once no close is pending. If a close hangs, w runs after
  * timeoutMs with timedOut=true and a close-timeout log naming the stuck close. w runs exactly once. */
 void whenIdle(String why,Waiter w){
  final AtomicBoolean once=new AtomicBoolean();final Runnable onIdle=()->{if(once.compareAndSet(false,true))w.run(false);};
  boolean idle;synchronized(this){idle=pending==0;if(!idle)waiters.add(onIdle);}
  if(idle){main.post(onIdle);return;}
  main.postDelayed(()->{String stuck;long stuckMs;int left;synchronized(this){if(!waiters.remove(onIdle))return;timeouts++;stuck=current;stuckMs=current==null?0:(System.nanoTime()-currentSinceNs)/1000000;left=pending;}if(!once.compareAndSet(false,true))return;log.log("close-timeout","waiter",why,"stuck",stuck,"stuckMs",stuckMs,"pending",left,"timeoutMs",timeoutMs);w.run(true);},timeoutMs);
 }
 /** Background threads (the export worker): waits until no close is pending. False after timeoutMs. */
 synchronized boolean awaitIdle(long ms){long end=System.nanoTime()+ms*1000000L;while(pending>0){long left=(end-System.nanoTime())/1000000;if(left<=0)return false;try{wait(left);}catch(InterruptedException e){Thread.currentThread().interrupt();return pending==0;}}return true;}
 synchronized boolean idle(){return pending==0;}
 synchronized int pending(){return pending;}
 synchronized String stats(){return "closes "+done+", failed "+failed+", timeouts "+timeouts+", pending "+pending+", longest "+longestMs+" ms";}
}
