package com.jammi.studio;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import java.io.File;
/** Conservative, fixed per-clip correction from matching upper-background samples.
 * Assumes a fixed camera and a clear upper quarter. Never changes gain per frame. */
final class BlendColor {
 static float[] sample(File file,long lead) {
  MediaMetadataRetriever r=new MediaMetadataRetriever();
  try {r.setDataSource(file.getAbsolutePath());float[][] means=new float[3][3];
   for(int t=0;t<3;t++){Bitmap b=r.getScaledFrameAtTime(Math.max(0,lead+500+t*500)*1000,MediaMetadataRetriever.OPTION_CLOSEST,160,284);if(b==null)return null;
    int count=0;for(int y=b.getHeight()/12;y<b.getHeight()/4;y++)for(int x=b.getWidth()/4;x<3*b.getWidth()/4;x++){int c=b.getPixel(x,y);int red=(c>>16)&255,green=(c>>8)&255,blue=c&255;if(Math.min(red,Math.min(green,blue))<20||Math.max(red,Math.max(green,blue))>235)continue;means[t][0]+=red;means[t][1]+=green;means[t][2]+=blue;count++;}
    b.recycle();if(count<40)return null;for(int k=0;k<3;k++)means[t][k]/=count;
   }
   float[] out=new float[3];for(int k=0;k<3;k++){float[] v={means[0][k],means[1][k],means[2][k]};java.util.Arrays.sort(v);if(v[2]-v[0]>12)return null;out[k]=v[1];}return out;
  }catch(Exception e){return null;}finally{try{r.release();}catch(Exception ignored){}}
 }
 static float[] gains(float[] reference,float[] sample){float[] g={1,1,1};if(reference==null||sample==null)return g;for(int k=0;k<3;k++)g[k]=Math.max(.88f,Math.min(1.12f,reference[k]/Math.max(1,sample[k])));return g;}
}
