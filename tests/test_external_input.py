from pathlib import Path
import subprocess,tempfile,sys
root=Path(__file__).resolve().parents[1]
files={
'android/media/AudioDeviceInfo.java':'''package android.media;public class AudioDeviceInfo {public static final int TYPE_BLUETOOTH_A2DP=8,TYPE_BLUETOOTH_SCO=7,TYPE_BLE_HEADSET=26,TYPE_WIRED_HEADSET=3,TYPE_USB_HEADSET=22,TYPE_USB_DEVICE=11,TYPE_BUILTIN_MIC=15;int id,type;String address,name;public AudioDeviceInfo(int i,int t,String a,String n){id=i;type=t;address=a;name=n;}public String getAddress(){return address;}public CharSequence getProductName(){return name;}public int getId(){return id;}public int getType(){return type;}}''',
'android/media/AudioManager.java':'''package android.media;import java.util.*;public class AudioManager {public static final int MODE_NORMAL=0,MODE_IN_COMMUNICATION=3,GET_DEVICES_INPUTS=1;public AudioDeviceInfo[] inputs;public List<AudioDeviceInfo> communication=new ArrayList<>();public AudioDeviceInfo chosen;public int scoStarts=0;public int mode;public void startBluetoothSco(){scoStarts++;}public void stopBluetoothSco(){}public void clearCommunicationDevice(){chosen=null;}public void setMode(int m){mode=m;}public AudioDeviceInfo[] getDevices(int kind){return inputs;}public List<AudioDeviceInfo> getAvailableCommunicationDevices(){return communication;}public AudioDeviceInfo getCommunicationDevice(){return chosen;}public boolean setCommunicationDevice(AudioDeviceInfo d){chosen=d;return true;}}''',
'android/media/AudioRecord.java':'''package android.media;public class AudioRecord {public static final int STATE_INITIALIZED=1,READ_NON_BLOCKING=1;public AudioDeviceInfo routed;public void stop(){}public void startRecording(){}public int read(short[] b,int o,int n,int mode){return n;}public int getState(){return 1;}public boolean setPreferredDevice(AudioDeviceInfo d){return true;}public AudioDeviceInfo getRoutedDevice(){return routed;}}''',
'com/jammi/studio/ExternalInputTest.java':'''package com.jammi.studio;import android.media.*;public class ExternalInputTest {static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
public static void main(String[] args)throws Exception{
 AudioManager m=new AudioManager();
 AudioDeviceInfo phone=new AudioDeviceInfo(1,15,"bottom","Phone"),rode=new AudioDeviceInfo(2,11,"card=1;device=0","Wireless PRO RX"),dji=new AudioDeviceInfo(3,22,"card=2;device=0","DJI MIC"),sco=new AudioDeviceInfo(4,7,"AA:BB","Buds"),a2dp=new AudioDeviceInfo(5,8,"AA:BB","Buds");
 m.inputs=new AudioDeviceInfo[]{phone,rode,dji,sco};m.communication.add(sco);
 check(RecordingRoute.selectableInput(11)&&RecordingRoute.selectableInput(22)&&RecordingRoute.selectableInput(3)&&!RecordingRoute.selectableInput(15)&&!RecordingRoute.selectableInput(7),"USB/wired selectable, phone and Bluetooth not");
 String id=RecordingRoute.identity(rode);check(RecordingRoute.name(id).equals("Wireless PRO RX"),"name "+RecordingRoute.name(id));
 // USB mic in, Bluetooth headphones out: media mode, no SCO, no call processing
 RecordingRoute r=new RecordingRoute(m,a2dp,id);r.prepare(true,()->false);
 check(r.microphone==rode&&!r.communication&&m.mode==0&&m.scoStarts==0&&r.output==a2dp,"USB mic with Bluetooth monitoring stays in media mode");
 check(r.matches(rode)&&!r.matches(phone)&&!r.matches(dji),"only the chosen USB mic counts as the actual input");
 check(r.calibrationKey().contains("Wireless PRO RX")&&r.calibrationKey().contains("media"),"latency calibration per input/output pair: "+r.calibrationKey());
 // replugged: USB address changed, same type and name -> same mic
 AudioDeviceInfo again=new AudioDeviceInfo(9,11,"card=3;device=0","Wireless PRO RX");m.inputs=new AudioDeviceInfo[]{phone,again};
 RecordingRoute r2=new RecordingRoute(m,null,id);r2.prepare(false,()->false);check(r2.microphone==again,"replugged receiver found again");
 // two identical receivers after replug: ambiguous -> refuse rather than guess
 m.inputs=new AudioDeviceInfo[]{phone,again,new AudioDeviceInfo(10,11,"card=4;device=0","Wireless PRO RX")};boolean refused=false;try{new RecordingRoute(m,null,id).prepare(false,()->false);}catch(Exception e){refused=true;}check(refused,"two candidates are not guessed");
 // unplugged: never fall back to the phone microphone
 m.inputs=new AudioDeviceInfo[]{phone,dji};String msg="";try{new RecordingRoute(m,null,id).prepare(false,()->false);}catch(Exception e){msg=e.getMessage();}check(msg.contains("Wireless PRO RX")&&msg.contains("not connected"),"missing USB mic is an error naming it: "+msg);
 // routed elsewhere after start: awaitInput fails with the mic's name instead of recording the phone
 m.inputs=new AudioDeviceInfo[]{phone,rode};RecordingRoute r3=new RecordingRoute(m,null,id);r3.prepare(false,()->false);AudioRecord ar=new AudioRecord();ar.routed=phone;msg="";try{r3.awaitInput(ar,()->false);}catch(Exception e){msg=e.getMessage();}check(msg.contains("Wireless PRO RX"),"wrong actual route is reported: "+msg);
 ar.routed=rode;r3.awaitInput(ar,()->false);check(r3.microphone==rode,"actual USB route verified");
 // no explicit input: 0.9.x behaviour unchanged
 RecordingRoute old=new RecordingRoute(m,null);old.prepare(false,()->false);check(old.microphone==phone&&old.wanted==null,"phone mode unchanged");
 System.out.println("PASS: USB/wired mic selection independent of headphones (USB in + Bluetooth out in media mode), replug, ambiguity, unplugged and wrong-route failures without phone fallback (simulated devices)");
}}'''}
with tempfile.TemporaryDirectory() as d:
 paths=[]
 for name,contents in files.items():
  p=Path(d)/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(contents);paths.append(str(p))
 subprocess.run(['java','-jar',sys.argv[1],'-8','-nowarn','-d',d,*paths,str(root/'src/com/jammi/studio/RecordingRoute.java')],check=True)
 subprocess.run(['java','-cp',d,'com.jammi.studio.ExternalInputTest'],check=True)
main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
assert main.count('new RecordingRoute(audio,headphones(),inputChoice())')==2 and 'new RecordingRoute(audio,device,inputChoice())' in main, 'level check, calibration and capture use the chosen input'
assert main.count('(!headsetMic||route.wanted!=null)&&"true".equals(audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))')==3, 'external mics use UNPROCESSED where supported'
assert 'input-detached' in main and 'stopAll();}else say(' in main, 'detaching the chosen mic while recording stops cleanly'
print('PASS: capture, calibration and level check use the chosen input; UNPROCESSED for external mics; detach handled')
