package dev.linuxpocket;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.*;

final class Exchange implements Closeable {
    static final int LIMIT=64*1024*1024, BLOCK=65536;
    private final ServerSocket server;
    private volatile Socket peer;
    private DataInputStream in;
    private DataOutputStream out;

    Exchange() throws IOException {
        server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));
    }
    void connect(Consumer<String> command)throws IOException {
        byte[] key=new byte[16];
        new SecureRandom().nextBytes(key);
        StringBuilder token=new StringBuilder();
        for(byte b:key)token.append(Integer.toHexString((b&255)|256).substring(1));
        server.setSoTimeout(60000);
        command.accept("transfer "+server.getLocalPort()+" "+token);
        peer=server.accept();
        peer.setSoTimeout(5000);
        in=new DataInputStream(peer.getInputStream());
        out=new DataOutputStream(peer.getOutputStream());
        byte[] answer=new byte[key.length];
        in.readFully(answer);
        if(!MessageDigest.isEqual(key,answer))throw new IOException("Ошибка проверки соединения");
        peer.setSoTimeout(60000);
    }
    public void close()throws IOException {
        try{server.close();}finally{if(peer!=null)peer.close();}
    }
    static boolean safe(String name){
        return !name.isEmpty()&&!name.startsWith(".")&&!name.contains("/")&&!name.contains("\\")
            &&!name.matches("(?s).*\\p{C}.*")&&name.getBytes(StandardCharsets.UTF_8).length<=255;
    }
    private void name(String value)throws IOException {
        if(!safe(value))throw new IOException("Недопустимое имя файла");
        byte[] b=value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(b.length);out.write(b);
    }
    private String readName(int size)throws IOException {
        if(size<1||size>255)throw new IOException("Размер имени");
        byte[] raw=new byte[size];in.readFully(raw);
        String value=new String(raw,StandardCharsets.UTF_8);
        if(!safe(value))throw new IOException("Имя файла");
        return value;
    }
    String[] list()throws IOException {
        out.writeByte('L');
        ArrayList<String> files=new ArrayList<>();
        for(int size;(size=in.readInt())!=0;){
            if(files.size()>=512)throw new IOException("Слишком много файлов");
            files.add(readName(size));
        }
        Collections.sort(files);
        return files.toArray(new String[0]);
    }
    String put(String filename,InputStream source,IntConsumer progress)throws Exception {
        out.writeByte('I');name(filename);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[BLOCK];
        int total=0;
        for(int n;(n=source.read(buf))!=-1;){
            if(n==0)continue;
            if((total+=n)>LIMIT)throw new IOException("Лимит 64 МиБ");
            sha.update(buf,0,n);
            out.writeInt(n);out.write(buf,0,n);
            progress.accept(total);
        }
        out.writeInt(0);out.write(sha.digest());
        return readName(in.readInt());
    }
    void get(String filename,OutputStream sink,IntConsumer progress)throws Exception {
        out.writeByte('E');name(filename);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[BLOCK];
        int total=0;
        for(int n;(n=in.readInt())!=0;){
            if(n<0||n>BLOCK||(total+=n)>LIMIT)throw new IOException("Лимит 64 МиБ");
            in.readFully(buf,0,n);sha.update(buf,0,n);
            sink.write(buf,0,n);progress.accept(total);
        }
        byte[] expected=new byte[32];in.readFully(expected);
        if(!MessageDigest.isEqual(sha.digest(),expected))throw new IOException("Контрольная сумма");
    }
}
