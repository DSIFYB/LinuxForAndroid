package dev.linuxpocket;

import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.Toast;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.HashSet;

final class Desktop extends View implements Rfb.Screen {
    final Main app;
    final Rfb rfb;
    final ExecutorService input;
    Bitmap image;
    final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    final HashSet<Integer> modifiers=new HashSet<>();
    float zoom=1,left,top,px,py,span,scroll;
    boolean multi,drag,held,shown,pad,three;
    float cursorX,cursorY,firstX;
    private int[] colors=new int[0];
    private final BootTrace boot;
    private final int attempt;
    private boolean paintedPixels,decodedMarked,canvasMarked;
    private final AtomicBoolean typing=new AtomicBoolean();
    enum TextResult { ACCEPTED, BUSY, DISCONNECTED }
    Desktop(Main a,Rfb r,ExecutorService executor,BootTrace trace,int connection){
        super(a);app=a;rfb=r;input=executor;boot=trace;attempt=connection;
    }
    void startup(BootTrace.Stage stage){
        if(boot!=null)boot.mark(stage,SystemClock.elapsedRealtime(),attempt);
    }
    public synchronized void resize(int w,int h){
        image=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);
        paintedPixels=false;
        post(this::reset);
    }
    public synchronized void pixels(int x,int y,int w,int h,byte[] rgb){
        if(colors.length<w*h)colors=new int[w*h];
        if(Pixels.expand(rgb,colors,w*h)){
            image.setPixels(colors,0,w,x,y,w,h);
            if(boot!=null)paintedPixels=true;
        }
    }
    public void frame(){
        if(boot!=null&&!decodedMarked&&paintedPixels){
            decodedMarked=true;startup(BootTrace.Stage.DECODED);
        }
        if(!shown&&colors.length>0){shown=true;app.runOnUiThread(()->app.show(this));}
        postInvalidateOnAnimation();
    }
    float scale(){return zoom*Math.min((float)getWidth()/image.getWidth(),(float)getHeight()/image.getHeight());}
    float clamp(float p,float free){return free>=0?free/2:Math.min(0,Math.max(free,p));}
    void bound(){
        left=clamp(left,getWidth()-image.getWidth()*scale());
        top=clamp(top,getHeight()-image.getHeight()*scale());
        invalidate();
    }
    void reset(){zoom=1;bound();}
    void orientation(){
        if(getHeight()==0||getWidth()==0)return;
        boolean portrait=getHeight()>getWidth();
        send(()->rfb.geometry(portrait?768:1280,portrait?1024:720));
    }
    protected void onSizeChanged(int w,int h,int oldW,int oldH){
        reset();
        if(oldW==0||(w>h)!=(oldW>oldH))orientation();
    }
    protected synchronized void onDraw(Canvas c){
        c.translate(left,top);c.scale(scale(),scale());c.drawBitmap(image,0,0,paint);
        if(boot!=null&&!canvasMarked&&paintedPixels){
            canvasMarked=true;startup(BootTrace.Stage.CANVAS);
        }
    }
    interface Send{void write()throws IOException;}
    void send(Send job){if(input.isShutdown())return;input.execute(()->{try{job.write();}catch(IOException e){rfb.close();}});}
    void toggle(int code){
        boolean down=modifiers.add(code);
        if(!down)modifiers.remove(code);
        send(()->rfb.key(code,down));
        Toast.makeText(app,(code==0xffe3?"Ctrl":code==0xffe9?"Alt":"Shift")+(down?" +":" −"),0).show();
    }
    void tap(int code){
        send(()->{rfb.key(code,true);rfb.key(code,false);});
        for(int mod:modifiers)send(()->rfb.key(mod,false));
        modifiers.clear();
    }
    TextResult text(String s,java.util.function.Consumer<Boolean> completion){
        if(!typing.compareAndSet(false,true))return TextResult.BUSY;
        int[] release=new int[modifiers.size()];
        int next=0;
        for(int code:modifiers)release[next++]=code;
        try{
            input.execute(()->{
                boolean written=false;
                try{rfb.text(s,release);written=true;}
                catch(IOException e){rfb.close();}
                finally{
                    typing.set(false);
                    boolean result=written;
                    app.runOnUiThread(()->completion.accept(result));
                }
            });
        }catch(RejectedExecutionException closed){
            typing.set(false);return TextResult.DISCONNECTED;
        }
        modifiers.clear();
        return TextResult.ACCEPTED;
    }
    void pointer(float a,float b,int mask){
        if(pad){
            int cx=(int)cursorX,cy=(int)cursorY;
            send(()->rfb.pointer(mask,cx,cy));return;
        }
        int x=Math.max(0,Math.min(image.getWidth()-1,(int)((a-left)/scale())));
        int y=Math.max(0,Math.min(image.getHeight()-1,(int)((b-top)/scale())));
        send(()->rfb.pointer(mask,x,y));
    }
    final Runnable right=()->{held=true;pointer(px,py,4);pointer(px,py,0);performHapticFeedback(0);};
    public synchronized boolean onTouchEvent(MotionEvent e){
        float x=e.getX(),y=e.getY();
        switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN:
            three=multi=drag=held=false;firstX=x;px=x;py=y;postDelayed(right,550);break;
        case MotionEvent.ACTION_POINTER_DOWN:
            removeCallbacks(right);multi=true;if(e.getPointerCount()==3)three=true;
            if(drag)pointer(x,y,0);
            span=0;scroll=0;break;
        case MotionEvent.ACTION_MOVE:
            if(three){
                if(Math.abs(x-firstX)>app.dp(75)){
                    app.command(x>firstX?"next":"desktop");firstX=x;
                }
            }else if(multi&&e.getPointerCount()>=2){
                float cx=(x+e.getX(1))/2,cy=(y+e.getY(1))/2;
                float d=(float)Math.hypot(x-e.getX(1),y-e.getY(1));
                if(span>0){
                    float old=zoom;
                    zoom=Math.min(5,Math.max(1,zoom*d/span));
                    left=cx-(px-left)*zoom/old;top=cy-(py-top)*zoom/old;bound();
                    if(zoom==1){
                        scroll+=cy-py;
                        while(Math.abs(scroll)>app.dp(24)){
                            pointer(cx,cy,scroll>0?8:16);pointer(cx,cy,0);
                            scroll-=Math.signum(scroll)*app.dp(24);
                        }
                    }
                }
                px=cx;py=cy;span=d;
            }else if(!multi&&!held&&(drag||Math.hypot(x-px,y-py)>app.dp(8))){
                removeCallbacks(right);
                if(pad){
                    cursorX=Math.min(image.getWidth()-1,Math.max(0,cursorX+(x-px)/scale()));
                    cursorY=Math.min(image.getHeight()-1,Math.max(0,cursorY+(y-py)/scale()));
                    drag=true;px=x;py=y;pointer(x,y,0);break;
                }
                if(!drag)pointer(px,py,1);
                drag=true;pointer(x,y,1);
            }
            break;
        case MotionEvent.ACTION_UP:
            removeCallbacks(right);
            if(!multi&&!held){if(!drag)pointer(x,y,1);pointer(x,y,0);}
            break;
        case MotionEvent.ACTION_CANCEL:
            removeCallbacks(right);pointer(x,y,0);break;
        }
        return true;
    }
    protected void onDetachedFromWindow(){removeCallbacks(right);super.onDetachedFromWindow();}
}
