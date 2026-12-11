package com.jammi.studio;
/** 0.11 design8: the foreground for a solid function colour, chosen by measured WCAG contrast instead of assuming white
 *  (owner brief: text labels >= 4.5:1, icons and other graphics >= 3:1). Pure Java, JVM-tested in test_camera_stage.py. */
final class Ink {
 static final int WHITE=0xffffffff, DARK=0xff171719;
 private Ink(){}
 static double luminance(int c){double[] v={(c>>16&255)/255.0,(c>>8&255)/255.0,(c&255)/255.0};for(int i=0;i<3;i++)v[i]=v[i]<=.03928?v[i]/12.92:Math.pow((v[i]+.055)/1.055,2.4);return .2126*v[0]+.7152*v[1]+.0722*v[2];}
 static double ratio(int a,int b){double x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
 /** Icons: white wherever it reaches 3:1 (the owner's look), dark otherwise. */
 static int icon(int fill){return ratio(WHITE,fill)>=3?WHITE:DARK;}
 /** Labels: white where it reaches 4.5:1, otherwise the one of white and dark with more contrast. */
 static int text(int fill){double w=ratio(WHITE,fill),d=ratio(DARK,fill);return w>=4.5||w>=d?WHITE:DARK;}
}
