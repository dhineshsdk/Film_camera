package com.s24film.camera;
import studio.FinishLab;

public class PreviewReplay {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        PreviewBudget b=new PreviewBudget();
        FinishLab.control=true;
        b.update(1,0,34,0,true,12000);
        check(b.burst==3 && b.stride==2);
        FinishLab.control=false;
        b.update(2,0,34,0,true,12000);
        check(b.burst==1 && b.stride==2);
        b.update(3,0,34,0,false,0);
        check(b.burst==3 && b.stride==1);
        b.update(4,0,34,1,true,12000);
        check(b.burst==4 && b.stride==1);
        b.update(5,1,38,0,true,0);
        check(b.burst==1 && b.depthNs>=260000000L && b.scopeMs>=500);
        b.update(6,3,44,1,true,5000);
        check(b.burst==1 && b.stride==2 && b.scopeMs>=750 && b.depthNs>=450000000L);
        check(b.update(7,0,33,0,true,0)==3);
        check(b.update(15008,0,33,0,true,0)==2);
        System.out.println("Preview load, wake, Apex, heat and cooldown passed");
    }
}
