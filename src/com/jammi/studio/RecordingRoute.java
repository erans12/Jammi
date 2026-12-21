package com.jammi.studio;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import java.io.IOException;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/**
 * One explicit recording route. Bluetooth communications input may only become visible
 * *after* AudioRecord.startRecording() on Android/OEM audio stacks. Never silently
 * substitute the phone mic for the selected headset mic.
 */
final class RecordingRoute implements AutoCloseable {
 final AudioManager manager;
 final AudioDeviceInfo preferred;
 AudioDeviceInfo microphone, output;
 boolean communication=false, headsetRequested=false, scoRequested=false;

 /** Identity of an explicitly chosen USB / wired microphone (0.10), or null: phone mic or headset mode as before. */
 final String wanted;
 RecordingRoute(AudioManager m){this(m,null);}
 RecordingRoute(AudioManager m,AudioDeviceInfo p){this(m,p,null);}
 RecordingRoute(AudioManager m,AudioDeviceInfo p,String input){manager=m;preferred=p;wanted=input==null||input.isEmpty()?null:input;}
 /** Inputs a musician can pick on their own, independent of the headphones: USB microphones and interfaces (RØDE, DJI and MAONO receivers, class-compliant interfaces) and wired headset mics. Bluetooth stays in headset mode (call audio). */
 static boolean selectableInput(int t){return t==AudioDeviceInfo.TYPE_USB_DEVICE||t==AudioDeviceInfo.TYPE_USB_HEADSET||t==AudioDeviceInfo.TYPE_WIRED_HEADSET||t==12/*TYPE_USB_ACCESSORY*/;}
 static String name(String identity){if(identity==null)return "microphone";int i=identity.indexOf(':'),j=i<0?-1:identity.indexOf(':',i+1);return j<0||j+1>=identity.length()?"microphone":identity.substring(j+1);}
 /** The chosen input among the connected ones: exact identity, else the only device of the same type and name (USB addresses can change after replugging). Never a different microphone. */
 static AudioDeviceInfo find(AudioDeviceInfo[] inputs,String wanted){if(inputs==null||wanted==null)return null;AudioDeviceInfo same=null;int matches=0;for(AudioDeviceInfo d:inputs){if(!selectableInput(d.getType()))continue;if(identity(d).equals(wanted))return d;String n=d.getProductName()==null?"":d.getProductName().toString();if(wanted.startsWith(d.getType()+":")&&wanted.endsWith(":"+n)&&!n.isEmpty()){same=d;matches++;}}return matches==1?same:null;}
 static boolean bluetooth(int t){return t==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||t==AudioDeviceInfo.TYPE_BLE_HEADSET;}
 static boolean external(int t){return bluetooth(t)||t==AudioDeviceInfo.TYPE_WIRED_HEADSET||t==AudioDeviceInfo.TYPE_USB_HEADSET||t==AudioDeviceInfo.TYPE_USB_DEVICE;}
 static boolean btOutput(int t){return bluetooth(t)||t==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;}
 static String identity(AudioDeviceInfo d){return d==null?"none":d.getType()+":"+d.getAddress()+":"+d.getProductName();}
 static boolean sameDevice(AudioDeviceInfo a,AudioDeviceInfo b){
  if(a==null||b==null)return false;
  String x=a.getAddress(),y=b.getAddress();
  if(x!=null&&y!=null&&!x.isEmpty()&&!y.isEmpty())return x.equals(y);
  String nameA=a.getProductName()==null?"":a.getProductName().toString();
  String nameB=b.getProductName()==null?"":b.getProductName().toString();
  return !nameA.isEmpty()&&nameA.equals(nameB);
 }
 /** audio1: the input source of the AudioRecord on this route ("" for the legacy defaults UNPROCESSED / VOICE_RECOGNITION / VOICE_COMMUNICATION). */
 volatile String sourceTag="";
 String calibrationKey(){return "route-v5:"+identity(microphone)+"->"+identity(output)+":"+(communication?"voice":"media")+(sourceTag.isEmpty()?"":":"+sourceTag);}

