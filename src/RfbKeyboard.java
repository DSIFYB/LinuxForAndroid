package dev.linuxpocket;

import java.io.IOException;

final class RfbKeyboard {
    static final int TEXT_LIMIT=4096;
    private static final int BLOCK=4096;
    private RfbKeyboard(){}
    interface Sink { void send(byte[] block,int size)throws IOException; }

    static boolean fits(String text){
        return text.length()<=2*TEXT_LIMIT&&text.codePointCount(0,text.length())<=TEXT_LIMIT;
    }

    private static int keyEvent(byte[] buffer,int offset,int code,boolean down){
        buffer[offset++]=4;
        buffer[offset++]=(byte)(down?1:0);
        buffer[offset++]=0;
        buffer[offset++]=0;
        buffer[offset++]=(byte)(code>>>24);
        buffer[offset++]=(byte)(code>>>16);
        buffer[offset++]=(byte)(code>>>8);
        buffer[offset++]=(byte)code;
        return offset;
    }

    // Same sequence as the ordinary keys: press, release, then clear any modifiers
    // held by the on-screen controls after the first character.
    static void send(String text,int[] releases,Sink sink)throws IOException{
        if(text.isEmpty())return;
        if(!fits(text)||releases.length>3)throw new IOException("Слишком много данных для ввода");
        byte[] block=new byte[BLOCK];
        int offset=0;
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i);
            int code=cp==10?0xff0d:cp==9?0xff09:cp<256?cp:0x1000000|cp;
            if(offset+16>block.length){sink.send(block,offset);offset=0;}
            offset=keyEvent(block,offset,code,true);
            offset=keyEvent(block,offset,code,false);
            if(i==0)for(int modifier:releases)offset=keyEvent(block,offset,modifier,false);
            i+=Character.charCount(cp);
        }
        if(offset>0)sink.send(block,offset);
    }
}
