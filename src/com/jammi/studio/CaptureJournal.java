package com.jammi.studio;
import java.io.*;import java.util.*;
/** Append-only original PCM plus recovery metadata; never removes audio on failure. */
final class CaptureJournal implements Closeable {
 final File pcm,meta;final FileOutputStream stream;final Properties props=new Properties();long bytes,lastSync;
 CaptureJournal(File dir,String project,int slot)throws IOException{String id=UUID.randomUUID().toString();pcm=new File(dir,"take-"+id+".pcm");meta=new File(dir,"recover-"+id+".properties");props.setProperty("project",project);props.setProperty("file",pcm.getName());props.setProperty("slot",Integer.toString(slot));checkpoint(0,0);stream=new FileOutputStream(pcm);}
 void append(byte[] block,int count)throws IOException{stream.write(block,0,count);bytes+=count;if(bytes-lastSync>=96000){stream.getFD().sync();lastSync=bytes;}}
 void checkpoint(int trim,long lead)throws IOException{props.setProperty("trim",Integer.toString(trim));props.setProperty("lead",Long.toString(lead));File temp=new File(meta.getPath()+".tmp");try(FileOutputStream out=new FileOutputStream(temp)){props.store(out,"Jammi recovery");out.getFD().sync();}if(!temp.renameTo(meta))throw new IOException("Could not checkpoint recording");}
 public void close()throws IOException{try{stream.getFD().sync();}finally{stream.close();}}
 void committed(){meta.delete();}
 static short[] read(File file,int trim)throws IOException{long frames=file.length()/2;int start=(int)Math.min(Math.max(0,trim),frames);if(frames-start>Integer.MAX_VALUE)throw new IOException("Recording too large");short[] samples=new short[(int)frames-start];try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){long skip=start*2L;while(skip>0){long n=in.skip(skip);if(n<=0)throw new EOFException();skip-=n;}for(int i=0;i<samples.length;i++){int lo=in.read(),hi=in.read();if(hi<0)throw new EOFException();samples[i]=(short)(lo|(hi<<8));}}return samples;}
}
