package com.jammi.studio;
import android.content.Context;import android.graphics.*;import android.view.*;import android.widget.FrameLayout;
final class FeatherPreview extends TextureView {
 float seam=-1,featherWidth=0;
 FeatherPreview(Context c){super(c);}
 void feather(float start,float span){seam=start;featherWidth=span;invalidate();}
}
/** Mask the texture in its parent's drawing pass: TextureView.draw itself is final. */
final class FeatherStage extends FrameLayout {
 final Paint mask=new Paint(Paint.ANTI_ALIAS_FLAG);
 FeatherStage(Context c){super(c);mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));}
 @Override protected boolean drawChild(Canvas c,View child,long time){
  if(!(child instanceof FeatherPreview)||((FeatherPreview)child).featherWidth<=0)return super.drawChild(c,child,time);
  FeatherPreview v=(FeatherPreview)child;int save=c.saveLayer(v.getLeft(),v.getTop(),v.getRight(),v.getBottom(),null);
  boolean result=super.drawChild(c,child,time);float start=v.getLeft()+v.seam;mask.setShader(new LinearGradient(start,0,start+v.featherWidth,0,Color.TRANSPARENT,Color.BLACK,Shader.TileMode.CLAMP));c.drawRect(v.getLeft(),v.getTop(),v.getRight(),v.getBottom(),mask);c.restoreToCount(save);return result;
 }
}
