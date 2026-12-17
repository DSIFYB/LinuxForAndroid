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
    boolean classic;
    static native int selectRam(int limit,int requested,boolean debian);
    int memory;
    boolean debian;
    final Handler timer=new Handler(Looper.getMainLooper());
    final Runnable monitor=new Runnable(){
        public void run(){
            if(hidden||(web==null&&engine==null))return;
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
    void throttle(){if(engine!=null&&!engine.closing)engine.pause(limit()==0);js("suspend("+(limit()==0)+")");}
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
        if(meter!=null)meter.resume();
        if(engine!=null)monitor.run();
        if(web!=null){web.onResume();monitor.run();}
    }
    protected void onPause(){
        if(meter!=null)meter.pause();
        if(engine!=null&&engine.boot!=null)engine.boot.background();
        hidden=true;if(engine!=null&&!engine.closing){commandIfArm();engine.pause(true);}timer.removeCallbacks(monitor);
        if(web!=null){throttle();web.onPause();}
        super.onPause();
    }
    void commandIfArm(){if(engine.mode==Engine.Mode.ARM)command("sync");}
    Meter meter;
    void attachMeter(){
        if(!getPreferences(0).getBoolean("metrics",true))return;
        if(meter==null)meter=new Meter(this);
        root.addView(meter,0,new LinearLayout.LayoutParams(-1,-2));
        if(!hidden)meter.resume();
    }
    void dropMeter(){
        if(meter!=null){meter.dispose();root.removeView(meter);meter=null;}
    }
    void toggleMeter(){
        boolean enable=meter==null;
        getPreferences(0).edit().putBoolean("metrics",enable).apply();
        if(enable)attachMeter();else dropMeter();
    }
    void close(){
        dropMeter();
        timer.removeCallbacks(monitor);
        root.removeAllViews();
        if(web!=null){web.destroy();web=null;}
    }
    protected void onDestroy(){if(engine!=null)engine.stop();close();super.onDestroy();}
    public void onBackPressed(){
        if(engine!=null){
            if(desktop!=null&&dock.getVisibility()==View.GONE){
                dock.setVisibility(View.VISIBLE);command("full");
                if(Build.VERSION.SDK_INT>=30)getWindow().getInsetsController().show(WindowInsets.Type.systemBars());
                return;
            }
            new AlertDialog.Builder(this).setMessage("Завершить сеанс? Сохраните открытые документы.")
                .setPositiveButton("Завершить",(dlg,i)->{if(engine!=null){engine.stop();toast("Завершение…");}})
                .setNegativeButton("Отмена",null).show();return;
        }
        if(web==null){if(output!=null)home();else super.onBackPressed();return;}
        new AlertDialog.Builder(this).setMessage("Закрыть Linux? Изменения после последнего снимка пропадут.")
            .setPositiveButton("Закрыть",(d,n)->home()).setNegativeButton("Отмена",null).show();
    }
    void js(String s){if(web!=null)web.evaluateJavascript("if(typeof suspend==='function'){"+s+"}",null);}
    void button(LinearLayout row,String name,Runnable action){
        Button b=new Button(this);b.setText(name);b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(light?0xff104039:0xffe6f4f4);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(light?0xffd5eae6:0xff203647));
        b.setMinWidth(0);b.setMinimumWidth(0);b.setOnClickListener(v->action.run());row.addView(b);
    }
    void label(LinearLayout box,String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setPadding(0,24,0,24);
        t.setTextColor(light?(size>22?0xff006956:0xff102131):size>22?0xff7ee8cf:0xffe6edf7);box.addView(t);
    }
    void home(){
        close();theme();output=null;console=null;desktop=null;dock=null;
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);
        box.setPadding(dp(20),dp(16),dp(20),dp(20));scroll.addView(box);root.addView(scroll);
        label(box,"Linux Pocket",32);
        label(box,"ARM64   /   1.0   •   "+getFilesDir().getUsableSpace()/1073741824+" ГиБ свободно",15);
        if(lastBoot!=null)button(box,"Копировать запуск Debian",()->copyBoot(lastBoot));
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(1);card.setPadding(dp(16),dp(8),dp(16),dp(14));
        android.graphics.drawable.GradientDrawable surface=new android.graphics.drawable.GradientDrawable();
        surface.setCornerRadius(dp(18));surface.setColor(light?0xffdeeeec:0xff142e3b);
        card.setBackground(surface);box.addView(card);
        label(card,"Debian 12",25);
        label(card,"Firefox ESR  •  Установка программ  •  Диск 4 ГиБ",14);
        RadioGroup layout=new RadioGroup(this);
        classic=getPreferences(0).getBoolean("classic",false);
        for(boolean xfce:new boolean[]{false,true}){
            RadioButton option=new RadioButton(this);
            option.setId(View.generateViewId());
            option.setText(xfce?"XFCE   ·   классический":"JWM   ·   быстрый запуск");
            option.setTextColor(light?0xff102131:0xffeef6ff);
            option.setMinHeight(dp(44));layout.addView(option);
            option.setChecked(xfce==classic);
            option.setOnCheckedChangeListener((v,on)->{
                if(on){classic=xfce;getPreferences(0).edit().putBoolean("classic",xfce).apply();}
            });
        }
        card.addView(layout);
        CheckBox workProfile=new CheckBox(this);
        workProfile.setText("Профиль разработки · до 3 vCPU / 1536 МиБ");
        workProfile.setTextColor(light?0xff102131:0xffeef6ff);
        workProfile.setChecked(getPreferences(0).getBoolean("armWorkProfile",false));
        workProfile.setOnCheckedChangeListener((v,on)->getPreferences(0).edit().putBoolean("armWorkProfile",on).apply());
        card.addView(workProfile);
        label(card,"Применяется при запуске. При нехватке памяти, нагреве или энергосбережении остаётся обычный профиль.",13);
        Button run=new Button(this);
        run.setText("Запустить рабочий стол");run.setAllCaps(false);
        run.setTextColor(0xff072822);run.setTextSize(16);
        run.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff72e2c6));
        run.setOnClickListener(v->launch(Engine.Mode.ARM));card.addView(run);
        CheckBox metrics=new CheckBox(this);
        metrics.setText("Тестовый режим · запуск, CPU и память");
        metrics.setTextColor(light?0xff102131:0xff9bf5dd);
        metrics.setChecked(getPreferences(0).getBoolean("metrics",true));
        metrics.setOnCheckedChangeListener((v,on)->getPreferences(0).edit().putBoolean("metrics",on).apply());
        box.addView(metrics);
        label(box,"Касание счётчика сворачивает его, удержание отключает.",13);
        LinearLayout tools=new LinearLayout(this);box.addView(tools);
        button(tools,"ARM64 Shell",()->launch(Engine.Mode.TOOLS));
        button(tools,"x86-64",()->launch(Engine.Mode.PC));
        button(box,light?"Тёмная тема":"Светлая тема",()->{
            getPreferences(0).edit().putBoolean("light",!light).apply();home();
        });
        label(box,"Облегчённые системы  ·  i386",20);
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
        attachMeter();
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
        button(row,"Ресурсы",this::toggleMeter);
        button(row,"Выход",this::onBackPressed);
        web.loadUrl(ORIGIN+"index.html?ram="+ram+"&os="+(debian?"debian":"tiny")+(fresh?"#new":""));
        monitor.run();
    }
    Engine engine;
    BootTrace lastBoot;
    void copyBoot(BootTrace trace){
        if(trace==null)return;
        getSystemService(ClipboardManager.class).setPrimaryClip(
            ClipData.newPlainText("Linux Pocket · Debian",trace.report()));
        toast("Замеры запуска скопированы");
    }
    private final PasteDraft paste=new PasteDraft();
    private AlertDialog textDialog;
    private EditText textField;

    void openDesktopText(){
        if(textDialog!=null)return;
        EditText field=new EditText(this);
        field.setHint("Введите текст");
        field.setText(paste.text());
        field.setSelection(field.length());
        AlertDialog dialog=new AlertDialog.Builder(this).setView(field)
            .setPositiveButton("Ввести",null).setNeutralButton("Копировать",null)
            .setNegativeButton("Закрыть",null).show();
        textDialog=dialog;textField=field;
        dialog.setOnDismissListener(d->{if(textDialog==dialog){textDialog=null;textField=null;}});
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(field.length()==0)return;
            getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText("Linux Pocket",field.getText().toString()));
            toast("Текст скопирован");
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->sendDesktopText());
        renderPaste();
    }
    private boolean textTarget(Desktop target){
        return target!=null&&desktop==target&&engine!=null&&!engine.closing&&engine.rfb==target.rfb;
    }
    private void sendDesktopText(){
        if(textDialog==null||paste.pending()!=null)return;
        String value=textField.getText().toString();
        if(value.isEmpty()){textDialog.dismiss();return;}
        if(!RfbKeyboard.fits(value)){
            textField.setError("До "+RfbKeyboard.TEXT_LIMIT+" символов за раз. Большой файл перенесите через «Обмен».");
            return;
        }
        Desktop target=desktop;
        if(!textTarget(target)){
            textField.setError("Рабочий стол отключился. Можно скопировать текст перед закрытием.");
            return;
        }
        PasteDraft.Attempt attempt=new PasteDraft.Attempt(target,value);
        Desktop.TextResult result=target.text(value,written->finishPaste(attempt,written&&textTarget(target)));
        if(result==Desktop.TextResult.ACCEPTED){paste.accepted(attempt);renderPaste();}
        else textField.setError(result==Desktop.TextResult.BUSY
            ?"Предыдущий текст ещё отправляется. Попробуйте снова."
            :"Рабочий стол отключился. Можно скопировать текст перед закрытием.");
    }
    private void renderPaste(){
        if(textDialog==null)return;
        boolean sending=paste.pending()!=null;
        textField.setEnabled(!sending);
        Button send=textDialog.getButton(AlertDialog.BUTTON_POSITIVE);
        send.setEnabled(!sending);
        send.setText(sending?"Передача…":"Ввести");
        textField.setError(paste.recoverable()
            ?"Передача прервалась. Часть могла быть введена: проверьте перед повтором или скопируйте текст.":null);
    }
    private void finishPaste(PasteDraft.Attempt attempt,boolean socketWritten){
        if(!paste.finish(attempt,socketWritten)||textDialog==null)return;
        if(socketWritten)textDialog.dismiss();
        else renderPaste();
    }
    Desktop desktop;
    TextView output;
    ScrollView console;
    LinearLayout dock;
    boolean light;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    void theme(){
        light=getPreferences(0).getBoolean("light",false);
        root.setBackgroundColor(light?0xffeef3f6:0xff101b27);
    }
    void launch(Engine.Mode mode){
        long tapped=SystemClock.elapsedRealtime();
        BootTrace trace=mode==Engine.Mode.ARM&&getPreferences(0).getBoolean("metrics",true)
            ?new BootTrace(tapped,classic):null;
        if(trace!=null)lastBoot=trace;
        close();
        engine=new Engine(this,mode,trace);
        console=new ScrollView(this);
        output=new TextView(this);
        output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setTextColor(light?0xff102131:0xffc7f5e5);
        output.setPadding(dp(14),dp(16),dp(14),dp(16));
        output.setTextIsSelectable(true);
        console.addView(output);
        root.addView(console,new LinearLayout.LayoutParams(-1,0,1));
        if(mode!=Engine.Mode.ARM){
            LinearLayout row=new LinearLayout(this);
            EditText field=new EditText(this);
            field.setSingleLine(true);field.setHint("Команда");
            field.setTextColor(light?0xff102131:0xffeeeeee);
            field.setHintTextColor(0xff8296a3);
            row.addView(field,new LinearLayout.LayoutParams(0,-2,1));
            Runnable send=()->{
                String s=field.getText().toString();
                if(engine==null||engine.process==null)return;
                engine.line(s);field.setText("");
                if(mode==Engine.Mode.TOOLS)report(engine,"$ "+s);
            };
            field.setOnEditorActionListener((v,a,e)->{send.run();return true;});
            button(row,"↵",send);
            button(row,"Ресурсы",this::toggleMeter);
            button(row,"Выход",this::onBackPressed);
            root.addView(row);
        }else{
            button(root,"Отменить запуск",this::onBackPressed);
            report(engine,"Debian ARM64  /  "+(classic?"XFCE":"JWM")+"\nПервый запуск может занять несколько минут.");
        }
        attachMeter();engine.start();monitor.run();
    }
    void report(Engine from,String line){
        if(engine!=from||output==null)return;
        if(output.length()>12000)output.setText(output.getText().subSequence(6000,output.length()));
        output.append(line+"\n");
        console.post(()->{if(console!=null)console.fullScroll(View.FOCUS_DOWN);});
    }
    void finished(Engine from){
        if(engine!=from)return;
        finishPaste(paste.pending(),false);
        timer.removeCallbacks(monitor);
        from.files.cancel();dropMeter();engine=null;desktop=null;
        if(from.closing){home();return;}
        root.removeAllViews();
        root.addView(console,new LinearLayout.LayoutParams(-1,0,1));
        if(from.boot!=null)button(root,"Копировать запуск Debian",()->copyBoot(from.boot));
        button(root,"На главную",this::home);
    }
    void command(String name){if(engine!=null)engine.line(name);}
    void show(Desktop d){
        if(engine==null||engine.closing||engine.rfb!=d.rfb)return;
        if(paste.pending()!=null&&paste.pending().desktop!=d)finishPaste(paste.pending(),false);
        desktop=d;
        root.removeAllViews();
        attachMeter();
        root.addView(d,new LinearLayout.LayoutParams(-1,0,1));
        dock=new LinearLayout(this);
        dock.setOrientation(1);
        root.addView(dock);
        LinearLayout row=strip(dock);
        button(row,"☰  Программы",this::apps);
        button(row,"Разработка",this::developmentMenu);
        button(row,"Обмен",this::exchangeMenu);
        button(row,"Текст",this::openDesktopText);
        button(row,"↵",()->d.tap(0xff0d));
        button(row,"Окна",()->command("next"));
        button(row,"Клавиши",()->dock.getChildAt(1).setVisibility(
            dock.getChildAt(1).getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        button(row,"Тачпад",()->{d.pad=!d.pad;toast(d.pad?"Тачпад":"Прямое касание");});
        button(row,"Масштаб 1×",d::reset);
        button(row,"На весь экран",()->{
            command("full");dock.setVisibility(View.GONE);
            if(Build.VERSION.SDK_INT>=30)getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
            toast("Назад — вернуть панель");
        });
        button(row,"Ресурсы",this::toggleMeter);
        button(row,"Копировать замеры",()->{
            if(meter!=null)meter.copyReport();else toast("Сначала включите «Ресурсы»");
        });
        button(row,"Выход",this::onBackPressed);
        LinearLayout keys=strip(dock);
        String[] names={"Ctrl","Alt","Shift","Esc","Tab","⌫","Del","←","↑","↓","→","Home","End"};
        int[] codes={0xffe3,0xffe9,0xffe1,0xff1b,0xff09,0xff08,0xffff,0xff51,0xff52,0xff54,0xff53,0xff50,0xff57};
        for(int i=0;i<names.length;i++){
            int n=i;button(keys,names[n],()->{if(n<3)d.toggle(codes[n]);else d.tap(codes[n]);});
        }
        for(int i=1;i<=12;i++){int code=0xffbd+i;button(keys,"F"+i,()->d.tap(code));}
        dock.getChildAt(1).setVisibility(View.GONE);
        if(light)command("light");
        d.startup(BootTrace.Stage.ATTACHED);
    }
    LinearLayout strip(LinearLayout parent){
        HorizontalScrollView bar=new HorizontalScrollView(this);
        LinearLayout row=new LinearLayout(this);bar.addView(row);parent.addView(bar);
        return row;
    }
    void developmentMenu(){
        if(engine==null||engine.closing)return;
        if(!engine.developerWorkspace){
            new AlertDialog.Builder(this).setTitle("Разработка")
                .setMessage("На этом диске Debian нет нового меню проектов. Старые файлы на месте; используйте терминал и файловый менеджер.")
                .setPositiveButton("Терминал",(d,i)->command("terminal"))
                .setNeutralButton("Файлы",(d,i)->command("files"))
                .setNegativeButton("Закрыть",null).show();
            return;
        }
        String[] labels={"Терминал в Projects","Открыть папку проектов","Лёгкий редактор","VS Code (если установлен)",
            "Новый проект Python","Новый проект C / CMake",
            "Установить Git и Geany","Установить C/C++ и CMake","Проверить скорость инструментов"};
        String[] actions={"dev-terminal","dev-files","dev-editor","dev-code","dev-python","dev-c","dev-git","dev-build","dev-bench"};
        new AlertDialog.Builder(this).setTitle("Разработка · Debian")
            .setItems(labels,(d,i)->{
                if(!actions[i].equals("dev-code")){command(actions[i]);return;}
                if(engine==null||engine.closing)return;
                if(engine.codeLauncher){command("dev-code");return;}
                new AlertDialog.Builder(this).setTitle("VS Code · старый диск Debian")
                    .setMessage("На этом диске нет ярлыка. Если VS Code уже установлен, откройте терминал и введите: code --disable-gpu .")
                    .setPositiveButton("Терминал в Projects",(help,which)->command("dev-terminal"))
                    .setNegativeButton("Закрыть",null).show();
            }).setNegativeButton("Закрыть",null).show();
    }
    void openExchangeHome(){
        if(engine==null||engine.closing)return;
        // Works with previously installed guest images; the file manager opens at home.
        command("files");
        toast("В домашней папке откройте Exchange");
    }
    void importDocument(){
        if(engine==null||engine.closing)return;
        try{
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),61);
        }catch(ActivityNotFoundException e){toast("Не найден системный выбор файлов Android");}
    }
    void exchangeMenu(){
        if(engine==null||engine.closing)return;
        String[] actions={"Импортировать с телефона","Сохранить из Debian на телефон","Открыть файлы Debian"};
        new AlertDialog.Builder(this).setTitle("Обмен файлами")
            .setItems(actions,(d,i)->{
                if(engine==null||engine.closing)return;
                if(i==0)importDocument();
                else if(i==1)engine.files.choose();
                else openExchangeHome();
            }).setNegativeButton("Закрыть",null).show();
    }
    void apps(){
        String[] names={"Firefox ESR","Установить программу","Запустить программу","Проверить интернет","Терминал","Файлы","Текстовый редактор","Браузер · NetSurf","Документы · AbiWord","Таблицы · Gnumeric","Рабочий стол",
            "Окно слева","Окно справа","Закрыть окно","Светлая тема","Тёмная тема","Синхронизировать диск","Из Android в Exchange","Из Exchange в Android"};
        String[] cmd={"firefox","packages","runapp","online","terminal","files","editor","browser","writer","sheet","desktop","left","right","close","light","dark","sync"};
        new AlertDialog.Builder(this).setTitle(classic?"Debian  •  XFCE":"Debian  •  JWM").setItems(names,(dlg,i)->{
            if(engine==null)return;
            if(i==cmd.length){
                importDocument();
                return;
            }
            if(i==cmd.length+1){engine.files.choose();return;}
            if(cmd[i].equals("firefox"))toast("Запускается Firefox. Первый запуск может занять несколько минут.");
            command(cmd[i]);
            if(cmd[i].equals("light")||cmd[i].equals("dark")){getPreferences(0).edit().putBoolean("light",cmd[i].equals("light")).apply();theme();}
        }).show();
    }
    void saveFile(Engine from,String data){
        if(engine!=from||from.closing)return;
        try{
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE,data),62);
        }catch(ActivityNotFoundException e){
            from.files.discard();toast("Не найден системный выбор места сохранения");
        }
    }
    protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(engine==null)return;
        if(result!=RESULT_OK||data==null||data.getData()==null){
            if(request==62)engine.files.discard();
            return;
        }
        if(request==61)engine.files.importFile(data.getData());
        if(request==62)engine.files.write(data.getData());
    }
}
