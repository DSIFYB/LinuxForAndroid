package dev.linuxpocket;
import java.io.*;
import java.nio.file.*;

public final class DiskTest {
    public static void main(String[] args)throws Exception{
        Path original=Paths.get(args[0]), restored=Files.createTempFile(original.getParent(),"restore",".raw");
        try{
            try(RandomAccessFile out=new RandomAccessFile(restored.toFile(),"rw");
                InputStream asset=new FileInputStream(args[1])){
                SparseDisk.restore(asset,out,n->{});
            }
            if(Files.mismatch(original,restored)!=-1)throw new AssertionError("Disk mismatch");
        }finally{Files.deleteIfExists(restored);}
    }
}
