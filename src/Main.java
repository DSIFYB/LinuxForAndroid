package dev.linuxpocket;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import org.json.JSONObject;

public final class Main extends Activity {
    static { System.loadLibrary("policy"); }
    static native int budget(int free,int heat,boolean saving,boolean hidden);
    static final String ORIGIN="https://appassets.androidplatform.net/";
    PowerManager power;
    LinearLayout root;
    WebView web;
    boolean hidden=true;
    static native int selectRam(int limit,int requested,boolean debian);
    int memory;
    boolean debian;
    final Handler timer=new Handler(Looper.getMainLooper());
    final Runnable monitor=new Runnable(){
        public void run(){
            if(web==null||hidden)return;
            throttle();
            timer.postDelayed(this,5000);
        }
    };
    int limit(){
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(info);
        return budget(info.lowMemory?0:(int)(info.availMem>>20),
            power.getCurrentThermalStatus(),power.isPowerSaveMode(),hidden);
    }
    void throttle(){js("suspend("+(limit()==0)+")");}
    protected void onCreate(Bundle b){
        super.onCreate(b);
        power=getSystemService(PowerManager.class);
        root=new LinearLayout(this);
        root.setOrientation(1);
        root.setBackgroundColor(0xff101b27);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        setContentView(root);home();
    }
    protected void onResume(){
        super.onResume();hidden=false;
        if(web!=null){web.onResume();monitor.run();}
    }
    protected void onPause(){
        hidden=true;timer.removeCallbacks(monitor);
        if(web!=null){throttle();web.onPause();}
        super.onPause();
    }
    void close(){
        timer.removeCallbacks(monitor);
        root.removeAllViews();
        if(web!=null){web.destroy();web=null;}
    }
    protected void onDestroy(){close();super.onDestroy();}
    public void onBackPressed(){
        if(web==null){super.onBackPressed();return;}
        new AlertDialog.Builder(this).setMessage("Закрыть Linux? Изменения после последнего снимка пропадут.")
            .setPositiveButton("Закрыть",(d,n)->home()).setNegativeButton("Отмена",null).show();
    }
    void js(String s){if(web!=null)web.evaluateJavascript("if(typeof suspend==='function'){"+s+"}",null);}
    void button(LinearLayout row,String name,Runnable action){
        Button b=new Button(this);b.setText(name);b.setAllCaps(false);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setOnClickListener(v->action.run());row.addView(b);
    }
    void label(LinearLayout box,String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setPadding(0,24,0,24);
        t.setTextColor(size>22?0xff7ee8cf:0xffe6edf7);box.addView(t);
    }
    void home(){
        close();
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);
        box.setPadding(48,48,48,48);scroll.addView(box);root.addView(scroll);
        label(box,"Linux Pocket",32);
        debian=getPreferences(0).getBoolean("debian",true);
        RadioGroup systems=new RadioGroup(this);
        for(boolean d:new boolean[]{true,false}){
            RadioButton b=new RadioButton(this);
            b.setText(d?"Debian 12  ·  Bash, Python, nano":"Tiny Core 12  ·  Рабочий стол");
            systems.addView(b);b.setChecked(d==debian);
            b.setOnClickListener(v->{
                getPreferences(0).edit().putBoolean("debian",d).apply();
                home();
            });
        }
        box.addView(systems);
        if(debian)label(box,"Офлайн • i386 • 192–256 МиБ. Дождитесь bash-5.2# и нажмите «Пример» для запуска Python.",16);
        label(box,"Память гостевой системы",15);
        RadioGroup group=new RadioGroup(this);
        memory=getPreferences(0).getInt(debian?"debianRam":"ram",0);
        for(int n:new int[]{0,128,192,256}){
            RadioButton b=new RadioButton(this);b.setText(n==0?"Авто":n+" МиБ");
            if(debian&&n==128)continue;group.addView(b);b.setChecked(n==memory);b.setOnClickListener(v->memory=n);
        }
        box.addView(group);
        button(box,"Запустить или продолжить",()->start(false));
        button(box,"Загрузить с нуля",()->start(true));
        if(!debian)label(box,"Проведите пальцем, чтобы переместить курсор. Коснитесь экрана для клика. Удерживайте и ведите для перетаскивания. Два пальца меняют масштаб и прокручивают экран.",16);
        label(box,"Перед выходом нажмите «Снимок». Он заменяет предыдущее сохранение. Для восстановления нужен тот же объём памяти.",16);
    }
    void start(boolean fresh){
        int max=limit();
        if(max==0){Toast.makeText(this,"Перегрев или мало памяти. Повторите позже.",1).show();return;}
        int ram=selectRam(max,memory,debian);
        if(ram==0){Toast.makeText(this,"Текущий лимит "+max+" МиБ",1).show();return;}
        getPreferences(0).edit().putInt(debian?"debianRam":"ram",ram).apply();
        root.removeAllViews();
        web=new WebView(this);
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setBackgroundColor(Color.BLACK);
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
            public void onPageFinished(WebView w,String url){if(web==w)throttle();}
            public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                String url=r.getUrl().toString();
                String file=r.getUrl().getLastPathSegment();
                if(url.startsWith(ORIGIN)&&file!=null&&file.matches("index[.]html|vm[.]js|libv86[.]js|v86[.]wasm|vgabios[.]bin|seabios[.]bin|tiny[.]iso|debian[.](bin|img)")){
                    String mime=file.endsWith(".js")?"application/javascript":file.endsWith(".wasm")?"application/wasm":
                        file.endsWith(".html")?"text/html":"application/octet-stream";
                    try{return new WebResourceResponse(mime,null,getAssets().open(file));}
                    catch(IOException ignored){}
                }
                return new WebResourceResponse("text/plain","utf-8",null);
            }
        });
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        HorizontalScrollView bar=new HorizontalScrollView(this);
        LinearLayout row=new LinearLayout(this);bar.addView(row);root.addView(bar);
        button(row,"Текст",()->{
            EditText field=new EditText(this);
            new AlertDialog.Builder(this).setTitle("Ввод • US ASCII").setView(field)
            .setPositiveButton("Ввести",(d,n)->js("type("+JSONObject.quote(field.getText().toString())+")")).show();
        });
        button(row,"Enter",()->js("key(28)"));
        if(debian)button(row,"Пример",()->js("type('python3 hello.py').then(()=>key(28))"));
        else button(row,"ПКМ",()->js("click(true)"));
        button(row,"Снимок",()->js("save()"));
        button(row,"Пауза / Пуск",()->js("pause()"));
        button(row,"Esc",()->js("key(1)"));
        button(row,"Tab",()->js("key(15)"));
        button(row,"⌫",()->js("key(14)"));
        button(row,"Ctrl+C",()->js("vm.keyboard_send_scancodes([29,46,174,157])"));
        if(debian){
            button(row,"Ctrl+O",()->js("vm.keyboard_send_scancodes([29,24,152,157])"));
            button(row,"Ctrl+X",()->js("vm.keyboard_send_scancodes([29,45,173,157])"));
            String[] arrows={"←","↑","↓","→"};
            int[] scans={75,72,80,77};
            for(int i=0;i<4;i++){
                int code=scans[i];
                button(row,arrows[i],()->js("vm.keyboard_send_scancodes([224,"+code+",224,"+(code+128)+"])"));
            }
        }
        button(row,"Выход",this::onBackPressed);
        web.loadUrl(ORIGIN+"index.html?ram="+ram+"&os="+(debian?"debian":"tiny")+(fresh?"#new":""));
        monitor.run();
    }
}
