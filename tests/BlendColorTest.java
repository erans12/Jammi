package com.jammi.studio;
public class BlendColorTest {
 public static void main(String[] args){float[] identity=BlendColor.gains(null,new float[]{50,60,70});for(float g:identity)if(g!=1)throw new AssertionError();float[] g=BlendColor.gains(new float[]{100,100,100},new float[]{1,200,100});if(Math.abs(g[0]-1.12f)>.0001||Math.abs(g[1]-.88f)>.0001||g[2]!=1)throw new AssertionError();System.out.println("PASS: missing samples preserve color; correction bounded; neutral preserved");}
}
