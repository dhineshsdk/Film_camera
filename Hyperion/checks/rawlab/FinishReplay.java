package studio;

import java.nio.file.*;
import java.util.*;

public class FinishReplay {
    static int run(byte[] p,int w,int h,boolean baseline,TemporalColor hist){
        FinishLab.control=baseline;
        return ShadowFinish.finish(p,w,h,400,21137000L,hist,"Portra400");
    }
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static int y(byte[] p,int i){return p[i]&255;}
    static void patterns(){
        int w=240,h=320;
        byte[] p=new byte[4*w*h];
        Random rand=new Random(12);
        int[] earlier=new int[w*h];
        for(int i=0;i<w*h;i++){
            int x=i%w;
            int v=x<80?32+rand.nextInt(9)-4:x<160?32+(x%2)*12:174;
            for(int c=0;c<3;c++)p[4*i+c]=(byte)v;
            p[4*i+3]=(byte)255;
            earlier[i]=v*0x10101;
        }
        p[7]=0;
        byte[] a=p.clone(),b=p.clone();
        run(a,w,h,true,null);run(b,w,h,false,null);
        check(y(b,4)==y(p,4) && b[7]==0);
        double va=0,vb=0,sa=0,sb=0;
        int n=0;
        for(int j=1;j<h-1;j++)for(int x=1;x<w-1;x++){
            int i=4*(j*w+x);
            check(b[i]==b[i+1] && b[i+1]==b[i+2] && p[i+3]==b[i+3]);
            if(x>161)check(b[i]==a[i]);
            if(x<79){va+=Math.pow(y(a,i),2);vb+=Math.pow(y(b,i),2);sa+=y(a,i);sb+=y(b,i);n++;}
        }
        double old=Math.sqrt(va/n-sa*sa/n/n),next=Math.sqrt(vb/n-sb*sb/n/n);
        int k=4*(w+100);
        int contrastA=y(a,k+4)-y(a,k),contrastB=y(b,k+4)-y(b,k);
        System.out.printf("Flat SD %.3f -> %.3f, stripe contrast %d -> %d%n",old,next,contrastA,contrastB);
        check(next<old && contrastB>=contrastA && Math.abs(sa-sb)/n<.5);
        TemporalColor hist=new TemporalColor(earlier,0,null,0,0,1);
        run(p,w,h,false,hist);
        check(hist.used>0 && FinishLab.path.equals("native"));
        for(int width:new int[]{3,7,51,255}){
            byte[] input=new byte[width*4*13];
            rand.nextBytes(input);
            for(int i=3;i<input.length;i+=4)input[i]=(byte)255;
            byte[] base=input.clone();
            FinishLab.control=true;
            ShadowFinish.finish(base,width,13,200,10000000L,null,ShadowFinish.PORTRA_TAG);
            FinishLab.control=false;
            ShadowFinish.finish(input,width,13,200,10000000L,null,ShadowFinish.PORTRA_TAG);
            check(Arrays.equals(input,base) && FinishLab.path.equals("native"));
        }
        check(run(new byte[5],w,h,false,null)==0);
        long now=System.nanoTime();
        FinishLab.saving(now+10000000000L);
        check(FinishLab.busy(now+10500000000L) && !FinishLab.busy(now+11500000000L));
        FinishLab.saving(now+12000000000L);
        check(FinishLab.busy(now+14000000000L) && !FinishLab.busy(now+16000000000L));
    }
    public static void main(String[] args)throws Exception{
        System.loadLibrary("finishlab");
        patterns();
        Path dest=Path.of(args[0]);
        Files.createDirectories(dest);
        for(int i=1;i<args.length;i++){
            Path f=Path.of(args[i]);
            byte[] original=Files.readAllBytes(f),work=original.clone();
            check(work.length==3060*4080*4);
            String name=f.getParent().getFileName()+"-"+f.getFileName();
            long[][] times=new long[2][5];
            for(int j=-2;j<5;j++)for(int k=0;k<2;k++){
                int id=(k+j+2)%2;
                System.arraycopy(original,0,work,0,work.length);
                long t=System.nanoTime();
                int level=run(work,3060,4080,id==0,null);
                long elapsed=System.nanoTime()-t;
                check(level==3 && FinishLab.path.equals(id==0?"original":"native"));
                if(j>=0)times[id][j]=elapsed;
                if(j==4)Files.write(dest.resolve(name+"."+id),work);
            }
            for(long[] row:times)Arrays.sort(row);
            System.out.printf("%s median ms %.2f -> %.2f%n",name,times[0][2]/1e6,times[1][2]/1e6);
        }
    }
}
