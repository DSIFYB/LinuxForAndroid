package dev.linuxpocket;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.system.Os;
import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;


final class Engine {
    enum Mode { ARM, PC, TOOLS }
    final Mode mode;
    final File work,lib,aliases;
    final Main app;
    final Transfers files;
    final BootTrace boot;
    final ExecutorService queue=Executors.newSingleThreadExecutor();
    final ExecutorService input=Executors.newSingleThreadExecutor();
    final String password;
    volatile Process process;
    volatile boolean ready,developerWorkspace,codeLauncher;
    volatile String stats="";
    volatile long statsAt;
    final Usage usage=new Usage();
    volatile boolean closing, paused;
    volatile Rfb rfb;
    int port;
    Engine(Main a,Mode m,BootTrace trace){
        app=a;mode=m;boot=trace;files=new Transfers(a,this);
        work=new File(a.getNoBackupFilesDir(),m.name());
        aliases=new File(work,"loader");
        lib=new File(a.getApplicationInfo().nativeLibraryDir);
        byte[] bytes=new byte[6];new SecureRandom().nextBytes(bytes);
        password=android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP);
    }
    void startup(BootTrace.Stage stage){
        if(boot!=null)boot.mark(stage,SystemClock.elapsedRealtime(),0);
    }
    void log(String s){app.runOnUiThread(()->app.report(this,s));}
    void start(){new Thread(()->{
        String outcome="Сеанс завершён";
        try{if(launch()!=0)outcome="QEMU завершился с ошибкой";}
        catch(Exception ex){outcome="Ошибка запуска или сеанса";if(!closing)log("Ошибка запуска • "+ex);}
        finally{
            if(boot!=null)boot.finish(closing?"Остановлено":outcome,SystemClock.elapsedRealtime());
            if(process!=null&&process.isAlive())process.destroy();
            if(rfb!=null)rfb.close();
            if(relay!=null)relay.close();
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
            if(out.length()!=SparseDisk.SIZE)throw new IOException("Повреждён диск Debian");
            return;
        }
        File tmp=new File(work,name+".tmp");
        if(disk&&work.getUsableSpace()<1650L*1024*1024)
            throw new IOException("Для диска нужно минимум 1,7 ГБ");
        if(!disk&&out.isFile()&&out.length()>0)return;
        try(InputStream raw=app.getAssets().open(asset);
            RandomAccessFile file=new RandomAccessFile(tmp,"rw")){
            if(disk){
                SparseDisk.restore(raw,file,mib->{
                    if(closing)throw new CancellationException();
                    log("Подготовка Debian  ·  "+mib+" МиБ");
                });
            }else{
                file.setLength(0);
                byte[] buf=new byte[65536];
                for(int n;(n=raw.read(buf))!=-1;){
                    if(closing)throw new InterruptedIOException();
                    file.write(buf,0,n);
                }
            }
            file.getFD().sync();
        }catch(Exception e){tmp.delete();throw e;}
        if(!tmp.renameTo(out))throw new IOException("Не удалось сохранить "+name);
    }
    DnsRelay relay;
    String networkArgs()throws IOException{
        try{
            android.net.ConnectivityManager cm=app.getSystemService(android.net.ConnectivityManager.class);
            android.net.LinkProperties links=cm.getLinkProperties(cm.getActiveNetwork());
            if(links!=null&&!links.isPrivateDnsActive()){
                for(InetAddress addr:links.getDnsServers()){
                    if(addr instanceof Inet4Address&&!addr.isLoopbackAddress())
                        return " pocket.dns="+addr.getHostAddress();
                }
            }
        }catch(SecurityException ignored){}
        relay=new DnsRelay();
        return relay.start();
    }
    int chooseResources(boolean arm,boolean atSpawn)throws IOException{
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        app.getSystemService(ActivityManager.class).getMemoryInfo(info);
        PowerManager power=app.getSystemService(PowerManager.class);
        int thermal=power.getCurrentThermalStatus();
        boolean saving=power.isPowerSaveMode();
        boolean requested=arm&&app.getPreferences(0).getBoolean("armWorkProfile",false);
        int free=info.lowMemory?0:(int)Math.min(Integer.MAX_VALUE,info.availMem>>20);
        int threshold=(int)Math.min(Integer.MAX_VALUE,info.threshold>>20);
        int decision=ResourcePlan.decide(free,threshold,thermal,saving,arm,requested,
                Runtime.getRuntime().availableProcessors());
        int profile=ResourcePlan.profile(decision);
        if(boot!=null&&(atSpawn||profile==0))boot.profile(profile,thermal,saving);
        if(profile==0)throw new IOException(thermal>=3?"Слишком высокий нагрев для запуска":
                info.lowMemory?"Android сообщил о нехватке памяти":"Мало свободной памяти для запуска");
        if(atSpawn&&arm){
            String why=ResourcePlan.fallback(decision);
            String label=requested?(why.isEmpty()?"разработка":"авто: "+why):"авто";
            log("Debian · "+label+" · "+(profile&255)+" vCPU · "+(profile>>8)+" МиБ");
        }
        return profile;
    }
    int launch()throws Exception{
        if(boot!=null){
            boot.storage(new File(work,"debian.raw").isFile());
            startup(BootTrace.Stage.PREPARE);
        }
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
            // Reject an unsafe launch before unpacking a large first-run disk.
            // Sample again at the actual QEMU launch (unpacking may take minutes).
            chooseResources(arm,false);
            Collections.addAll(args,new File(lib,arm?"libarmvm.so":"libpcvm.so").getPath(),
                "-L",work.getPath(),"-machine",arm?"virt":"pc","-cpu",arm?"cortex-a72":"max",
                "-accel","tcg",
                "-display","none","-monitor","none","-serial","stdio","-no-reboot","-pidfile","vm.pid");
            if(arm){
                extract("kernel.bin","kernel",false);extract("init.img","initrd",false);
                extract("armdisk.img","debian.raw",true);
                startup(BootTrace.Stage.PREPARED);
                try(ServerSocket s=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=s.getLocalPort();}
                Collections.addAll(args,"-kernel","kernel","-initrd","initrd",
                    "-append","console=ttyAMA0 loglevel=4 pocket.pass="+password+" pocket.size=1024x640"+networkArgs()+(app.classic?" pocket.desktop=xfce":""),
                    "-drive","if=none,id=root,file=debian.raw,format=raw","-device","virtio-blk-device,drive=root",
                    "-netdev","user,id=lan,hostfwd=tcp:127.0.0.1:"+port+"-:5901",
                    "-device","virtio-net-device,netdev=lan","-device","virtio-rng-device");
            }else{
                for(String f:new String[]{"bios-256k.bin","linuxboot_dma.bin","kvmvapic.bin","pc.bin","pc.img"})extract(f,f,false);
                Collections.addAll(args,"-nodefaults","-kernel","pc.bin","-initrd","pc.img","-append","console=ttyS0 loglevel=3");
            }
        }
        if(closing)return 0;
        if(mode!=Mode.TOOLS){
            int profile=chooseResources(arm,true);
            Collections.addAll(args,"-smp",""+(profile&255),"-m",""+(profile>>8));
        }
        ProcessBuilder pb=new ProcessBuilder(args).directory(work).redirectErrorStream(true);
        Map<String,String> env=pb.environment();
        env.put("LD_LIBRARY_PATH",aliases+":"+lib);
        env.put("HOME",work.getPath());env.put("TMPDIR",work.getPath());
        env.put("PATH",aliases+":/system/bin");
        if(mode!=Mode.TOOLS)new File(work,"vm.pid").delete();
        log("Запуск • "+mode);
        process=pb.start();
        startup(BootTrace.Stage.QEMU);
        if(closing){process.destroy();return 0;}
        if(mode==Mode.TOOLS)line("busybox uname -m; busybox pwd");
        try(BufferedReader br=new BufferedReader(new InputStreamReader(process.getInputStream()))){
            String s;
            while((s=br.readLine())!=null){
                if(arm&&s.startsWith("POCKET_STATS ")){
                    String value=usage.guest(s);
                    if(value!=null){stats=value;statsAt=android.os.SystemClock.elapsedRealtime();}
                    continue;
                }
                if(arm&&s.equals("POCKET_DEV_AVAILABLE"))developerWorkspace=true;
                if(arm&&s.equals("POCKET_CODE_LAUNCHER"))codeLauncher=true;
                if(arm&&s.equals("POCKET_DISPLAY")){
                    startup(BootTrace.Stage.VNC);
                    ready=true;log("Подготовка рабочего стола…");
                }
                if(arm&&s.equals("POCKET_WORKSPACE"))startup(BootTrace.Stage.WINDOW);
                log(s.replace(password,"********"));
                if(arm&&s.equals("POCKET_LAUNCHED")&&!closing){
                    startup(BootTrace.Stage.GUEST);
                    new Thread(this::connect,"pocket-display").start();
                }
            }
        }
        int result=process.waitFor();
        log("Завершено • "+result);
        return result;
    }
    void connect(){
        for(int i=0;i<8&&!closing;i++){
            Rfb client=new Rfb();rfb=client;
            int attempt=boot==null?0:boot.attempt();
            FutureTask<Desktop> view=new FutureTask<>(()->new Desktop(app,client,input,boot,attempt));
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
        closing=true;files.cancel();pause(false);
        if(rfb!=null)rfb.close();
        line(mode==Mode.ARM?"stop":mode==Mode.PC?"poweroff -f":"exit");
        new Thread(()->{
            try{
                Process p=process;
                if(p!=null&&!p.waitFor(20,TimeUnit.SECONDS))p.destroy();
            }catch(InterruptedException ignored){}
        }).start();
    }
}
