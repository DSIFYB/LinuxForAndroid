package dev.linuxpocket;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.system.Os;
import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;

final class Engine {
    static native int resources(int free,int heat,boolean saving,boolean arm);
    enum Mode { ARM, PC, TOOLS }
    final Mode mode;
    final File work,lib,aliases;
    final Main app;
    final ExecutorService queue=Executors.newSingleThreadExecutor();
    final ExecutorService input=Executors.newSingleThreadExecutor();
    final String password;
    volatile Process process;
    volatile boolean ready;
    volatile String stats="";
    volatile long statsAt;
    final Usage usage=new Usage();
    volatile boolean closing, paused;
    volatile Rfb rfb;
    int port;
    Engine(Main a,Mode m){
        app=a;mode=m;
        work=new File(a.getNoBackupFilesDir(),m.name());
        aliases=new File(work,"loader");
        lib=new File(a.getApplicationInfo().nativeLibraryDir);
        byte[] bytes=new byte[6];new SecureRandom().nextBytes(bytes);
        password=android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP);
    }
    void log(String s){app.runOnUiThread(()->app.report(this,s));}
    void start(){new Thread(()->{
        try{launch();}
        catch(Exception ex){if(!closing)log("Ошибка запуска • "+ex);}
        finally{
            if(process!=null&&process.isAlive())process.destroy();
            if(rfb!=null)rfb.close();
            queue.shutdown();input.shutdown();
            app.runOnUiThread(()->app.finished(this));
        }
    },"pocket-engine").start();}
    void alias(String name,String target)throws Exception{
        File link=new File(aliases,name);
        File dest=new File(lib,target);
        if(!dest.isFile())throw new IOException("Нет библиотеки "+target);
        if(!link.getCanonicalFile().equals(dest.getCanonicalFile())){
            link.delete();
            Os.symlink(dest.getPath(),link.getPath());
        }
    }
    void extract(String asset,String name,boolean disk)throws Exception{
        File out=new File(work,name);
        if(disk&&out.isFile()){
            if(out.length()!=2147483648L)throw new IOException("Повреждён диск Debian");
            return;
        }
        File tmp=new File(work,name+".tmp");
        if(disk&&work.getUsableSpace()<1200L*1024*1024)
            throw new IOException("Для диска нужно минимум 1,2 ГБ");
        try(InputStream raw=app.getAssets().open(asset);
            InputStream in=disk?new GZIPInputStream(raw,65536):raw;
            RandomAccessFile file=new RandomAccessFile(tmp,"rw")){
            file.setLength(0);
            byte[] buf=new byte[65536];
            long total=0,last=0;
            int n;
            while((n=in.read(buf))!=-1){
                if(closing)throw new InterruptedIOException();
                int i=0;
                if(disk)while(i<n&&buf[i]==0)i++;
                if(i==n)file.seek(total+n);else file.write(buf,0,n);
                total+=n;
                if(disk&&total-last>=67108864L){
                    log("Подготовка диска • "+(total*100/2147483648L)+" %");last=total;
                }
            }
            if(disk&&total!=2147483648L)throw new IOException("Неполный образ");
            file.setLength(total);file.getFD().sync();
        }catch(Exception e){tmp.delete();throw e;}
        if(!tmp.renameTo(out))throw new IOException("Не удалось сохранить "+name);
    }
    void launch()throws Exception{
        if(!aliases.mkdirs()&&!aliases.isDirectory())throw new IOException("Недоступен каталог среды");
        try(BufferedReader br=new BufferedReader(new InputStreamReader(app.getAssets().open("aliases.txt")))){
            for(String line;(line=br.readLine())!=null;){
                String[] pair=line.split(" ");alias(pair[0],pair[1]);
            }
        }
        alias("busybox","libtools.so");
        boolean arm=mode==Mode.ARM;
        List<String> args=new ArrayList<>();
        if(mode==Mode.TOOLS){
            Collections.addAll(args,new File(aliases,"busybox").getPath(),"sh","-s");
        }else{
            ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
            app.getSystemService(ActivityManager.class).getMemoryInfo(info);
            PowerManager power=app.getSystemService(PowerManager.class);
            int profile=resources(info.lowMemory?0:(int)(info.availMem>>20),
                power.getCurrentThermalStatus(),power.isPowerSaveMode(),arm);
            if(profile==0)throw new IOException("Мало свободной памяти или перегрев");
            Collections.addAll(args,new File(lib,arm?"libarmvm.so":"libpcvm.so").getPath(),
                "-L",work.getPath(),"-machine",arm?"virt":"pc","-cpu",arm?"cortex-a72":"max",
                "-accel","tcg","-smp",""+(profile&255),"-m",""+(profile>>8),
                "-display","none","-monitor","none","-serial","stdio","-no-reboot","-pidfile","vm.pid");
            if(arm){
                extract("kernel.bin","kernel",false);extract("init.img","initrd",false);
                extract("armdisk.img","debian.raw",true);
                try(ServerSocket s=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=s.getLocalPort();}
                Collections.addAll(args,"-kernel","kernel","-initrd","initrd",
                    "-append","console=ttyAMA0 loglevel=4 pocket.pass="+password+" pocket.size=1024x640",
                    "-drive","if=none,id=root,file=debian.raw,format=raw","-device","virtio-blk-device,drive=root",
                    "-netdev","user,id=lan,hostfwd=tcp:127.0.0.1:"+port+"-:5901",
                    "-device","virtio-net-device,netdev=lan","-device","virtio-rng-device");
            }else{
                for(String f:new String[]{"bios-256k.bin","linuxboot_dma.bin","kvmvapic.bin","pc.bin","pc.img"})extract(f,f,false);
                Collections.addAll(args,"-nodefaults","-kernel","pc.bin","-initrd","pc.img","-append","console=ttyS0 loglevel=3");
            }
        }
        if(closing)return;
        ProcessBuilder pb=new ProcessBuilder(args).directory(work).redirectErrorStream(true);
        Map<String,String> env=pb.environment();
        env.put("LD_LIBRARY_PATH",aliases+":"+lib);
        env.put("HOME",work.getPath());env.put("TMPDIR",work.getPath());
        env.put("PATH",aliases+":/system/bin");
        if(mode!=Mode.TOOLS)new File(work,"vm.pid").delete();
        log("Запуск • "+mode);
        process=pb.start();
        if(closing){process.destroy();return;}
        if(mode==Mode.TOOLS)line("busybox uname -m; busybox pwd");
        try(BufferedReader br=new BufferedReader(new InputStreamReader(process.getInputStream()))){
            String s;
            while((s=br.readLine())!=null){
                if(arm&&s.startsWith("POCKET_STATS ")){
                    String value=usage.guest(s);
                    if(value!=null){stats=value;statsAt=android.os.SystemClock.elapsedRealtime();}
                    continue;
                }
                if(arm&&s.equals("POCKET_DISPLAY"))ready=true;
                if(arm&&exchange(s))continue;
                if(arm&&s.equals("POCKET_DISPLAY"))log("Подготовка рабочего стола XFCE…");
                log(s.replace(password,"********"));
                if(arm&&s.equals("POCKET_LAUNCHED")&&!closing){
                    new Thread(this::connect,"pocket-display").start();
                }
            }
        }
        log("Завершено • "+process.waitFor());
    }
    void connect(){
        for(int i=0;i<8&&!closing;i++){
            Rfb client=new Rfb();rfb=client;
            FutureTask<Desktop> view=new FutureTask<>(()->new Desktop(app,client,input));
            app.runOnUiThread(view);
            try{client.run(port,password,view.get());}
            catch(Exception e){if(!closing)log("Экран • "+e.getMessage());}
            finally{client.close();}
            try{Thread.sleep(1500);}catch(InterruptedException e){return;}
        }
    }
    void line(String s){
        if(queue.isShutdown())return;
        queue.execute(()->{
            try{
                if(process==null||!process.isAlive())return;
                OutputStream stream=process.getOutputStream();
                stream.write((s+"\n").getBytes("UTF-8"));stream.flush();
            }catch(IOException e){log(e.toString());}
        });
    }
    synchronized void pause(boolean value){
        if(process==null||!process.isAlive()||mode==Mode.TOOLS||value==paused)return;
        try(BufferedReader reader=new BufferedReader(new FileReader(new File(work,"vm.pid")))){
            int pid=Integer.parseInt(reader.readLine());
            if(pid>1&&process.isAlive()){
                Os.kill(pid,value?19:18);
                paused=value;
            }
        }catch(Exception ignored){}
    }
    void stop(){
        if(closing)return;
        closing=true;pause(false);
        if(rfb!=null)rfb.close();
        line(mode==Mode.ARM?"stop":mode==Mode.PC?"poweroff -f":"exit");
        new Thread(()->{
            try{
                Process p=process;
                if(p!=null&&!p.waitFor(20,TimeUnit.SECONDS))p.destroy();
            }catch(InterruptedException ignored){}
        }).start();
    }
    private final StringBuilder transfer=new StringBuilder();
    private volatile boolean expecting;
    private void notice(String s){app.runOnUiThread(()->app.toast(s));}
    void importFile(android.net.Uri uri){
        new Thread(()->{
            try(InputStream in=app.getContentResolver().openInputStream(uri)){
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                byte[] buf=new byte[4096];
                for(int n;(n=in.read(buf))!=-1;){
                    if(data.size()+n>262144)throw new IOException("Лимит 256 КиБ");
                    data.write(buf,0,n);
                }
                line("receive\n"+android.util.Base64.encodeToString(data.toByteArray(),0)+"\n.");
            }catch(Exception e){notice("Импорт • "+e.getMessage());}
        }).start();
    }
    void requestExport(){
        expecting=true;line("send");
    }
    boolean exchange(String s){
        if(s.startsWith("POCKET_IMPORTED ")){notice("Сохранено в ~/Exchange/"+s.substring(16));return true;}
        if(!expecting)return false;
        if(s.equals("POCKET_MISSING")){
            expecting=false;notice("Нужен файл ~/Exchange/export.bin до 256 КиБ");return true;
        }
        if(s.equals("POCKET_BEGIN")){transfer.setLength(0);return true;}
        if(s.startsWith("POCKET_DATA ")){
            transfer.append(s.substring(12));
            if(transfer.length()>350000){expecting=false;notice("Слишком большой файл");}
            return true;
        }
        if(s.equals("POCKET_END")){
            expecting=false;
            try{
                byte[] data=android.util.Base64.decode(transfer.toString(),0);
                app.runOnUiThread(()->app.saveFile(this,data));
            }catch(IllegalArgumentException ex){notice("Ошибка передачи");}
            return true;
        }
        return false;
    }
}
