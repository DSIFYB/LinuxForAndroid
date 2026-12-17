package dev.linuxpocket;

public final class BootTraceTest {
    private static void has(String text,String expected){
        if(!text.contains(expected))throw new AssertionError("Missing: "+expected+"\n"+text);
    }
    private static void missing(String text,String unexpected){
        if(text.contains(unexpected))throw new AssertionError("Unexpected: "+unexpected+"\n"+text);
    }
    public static void main(String[] args){
        BootTrace boot=new BootTrace(5000,false);
        boot.storage(false);boot.profile((1024<<8)|3,2,true);
        boot.mark(BootTrace.Stage.PREPARE,5003,0);
        boot.mark(BootTrace.Stage.PREPARED,5509,0);
        boot.mark(BootTrace.Stage.QEMU,5514,0);
        boot.background();
        boot.mark(BootTrace.Stage.VNC,6200,0);
        boot.mark(BootTrace.Stage.WINDOW,6400,0);
        boot.mark(BootTrace.Stage.GUEST,6401,0);
        int failedCanvas=boot.attempt();
        boot.mark(BootTrace.Stage.DECODED,6450,failedCanvas);
        missing(boot.report(),"Первый кадр передан Canvas");
        int shown=boot.attempt();
        boot.mark(BootTrace.Stage.DECODED,7500,shown);
        boot.mark(BootTrace.Stage.ATTACHED,7501,shown);
        boot.mark(BootTrace.Stage.CANVAS,7502,shown);
        boot.finish("Остановлено",8000);
        if(boot.attempt()!=0)throw new AssertionError("Logged an attempt after stop");
        boot.mark(BootTrace.Stage.CANVAS,8100,0);
        boot.finish("Ошибка",9000);
        String report=boot.report();
        has(report,"JWM · первое развёртывание");
        has(report,"3 CPU · 1024 МиБ · Android thermal=2 · энергосбережение: да");
        has(report,"Подготовка файлов: +3");
        has(report,"Файлы готовы: +509");
        has(report,"QEMU запущен: +514");
        has(report,"окно: +1400");
        has(report,"фон до первого кадра");
        has(report,"Первый кадр декодирован: +1450 (попытка VNC 1)");
        has(report,"Экран подключён: +2501 (попытка VNC 2)");
        has(report,"Первый кадр передан Canvas: +2502 (попытка VNC 2)");
        has(report,"Всего попыток VNC: 2");
        has(report,"Остановлено: +3000");
        missing(report,"Ошибка");

        BootTrace incomplete=new BootTrace(5000,true);
        incomplete.storage(true);
        incomplete.finish("Ошибка запуска или сеанса",5020);
        incomplete.background();
        report=incomplete.report();
        has(report,"XFCE · существующий диск");
        has(report,"Ошибка запуска или сеанса: +20");
        missing(report,"Первый кадр");
        missing(report,"фон");
        System.out.println("BootTrace: successful, reconnect, incomplete and frozen after finish");
    }
}
