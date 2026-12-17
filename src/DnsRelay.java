package dev.linuxpocket;

import android.net.DnsResolver;
import java.net.*;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.nio.charset.StandardCharsets;

// When Android provides no usable IPv4 resolver (e.g. Private DNS),
// forward guest lookups through the system resolver on the active network.
final class DnsRelay {
    private final String key=UUID.randomUUID().toString().replace("-","");
    private final byte[] prefix=key.getBytes(StandardCharsets.US_ASCII);
    private final DatagramSocket socket;
    private final Semaphore slots=new Semaphore(32);

    DnsRelay()throws java.io.IOException {
        socket=new DatagramSocket(0,InetAddress.getByName("127.0.0.1"));
    }
    String start(){
        new Thread(this::listen,"pocket-dns").start();
        return " pocket.relay="+socket.getLocalPort()+":"+key;
    }
    void close(){socket.close();}
    private void listen(){
        while(!socket.isClosed()){
            DatagramPacket packet=new DatagramPacket(new byte[4160],4160);
            try{socket.receive(packet);}catch(Exception closed){break;}
            byte[] data=packet.getData();
            if(packet.getLength()<44||!Arrays.equals(prefix,Arrays.copyOf(data,32))||!slots.tryAcquire())continue;
            byte[] question=Arrays.copyOfRange(data,32,packet.getLength());
            try{
                DnsResolver.getInstance().rawQuery(null,question,0,Runnable::run,null,
                    new DnsResolver.Callback<byte[]>(){
                        public void onAnswer(byte[] answer,int code){
                            slots.release();
                            if(answer.length<12||answer.length>4096)return;
                            byte[] reply=Arrays.copyOf(prefix,32+answer.length);
                            System.arraycopy(answer,0,reply,32,answer.length);
                            reply[32]=question[0];reply[33]=question[1];
                            try{socket.send(new DatagramPacket(reply,reply.length,packet.getSocketAddress()));}
                            catch(Exception ignored){}
                        }
                        public void onError(DnsResolver.DnsException e){slots.release();}
                    });
            }catch(RuntimeException e){slots.release();}
        }
    }
}
