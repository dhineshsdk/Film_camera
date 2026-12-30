#include <jni.h>
#include <stdint.h>

typedef uint8_t U;
static inline int mag(int a){return a<0?-a:a;}
static inline int min2(int a,int b){return a<b?a:b;}
static inline int max2(int a,int b){return a>b?a:b;}
static inline int max3(int a,int b,int c){return max2(a,max2(b,c));}
static inline int clip(int v){return min2(255,max2(0,v));}
static inline int lum(int r,int g,int b){return (54*r+183*g+19*b+128)>>8;}
static void load(JNIEnv *e,jbyteArray src,int w,int j,U *line){
    (*e)->GetByteArrayRegion(e,src,4*w*j,4*w,(jbyte*)line);
    U *y=line+4*w;
    for(int x=0;x<w;x++,line+=4)y[x]=lum(line[0],line[1],line[2]);
}

// Gate on the span across the patch, not just the center-to-neighbor delta.
// Protect directional edges, including diagonal threads. Smooth color more than luma.
static inline void spatial(const U *a,const U *p,const U *d,int stride,int y,int noise,int *r,int *g,int *b){
    int l=p[stride-1],q=p[stride+1],t=a[stride],s=d[stride];
    int range=max2(max2(l,q),max2(t,s))-min2(min2(l,q),min2(t,s));
    int limit=noise==2?24:noise?19:10;
    int edge=max2(mag(l-q),mag(t-s));
    if(range>=limit || edge>=limit-2 || mag(4*y-l-q-t-s)>=4*limit)return;
    int diag=max2(mag(a[stride-1]-d[stride+1]),mag(a[stride+1]-d[stride-1]));
    if(diag>=limit+2)return;
    int mid=(l+q+t+s+2)>>2;
    if(max2(mag(a[stride-1]+d[stride+1]-2*mid),mag(a[stride+1]+d[stride-1]-2*mid))>=2*limit)return;
    #define SUM(k) (a[k-4]+a[k]+a[k+4]+p[k-4]+p[k+4]+d[k-4]+d[k]+d[k+4]-8*p[k])
    int dr=SUM(0),dg=SUM(1),db=SUM(2);
    int dy=lum(dr,dg,db);
    dr-=dy;dg-=dy;db-=dy;
    if(max3(mag(dr),mag(dg),mag(db))>=112)return;
    int flat=max3(edge,diag,range);
    int directional=max2(mag(l+q-t-s),mag(a[stride-1]+d[stride+1]-a[stride+1]-d[stride-1]));
    int smooth=noise && y<70 && flat<=(noise==2?18:15) && directional<18;
    int weight=smooth?14:flat<=8?6:2;
    int color=flat<=12 || smooth?14:9;
    // Denominator 128 includes the eight neighbors.
    *r+=(dr*color+dy*weight+64)>>7;
    *g+=(dg*color+dy*weight+64)>>7;
    *b+=(db*color+dy*weight+64)>>7;
}

JNIEXPORT jint JNICALL Java_studio_FinishLab_process(JNIEnv *e,jclass cls,jbyteArray src,jint w,jint h,
    jintArray curve,jint level,jint noise,jobject history,jobject scratch){
    if(!src || !curve || !scratch || w<3 || h<3 || w>20000 || h>20000 ||
       (*e)->GetArrayLength(e,src)!=4*w*h || (*e)->GetArrayLength(e,curve)!=256 ||
       (*e)->GetDirectBufferCapacity(e,scratch)<24*w)return -1;
    U *buf=(*e)->GetDirectBufferAddress(e,scratch);
    if(!buf || ((uintptr_t)buf&3))return -1;
    jint lut[256];
    (*e)->GetIntArrayRegion(e,curve,0,256,lut);
    jmethodID line=0;
    if(history){
        jclass c=(*e)->GetObjectClass(e,history);
        line=(*e)->GetMethodID(e,c,"line","(III)[I");
        (*e)->DeleteLocalRef(e,c);
        if(!line)return -1;
    }
    jint *prev=(jint*)buf;
    U *out=buf+4*w,*above=buf+8*w,*row=above+5*w,*below=row+5*w;
    int used=0;
    load(e,src,w,0,row);
    for(int j=0;j<h;j++){
        if(j+1<h)load(e,src,w,j+1,below);
        if(history){
            jintArray ref=(jintArray)(*e)->CallObjectMethod(e,history,line,j,w,h);
            if((*e)->ExceptionCheck(e) || !ref)return used;
            (*e)->GetIntArrayRegion(e,ref,0,w,prev);
            (*e)->DeleteLocalRef(e,ref);
        }
        for(int x=0;x<w;x++){
            int i=4*x,y=row[4*w+x],r=row[i],g=row[i+1],b=row[i+2];
            out[i+3]=row[i+3];
            if(y && row[i+3]==255){
                int lift=lut[y]<0?max2(lut[y],-min2(r,min2(g,b))):min2(lut[y],255-max3(r,g,b));
                // Luma samples follow 4*w bytes of RGBA at one byte per pixel.
                if(level>=2 && y<130 && j && j+1<h && x && x+1<w)
                    spatial(above+i,row+i,below+i,4*w-3*x,y,noise,&r,&g,&b);
                if(history && y<112 && y>5){
                    int ref=prev[x];
                    int dr=((ref>>16)&255)-r,dg=((ref>>8)&255)-g,db=(ref&255)-b;
                    int dy=lum(dr,dg,db);
                    dr-=dy;dg-=dy;db-=dy;
                    int delta=max2(mag(dy),max3(mag(dr),mag(dg),mag(db)));
                    int wt=min2(10,min2(15-delta,(112-y)>>2));
                    if(wt>0){
                        r+=(wt*dr+8)>>4;g+=(wt*dg+8)>>4;b+=(wt*db+8)>>4;used++;
                    }
                }
                r=clip(r+lift);g=clip(g+lift);b=clip(b+lift);
            }
            out[i]=r;out[i+1]=g;out[i+2]=b;
        }
        (*e)->SetByteArrayRegion(e,src,j*w*4,w*4,(jbyte*)out);
        U *old=above;above=row;row=below;below=old;
    }
    return used;
}
