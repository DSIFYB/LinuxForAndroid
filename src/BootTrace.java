package dev.linuxpocket;

// Session-local startup milestones. Callers supply Android's monotonic clock;
// no worker, sampling loop, file I/O or networking belongs to this recorder.
final class BootTrace {
    enum Stage {
        PREPARE("Подготовка файлов"), PREPARED("Файлы готовы"), QEMU("QEMU запущен"),
        VNC("VNC-сервер Debian"), WINDOW("В Debian появилось активное окно"),
        GUEST("Debian разрешил подключение Android"),
        DECODED("Первый кадр декодирован"), ATTACHED("Экран подключён"),
        CANVAS("Первый кадр передан Canvas");
        final String label;
        Stage(String label){this.label=label;}
    }
    private final long start;
    private final String desktop;
    private final long[] elapsed=new long[Stage.values().length];
    private final int[] attempts=new int[elapsed.length];
    private int ram,cpu,heat,connectionCount;
    private boolean profileKnown,saving,storageKnown,existing,background;
    private String ending;
    private long endedAt;

    BootTrace(long time,boolean classic){
        start=time;desktop=classic?"XFCE":"JWM";
        java.util.Arrays.fill(elapsed,-1);
    }
    synchronized void storage(boolean prior){storageKnown=true;existing=prior;}
    synchronized void profile(int chosen,int thermal,boolean powerSaving){
        profileKnown=true;cpu=chosen&255;ram=chosen>>8;heat=thermal;saving=powerSaving;
    }
    synchronized void background(){if(elapsed[Stage.CANVAS.ordinal()]<0&&ending==null)background=true;}
    synchronized int attempt(){return ending==null?++connectionCount:0;}
    synchronized void mark(Stage stage,long now,int connection){
        int i=stage.ordinal();
        if(ending!=null||elapsed[i]>=0)return;
        elapsed[i]=Math.max(0,now-start);attempts[i]=connection;
    }
    synchronized void finish(String reason,long now){
        if(ending!=null)return;
        ending=reason;endedAt=Math.max(0,now-start);
    }
    synchronized String report(){
        StringBuilder out=new StringBuilder("Запуск Debian ARM64 · ").append(desktop)
            .append(" · ").append(!storageKnown?"состояние диска неизвестно":existing?"существующий диск":"первое развёртывание");
        if(profileKnown)out.append("\nПрофиль QEMU: ").append(cpu).append(" CPU · ").append(ram)
            .append(" МиБ · Android thermal=").append(heat).append(" · энергосбережение: ").append(saving?"да":"нет");
        if(background)out.append("\nПриложение уходило в фон до первого кадра.");
        out.append("\nОт нажатия «Запустить рабочий стол», мс");
        for(Stage stage:Stage.values()){
            int i=stage.ordinal();
            if(elapsed[i]<0)continue;
            out.append('\n').append(stage.label).append(": +").append(elapsed[i]);
            if(attempts[i]>0)out.append(" (попытка VNC ").append(attempts[i]).append(')');
        }
        out.append("\nВсего попыток VNC: ").append(connectionCount);
        if(ending!=null)out.append('\n').append(ending).append(": +").append(endedAt);
        return out.toString();
    }
}