 void prepare(boolean headset,BooleanSupplier cancelled)throws Exception {
  headsetRequested=headset;microphone=null;output=preferred;communication=false;
  manager.clearCommunicationDevice();manager.setMode(AudioManager.MODE_NORMAL);
  if(wanted!=null){
   // Explicit USB / wired microphone: media mode (no call processing, no SCO), any output for monitoring.
   headsetRequested=true;
   microphone=find(manager.getDevices(AudioManager.GET_DEVICES_INPUTS),wanted);
   if(microphone==null)throw new IOException("The selected microphone ("+name(wanted)+") is not connected. Reconnect it, or choose Phone microphone in Microphone & sync.");
   return;
  }
  if(!headset){
   for(AudioDeviceInfo d:manager.getDevices(AudioManager.GET_DEVICES_INPUTS))
    if(d.getType()==AudioDeviceInfo.TYPE_BUILTIN_MIC){microphone=d;return;}
   throw new IOException("Phone microphone unavailable.");
  }
  if(cancelled.getAsBoolean())throw new IOException("Recording cancelled.");
  boolean wantsBluetooth=preferred==null||btOutput(preferred.getType());
  if(wantsBluetooth){communication=true;manager.setMode(AudioManager.MODE_IN_COMMUNICATION);}
  long discoveryDeadline=System.nanoTime()+3000000000L;
  ArrayList<AudioDeviceInfo> available=new ArrayList<>();
  do {
  available.clear();
  for(AudioDeviceInfo d:manager.getAvailableCommunicationDevices())if(bluetooth(d.getType()))available.add(d);
  if(!available.isEmpty()||!wantsBluetooth)break;
  if(cancelled.getAsBoolean())throw new IOException("Recording cancelled.");
  Thread.sleep(50);
  } while(System.nanoTime()<discoveryDeadline);
  // Compatibility path: some OEMs expose only A2DP until SCO is explicitly
  // requested. Waiting longer without requesting it cannot reveal the call port.
  // Never run this for BLE, wired devices, or an unspecified headset.
  if(available.isEmpty()&&preferred!=null&&preferred.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP){
   if(cancelled.getAsBoolean())throw new IOException("Recording cancelled.");
   scoRequested=true;
   manager.startBluetoothSco();
   long scoDeadline=System.nanoTime()+12000000000L;
   do {
    if(cancelled.getAsBoolean())throw new IOException("Recording cancelled.");
    available.clear();
    for(AudioDeviceInfo d:manager.getAvailableCommunicationDevices())
     if(bluetooth(d.getType()))available.add(d);
    if(!available.isEmpty())break;
    Thread.sleep(50);
   }while(System.nanoTime()<scoDeadline);
  }
  ArrayList<AudioDeviceInfo> selected=new ArrayList<>();
  for(AudioDeviceInfo d:available)if(preferred==null||sameDevice(d,preferred))selected.add(d);
  // Some phones report separate A2DP and SCO device names/addresses for the same earbuds.
  // If there is only one communications headset, it is unambiguous.
  if(selected.isEmpty()&&preferred!=null&&btOutput(preferred.getType())&&available.size()==1)selected.add(available.get(0));
  if(selected.size()>1)throw new IOException("Several Bluetooth microphones detected. Disconnect the unused headset.");
  if(selected.size()==1){
   output=selected.get(0);communication=true;
   manager.setMode(AudioManager.MODE_IN_COMMUNICATION);
   if(!manager.setCommunicationDevice(output))throw new IOException("Bluetooth voice route unavailable. Reconnect the earbuds.");
   // The headset microphone is sometimes published only once AudioRecord is started.
   microphone=uniqueCandidate();
   return;
  }
  if(preferred!=null&&btOutput(preferred.getType()))throw new IOException("Bluetooth call connection did not open. Open Audio connection details to see the detected call devices.");
  if(communication){manager.clearCommunicationDevice();manager.setMode(AudioManager.MODE_NORMAL);communication=false;}
  microphone=uniqueCandidate();
  if(microphone==null)throw new IOException("This headphone connection has no microphone. Select Phone microphone or connect a headset with a mic.");
 }

