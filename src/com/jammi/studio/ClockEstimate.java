package com.jammi.studio;
import java.util.Arrays;
/** Reject warmup/nonadvancing timestamps; median several observations instead of the first pair. */
final class ClockEstimate {
 final long[] inputs=new long[32],outputs=new long[32];int count;long lastIn=-1,lastOut=-1;
 void add(long inFrame,long inNs,long outFrame,long outNs){
  if(inFrame<=lastIn||outFrame<=lastOut)return;lastIn=inFrame;lastOut=outFrame;
  if(inFrame<12000||outFrame<12000||count==32)return;
  inputs[count]=TransportTiming.zeroNs(inFrame,inNs);outputs[count]=TransportTiming.zeroNs(outFrame,outNs);count++;
 }
 boolean ready(){return count>=6;}
 long median(long[] values){long[] copy=Arrays.copyOf(values,count);Arrays.sort(copy);return copy[count/2];}
 long inputZero(){return median(inputs);}long outputZero(){return median(outputs);}
 /** Alignment confidence (0.10.1): spread (10th..90th percentile) of the per-sample output-input offset, in ms. A stable route stays within ~1-2 ms; NaN until ready. */
 double spreadMs(){if(!ready())return Double.NaN;long[] d=new long[count];for(int i=0;i<count;i++)d[i]=outputs[i]-inputs[i];Arrays.sort(d);return (d[(count*9)/10==count?count-1:(count*9)/10]-d[count/10])/1e6;}
 /** Median output-input offset in ms (what the trim compensates besides the count-in). */
 double offsetMs(){return ready()?(outputZero()-inputZero())/1e6:Double.NaN;}
}
