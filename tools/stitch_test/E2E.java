package com.lucida.camera;
import java.util.*;
public class E2E {
  // 「真实世界」：按东(E)北(N)天(U)方向给颜色。刻意不对称，镜像 / 反向都会被发现
  static double[] T(double e,double n,double u){
    double r=128+100*e+25*Math.sin(6*n)+(u>0.5?30:0);
    double g=128+100*n*(u>-0.2?1:0.4)+25*Math.cos(5*e);
    double b=128+100*u+30*Math.sin(4*e+3*n);
    return new double[]{r,g,b};
  }
  // 手机竖直握着，朝方位角 psi（从正北顺时针），向上仰 theta：设备→东北天（按行）
  static float[] devToEnu(double psi,double th){
    double sp=Math.sin(psi),cp=Math.cos(psi),st=Math.sin(th),ct=Math.cos(th);
    double[] x={cp,-sp,0}, y={-sp*st,-cp*st,ct}, z={-sp*ct,-cp*ct,-st};   // 设备的 x（右）、y（上）、z（出屏幕）在东北天里的方向
    return new float[]{(float)x[0],(float)y[0],(float)z[0], (float)x[1],(float)y[1],(float)z[1], (float)x[2],(float)y[2],(float)z[2]};
  }
  // 拍摄页里的换算：东北天 → 网页版世界（x, z, −y）
  static float[] toViewer(float[] r){ return new float[]{r[0],r[1],r[2], r[6],r[7],r[8], -r[3],-r[4],-r[5]}; }
  public static void main(String[] a){
    double fov=67; int w=540,h=720; double tanL=Math.tan(fov*Math.PI/360), tx=tanL*w/h, ty=tanL; double sx=(w-1)*.5, sy=(h-1)*.5;
    // 手机转一圈：先朝方位 137°（任意起点），顺时针每 30° 拍一张，俯仰 0
    double startAz=137; int N=12;
    List<PanoStitcher.Shot> shots=new ArrayList<PanoStitcher.Shot>(); double lon0=0;
    for(int i=0;i<N;i++){
      double psi=Math.toRadians(startAz+i*30), th=Math.toRadians(i%3==0?4:-3);       // 带一点俯仰抖动，更真实
      float[] R=devToEnu(psi,th);
      int[] px=new int[w*h];
      for(int y=0;y<h;y++)for(int x=0;x<w;x++){
        double cx=(x/sx-1)*tx, cy=(1-y/sy)*ty, cz=-1; double n=Math.sqrt(cx*cx+cy*cy+1); cx/=n;cy/=n;cz/=n;
        double e=R[0]*cx+R[1]*cy+R[2]*cz, nn=R[3]*cx+R[4]*cy+R[5]*cz, u=R[6]*cx+R[7]*cy+R[8]*cz;   // 设备 = 相机坐标 → 东北天
        double[] c=T(e,nn,u); int v=0xFF000000; for(int k=0;k<3;k++) v|=(int)Math.round(Math.max(0,Math.min(255,c[k])))<<(16-8*k);
        px[y*w+x]=v;
      }
      float[] V=toViewer(R);
      if(i==0) lon0=Math.atan2(-V[2],V[8]);                                           // 拍摄页：第一张的朝向
      shots.add(new PanoStitcher.Shot(w,h,px,V));
    }
    // 起点对齐（拍摄页里 runStitch 做的事）
    List<PanoStitcher.Shot> aligned=new ArrayList<PanoStitcher.Shot>();
    for(PanoStitcher.Shot s:shots) aligned.add(new PanoStitcher.Shot(s.w,s.h,s.argb,PanoStitcher.rotateYaw(s.R,-lon0)));
    PanoStitcher.Result r=PanoStitcher.stitch(aligned,fov,2048,null);
    // 核对：拼出来的每个像素的方向 → 还原回东北天 → 和真实世界比
    double sum=0,sumMirror=0; long cnt=0;
    for(int y=0;y<r.h;y++)for(int x=0;x<r.w;x++){ if(!r.known[y*r.w+x])continue;
      double lon=(x+.5)/r.w*2*Math.PI-Math.PI, lat=Math.PI/2-(y+.5)/r.h*Math.PI;
      double xv=Math.cos(lat)*Math.sin(lon), yv=Math.sin(lat), zv=-Math.cos(lat)*Math.cos(lon);
      // 撤销起点对齐：把经度加回 lon0
      double c0=Math.cos(lon0), s0=Math.sin(lon0); double xv0=xv*c0-zv*s0, zv0=xv*s0+zv*c0;
      double[] t=T(xv0,-zv0,yv);                                                       // E = xv, N = −zv, U = yv
      double[] tm=T(-xv0,-zv0,yv);                                                     // 如果左右镜像了，会匹配这个
      int c=r.argb[y*r.w+x];
      double e1=(Math.abs(((c>>16)&255)-t[0])+Math.abs(((c>>8)&255)-t[1])+Math.abs((c&255)-t[2]))/3;
      double e2=(Math.abs(((c>>16)&255)-tm[0])+Math.abs(((c>>8)&255)-tm[1])+Math.abs((c&255)-tm[2]))/3;
      sum+=e1; sumMirror+=e2; cnt++; }
    System.out.printf("端到端：已知像素 %d，与真实世界的平均误差 %.2f/255；若镜像则误差会是 %.2f/255%n",cnt,sum/cnt,sumMirror/cnt);
    // 起点对齐：第一张照片正中央的方向应该落在全景图正中央（经度 0，纬度 ≈ 俯仰）
    int cxp=r.w/2, cyp=r.h/2-(int)Math.round(Math.toRadians(4)/Math.PI*r.h);          // 第一张俯仰 +4°，所以在赤道上方一点
    double[] firstCenter=T(devToEnu(Math.toRadians(startAz),Math.toRadians(4))[2]*-1,devToEnu(Math.toRadians(startAz),Math.toRadians(4))[5]*-1,devToEnu(Math.toRadians(startAz),Math.toRadians(4))[8]*-1);
    int c=r.argb[cyp*r.w+cxp];
    double d=(Math.abs(((c>>16)&255)-firstCenter[0])+Math.abs(((c>>8)&255)-firstCenter[1])+Math.abs((c&255)-firstCenter[2]))/3;
    System.out.printf("起点对齐：全景图正中央的颜色与第一张照片中心的颜色差 %.2f/255（应接近 0）%n",d);
    if(sum/cnt>3||d>6||sumMirror/cnt<sum/cnt*3) throw new RuntimeException("端到端失败");
    System.out.println("端到端通过");
  }
}
