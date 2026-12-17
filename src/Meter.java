package dev.linuxpocket;

import android.app.ActivityManager;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.widget.TextView;
import java.io.*;
import java.util.concurrent.*;

final class Meter extends TextView {
    final Main app;
    final Engine vm;
    final Usage.Host ui=new Usage.Host(), qemu=new Usage.Host();
    final long start=SystemClock.elapsedRealtime();
    final long hz=Os.sysconf(OsConstants._SC_CLK_TCK),page=Os.sysconf(OsConstants._SC_PAGESIZE);
    final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    ScheduledFuture<?> job;
    final java.util.ArrayDeque<String> history=new java.util.ArrayDeque<>();
    boolean compact;
    int epoch;
    long requested=-5000;
    String shortText="Замер ресурсов…",fullText=shortText;
    Meter(Main a){
        super(a);app=a;vm=a.engine;
        setBackgroundColor(0xff102b34);setTextColor(0xff9bf5dd);setTextSize(12);
        setPadding(a.dp(12),a.dp(5),a.dp(10),a.dp(5));
        setText(fullText);
        setOnClickListener(v->{compact=!compact;setText(compact?shortText:fullText);});
        setOnLongClickListener(v->{app.toggleMeter();return true;});
    }
    void copyReport(){
        BootTrace startup=vm==null?null:vm.boot;
        if(history.isEmpty()&&startup==null){app.toast("Дождитесь первого замера");return;}
        String report="Linux Pocket Desktop 0.11 · CPU / RSS, МиБ · пик с начала замеров\n"+
            (startup==null?"":startup.report()+"\n\n")+String.join("\n\n",history);
        app.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
            android.content.ClipData.newPlainText("Linux Pocket",report));
        app.toast(startup!=null&&history.isEmpty()?"Замеры запуска скопированы":"Скопировано замеров: "+history.size());
    }
    void resume(){
        if(job!=null||worker.isShutdown())return;
        int id=++epoch;
        worker.execute(()->{ui.last=0;qemu.last=0;});
        job=worker.scheduleWithFixedDelay(()->sample(id),0,2,TimeUnit.SECONDS);
    }
    void pause(){
        epoch++;
        if(job!=null)job.cancel(false);
        job=null;
    }
    void dispose(){pause();worker.shutdownNow();}
    static String read(File f)throws IOException{
        try(BufferedReader r=new BufferedReader(new FileReader(f))){return r.readLine();}
    }
    String process(Usage.Host h,String pid,long now){
        try{return h.sample(read(new File("/proc/"+pid+"/stat")),now,hz,page);}
        catch(Exception unavailable){return "нет данных";}
    }
    void sample(int id){
        long now=SystemClock.elapsedRealtime();
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        app.getSystemService(ActivityManager.class).getMemoryInfo(info);
        int level=app.power.getCurrentThermalStatus();
        String[] heat={"норма","лёгкий","средний","сильный","критический","аварийный","отключение"};
        String system="Доступно "+(info.availMem>>20)+" МиБ  ·  Нагрев "+
            (level>=0&&level<heat.length?heat[level]:"—")+(info.lowMemory?"  ⚠ ОЗУ":"");
        String host="Интерфейс CPU "+process(ui,"self",now);
        boolean machine=vm!=null&&vm.mode!=Engine.Mode.TOOLS;
        String child="QEMU  ·  подготовка…";
        if(machine&&vm.process!=null&&vm.process.isAlive()){
            try{
                int pid=Integer.parseInt(read(new File(vm.work,"vm.pid")));
                if(pid>1)child="QEMU CPU "+process(qemu,""+pid,now);
            }catch(Exception ignored){}
        }
        String summary=(now-start)/1000+" с  ·  "+(machine?child:host);
        String detail=summary+"\n"+system+(machine?"\n"+host:"");
        app.runOnUiThread(()->{
            if(epoch!=id||app.hidden||app.meter!=this)return;
            String guest="";
            if(vm!=null&&vm.mode==Engine.Mode.ARM){
                if(vm.paused)guest="Debian  ·  пауза";
                else if(!vm.ready)guest="Debian  ·  загрузка…";
                else{
                    if(!vm.closing&&now-requested>=5000&&(vm.statsAt>=requested||now-requested>=20000)){
                        requested=now;
                        try{vm.line("stats");}catch(RejectedExecutionException ignored){}
                    }
                    guest=vm.statsAt>0&&now-vm.statsAt<15000?vm.stats:"Debian  ·  ожидание данных…";
                }
            }
            shortText=summary;
            fullText=detail+(guest.isEmpty()?"":"\n"+guest);
            if(history.size()==30)history.removeFirst();
            history.addLast(fullText);
            setText(compact?shortText:fullText);
        });
    }
}
