package com.lucida.camera;
import java.util.*;
public class ST {
  static double[] truth(double lon,double lat){ // 解析「世界」：平滑色场 + 经纬格子 + 渐变，覆盖高低频
    double cl=Math.cos(lat);
    double r=128+90*Math.sin(2*lon)*cl+30*Math.sin(5*lat);
    double g=128+90*Math.cos(3*lon+1)*cl-30*Math.cos(4*lat);
    double b=128+80*Math.sin(lat*2+lon)+20*Math.cos(6*lon)*cl;
    double ck=(Math.floor(lon*180/Math.PI/15)+Math.floor(lat*180/Math.PI/15))%2==0?1:-1; // 15° 格子
    r+=12*ck; g+=12*ck; b+=12*ck;
    return new double[]{r,g,b};
  }
  static float[] mul3(float[] A,float[] B){float[] o=new float[9];for(int r=0;r<3;r++)for(int c=0;c<3;c++)o[r*3+c]=A[r*3]*B[c]+A[r*3+1]*B[3+c]+A[r*3+2]*B[6+c];return o;}
  static float[] rx(double a){float c=(float)Math.cos(a),s=(float)Math.sin(a);return new float[]{1,0,0,0,c,-s,0,s,c};}
  static float[] ry(double a){float c=(float)Math.cos(a),s=(float)Math.sin(a);return new float[]{c,0,s,0,1,0,-s,0,c};}
  static float[] viewR(double yaw,double pitch){return mul3(ry(-yaw),rx(pitch));} // 网页版 ryF(yaw)·rx(pitch)
  static PanoStitcher.Shot render(float[] R,int w,int h,double fovLong,double[] gain){
    double tanL=Math.tan(fovLong*Math.PI/360); double tx=w>=h?tanL:tanL*w/h, ty=w>=h?tanL*h/w:tanL;
    int[] px=new int[w*h]; double sx=(w-1)*.5, sy=(h-1)*.5;
    for(int y=0;y<h;y++)for(int x=0;x<w;x++){
      double ix=x/sx-1, iy=1-y/sy;
      double cx=ix*tx, cy=iy*ty, cz=-1; double n=Math.sqrt(cx*cx+cy*cy+1); cx/=n;cy/=n;cz/=n;
      double dx=R[0]*cx+R[1]*cy+R[2]*cz, dy=R[3]*cx+R[4]*cy+R[5]*cz, dz=R[6]*cx+R[7]*cy+R[8]*cz;
      double lon=Math.atan2(dx,-dz), lat=Math.asin(Math.max(-1,Math.min(1,dy)));
      double[] c=truth(lon,lat); int v=0xFF000000;
      for(int k=0;k<3;k++){int q=(int)Math.round(Math.max(0,Math.min(255,c[k]*gain[k])));v|=q<<(16-8*k);}
      px[y*w+x]=v;
    }
    return new PanoStitcher.Shot(w,h,px,R);
  }
  static void run(String name,List<double[]> poses,boolean gains,int outW,double fovErr,double limit){
    double fov=67; int w=540,h=720; Random rnd=new Random(5);
    List<PanoStitcher.Shot> shots=new ArrayList<PanoStitcher.Shot>();
    double[][] g=new double[poses.size()][3]; double[] mean=new double[3];
    for(int i=0;i<poses.size();i++){for(int k=0;k<3;k++){g[i][k]=gains?(1+0.10*(rnd.nextDouble()*2-1)):1;mean[k]+=g[i][k];}}
    for(int k=0;k<3;k++)mean[k]/=poses.size();
    for(int i=0;i<poses.size();i++){for(int k=0;k<3;k++)g[i][k]/=mean[k]; shots.add(render(viewR(poses.get(i)[0]*Math.PI/180,poses.get(i)[1]*Math.PI/180),w,h,fov,g[i]));}
    long t0=System.nanoTime();
    PanoStitcher.Result r=PanoStitcher.stitch(shots,fov*fovErr,outW,null);
    double ms=(System.nanoTime()-t0)/1e6;
    double sum=0,mx=0; long cnt=0, inner=0; double sumI=0;
    for(int y=0;y<r.h;y++)for(int x=0;x<r.w;x++){ if(!r.known[y*r.w+x])continue;
      double lon=(x+.5)/r.w*2*Math.PI-Math.PI, lat=Math.PI/2-(y+.5)/r.h*Math.PI; double[] t=truth(lon,lat); int c=r.argb[y*r.w+x];
      double e=(Math.abs(((c>>16)&255)-t[0])+Math.abs(((c>>8)&255)-t[1])+Math.abs((c&255)-t[2]))/3; sum+=e; cnt++; mx=Math.max(mx,e);}
    System.out.printf("%-34s 照片%2d 输出%dx%d 耗时%6.0fms 覆盖率%5.1f%% 已知像素平均误差%5.2f/255 最大%5.1f%n",name,poses.size(),r.w,r.h,ms,r.coverage*100,cnt>0?sum/cnt:-1,mx);
    if(cnt==0)throw new RuntimeException("没有已知像素");
    if(sum/cnt>limit)throw new RuntimeException(name+" 误差 "+sum/cnt+" 超过允许的 "+limit);
  }
  public static void main(String[] a){
    System.out.println("拼接引擎合成场景自测：");
    List<double[]> ring=new ArrayList<double[]>(); for(int i=0;i<12;i++)ring.add(new double[]{i*30,0});
    run("A 水平一圈 12 张（无曝光差）",ring,false,2048,1,1.0);
    run("B 水平一圈 12 张（±10% 曝光差）",ring,true,2048,1,6.0);
    List<double[]> full=new ArrayList<double[]>(ring); for(int i=0;i<8;i++){full.add(new double[]{i*45+10,45});full.add(new double[]{i*45+10,-45});} full.add(new double[]{0,90});full.add(new double[]{0,-90});
    run("C 完整球面 12+16+2 张",full,true,2048,1,5.0);
    List<double[]> part=new ArrayList<double[]>(); for(int i=0;i<6;i++)part.add(new double[]{i*30,0});
    run("D 只拍了半圈 6 张",part,false,2048,1,1.0);
    run("E 视角估计偏大 3%（12 张）",ring,false,2048,1.03,6.0);
    run("F 输出 4096x2048（12 张）",ring,true,4096,1,6.0);
  }
}
