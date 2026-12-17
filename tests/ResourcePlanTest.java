package dev.linuxpocket;

public final class ResourcePlanTest {
    static void check(int want,int got){if(want!=got)throw new AssertionError(want+" != "+got);}
    static int plan(int free,int threshold,int heat,boolean saving,boolean arm,boolean work,int host){
        return ResourcePlan.profile(ResourcePlan.decide(free,threshold,heat,saving,arm,work,host));
    }
    public static void main(String[] args){
        check(1024*256+3,plan(2200,384,0,false,true,true,8));
        check(1024*256+2,plan(2200,384,0,false,true,false,8));
        check(1536*256+3,plan(3584,384,0,false,true,true,8));
        check(768*256+1,plan(3584,384,0,true,true,true,8));
        check(0,plan(1059,384,0,false,true,true,8));
        check(384*256+2,plan(2200,384,0,false,false,true,8));
        check(1,ResourcePlan.decide(2200,384,1,false,true,true,8)>>>24);
        check(2,ResourcePlan.decide(2200,384,0,true,true,true,8)>>>24);
        check(3,ResourcePlan.decide(2200,384,0,false,true,true,4)>>>24);
        check(4,ResourcePlan.decide(2200,1200,0,false,true,true,8)>>>24);
        System.out.println("JNI automatic/work resource profiles OK");
    }
}
