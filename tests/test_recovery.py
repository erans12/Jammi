from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parents[1]
code='''package com.jammi.studio;import java.io.*;import java.nio.file.*;import java.util.*;
public class RecoveryTest {static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}public static void main(String[] args)throws Exception{File dir=Files.createTempDirectory("jammi-recovery").toFile();CaptureJournal j=new CaptureJournal(dir,"session-test.json",2);byte[] bytes={1,0,-1,127,0,-128,2,0};j.append(bytes,bytes.length);j.checkpoint(1,0);j.close();check(j.pcm.exists()&&j.meta.exists(),"interrupted take retains data and journal");short[] pcm=CaptureJournal.read(j.pcm,1);check(Arrays.equals(pcm,new short[]{32767,-32768,2}),"original samples and trim preserved");Properties p=new Properties();try(FileInputStream in=new FileInputStream(j.meta)){p.load(in);}check(p.getProperty("project").equals("session-test.json")&&p.getProperty("slot").equals("2")&&p.getProperty("trim").equals("1"),"recovery retains session/slot/timing");try(FileOutputStream out=new FileOutputStream(j.pcm,true)){out.write(99);}check(CaptureJournal.read(j.pcm,0).length==4,"incomplete last sample ignored");j.committed();check(!j.meta.exists()&&j.pcm.exists(),"commit removes journal but never original PCM");System.out.println("PASS: disk-backed partial take, recovery metadata, exact original PCM, trim and interrupted sample handling");}}
'''
with tempfile.TemporaryDirectory() as d:
 f=Path(d)/'RecoveryTest.java';f.write_text(code)
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,str(f),str(root/'src/com/jammi/studio/CaptureJournal.java')],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.RecoveryTest'],check=True)
