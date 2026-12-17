package dev.linuxpocket;

import java.util.*;

final class Usage {
    static String percent(long part,long total){
        return total<=0 || part<0 ? "…" : Math.round(100.0*part/total)+"%";
    }
    static final class Host {
        long last, ticks, peak;
        String sample(String stat,long now,long hz,long page){
            String[] f=stat.substring(stat.lastIndexOf(')')+2).split(" ");
            long cpu=Long.parseLong(f[11])+Long.parseLong(f[12]);
            long mb=Long.parseLong(f[21])*page/1048576;
            peak=Math.max(peak,mb);
            String load=last==0?"…":percent((cpu-ticks)*1000,(now-last)*hz);
            last=now; ticks=cpu;
            return load+"  ·  "+mb+" МиБ  ·  пик "+peak;
        }
    }

    long total,idle,peak;
    Map<String,Long> previous=new HashMap<>();
    String guest(String line){
        try {
            if(line.length()>18000)return null;
            String[] f=line.split(" ");
            long mem=Long.parseLong(f[1]),free=Long.parseLong(f[2]);
            long time=Long.parseLong(f[3]),rest=Long.parseLong(f[4]),dt=time-total;
            if(mem<=0||free<0||free>mem||time<rest||rest<0)return null;
            Map<String,Long> next=new HashMap<>();
            String biggest="—",hottest="—";
            long max=0,busy=0;
            for(int i=5;i<f.length;i++){
                String[] p=f[i].split(",");
                if(p.length!=5||!p[2].matches("[a-zA-Z0-9._-]{1,32}"))continue;
                String key=p[0]+":"+p[1];
                long ticks=Long.parseLong(p[3]),rss=Long.parseLong(p[4]);
                Long old=previous.get(key);
                next.put(key,ticks);
                if(rss>max){max=rss;biggest=p[2]+"  "+rss/1024+" МиБ";}
                if(old!=null && ticks-old>busy){
                    busy=ticks-old;hottest=p[2]+"  "+percent(busy,dt);
                }
            }
            if(next.isEmpty())return null;
            String cpu=total==0?"…":percent(dt-(rest-idle),dt);
            total=time;idle=rest;previous=next;peak=Math.max(peak,(mem-free)/1024);
            return "Debian CPU "+cpu+"  ·  "+(mem-free)/1024+"/"+mem/1024+" МиБ  ·  пик "+peak+
                "\nCPU ↑ "+hottest+"    RAM ↑ "+biggest;
        }catch(RuntimeException malformed){return null;}
    }
}
