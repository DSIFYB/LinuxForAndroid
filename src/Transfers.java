package dev.linuxpocket;

import android.app.AlertDialog;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.os.SystemClock;
import java.io.*;
import java.util.function.IntConsumer;

final class Transfers {
    final Main app;
    final Engine vm;
    volatile Exchange current;
    volatile boolean cancelled;
    AlertDialog dialog;
    long last;
    File pending;

    Transfers(Main host,Engine engine){app=host;vm=engine;}
    interface Task { Runnable run(Exchange channel,IntConsumer progress)throws Exception; }

    void cancel(){
        cancelled=true;
        discard();
        if(dialog!=null)dialog.dismiss();
        Exchange x=current;
        if(x!=null)new Thread(()->{try{x.close();}catch(IOException ignored){}}).start();
    }
    void progress(int bytes){
        long now=SystemClock.elapsedRealtime();
        if(now-last<300)return;
        last=now;
        app.runOnUiThread(()->{
            if(dialog!=null&&!cancelled)dialog.setMessage("Передано "+((bytes+1023)/1024)+" КиБ");
        });
    }
    void run(String title,Task task){
        if(dialog!=null||vm.closing)return;
        cancelled=false;last=0;
        dialog=new AlertDialog.Builder(app).setTitle(title).setMessage("Подключение к Debian…")
            .setNegativeButton("Отмена",(d,i)->cancel()).setOnCancelListener(d->cancel()).show();
        new Thread(()->{
            Runnable result;
            try(Exchange x=new Exchange()){
                current=x;
                if(cancelled)return;
                x.connect(vm::line);
                result=task.run(x,this::progress);
            }catch(Exception e){
                String reason=e instanceof EOFException?"Файл недоступен или больше 64 МиБ":e.toString();
                result=()->app.toast("Обмен • "+reason);
            }finally{
                current=null;
                app.runOnUiThread(()->{if(dialog!=null)dialog.dismiss();dialog=null;});
            }
            Runnable done=result;
            app.runOnUiThread(()->{
                if(!cancelled&&app.engine==vm&&!vm.closing&&!app.isDestroyed())done.run();
            });
        },"pocket-transfer").start();
    }
    void importFile(Uri source){
        run("Android → Debian",(x,progress)->{
            String name="Android-"+System.currentTimeMillis();
            try(Cursor c=app.getContentResolver().query(source,new String[]{OpenableColumns.DISPLAY_NAME,
                        OpenableColumns.SIZE},null,null,null)){
                if(c!=null&&c.moveToFirst()){
                    int column=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if(column>=0&&!c.isNull(column)&&Exchange.safe(c.getString(column)))name=c.getString(column);
                    int size=c.getColumnIndex(OpenableColumns.SIZE);
                    if(size>=0&&c.getLong(size)>Exchange.LIMIT)throw new IOException("Лимит 64 МиБ");
                }
            }
            try(InputStream input=app.getContentResolver().openInputStream(source)){
                if(input==null)throw new IOException("Файл недоступен");
                String dest=x.put(name,input,progress);
                return ()->new AlertDialog.Builder(app).setTitle("Файл в Debian")
                    .setMessage("Сохранено в ~/Exchange/"+dest+"\n\nЧтобы вернуть изменения на телефон, сохраните документ в Exchange и выберите экспорт.")
                    .setPositiveButton("Файлы Debian",(d,i)->app.openExchangeHome())
                    .setNegativeButton("Готово",null).show();
            }
        });
    }
    void choose(){
        run("Файлы Debian",(x,progress)->{
            String[] files=x.list();
            return ()->{
                if(files.length==0){
                    new AlertDialog.Builder(app).setTitle("Нет файлов для экспорта")
                        .setMessage("Сохраните документ в папке Exchange внутри домашней папки Debian. Затем повторите экспорт.")
                        .setPositiveButton("Файлы Debian",(d,i)->app.openExchangeHome())
                        .setNegativeButton("Закрыть",null).show();
                    return;
                }
                new AlertDialog.Builder(app).setTitle("Из ~/Exchange в Android")
                    .setItems(files,(d,i)->download(files[i])).show();
            };
        });
    }
    void discard(){
        if(pending!=null){pending.delete();pending=null;}
    }
    void download(String name){
        run("Debian → Android",(x,progress)->{
            File cache=File.createTempFile("exchange-",".part",app.getCacheDir());
            try(FileOutputStream file=new FileOutputStream(cache)){
                x.get(name,file,progress);
            }catch(Exception e){cache.delete();throw e;}
            app.runOnUiThread(()->{
                if(cancelled||app.engine!=vm||vm.closing||app.isDestroyed())cache.delete();
                else pending=cache;
            });
            return ()->{if(pending!=null)app.saveFile(vm,name);};
        });
    }
    void write(Uri target){
        File cache=pending;pending=null;
        if(cache==null)return;
        new Thread(()->{
            try{
                try(InputStream input=new FileInputStream(cache);
                    OutputStream output=app.getContentResolver().openOutputStream(target,"wt")){
                    if(output==null)throw new IOException("Запись недоступна");
                    byte[] buf=new byte[Exchange.BLOCK];
                    for(int n;(n=input.read(buf))!=-1;)output.write(buf,0,n);
                }
                app.runOnUiThread(()->app.toast("Файл сохранён"));
            }catch(Exception e){
                app.runOnUiThread(()->app.toast("Ошибка записи: "+e.getMessage()));
            }finally{cache.delete();}
        },"pocket-save").start();
    }
}
