package dev.linuxpocket;
import java.io.*;
import java.util.*;

public final class ExchangeTest {
    static Exchange link()throws Exception{
        Exchange x=new Exchange();
        x.connect(System.out::println);
        return x;
    }
    public static void main(String[] args)throws Exception{
        byte[] data=new byte[1048583];
        new Random(8).nextBytes(data);
        System.arraycopy("Hello\n".getBytes("UTF-8"),0,data,0,6);
        String path="Android-test.bin", copy="Android-test (1).bin";
        try(Exchange x=link()){
            if(!x.put(path,new ByteArrayInputStream(data),n->{}).equals(path))throw new AssertionError();
        }
        try(Exchange x=link()){
            if(!x.put(path,new ByteArrayInputStream(new byte[0]),n->{}).equals(copy))throw new AssertionError();
        }
        try(Exchange x=link()){
            if(!Arrays.asList(x.list()).containsAll(Arrays.asList(path,copy)))throw new AssertionError();
        }
        try(Exchange x=link()){
            ByteArrayOutputStream result=new ByteArrayOutputStream();
            x.get(path,result,n->{});
            if(!Arrays.equals(data,result.toByteArray()))throw new AssertionError();
        }
        // Long, multibyte names use the actual Android wire client against Debian.
        StringBuilder stem=new StringBuilder();
        for(int i=0;i<125;i++)stem.append("я");
        String longName=stem+"a.odt", other;
        try(Exchange x=link()){
            if(!longName.equals(x.put(longName,new ByteArrayInputStream(new byte[]{1}),n->{})))throw new AssertionError();
        }
        try(Exchange x=link()){
            other=x.put(longName,new ByteArrayInputStream(new byte[]{2}),n->{});
            if(!other.endsWith(" (1).odt")||!Exchange.safe(other))throw new AssertionError(other);
        }
        for(String filename:new String[]{longName,other}){
            try(Exchange x=link()){
                ByteArrayOutputStream result=new ByteArrayOutputStream();
                x.get(filename,result,n->{});
                if(!Arrays.equals(result.toByteArray(),new byte[]{(byte)(filename.equals(longName)?1:2)}))throw new AssertionError();
            }
        }
        if(Exchange.safe("../bad")||Exchange.safe("/etc/passwd")||!Exchange.safe("Тест 1.ods"))throw new AssertionError();
    }
}
