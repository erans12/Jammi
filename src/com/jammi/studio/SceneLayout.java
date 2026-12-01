package com.jammi.studio;
/** Masks remain in the original full-frame coordinates: never squeeze a whole take into a tile. */
final class SceneLayout {
 static float[] equal(int slots){float[] cuts=new float[slots+1];for(int i=0;i<=slots;i++)cuts[i]=i/(float)slots;return cuts;}
 static float bound(float value,float low,float high){return Math.max(low,Math.min(high,value));}
 static int[] fit(int width,int height){int w=width,h=Math.round(w*16f/9);if(h>height){h=height;w=Math.round(h*9f/16);}return new int[]{(width-w)/2,(height-h)/2,w,h};}
 static int[] region(int width,int height,float left,float right){int[] fit=fit(width,height);int x=fit[0]+Math.round(left*fit[2]);return new int[]{x,fit[1],Math.max(0,Math.round(right*fit[2])-Math.round(left*fit[2])),fit[3]};}
}
