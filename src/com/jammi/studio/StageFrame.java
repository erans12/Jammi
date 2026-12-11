package com.jammi.studio;
/** 0.11 design8 camera-first stage: the largest complete 9:16 frame in the area between the system bars, full width
 *  whenever the height allows (the camera, the take overlay, the scene guides and the export then share one frame with no
 *  side bars). The compact header sits above the frame when there is room and over its top edge otherwise; the frame is
 *  never stretched or cropped. Pure Java, JVM-tested in test_camera_stage.py. */
final class StageFrame {
 private StageFrame(){}
 /** {x, y, width, height} of the frame inside an area of w x h whose top headerH pixels hold the header. */
 static int[] place(int w,int h,int headerH){
  if(w<=0||h<=0)return new int[]{0,0,Math.max(0,w),Math.max(0,h)};
  int fw=w,fh=Math.round(w*16f/9); // the rounding of SceneLayout.fit, so the stage holds exactly one frame
  if(fh>h){fh=h;fw=Math.round(h*9f/16);} // shorter display: limited by height (reported), still the whole frame
  return new int[]{(w-fw)/2,Math.max(0,Math.min(headerH,h-fh)),fw,fh};
 }
}
