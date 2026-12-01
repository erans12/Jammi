from pathlib import Path
import subprocess, tempfile, sys
root=Path(__file__).resolve().parents[1]
files={
'android/media/AudioDeviceInfo.java':'''package android.media;public class AudioDeviceInfo {public static final int TYPE_BLUETOOTH_A2DP=8,TYPE_BLUETOOTH_SCO=7,TYPE_BLE_HEADSET=26,TYPE_WIRED_HEADSET=3,TYPE_USB_HEADSET=22,TYPE_USB_DEVICE=11,TYPE_BUILTIN_MIC=15;int id,type;String address="headset";public AudioDeviceInfo(int i,int t){id=i;type=t;}public void address(String value){address=value;}public String getAddress(){return type==15?"phone":address;}public CharSequence getProductName(){return type==15?"Phone":"Headset";}public int getId(){return id;}public int getType(){return type;}}''',
'android/media/AudioManager.java':'''package android.media;import java.util.*;public class AudioManager {public static final int MODE_NORMAL=0,MODE_IN_COMMUNICATION=3,GET_DEVICES_INPUTS=1;public AudioDeviceInfo[] inputs;public List<AudioDeviceInfo> communication=new ArrayList<>();public AudioDeviceInfo chosen;public int scoStarts=0,scoStops=0;public AudioDeviceInfo scoOutput;public void startBluetoothSco(){scoStarts++;if(scoOutput!=null)communication.add(scoOutput);}public void stopBluetoothSco(){scoStops++;}public boolean accept=true;public int mode;public void clearCommunicationDevice(){chosen=null;}public void setMode(int m){mode=m;}public AudioDeviceInfo[] getDevices(int kind){return inputs;}public List<AudioDeviceInfo> getAvailableCommunicationDevices(){return communication;}public AudioDeviceInfo getCommunicationDevice(){return chosen;}public boolean setCommunicationDevice(AudioDeviceInfo d){if(accept)chosen=d;return accept;}}''',
'android/media/AudioRecord.java':'''package android.media;public class AudioRecord {public static final int STATE_INITIALIZED=1,READ_NON_BLOCKING=1;public int stops=0,starts=0,reads=0;public void stop(){stops++;}public void startRecording(){starts++;}public int read(short[] b,int o,int n,int mode){reads++;return n;}public AudioDeviceInfo actual,preferred;public int getState(){return STATE_INITIALIZED;}public boolean setPreferredDevice(AudioDeviceInfo d){preferred=d;return true;}public AudioDeviceInfo getRoutedDevice(){return actual;}}''',
'com/jammi/studio/RouteTest.java':'''package com.jammi.studio;import android.media.*;public class RouteTest {
static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
public static void main(String[] args)throws Exception{
 AudioManager m=new AudioManager();AudioDeviceInfo phone=new AudioDeviceInfo(1,15),in=new AudioDeviceInfo(2,7),out=new AudioDeviceInfo(3,7);m.inputs=new AudioDeviceInfo[]{phone};m.communication.add(out);
 RecordingRoute r=new RecordingRoute(m);r.prepare(false,()->false);check(r.matches(phone),"built-in mic selected explicitly");r.close();
 // Before recording, Bluetooth mic may not appear in GET_DEVICES_INPUTS.
 r.prepare(true,()->false);check(r.communication&&r.microphone==null,"deferred BT discovery");
 AudioRecord ar=new AudioRecord();ar.actual=phone;r.attach(ar);check(!r.matches(ar.getRoutedDevice()),"never silently use phone");
 m.inputs=new AudioDeviceInfo[]{phone,in};ar.actual=in;r.awaitInput(ar,()->false);check(r.matches(in)&&r.microphone==in,"BT input activated after capture startup");check(ar.reads>0&&ar.stops==1&&ar.starts==1,"startup audio drained and capture epoch reset");r.close();check(m.chosen==null&&m.mode==0,"route clean up");
 // A2DP chosen for normal listening can be associated with its SCO call profile.
 AudioDeviceInfo a2dp=new AudioDeviceInfo(10,8);a2dp.address("headset");RecordingRoute a=new RecordingRoute(m,a2dp);a.prepare(true,()->false);check(a.output==out&&a.communication,"A2DP maps to SCO");a.close();
 // No headset mic cannot be treated as a phone mic.
 m.communication.clear();RecordingRoute none=new RecordingRoute(m,a2dp);boolean failed=false;try{none.prepare(true,()->false);}catch(Exception e){failed=true;}check(failed,"unsupported call profile must fail");
 // A2DP-only inventory (user's Redmi report): explicit SCO request reveals call port.
 m.scoOutput=out;m.communication.clear();m.inputs=new AudioDeviceInfo[]{phone,in};
 RecordingRoute compat=new RecordingRoute(m,a2dp);compat.prepare(true,()->false);
 check(m.scoStarts>0&&compat.output==out,"A2DP-only route activates SCO");
 ar.actual=in;compat.awaitInput(ar,()->false);check(compat.matches(in),"compat path verifies actual headset input");
 compat.close();check(m.scoStops>0&&m.mode==0&&m.chosen==null,"compat connection released");
 m.scoOutput=null;m.communication.clear();
 // Two independent BT call headsets without explicit selection remain ambiguous.
 m.communication.add(out);AudioDeviceInfo second=new AudioDeviceInfo(22,7);second.address("another");m.communication.add(second);failed=false;try{r.prepare(true,()->false);}catch(Exception e){failed=true;}check(failed,"ambiguous devices are refused");
 // A delayed actual route must survive the old 3.5 second timeout.
 m.communication.clear();m.communication.add(out);m.inputs=new AudioDeviceInfo[]{phone,in};
 r.prepare(true,()->false);ar.actual=phone;
 Thread switcher=new Thread(()->{try{Thread.sleep(3800);}catch(Exception e){}ar.actual=in;});switcher.start();
 r.awaitInput(ar,()->false);switcher.join();check(r.matches(in),"slow SCO connection succeeds");r.close();
 r.prepare(true,()->false);boolean cancelled=false;try{r.awaitInput(ar,()->true);}catch(Exception e){cancelled=true;}finally{r.close();}
 check(cancelled&&m.chosen==null&&m.mode==0,"cancel cleans up route");
 System.out.println("PASS: late SCO input, explicit phone mode, A2DP->SCO mapping, safe failure, route clean-up");
}}
'''
}
with tempfile.TemporaryDirectory() as d:
 paths=[]
 for name,contents in files.items():
  p=Path(d)/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(contents);paths.append(str(p))
 compiler=['java','-jar',sys.argv[1],'-8','-nowarn'] if len(sys.argv)>1 else ['javac']
 subprocess.run([*compiler,'-d',d,*paths,str(root/'src/com/jammi/studio/RecordingRoute.java')],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.RouteTest'],check=True)
