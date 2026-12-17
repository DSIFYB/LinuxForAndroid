package dev.linuxpocket;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

final class Rfb {
    interface Screen {
        void resize(int w,int h);
        void pixels(int x,int y,int w,int h,byte[] rgb);
        void frame();
    }
    private final Socket socket=new Socket();
    private DataOutputStream out;
    private DataInputStream in;
    private int width,height;
    private volatile boolean flexible;
    private int monitor;
    private byte[] raw=new byte[0];

    synchronized void geometry(int w,int h)throws IOException{
        if(!flexible||w<1||h<1||w>2048||h>2048)return;
        out.writeShort(251<<8);out.writeShort(w);out.writeShort(h);out.writeShort(256);
        out.writeInt(monitor);out.writeInt(0);out.writeShort(w);out.writeShort(h);out.writeInt(0);
    }
    void close(){try{socket.close();}catch(IOException ignored){}}
    static byte[] response(String password,byte[] challenge)throws Exception{
        byte[] key=password.getBytes(StandardCharsets.US_ASCII);
        if(key.length!=8)throw new IOException("Пароль VNC");
        for(int i=0;i<8;i++)key[i]=(byte)(Integer.reverse(key[i]&255)>>>24);
        Cipher cipher=Cipher.getInstance("DES/ECB/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"DES"));
        return cipher.doFinal(challenge);
    }
    private void dimensions(Screen screen,int w,int h)throws IOException{
        if(w<1||h<1||w>4096||h>4096||w*h>8500000)throw new IOException("Размер экрана");
        width=w;height=h;screen.resize(w,h);
    }
    void run(int port,String password,Screen screen)throws Exception{
        socket.connect(new InetSocketAddress("127.0.0.1",port),2500);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(8000);
        in=new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out=new DataOutputStream(socket.getOutputStream());
        byte[] version=new byte[12];in.readFully(version);
        if(!new String(version,StandardCharsets.US_ASCII).startsWith("RFB 003.00"))throw new IOException("RFB");
        out.writeBytes("RFB 003.008\n");
        boolean auth=false;
        for(int n=in.readUnsignedByte();n>0;n--)if(in.readUnsignedByte()==2)auth=true;
        if(!auth)throw new IOException("VNC Auth недоступен");
        out.writeByte(2);
        byte[] challenge=new byte[16];in.readFully(challenge);
        out.write(response(password,challenge));
        if(in.readInt()!=0)throw new IOException("Ошибка входа VNC");
        out.writeByte(1);
        dimensions(screen,in.readUnsignedShort(),in.readUnsignedShort());
        in.readFully(new byte[16]);skipText();
        // Little-endian RGB565. Request raw rectangles and DesktopSize.
        out.write(new byte[]{0,0,0,0,16,16,0,1,0,31,0,63,0,31,11,5,0,0,0,0});
        out.writeInt(0x02000003);out.writeInt(0);out.writeInt(-223);out.writeInt(-308);
        socket.setSoTimeout(0);
        boolean incremental=false;
        while(true){
            synchronized(this){
                out.writeByte(3);out.writeBoolean(incremental);out.writeInt(0);
                out.writeShort(width);out.writeShort(height);
            }
            int type;
            while((type=in.readUnsignedByte())!=0){
                if(type==2)continue;
                if(type==3){in.readFully(new byte[3]);skipText();continue;}
                throw new IOException("RFB "+type);
            }
            incremental=true;
            in.readByte();
            for(int n=in.readUnsignedShort();n>0;n--){
                int x=in.readUnsignedShort(),y=in.readUnsignedShort(),w=in.readUnsignedShort(),h=in.readUnsignedShort();
                int encoding=in.readInt();
                if(encoding==-308){
                    int monitors=in.readUnsignedByte();in.readFully(new byte[3]);
                    for(int i=0;i<monitors;i++){
                        int id=in.readInt();if(i==0)monitor=id;
                        in.readFully(new byte[12]);
                    }
                    flexible=monitors==1;
                    if((x!=1||y==0)&&(width!=w||height!=h)){dimensions(screen,w,h);incremental=false;}
                    continue;
                }
                if(encoding==-223){dimensions(screen,w,h);incremental=false;continue;}
                if(encoding!=0||x+w>width||y+h>height||w*h==0)throw new IOException("RFB rectangle");
                int bytes=w*h*2;
                if(raw.length<bytes)raw=new byte[bytes];
                in.readFully(raw,0,bytes);screen.pixels(x,y,w,h,raw);
            }
            screen.frame();
        }
    }
    private void skipText()throws IOException{
        int len=in.readInt();
        if(len<0||len>1048576)throw new IOException("RFB text");
        in.readFully(new byte[len]);
    }
    synchronized void pointer(int mask,int x,int y)throws IOException{
        out.writeByte(5);out.writeByte(mask);out.writeShort(x);out.writeShort(y);
    }
    void text(String value,int[] releases)throws IOException{
        RfbKeyboard.send(value,releases,this::keyboardBlock);
    }
    private synchronized void keyboardBlock(byte[] block,int bytes)throws IOException{
        out.write(block,0,bytes);
    }
    synchronized void key(int code,boolean down)throws IOException{
        out.writeByte(4);out.writeBoolean(down);out.writeShort(0);out.writeInt(code);
    }
}