 private AudioDeviceInfo uniqueCandidate()throws IOException {
  AudioDeviceInfo found=null;
  if(communication)for(AudioDeviceInfo d:manager.getDevices(AudioManager.GET_DEVICES_INPUTS))
   if(d.getType()==output.getType()&&sameDevice(d,output))return d;
  for(AudioDeviceInfo d:manager.getDevices(AudioManager.GET_DEVICES_INPUTS)){
   if(!external(d.getType()))continue;
   if(communication){if(!bluetooth(d.getType())||d.getType()!=output.getType())continue;}
   else if(preferred!=null&&!sameDevice(d,preferred))continue;
   if(found!=null&&found.getId()!=d.getId())throw new IOException("Multiple microphones detected. Choose one headset.");
   found=d;
  }
  return found;
 }

 void attach(AudioRecord ar)throws IOException {
  if(ar.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("Audio input could not initialize.");
  if(!communication&&microphone!=null&&!ar.setPreferredDevice(microphone)){
   // On Bluetooth audio routes the device may not yet be connectable until capture starts.
   if(!communication)throw new IOException("Selected microphone could not be opened.");
  }
 }

 boolean matches(AudioDeviceInfo actual){
  if(actual==null)return false;
  if(!headsetRequested)return microphone!=null&&(actual.getId()==microphone.getId()||actual.getType()==AudioDeviceInfo.TYPE_BUILTIN_MIC);
  if(communication){
   AudioDeviceInfo active=manager.getCommunicationDevice();
   if(active==null||output==null||active.getId()!=output.getId()||!bluetooth(actual.getType()))return false;
   if(actual.getType()!=output.getType())return false;
   if(microphone!=null&&actual.getId()==microphone.getId())return true;
   if(sameDevice(actual,output))return true;
   // Android may expose different identities for the same Bluetooth call device.
   try{return uniqueCandidate()!=null&&uniqueCandidate().getId()==actual.getId();}catch(IOException e){return false;}
  }
  return microphone!=null&&actual.getId()==microphone.getId();
 }

 void awaitInput(AudioRecord ar,BooleanSupplier cancelled)throws Exception {
  long until=System.nanoTime()+(communication?30000000000L:3500000000L);
  short[] discard=new short[4096];long stableSince=0;
  while(System.nanoTime()<until){
   if(cancelled.getAsBoolean())throw new IOException("Recording cancelled.");
   if(communication&&microphone==null){
    AudioDeviceInfo candidate=uniqueCandidate();
    if(candidate!=null)microphone=candidate;
   }
   AudioDeviceInfo actual=ar.getRoutedDevice();
   // Drain while connecting: otherwise route startup overflows the capture buffer.
   int read=ar.read(discard,0,discard.length,AudioRecord.READ_NON_BLOCKING);
   if(read<0)throw new IOException("Microphone stopped while connecting. Reconnect the headphones and retry.");
   if(matches(actual)){
    if(stableSince==0)stableSince=System.nanoTime();
    if(System.nanoTime()-stableSince>=250000000L){
     microphone=actual;
     // Start a fresh capture epoch. Both timestamps and sample zero now refer
     // to the take/probe, never the discarded Bluetooth connection audio.
     ar.stop();
     if(cancelled.getAsBoolean())throw new IOException("Recording cancelled.");
     ar.startRecording();return;
    }
   }else stableSince=0;
   Thread.sleep(10);
  }
  throw new IOException(wanted!=null?name(wanted)+" is connected but Android did not route its audio. Reconnect it and retry, or choose Phone microphone.":headsetRequested?"Headphone mic not active. Check Bluetooth call audio and reconnect the earbuds, or choose Phone microphone.":"Phone microphone route not active.");
 }

 public void close(){
  try{if(scoRequested)manager.stopBluetoothSco();}
  finally{scoRequested=false;if(communication){manager.clearCommunicationDevice();manager.setMode(AudioManager.MODE_NORMAL);}communication=false;}
 }
}
