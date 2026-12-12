# 0.11 camfix: the camera is released off the main thread (CameraCloser).
# Root cause (QA run 48799726535, input-dispatch ANR stack): onPause -> stopAll -> closeCamera -> VideoCapture.close()
# -> CameraDeviceImpl.close() blocked the main thread for 5.3-5.4 s on the API 34 emulator.
# These tests check the closer itself (serial order, never blocking the caller, waiters only after every close,
# exception safety, hung-close timeout, background await, stress) and a model of the app's open/close cycle against a
# camera service that refuses a new open while an old device is still closing (the reopen race).
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code=r'''package com.jammi.studio;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public class CameraLifecycleTest {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);System.out.println("PASS: "+why);}
 /** A fake main looper: one thread, post/postDelayed. */
 static final class Looper implements CameraCloser.Main{
  final ScheduledThreadPoolExecutor ex=new ScheduledThreadPoolExecutor(1,r->{Thread t=new Thread(r,"fake-main");t.setDaemon(true);return t;});
  volatile Thread thread;Looper()throws Exception{ex.submit(()->{thread=Thread.currentThread();}).get();}
  public void post(Runnable r){ex.execute(r);}public void postDelayed(Runnable r,long ms){ex.schedule(r,ms,TimeUnit.MILLISECONDS);}
  void run(Runnable r)throws Exception{ex.submit(r).get(10,TimeUnit.SECONDS);}
  void sync()throws Exception{ex.submit(()->{}).get(10,TimeUnit.SECONDS);}
 }
 static final List<String> logs=Collections.synchronizedList(new ArrayList<>());
 static CameraCloser closer(Looper m,long timeout){return new CameraCloser(m,(e,kv)->logs.add(e+" "+Arrays.toString(kv)),timeout);}
 static void sleep(long ms){try{Thread.sleep(ms);}catch(InterruptedException e){throw new RuntimeException(e);}}
 static boolean waitFor(java.util.function.BooleanSupplier c,long ms){long end=System.currentTimeMillis()+ms;while(!c.getAsBoolean()){if(System.currentTimeMillis()>end)return false;sleep(2);}return true;}

 public static void main(String[] a)throws Exception{
  Looper main=new Looper();

  // 1. The caller never waits for the release; closes run one at a time, in request order.
  {CameraCloser c=closer(main,10000);List<Integer> order=Collections.synchronizedList(new ArrayList<>());AtomicInteger inside=new AtomicInteger(),most=new AtomicInteger();long[] callMs={0};
   main.run(()->{long t0=System.nanoTime();for(int i=0;i<5;i++){final int k=i;c.close("serial "+k,()->{most.accumulateAndGet(inside.incrementAndGet(),Math::max);sleep(k==0?400:40);order.add(k);inside.decrementAndGet();});}callMs[0]=(System.nanoTime()-t0)/1000000;});
   check(callMs[0]<50,"5 closes (the first takes 400 ms) return to the main thread in "+callMs[0]+" ms");
   check(!c.idle()&&c.pending()==5,"the closes are pending until they have run (pending "+c.pending()+")");
   check(c.awaitIdle(5000),"all closes finish");
   check(order.equals(Arrays.asList(0,1,2,3,4)),"closes ran in request order "+order);
   check(most.get()==1,"never two releases at the same time (max concurrent "+most.get()+")");}

  // 2. whenIdle runs only after every pending close, posted to main (never inline), exactly once.
  {CameraCloser c=closer(main,10000);AtomicInteger closed=new AtomicInteger();List<String> seen=Collections.synchronizedList(new ArrayList<>());AtomicBoolean callerDone=new AtomicBoolean();
   main.run(()->{c.close("a",()->{sleep(200);closed.incrementAndGet();});c.close("b",()->{sleep(200);closed.incrementAndGet();});c.whenIdle("open",t->seen.add("open closed="+closed.get()+" timedOut="+t+" onMain="+(Thread.currentThread()==main.thread)));c.whenIdle("review",t->seen.add("review closed="+closed.get()+" timedOut="+t));});
   check(waitFor(()->seen.size()==2,3000),"both waiters ran");main.sync();sleep(50);
   check(seen.get(0).equals("open closed=2 timedOut=false onMain=true"),"the open waiter ran after both closes, on the main thread: "+seen.get(0));
   check(seen.get(1).equals("review closed=2 timedOut=false"),"waiters run in registration order: "+seen.get(1));
   main.run(()->{c.whenIdle("idle",t->seen.add("idle inline="+!callerDone.get()));callerDone.set(true);});main.sync();
   check(seen.size()==3&&seen.get(2).equals("idle inline=false"),"with nothing pending the waiter is posted, not run inside the caller: "+seen);}

  // 3. A close that throws is logged and counted; the queue keeps going and waiters still run.
  {CameraCloser c=closer(main,10000);AtomicInteger after=new AtomicInteger();AtomicBoolean ran=new AtomicBoolean();logs.clear();
   main.run(()->{c.close("throws",()->{throw new IllegalStateException("CAMERA_DISCONNECTED");});c.close("next",after::incrementAndGet);c.whenIdle("open",t->ran.set(!t));});
   check(waitFor(ran::get,3000),"waiter ran after a failing close");
   check(after.get()==1&&c.idle(),"the close after a failing one still ran and nothing is left pending");
   check(c.stats().contains("failed 1"),"the failure is counted: "+c.stats());
   check(logs.stream().anyMatch(l->l.startsWith("close-failed")&&l.contains("CAMERA_DISCONNECTED")),"close-failed is logged with the error");
   main.run(()->c.close("error",()->{throw new OutOfMemoryError("simulated");}));check(c.awaitIdle(2000),"even an Error does not wedge the closer");}

  // 4. A hung close: the waiter runs once after the timeout with timedOut=true and the stuck close is named; later idle does not run it again.
  {CameraCloser c=closer(main,300);CountDownLatch release=new CountDownLatch(1);AtomicInteger runs=new AtomicInteger();AtomicBoolean timedOut=new AtomicBoolean();logs.clear();long[] t0={0},t1={0};
   main.run(()->{c.close("hung device",()->{try{release.await();}catch(InterruptedException e){}});t0[0]=System.nanoTime();c.whenIdle("open",t->{runs.incrementAndGet();timedOut.set(t);t1[0]=System.nanoTime();});});
   check(waitFor(()->runs.get()==1,3000),"the waiter ran although the close hangs");long ms=(t1[0]-t0[0])/1000000;
   check(timedOut.get()&&ms>=280&&ms<1500,"it ran after the timeout ("+ms+" ms) with timedOut=true");
   check(logs.stream().anyMatch(l->l.startsWith("close-timeout")&&l.contains("hung device")),"close-timeout names the stuck close");
   check(c.stats().contains("timeouts 1"),"the timeout is counted: "+c.stats());
   check(!c.awaitIdle(100),"awaitIdle reports false while a close hangs");
   release.countDown();check(c.awaitIdle(2000),"the hung close finishes later");main.sync();sleep(100);main.sync();
   check(runs.get()==1,"the timed-out waiter is not run a second time when the close finally ends");}

  // 5. closeHere (the capture thread's stop) counts as pending: an open waits for it too.
  {CameraCloser c=closer(main,10000);AtomicBoolean inStop=new AtomicBoolean(),opened=new AtomicBoolean(),overlap=new AtomicBoolean();
   Thread capture=new Thread(()->c.closeHere("stop",()->{inStop.set(true);sleep(300);inStop.set(false);}));capture.start();check(waitFor(inStop::get,2000),"capture-thread release started");
   check(!c.idle(),"a release running on the capture thread is pending");
   main.run(()->c.whenIdle("open",t->{overlap.set(inStop.get());opened.set(true);}));check(waitFor(opened::get,3000),"the open waiter ran");capture.join();
   check(!overlap.get(),"the open did not overlap the capture thread's release");}

  // 6. awaitIdle from a background thread (the export worker).
  {CameraCloser c=closer(main,10000);main.run(()->c.close("before export",()->sleep(250)));long t0=System.nanoTime();boolean ok=c.awaitIdle(3000);long ms=(System.nanoTime()-t0)/1000000;
   check(ok&&ms>=150&&ms<2000,"the export worker waited "+ms+" ms for the camera release, then went on");}

  // 7. Stress: 6 threads x 150 closes, random durations, waiters from main; every waiter runs exactly once, after the closes it waited for.
  {CameraCloser c=closer(main,20000);AtomicInteger inside=new AtomicInteger(),most=new AtomicInteger(),ran=new AtomicInteger(),bad=new AtomicInteger(),registered=new AtomicInteger();Random seed=new Random(7);Thread[] t=new Thread[6];
   for(int i=0;i<t.length;i++){final long s=seed.nextLong();t[i]=new Thread(()->{Random r=new Random(s);for(int k=0;k<150;k++){if(r.nextInt(10)==0)c.closeHere("here",()->{most.accumulateAndGet(inside.incrementAndGet(),Math::max);sleep(r.nextInt(2));inside.decrementAndGet();});else c.close("q",()->{most.accumulateAndGet(inside.incrementAndGet(),Math::max);if(r.nextInt(4)==0)sleep(1);inside.decrementAndGet();});if(r.nextInt(5)==0){registered.incrementAndGet();main.post(()->c.whenIdle("w",to->{if(to)bad.incrementAndGet();ran.incrementAndGet();}));}}});t[i].start();}
   for(Thread x:t)x.join();check(c.awaitIdle(20000),"stress: everything released");main.sync();sleep(100);main.sync();
   check(ran.get()==registered.get()&&bad.get()==0,"stress: "+registered.get()+" waiters each ran exactly once, none by timeout ("+ran.get()+")");
   check(c.pending()==0&&c.stats().contains("closes 900"),"stress: 900 releases done, none pending: "+c.stats());
   // queued closes never overlap each other; a closeHere on another thread may overlap a queued one (different cameras), as in the app
   check(most.get()<=1+t.length,"stress: bounded concurrency ("+most.get()+")");}

  // 8. Model of the app cycle against a camera service that refuses an open while a device is still closing
  //    (ERROR_CAMERA_IN_USE on a phone; the reopen race). Old: close on main (blocks main for the whole close).
  //    New: closeAsync + open in whenIdle (main never blocks, the open never overlaps a close).
  {final int closeMs=120;final AtomicInteger closing=new AtomicInteger(),refused=new AtomicInteger();long[] worstOld={0},worstNew={0};
   for(int round=0;round<2;round++){final boolean async=round==1;CameraCloser c=closer(main,10000);final CountDownLatch done=new CountDownLatch(25);
    for(int cycle=0;cycle<25;cycle++){main.run(()->{long t0=System.nanoTime();Runnable release=()->{closing.incrementAndGet();sleep(closeMs);closing.decrementAndGet();};
      if(async)c.close("cycle",release);else release.run();
      long blocked=(System.nanoTime()-t0)/1000000;long[] w=async?worstNew:worstOld;w[0]=Math.max(w[0],blocked);
      Runnable open=()->{if(closing.get()>0)refused.incrementAndGet();done.countDown();};
      if(async)c.whenIdle("open",t->open.run());else open.run();});}
    check(done.await(20,TimeUnit.SECONDS),(async?"new":"old")+" model: 25 close/reopen cycles completed");}
   System.out.println("MEASURE|main-thread block per close: old "+worstOld[0]+" ms, new "+worstNew[0]+" ms (close takes "+closeMs+" ms)");
   check(worstOld[0]>=closeMs-5,"root cause reproduced: closing on the main thread blocks it for the whole close ("+worstOld[0]+" ms)");
   check(worstNew[0]<30,"with the closer the main thread is blocked "+worstNew[0]+" ms per close");
   check(refused.get()==0,"no reopen ever raced a device that was still closing");}
  System.out.println("ALL camera lifecycle checks passed");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 test=Path(d)/'CameraLifecycleTest.java';test.write_text(code)
 src=[str(root/'src/com/jammi/studio/CameraCloser.java')]
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*src,str(test)],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.CameraLifecycleTest'],check=True,timeout=120)
