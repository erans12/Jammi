package com.jammi.studio;
import java.io.*;import java.util.*;
/** Append-only original PCM plus recovery metadata; never removes audio on failure. */
final class CaptureJournal implements Closeable {
 final File pcm,meta;final FileOutputStream stream;final Properties props=new Properties();volatile long bytes;long lastSync;
 /** fsync runs on its own thread about once per second, so slow flash never stalls the microphone read loop. */
 private final Thread syncer;private volatile boolean open=true;volatile long syncedBytes;
 CaptureJournal(File dir,String project,int slot)throws IOException{String id=UUID.randomUUID().toString();pcm=new File(dir,"take-"+id+".pcm");meta=new File(dir,"recover-"+id+".properties");props.setProperty("project",project);props.setProperty("file",pcm.getName());props.setProperty("slot",Integer.toString(slot));checkpoint(0,0);stream=new FileOutputStream(pcm);syncer=new Thread(()->{while(open){try{Thread.sleep(1000);}catch(InterruptedException e){break;}long target=bytes;if(target>syncedBytes)try{stream.getFD().sync();syncedBytes=target;}catch(IOException ignored){}}},"Jammi-journal-sync");syncer.setDaemon(true);syncer.start();}
 void append(byte[] block,int count)throws IOException{stream.write(block,0,count);bytes+=count;}
 void checkpoint(int trim,long lead)throws IOException{props.setProperty("trim",Integer.toString(trim));props.setProperty("lead",Long.toString(lead));File temp=new File(meta.getPath()+".tmp");try(FileOutputStream out=new FileOutputStream(temp)){props.store(out,"Jammi recovery");out.getFD().sync();}if(!temp.renameTo(meta))throw new IOException("Could not checkpoint recording");}
 public void close()throws IOException{open=false;syncer.interrupt();try{syncer.join(2000);}catch(InterruptedException ignored){}try{stream.getFD().sync();syncedBytes=bytes;}finally{stream.close();}}
 void committed(){meta.delete();}
 static short[] read(File file,int trim)throws IOException{long frames=file.length()/2;int start=(int)Math.min(Math.max(0,trim),frames);if(frames-start>Integer.MAX_VALUE)throw new IOException("Recording too large");short[] samples=new short[(int)frames-start];try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){long skip=start*2L;while(skip>0){long n=in.skip(skip);if(n<=0)throw new EOFException();skip-=n;}for(int i=0;i<samples.length;i++){int lo=in.read(),hi=in.read();if(hi<0)throw new EOFException();samples[i]=(short)(lo|(hi<<8));}}return samples;}
}
