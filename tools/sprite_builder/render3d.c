/* Ray-marched 3D wardrobe. args: item psi rows.bin y0 y1 scale ; stdout: float[6] per pixel = mat, theta, y, light, spec, rim */
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
static float R[700], cs, sn; static int item;
static float rad(float y){ float f=y+100; if(f<0||f>698) return 0; int i=(int)f; return R[i]+(R[i+1]-R[i])*(f-i); }
typedef struct { float d; int m; } H;
#define U(dd,mm) { float t_=(dd); if(t_<h.d){ h.d=t_; h.m=(mm);} }
static float clampf(float v,float a,float b){ return v<a?a:v>b?b:v; }
static float len3(float x,float y,float z){ return sqrtf(x*x+y*y+z*z); }
static float ball(float x,float y,float z,float a,float b,float c,float r){ return len3(x-a,y-b,z-c)-r; }
static float capsule(float x,float y,float z,float ax,float ay,float az,float bx,float by,float bz,float r){
  float dx=bx-ax,dy=by-ay,dz=bz-az, t=clampf(((x-ax)*dx+(y-ay)*dy+(z-az)*dz)/(dx*dx+dy*dy+dz*dz),0,1);
  return len3(x-ax-t*dx,y-ay-t*dy,z-az-t*dz)-r; }
static float box(float x,float y,float z,float a,float b,float c,float r){
  float qx=fabsf(x)-a+r, qy=fabsf(y)-b+r, qz=fabsf(z)-c+r;
  return len3(fmaxf(qx,0),fmaxf(qy,0),fmaxf(qz,0))+fminf(fmaxf(qx,fmaxf(qy,qz)),0)-r; }
static float ring(float rho,float y,float r,float at,float tube){ return hypotf(rho-r,y-at)-tube; }
#define ON(t,b,off) (rad(b)+off)*sinf(t), b, (rad(b)+off)*cosf(t)

static H things(float x,float y,float z){               /* object space: front is +z */
  H h={1e9f,0}; float rho=hypotf(x,z), th=atan2f(x,z), R0=rad(y);
  if(item<10 && y>215){
    float top=236+36*fmaxf(0,cosf(th));
    float fold=1.9f*sinf(y*.12f+2.5f*sinf(th*3))*sinf(th*2+y*.02f)+1.1f*sinf(th*13+y*.045f)*clampf((y-330)/80,0,1);
    float pocket=(item==1||item==8)&&fabsf(th)<.62f&&y>348&&y<396 ? 3.5f:0;
    float sh=fmaxf(fabsf(rho-(R0+4+fold+pocket))-3, top-y); if(R0<30) sh=fmaxf(sh,y-440);
    U(sh*.8f,1);
    U(ring(rho,y,R0+7,top+3,item==1?10:6.5f),2);
    U(ring(rho,y,rad(414)+5,414,5.5f),2);
    if(item==3||item==4||item==5) U(fmaxf(fabsf(rho-(R0+9))-3.5f,fabsf(y-365)-11)-1.5f,3);
    if(item==0) for(int b=318;b<=344;b+=26) U(ball(x,y,z,ON(0,b,10),6),4);
    if(item==9) for(int b=310;b<=368;b+=29) for(int s=-1;s<2;s+=2) U(ball(x,y,z,ON(s*.22f,b,9),7),4);
    if(item==7||item==8) for(int b=302;b<=398;b+=30) U(ball(x,y,z,ON(item==7?.08f:0,b,9),6),4);
    if(item==1) for(int s=-1;s<2;s+=2){ U(capsule(x,y,z,ON(s*.12f,282,11),ON(s*.15f,332,11),3.2f),4); U(ball(x,y,z,ON(s*.15f,336,11),5.5f),4); }
    if(item==0) for(int s=-1;s<2;s+=2) U(capsule(x,y,z,ON(0,284,12),ON(s*.17f,280,12),6.5f),4);
    if(item==4) U(ball(x,y,z,ON(.68f,328,7),11),12);
    if(item==5||item==6) { U(ball(x,y,z,ON(item==6?0:.42f,item==6?322:364,11),11),3);
      for(int s=0;s<2;s++) U(capsule(x,y,z,ON(item==6?0:.42f,item==6?326:368,12),ON((item==6?-.1f:.34f)+s*.2f,item==6?358:408,12),5),3); }
  }
  if(item==4 && y<90){                                   /* cowboy hat: curled brim, creased and pinched crown */
    float yb=48-30*powf(fabsf(x)/160,3)+6*(z*z)/(160*160.f);
    U((hypotf(fmaxf(rho-155,0),y-yb)-4.5f)*.8f,10);
    float pinch=8*expf(-powf((fabsf(th)-.75f)/.25f,2))*clampf((20-y)/50,0,1);
    float rc=80-18*clampf((46-y)/104,0,1)-pinch, top=-58+22*expf(-powf(x/28,2));
    float qx=rho-rc+14, qy=top-y+14;
    float crown=hypotf(fmaxf(qx,0),fmaxf(qy,0))+fminf(fmaxf(qx,qy),0)-14;
    U(fmaxf(crown,y-yb)*.7f, (y>14&&y<36)?11:10);
    float a=roundf(th/.7f)*.7f, rr=80-18*clampf(20/104.f,0,1);
    U(ball(x,y,z,rr*sinf(a),26,rr*cosf(a),5),12);
  }
  if(item==9 && y<90){                                   /* chef toque: pleated band, billowing top */
    float rc=72+2.8f*sinf(th*22);
    U(fmaxf(rho-rc,fmaxf(2-y,y-46))*.6f,13);
    float k=len3(x/94,(y+26)/50,z/94); U((k-1-.07f*fabsf(sinf(th*4)))*44*.8f,13);
  }
  if(item==10 && y<90){                                  /* wizard hat: bent felt cone and wavy brim */
    float v=clampf((44-y)/152,0,1), zz=z+38*v*v, rc=76*powf(1-v,1.05f)+1+1.6f*sinf(th*5+y*.09f)*v;
    U(fmaxf(hypotf(x,zz)-rc,fmaxf(y-46,-108-y))*.6f,(y>26&&y<42)?11:10);
    U((hypotf(fmaxf(rho-124,0),y-44-4*sinf(th*3))-4)*.8f,10);
  }
  if(item==3){                                           /* astronaut hardware */
    U(ring(rho,y,rad(262)+13,264,12),14);
    for(int s=-1;s<2;s+=2){ U((len3((x-s*148)/17,(y-128)/34,z/34)-1)*16,14); U(ball(x,y,z,s*162.f,128,0,12),16);
      U(capsule(x,y,z,s*34.f,272,-(rad(272)+62),s*34.f,372,-(rad(372)+60),22),14); }
    U(box(x,y-320,z+rad(320)+34,72,72,32,20),15);
  }
  if(item==5 && y<280){                                  /* ninja hood, headband, knot tails */
    float u=th/1.5f; int open=fabsf(th)<1.5f && y>54+6*u*u && y<186-12*u*u;
    float hood=fmaxf(fabsf(rho-(R0+5+1.5f*sinf(y*.17f+th*4)))-3, fmaxf(y-268,24-y));
    if(open) hood=fmaxf(hood,5);
    U(hood*.6f,16); U(ring(rho,y,rad(46)+9,46,8),17);
    U(box(x,y-46,z-rad(46)-14,26,9,4,3),12);
    U(capsule(x,y,z,8,48,-(rad(48)+12),54,108,-(rad(70)+40),6.5f),17); U(capsule(x,y,z,-6,52,-(rad(52)+12),16,132,-(rad(80)+52),6),17);
  }
  return h;
}
static float body(float x,float y,float z){ float d=(hypotf(x,z)-rad(y))*.75f; return fmaxf(d,fmaxf(26-y,y-470)); }
static H scene(float X,float y,float Z){               /* world space */
  float dx=X-162, x=cs*dx-sn*Z, z=sn*dx+cs*Z; H h=things(x,y,z); U(body(x,y,z),-1); return h; }
