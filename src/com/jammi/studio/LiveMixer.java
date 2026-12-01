package com.jammi.studio;
/** Stereo mixer shared by playback, overdubbing and offline export. */
final class LiveMixer {
 interface Source {short[] pcm();float gain();boolean muted();int offsetMs();default float pan(){return 0;}default float reverb(){return 0;}}
 final Source[] tracks;final float[] gains,pans;final StudioAudio[] rooms;final boolean[] roomActive;
 final StudioAudio leftDSP=new StudioAudio(),rightDSP=new StudioAudio(23);float left,right;
 LiveMixer(Source[] tracks){this.tracks=tracks;gains=new float[tracks.length];pans=new float[tracks.length];rooms=new StudioAudio[tracks.length];roomActive=new boolean[tracks.length];for(int i=0;i<tracks.length;i++){gains[i]=tracks[i].muted()?0:tracks[i].gain();pans[i]=tracks[i].pan();rooms[i]=new StudioAudio();}}
 void render(long frame,String preset,float amount){float sumL=0,sumR=0;for(int k=0;k<tracks.length;k++){Source t=tracks[k];gains[k]+=((t.muted()?0:t.gain())-gains[k])*.002f;pans[k]+=(Math.max(-1,Math.min(1,t.pan()))-pans[k])*.002f;long index=frame-t.offsetMs()*48L;short[] pcm=t.pcm();float dry=index>=0&&index<pcm.length?pcm[(int)index]:0;float send=Math.max(0,Math.min(1,t.reverb()));if(send>0)roomActive[k]=true;float value=roomActive[k]?rooms[k].process(dry,"Room",send)*2:dry;value*=gains[k];double angle=(pans[k]+1)*Math.PI/4;sumL+=value*(float)(Math.cos(angle)*Math.sqrt(2));sumR+=value*(float)(Math.sin(angle)*Math.sqrt(2));}left=leftDSP.process(sumL,preset,amount);right=rightDSP.process(sumR,preset,amount);}
 float sample(long frame,String preset,float amount){render(frame,preset,amount);return(left+right)*.5f;}
}
