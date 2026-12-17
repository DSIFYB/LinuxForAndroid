package dev.linuxpocket;

public class UsageTest {
    static void expect(String line,String value){
        if(line==null||!line.contains(value))throw new AssertionError(line+" lacks "+value);
    }
    public static void main(String[] args)throws Exception{
        Usage.Host h=new Usage.Host();
        String stat="19 (a ) b) R 1 2 3 4 5 6 7 8 9 10 100 50 0 0 0 0 0 0 0 0 1024";
        expect(h.sample(stat,1000,100,4096),"4 МиБ");
        expect(h.sample(stat.replace("100 50","400 50"),3000,100,4096),"150%");
        Usage u=new Usage();
        String first=u.guest("POCKET_STATS 307200 102400 1000 500 1,3,abiword,5,8192 2,7,xfwm4,1,3072");
        expect(first,"200/300");expect(first,"abiword  8");
        String next=u.guest("POCKET_STATS 307200 204800 1200 650 1,4,python,180,1024 2,7,xfwm4,21,3072");
        expect(next,"25%");expect(next,"xfwm4  10%");expect(next,"пик 200");
        if(u.guest("POCKET_STATS x")!=null)throw new AssertionError();
        if(args.length>0){
            java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(System.in));
            Usage live=new Usage();
            expect(live.guest(reader.readLine()),"RAM ↑");
            String parsed=live.guest(reader.readLine());
            expect(parsed,"%");
            expect(parsed,"RAM ↑");System.out.println(parsed);
        }
    }
}
