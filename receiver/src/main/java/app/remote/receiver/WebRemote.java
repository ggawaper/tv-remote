package app.remote.receiver;

import android.content.res.AssetManager;
import android.net.nsd.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.SecureRandom;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

final class WebRemote extends Thread {
    interface Handler { JSONObject call(JSONObject request) throws Exception; }
    static volatile String pin;
    static volatile String status="Проверьте службу в специальных возможностях.";
    static String newPin() {
        return String.format(Locale.ROOT,"%08d",new SecureRandom().nextInt(100000000));
    }
    static String localHost() {
        try {
            for (NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a:Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress())
                        return a.getHostAddress();
        } catch (SocketException ignored) {}
        return "127.0.0.1";
    }
    static String address() {
        String ip=localHost();
        return ip.equals("127.0.0.1")?"Проверьте сеть":"http://"+ip+":8787/";
    }

    private final AssetManager assets;
    private final String secret;
    private final Handler handler;
    private final ExecutorService pool=new ThreadPoolExecutor(0,8,10,TimeUnit.SECONDS,new SynchronousQueue<>());
    private volatile ServerSocket server;
    private volatile boolean stopped;
    private long nextTry;
    private final NsdManager nsd;
    private final NsdManager.RegistrationListener listener=new NsdManager.RegistrationListener(){
        public void onServiceRegistered(NsdServiceInfo info){}
        public void onServiceUnregistered(NsdServiceInfo info){}
        public void onRegistrationFailed(NsdServiceInfo info,int error){}
        public void onUnregistrationFailed(NsdServiceInfo info,int error){}
    };
    WebRemote(android.content.Context context,String secret,Handler handler) {
        this.assets=context.getAssets();
        nsd=context.getSystemService(NsdManager.class);
        this.secret=secret;
        this.handler=handler;
    }
    void close() {
        stopped=true;
        status="Проверьте службу в специальных возможностях.";
        pool.shutdownNow();
        try { if(server!=null) server.close(); } catch(IOException ignored) {}
    }
    public void run() {
        try(ServerSocket s=new ServerSocket()) {
            server=s;
            if(stopped) return;
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(8787));
            status="Пульт доступен.";
            try{
                NsdServiceInfo info=new NsdServiceInfo();
                info.setServiceType("_tvremote._tcp.");
                info.setServiceName("TV Remote "+android.os.Build.MODEL);
                info.setPort(8787);
                nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener);
            }catch(RuntimeException ignored){}
            while(!stopped) {
                Socket client=s.accept();
                try { pool.execute(()->serve(client)); }
                catch(RejectedExecutionException e) { client.close(); }
            }
        } catch(IOException e) {
            if(!stopped) status="Не удалось открыть порт 8787.";
        }finally{
            try{nsd.unregisterService(listener);}catch(RuntimeException ignored){}
        }
    }

    private synchronized boolean pair(String code) {
        long now=android.os.SystemClock.elapsedRealtime();
        if(now<nextTry || pin==null) return false;
        nextTry=now+1500;
        return code.equals(pin);
    }

    private void serve(Socket client) {
        try(Socket c=client) {
            if(!c.getInetAddress().isSiteLocalAddress() || !(c.getLocalAddress() instanceof Inet4Address)) return;
            c.setSoTimeout(3500);
            InputStream in=new BufferedInputStream(c.getInputStream());
            StringBuilder head=new StringBuilder();
            while(head.length()<8192) {
                int b=in.read();
                if(b<0) return;
                head.append((char)b);
                if(b==10 && head.length()>=4 && head.substring(head.length()-4).equals("\r\n\r\n")) break;
            }
            if(head.length()>=8192) return;
            String[] lines=head.toString().split("\r\n");
            String[] start=lines[0].split(" ");
            Map<String,String> headers=new HashMap<>();
            for(int i=1;i<lines.length;i++) {
                int j=lines[i].indexOf(':');
                if(j<1) return;
                headers.put(lines[i].substring(0,j).toLowerCase(Locale.ROOT),lines[i].substring(j+1).trim());
            }
            String host=c.getLocalAddress().getHostAddress()+":8787";
            if(!host.equals(headers.get("host")) || stopped) return;
            String path=start[1];
            if(start[0].equals("POST") && path.equals("/api")) {
                if(!("http://"+host).equals(headers.get("origin")) ||
                    !"application/json".equals(headers.get("content-type"))) return;
                int length=Integer.parseInt(headers.get("content-length"));
                if(length<1 || length>32768) return;
                byte[] bytes=new byte[length];
                new DataInputStream(in).readFully(bytes);
                JSONObject request=new JSONObject(new String(bytes,UTF_8));
                JSONObject reply;
                if("pair".equals(request.optString("op")) && pair(request.optString("pin")))
                    reply=new JSONObject().put("ok",true).put("token",secret);
                else if(secret.equals(headers.get("x-remote-token"))) reply=handler.call(request);
                else reply=new JSONObject().put("auth",true).put("error","Проверьте код на экране ТВ");
                send(c,"application/json",reply.toString().getBytes(UTF_8));
                return;
            }
            if(!start[0].equals("GET")) return;
            if(path.equals("/")) path="/index.html";
            String type=switch(path) {
                case "/index.html" -> "text/html; charset=utf-8";
                case "/style.css" -> "text/css";
                case "/app.js","/sw.js" -> "text/javascript";
                case "/manifest.webmanifest" -> "application/manifest+json";
                case "/192.png","/512.png","/180.png" -> "image/png";
                default -> null;
            };
            if(type==null) return;
            try(InputStream asset=assets.open(path.substring(1))) {
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                byte[] buf=new byte[4096];
                for(int n;(n=asset.read(buf))!=-1;) data.write(buf,0,n);
                send(c,type,data.toByteArray());
            }
        } catch(Exception ignored) { /* Drop malformed or abandoned requests. */ }
    }
    private void send(Socket c,String type,byte[] body) throws IOException {
        OutputStream out=c.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: "+type+"\r\nCache-Control: no-store\r\n"+
            "X-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'self'; frame-ancestors 'none'\r\n"+
            "Connection: close\r\nContent-Length: "+body.length+"\r\n\r\n").getBytes(UTF_8));
        out.write(body);
        out.flush();
    }
}
