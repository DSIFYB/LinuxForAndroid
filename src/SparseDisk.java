package dev.linuxpocket;

import java.io.*;
import java.util.function.IntConsumer;
import java.util.zip.GZIPInputStream;

final class SparseDisk {
    static final long SIZE=4L<<30;
    static void restore(InputStream raw,RandomAccessFile file,IntConsumer progress)throws IOException {
        byte[] block=new byte[65536];
        try(DataInputStream data=new DataInputStream(new GZIPInputStream(raw,65536))){
            if(data.readInt()!=0x4c504431)throw new IOException("Формат образа");
            file.setLength(0);
            int previous=-1, written=0;
            for(int index;(index=data.readInt())!=-1;){
                if(index<=previous||index>=65536)throw new IOException("Неверный блок диска");
                data.readFully(block);
                if(index!=previous+1)file.seek((long)index*block.length);
                file.write(block);
                previous=index;
                if(++written%512==0)progress.accept(written/16);
            }
            if(previous<0||data.read()!=-1)throw new IOException("Повреждён образ");
            file.setLength(SIZE);
        }
    }
}
