package dev.linuxpocket;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class RfbKeyboardTest {
    static final class Counting extends ByteArrayOutputStream {
        int calls;
        public synchronized void write(int value){calls++;super.write(value);}
        public synchronized void write(byte[] buffer,int offset,int length){
            calls++;super.write(buffer,offset,length);
        }
    }

    // Encoding used by the released RFB desktop for every individual key event.
    private static void legacyKey(DataOutputStream out,int code,boolean down)throws IOException{
        out.writeByte(4);out.writeBoolean(down);out.writeShort(0);out.writeInt(code);
    }
    private static Counting legacy(String input,int[] held)throws IOException{
        Counting record=new Counting();
        DataOutputStream out=new DataOutputStream(record);
        for(int i=0;i<input.length();){
            int cp=input.codePointAt(i);
            int code=cp==10?0xff0d:cp==9?0xff09:cp<256?cp:0x1000000|cp;
            legacyKey(out,code,true);legacyKey(out,code,false);
            if(i==0)for(int modifier:held)legacyKey(out,modifier,false);
            i+=Character.charCount(cp);
        }
        return record;
    }
    private static Counting batch(String input,int[] held)throws IOException{
        Counting record=new Counting();
        RfbKeyboard.send(input,held,(bytes,size)->{
            if(size<=0||size%8!=0||size>4096)throw new AssertionError(size);
            record.write(bytes,0,size);
        });
        Counting reference=legacy(input,held);
        if(!Arrays.equals(reference.toByteArray(),record.toByteArray()))throw new AssertionError("Wrong keys/order");
        return record;
    }
    private static final class Done extends RuntimeException {}
    private static void loopback(String input,int[] held)throws Exception{
        byte[] expected=legacy(input,held).toByteArray();
        // A minimal test fixture handles only the expected local RFB messages.
        try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
            listener.setSoTimeout(5000);
            FutureTask<Void> fixture=new FutureTask<>(()->{
                try(Socket peer=listener.accept()){
                    peer.setSoTimeout(5000);
                    DataInputStream in=new DataInputStream(peer.getInputStream());
                    DataOutputStream out=new DataOutputStream(peer.getOutputStream());
                    out.writeBytes("RFB 003.008\n");
                    byte[] hello=new byte[12];in.readFully(hello);
                    if(!Arrays.equals(hello,"RFB 003.008\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII)))
                        throw new AssertionError("Unexpected client version");
                    out.writeByte(1);out.writeByte(2);
                    if(in.readUnsignedByte()!=2)throw new AssertionError("Missing test auth");
                    byte[] challenge=new byte[16];out.write(challenge);
                    byte[] response=new byte[16];in.readFully(response);
                    if(!Arrays.equals(response,Rfb.response("12345678",challenge)))throw new AssertionError("Wrong test auth");
                    out.writeInt(0);
                    if(in.readUnsignedByte()!=1)throw new AssertionError("Missing client init");
                    out.writeShort(1);out.writeShort(1);out.write(new byte[16]);out.writeInt(0);
                    byte[] setup=new byte[46];in.readFully(setup); // Formats, encodings, framebuffer request.
                    out.write(new byte[]{0,0,0,1,0,0,0,0,0,1,0,1,0,0,0,0,0,0});
                    byte[] actual=new byte[expected.length];in.readFully(actual);
                    if(!Arrays.equals(actual,expected))throw new AssertionError("Loopback paste differed");
                    byte[] pointer=new byte[6];in.readFully(pointer);
                    if(!Arrays.equals(pointer,new byte[]{5,0,0,0,0,0}))throw new AssertionError("Pointer order");
                    byte[] enter=new byte[16];in.readFully(enter);
                    if(!Arrays.equals(enter,legacy("\n",new int[0]).toByteArray()))throw new AssertionError("Enter order");
                }
                return null;
            });
            Thread server=new Thread(fixture,"rfb-paste-test");
            server.setDaemon(true);server.start();
            Rfb rfb=new Rfb();
            try{
                rfb.run(listener.getLocalPort(),"12345678",new Rfb.Screen(){
                    public void resize(int w,int h){}
                    public void pixels(int x,int y,int w,int h,byte[] rgb){}
                    public void frame(){
                        try{rfb.text(input,held);rfb.pointer(0,0,0);rfb.key(0xff0d,true);rfb.key(0xff0d,false);}
                        catch(IOException error){throw new AssertionError(error);}
                        throw new Done();
                    }
                });
            }catch(Done done){}finally{rfb.close();}
            fixture.get(5,TimeUnit.SECONDS);
        }
    }

    private static void recoverPaste(){
        PasteDraft draft=new PasteDraft();
        Object oldDesktop=new Object(),newDesktop=new Object();
        PasteDraft.Attempt initial=new PasteDraft.Attempt(oldDesktop,"тест 你好📱");
        draft.accepted(initial);
        if(draft.pending()!=initial||draft.recoverable())throw new AssertionError("Pending draft");
        if(!draft.finish(initial,false)||!draft.recoverable()||!draft.text().equals(initial.text))
            throw new AssertionError("Lost interrupted text");
        if(draft.finish(initial,true)||!draft.recoverable())throw new AssertionError("Late completion cleared draft");
        PasteDraft.Attempt manual=new PasteDraft.Attempt(newDesktop,draft.text());
        draft.accepted(manual);
        if(draft.finish(initial,true)||draft.pending()!=manual)throw new AssertionError("Stale callback");
        if(!draft.finish(manual,true)||!draft.text().isEmpty()||draft.recoverable())
            throw new AssertionError("Keep only interrupted text");
    }

    public static void main(String[] args)throws Exception{
        int[] mods={0xffe3,0xffe9,0xffe1};
        if(batch("",mods).calls!=0)throw new AssertionError("Empty paste");
        batch("ASCII\tПривет\n你好📱",mods);
        String longInput="Привет\t你📱 ".repeat(100);
        int old=legacy(longInput,mods).calls,now=batch(longInput,mods).calls;
        if(now>=old/100||now!=4)throw new AssertionError(old+" → "+now);
        String max="📱".repeat(RfbKeyboard.TEXT_LIMIT),large=max+"x";
        if(!RfbKeyboard.fits(max)||RfbKeyboard.fits(large))throw new AssertionError("Supplementary limit");
        if(!RfbKeyboard.fits("a".repeat(4096))||RfbKeyboard.fits("a".repeat(4097)))
            throw new AssertionError("Ordinary limit");
        batch(max,mods);
        loopback(longInput,mods);
        recoverPaste();
        try{
            RfbKeyboard.send(large,mods,(bytes,size)->{throw new AssertionError("Partial oversized paste");});
            throw new AssertionError("Accepted too large");
        }catch(IOException expected){}
        System.out.println("RFB paste wire identical: "+old+" → "+now+" writes for "+longInput.codePointCount(0,longInput.length())+" characters");
    }
}
