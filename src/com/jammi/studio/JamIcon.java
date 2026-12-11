package com.jammi.studio;
import android.content.Context;import android.graphics.*;import android.widget.Button;
/** Small, consistent vector controls: no emoji or font-dependent symbols. */
final class JamIcon extends Button {
 String icon;final Paint p=new Paint(3);int ink,captionInk,offInk;String caption="";boolean ring;/* ring: the record control - a solid red key with a white ring; while recording a white rounded stop square */
 JamIcon(Context c,String icon,String label,int ink){super(c);this.icon=icon;this.ink=ink;setText("");setContentDescription(label);setTooltipText(label);setMinWidth(0);setMinimumWidth(0);setPadding(0,0,0,0);}
 void glyph(String value){icon=value;invalidate();}
 void line(Canvas c,float a,float b,float x,float y){c.drawLine(a,b,x,y,p);}
 void path(Canvas c,float... xy){Path q=new Path();q.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)q.lineTo(xy[i],xy[i+1]);c.drawPath(q,p);}
 @Override protected void onDraw(Canvas c){super.onDraw(c);float d=getResources().getDisplayMetrics().density;if(ring&&(icon.equals("record")||icon.equals("stop"))){float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(getWidth(),getHeight())/2f-2*d;int a=isEnabled()?255:90;p.setStyle(Paint.Style.FILL);p.setColor(ink);p.setAlpha(a);c.drawCircle(cx,cy,r,p);p.setColor(0xffffffff);p.setAlpha(a);if(icon.equals("record")){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3*d);c.drawCircle(cx,cy,r-7.5f*d,p);}else{float h=r*.36f;c.drawRoundRect(cx-h,cy-h,cx+h,cy+h,5*d,5*d,p);}return;}float size=icon.equals("record")?36:25;float s=size*d/24;c.save();c.translate((getWidth()-24*s)/2,(getHeight()-24*s)/2-(caption.isEmpty()?0:7*d));c.scale(s,s);if(!isEnabled()&&offInk!=0)p.setColor(offInk);else{p.setColor(ink);p.setAlpha(isEnabled()?255:85);}p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
 switch(icon){
 case "play":p.setStyle(Paint.Style.FILL_AND_STROKE);path(c,8.5f,5,19.5f,12,8.5f,19,8.5f,5);break;
 case "stop":p.setStyle(Paint.Style.FILL_AND_STROKE);c.drawRoundRect(6,6,18,18,2.5f,2.5f,p);break;
 case "record":c.drawCircle(12,12,10,p);p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,7,p);break;
 case "back":path(c,15,5,8,12,15,19);break;
 case "watch":c.drawRoundRect(2,3,22,21,4,4,p);path(c,10,8,16,12,10,16,10,8);break;
 case "save":path(c,12,2,12,15,7,10);path(c,12,15,17,10);path(c,3,15,3,21,21,21,21,15);break;
 case "mix":for(int i=0;i<3;i++){float x=5+i*7,y=i==1?8:15;line(c,x,3,x,y-3);line(c,x,y+3,x,21);c.drawCircle(x,y,3,p);}break;
 case "scene":c.drawRoundRect(2,3,22,21,3,3,p);line(c,12,3,12,21);c.drawCircle(7,9,2,p);c.drawCircle(17,9,2,p);path(c,4,17,4,15,10,15,10,17);path(c,14,17,14,15,20,15,20,17);break;
 case "timer":c.drawCircle(12,14,8,p);line(c,9,2,15,2);line(c,12,6,12,2);path(c,12,9,12,14,16,14);break;
 case "sync":path(c,3,10,6,5,15,5,19,9,15,9);path(c,21,14,18,19,9,19,5,15,9,15);break;
 case "mic":c.drawRoundRect(9,2,15,15,3,3,p);c.drawArc(5,7,19,19,0,180,false,p);line(c,12,19,12,23);break;
 case "headphones":c.drawArc(3,2,21,21,180,180,false,p);c.drawRoundRect(3,11,7,21,2,2,p);c.drawRoundRect(17,11,21,21,2,2,p);break;
 case "metro":path(c,5,21,9,3,15,3,19,21,5,21);line(c,12,17,19,5);break;
 case "plus":line(c,12,4,12,20);line(c,4,12,20,12);break;
 case "edit":path(c,4,16,16,4,20,8,8,20,3,21,4,16);line(c,14,6,18,10);break;
 case "delete":path(c,6,7,7,22,17,22,18,7);line(c,3,6,21,6);path(c,9,6,9,2,15,2,15,6);break;
 case "sound":case "mute":path(c,3,9,7,9,12,4,12,20,7,15,3,15,3,9);if(icon.equals("mute")){line(c,16,9,22,15);line(c,22,9,16,15);}else c.drawArc(10,5,22,19,-65,130,false,p);break;
 case "settings":c.drawCircle(12,12,6,p);c.drawCircle(12,12,2,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;line(c,12+(float)Math.cos(a)*8,12+(float)Math.sin(a)*8,12+(float)Math.cos(a)*10,12+(float)Math.sin(a)*10);}break;
 case "history":c.drawArc(3,3,21,21,-130,310,false,p);path(c,2,3,2,9,8,9);path(c,12,7,12,12,16,14);break;
 case "minus":line(c,5,12,19,12);break;
 case "close":line(c,6,6,18,18);line(c,18,6,6,18);break;
 case "wave":for(int i=0;i<7;i++){float h=new float[]{4,9,6,18,12,7,3}[i];line(c,3+i*3,12-h/2,3+i*3,12+h/2);}break;
 }
 c.restore();if(!caption.isEmpty()){p.setStyle(Paint.Style.FILL);if(!isEnabled()&&offInk!=0)p.setColor(offInk);else if(captionInk!=0){p.setColor(captionInk);p.setAlpha(isEnabled()?255:85);}p.setTextSize(11*getResources().getDisplayMetrics().scaledDensity);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextAlign(Paint.Align.CENTER);c.drawText(caption,getWidth()/2f,getHeight()-7*d,p);}}
}
