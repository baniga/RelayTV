package tv.relay.transit;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/** A short-lived listener for one TV interface and one directly connected IPv4 subnet. */
final class LanSettingsServer implements Closeable {
    interface Handler {
        String apply(String request) throws Exception;
        boolean stillOnLan();
        boolean allowPeer(InetAddress peer);
    }
    private final ServerSocket server;
    private final InetAddress local;
    private final int prefix;
    private final String origin, secret;
    private final byte[] page;
    private final Handler handler;
    private final Set<Socket> clients=Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService pool=Executors.newFixedThreadPool(3);
    private final Semaphore slots=new Semaphore(3);
    volatile boolean closed;

    LanSettingsServer(InetAddress local,int prefix,byte[] page,Handler handler)throws IOException {
        if(!usable(local,prefix))throw new IOException("LAN");
        this.local=local;this.prefix=prefix;this.page=page;this.handler=handler;
        server=new ServerSocket();
        try {server.bind(new InetSocketAddress(local,0),4);}
        catch(IOException e){server.close();throw e;}
        origin="http://"+urlHost(local)+":"+server.getLocalPort();
        byte[] random=new byte[24];new SecureRandom().nextBytes(random);
        StringBuilder hex=new StringBuilder();for(byte b:random)hex.append(String.format(Locale.ROOT,"%02x",b&255));
        secret=hex.toString();
    }
    static boolean usable(InetAddress ip,int bits){
        if(ip instanceof Inet4Address)return ip.isSiteLocalAddress()&&bits>=8&&bits<=32;
        return ip instanceof Inet6Address&&(ip.getAddress()[0]&0xfe)==0xfc&&bits>=7&&bits<=128;
    }
    static boolean sameSubnet(InetAddress a, InetAddress b,int bits){
        if(!usable(a,bits)||!usable(b,bits))return false;
        byte[] x=a.getAddress(),y=b.getAddress();
        if(x.length!=y.length)return false;
        for(int i=0;i<bits;i++)if(((x[i/8]^y[i/8])&(128>>(i%8)))!=0)return false;
        return true;
    }
    // Browsers serialize IPv6 origins with the longest run of zero words compressed.
    static String urlHost(InetAddress ip){
        if(ip instanceof Inet4Address)return ip.getHostAddress();
        byte[] raw=ip.getAddress();int[] words=new int[8];int best=-1,length=1,run=0;
        for(int i=0;i<8;i++){
            words[i]=((raw[2*i]&255)<<8)|(raw[2*i+1]&255);
            run=words[i]==0?run+1:0;
            if(run>length){best=i-run+1;length=run;}
        }
        StringBuilder out=new StringBuilder("[");
        for(int i=0;i<8;i++){
            if(i==best){out.append("::");i+=length-1;continue;}
            if(i>0&&out.charAt(out.length()-1)!=':')out.append(':');
            out.append(Integer.toHexString(words[i]));
        }
        return out.append(']').toString();
    }
    String link(){return origin+"/#"+secret;}
    void start(){
        new Thread(()->{
            try{while(!closed){
                Socket s=server.accept();
                if(!sameSubnet(local,s.getInetAddress(),prefix)||!slots.tryAcquire()){s.close();continue;}
                clients.add(s);
                try{pool.execute(()->{
                    try(Socket client=s){client.setSoTimeout(3500);serve(client);}
                    catch(Exception ignored){}finally{clients.remove(s);slots.release();}
                });}catch(RejectedExecutionException stopped){s.close();clients.remove(s);slots.release();}
            }}catch(IOException ignored){}finally{close();}
        },"RelayTV-phone-settings").start();
    }
    private static String line(InputStream in,int[] budget)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        while(budget[0]-->0){
            int b=in.read();if(b==-1)throw new EOFException();
            if(b==13){if(in.read()!=10)throw new IOException();return out.toString("US-ASCII");}
            if(b<32||b>126)throw new IOException();
            out.write(b);
        }throw new IOException();
    }
    private void serve(Socket s)throws Exception{
        InputStream in=new BufferedInputStream(s.getInputStream());int[] budget={12288};
        String request=line(in,budget);Map<String,String> headers=new HashMap<>();
        for(String h;!(h=line(in,budget)).isEmpty();){
            int sep=h.indexOf(':');if(sep<=0)throw new IOException();
            if(headers.put(h.substring(0,sep).toLowerCase(Locale.ROOT),h.substring(sep+1).trim())!=null)throw new IOException();
        }
        OutputStream out=s.getOutputStream();
        if(closed||!handler.stillOnLan()||!handler.allowPeer(s.getInetAddress())||!origin.equals("http://"+headers.get("host"))){reply(out,403,"text/plain",new byte[0]);return;}
        if(request.equals("GET / HTTP/1.1")){reply(out,200,"text/html",page);return;}
        if(!request.equals("POST /settings HTTP/1.1")){reply(out,404,"text/plain",new byte[0]);return;}
        if(!origin.equals(headers.get("origin"))||!MessageDigest.isEqual(("Bearer "+secret).getBytes(StandardCharsets.US_ASCII),
                (headers.containsKey("authorization")?headers.get("authorization"):"").getBytes(StandardCharsets.US_ASCII))){
            reply(out,403,"text/plain",new byte[0]);return;
        }
        if(headers.containsKey("transfer-encoding")||!"application/json".equalsIgnoreCase(headers.get("content-type"))){
            reply(out,400,"text/plain",new byte[0]);return;
        }
        String length=headers.get("content-length");
        if(length==null||!length.matches("[0-9]{1,6}")){reply(out,400,"text/plain",new byte[0]);return;}
        int n=Integer.parseInt(length);if(n>512*1024){reply(out,413,"text/plain",new byte[0]);return;}
        byte[] body=new byte[n];new DataInputStream(in).readFully(body);
        if(closed||!handler.stillOnLan())return;
        try{String result=handler.apply(new String(body,StandardCharsets.UTF_8));reply(out,200,"application/json",result.getBytes(StandardCharsets.UTF_8));}
        catch(Exception e){reply(out,400,"application/json","{}".getBytes(StandardCharsets.UTF_8));}
    }
    private static void reply(OutputStream out,int status,String type,byte[] body)throws IOException{
        String head="HTTP/1.1 "+status+(status==200?" OK":" Error")+"\r\nConnection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\nContent-Type: "+type+"; charset=utf-8\r\nContent-Length: "+body.length+"\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));out.write(body);out.flush();
    }
    public synchronized void close(){
        if(closed)return;closed=true;try{server.close();}catch(IOException ignored){}
        synchronized(clients){for(Socket s:clients)try{s.close();}catch(IOException ignored){}}
        pool.shutdownNow();
    }
}