static float only(float X,float y,float Z){ float dx=X-162; return things(cs*dx-sn*Z,y,sn*dx+cs*Z).d; }

int main(int argc,char**argv){
  item=atoi(argv[1]); float psi=atof(argv[2]); cs=cosf(psi); sn=sinf(psi);
  FILE*f=fopen(argv[3],"rb"); if(!f||fread(R,4,700,f)!=700) return 1; fclose(f);
  float y0=atof(argv[4]), y1=atof(argv[5]), S=atof(argv[6]);
  int W=(int)(324*S), Hh=(int)(630*S);
  const float L[3]={-.50f,-.55f,.67f}, F[3]={.75f,-.1f,.5f};
  for(int j=0;j<Hh;j++) for(int i=0;i<W;i++){
    float out[6]={0,0,0,0,0,0}, X=(i+.5f)/S, Y=(j+.5f)/S-120;
    if(Y>=y0&&Y<=y1){
      float z=230; H h={1e9f,0};
      for(int s=0;s<160&&z>-240;s++){ h=scene(X,Y,z); if(h.d<.3f) break; z-=fmaxf(h.d*.8f,.6f); }
      if(h.d<.5f){
        float e=.7f, nx=scene(X+e,Y,z).d-scene(X-e,Y,z).d, ny=scene(X,Y+e,z).d-scene(X,Y-e,z).d, nz=scene(X,Y,z+e).d-scene(X,Y,z-e).d;
        float l=len3(nx,ny,nz)+1e-6f; nx/=l; ny/=l; nz/=l;
        float sh=1, t=3; for(int s=0;s<28&&t<200;s++){ float px=X+nx*1.5f+L[0]*t, py=Y+ny*1.5f+L[1]*t, pz=z+nz*1.5f+L[2]*t;
          float d=h.m<0?only(px,py,pz):scene(px,py,pz).d; sh=fminf(sh,8*d/t); t+=clampf(d,3,18); if(sh<.03f) break; }
        sh=clampf(sh,0,1);
        float occ=0, w=1; for(int k=1;k<=5;k++){ float r=4.f*k; float d=h.m<0?only(X+nx*r,Y+ny*r,z+nz*r):scene(X+nx*r,Y+ny*r,z+nz*r).d; occ+=fmaxf(0,r-d)*w/r; w*=.7f; }
        float ao=clampf(1-occ*.42f,0,1);
        float dx=X-162, ox=cs*dx-sn*z, oz=sn*dx+cs*z;
        out[0]=h.m; out[1]=atan2f(ox,oz); out[2]=Y;
        if(h.m<0) out[3]=clampf((1-sh)*.42f+(1-ao)*.55f,0,.65f);       /* shadow cast onto his skin */
        else { float key=fmaxf(0,nx*L[0]+ny*L[1]+nz*L[2])*sh, fill=fmaxf(0,nx*F[0]+ny*F[1]+nz*F[2]);
          float hx=L[0],hy=L[1],hz=L[2]+1, hl=len3(hx,hy,hz);
          out[3]=.34f*ao+.80f*key+.20f*fill*ao; out[4]=powf(fmaxf(0,(nx*hx+ny*hy+nz*hz)/hl),30)*sh;
          out[5]=powf(1-clampf(nz,0,1),3)*ao; }
      }
    }
    fwrite(out,4,6,stdout);
  }
  return 0;
}
