package app.remote.living;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.net.nsd.*;
import android.security.keystore.*;
import android.util.Base64;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Devices {
    static Runnable search(Context context,BiConsumer<String,String> result) {
        NsdManager nsd=context.getSystemService(NsdManager.class);
        if(nsd==null)return ()->{};
        android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        class Queue {
            boolean stopped,busy;
            final ArrayDeque<NsdServiceInfo> items=new ArrayDeque<>();
            void next(){
                if(stopped||busy||items.isEmpty())return;
                NsdServiceInfo item=items.removeFirst();
                busy=true;
                try{
                    nsd.resolveService(item,new NsdManager.ResolveListener(){
                        public void onResolveFailed(NsdServiceInfo info,int error){done(null);}
                        public void onServiceResolved(NsdServiceInfo info){done(info);}
                        void done(NsdServiceInfo info){
                            main.post(()->{
                                if(stopped)return;
                                if(info!=null&&info.getHost()!=null){
                                    String ip=info.getHost().getHostAddress();
                                    String type=item.getServiceType();
                                    if(local(ip)){
                                        if(type.contains("_androidtvremote2"))result.accept("android:"+ip,item.getServiceName()+" · Android TV");
                                        else if(type.contains("_tvremote")&&info.getPort()==8787)result.accept("bridge:"+ip,"ТВ Пульт · Приёмник");
                                        else if(type.contains("_mediaremotetv"))result.accept("hint:"+ip,"Apple TV");
                                    }
                                }
                                busy=false;next();
                            });
                        }
                    });
                }catch(RuntimeException e){busy=false;main.post(this::next);}
            }
        }
        Queue queue=new Queue();
        ArrayList<NsdManager.DiscoveryListener> listeners=new ArrayList<>();
        for(String type:new String[]{"_androidtvremote2._tcp.","_tvremote._tcp.","_mediaremotetv._tcp."}){
            NsdManager.DiscoveryListener discovery=new NsdManager.DiscoveryListener(){
                public void onDiscoveryStarted(String t){}
                public void onDiscoveryStopped(String t){}
                public void onStartDiscoveryFailed(String t,int e){}
                public void onStopDiscoveryFailed(String t,int e){}
                public void onServiceLost(NsdServiceInfo service){}
                public void onServiceFound(NsdServiceInfo service){
                    main.post(()->{if(!queue.stopped){queue.items.add(service);queue.next();}});
                }
            };
            try{nsd.discoverServices(type,NsdManager.PROTOCOL_DNS_SD,discovery);listeners.add(discovery);}
            catch(RuntimeException ignored){}
        }
        return ()->{
            if(queue.stopped)return;
            queue.stopped=true;
            for(NsdManager.DiscoveryListener l:listeners)try{nsd.stopServiceDiscovery(l);}catch(RuntimeException ignored){}
        };
    }
    static boolean local(String ip) {
        if (ip==null||!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        try {
            InetAddress address = InetAddress.getByName(ip);
            return address.isSiteLocalAddress() && address.getHostAddress().equals(ip);
        } catch (UnknownHostException e) { return false; }
    }

    static void discover(Context context, BiConsumer<String,String> result) {
        WifiManager wifi = context.getSystemService(WifiManager.class);
        if(wifi==null)return;
        WifiManager.MulticastLock lock = wifi.createMulticastLock("tv-discovery");
        new Thread(() -> {
            try (DatagramSocket socket = new DatagramSocket()) {
                lock.acquire();
                socket.setSoTimeout(1000);
                String query = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                        +"MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n";
                byte[] data = query.getBytes(StandardCharsets.US_ASCII);
                socket.send(new DatagramPacket(data,data.length,InetAddress.getByName("239.255.255.250"),1900));
                long deadline = android.os.SystemClock.elapsedRealtime()+5000;
                DatagramPacket packet = new DatagramPacket(new byte[8192],8192);
                while (android.os.SystemClock.elapsedRealtime()<deadline) {
                    packet.setLength(8192);
                    try { socket.receive(packet); }
                    catch (SocketTimeoutException ignored) { continue; }
                    String response = new String(packet.getData(),0,packet.getLength(),StandardCharsets.US_ASCII)
                            .toLowerCase(Locale.ROOT);
                    String ip = packet.getAddress().getHostAddress();
                    if(!local(ip))continue;
                    if(response.contains("webos")||response.contains("lge-com:service:webostv")||response.contains("lg smart tv"))
                        result.accept("lg:"+ip,"LG webOS");
                    else if(response.contains("samsung")&&(response.contains("smarttv")||response.contains("smartview")||response.contains("maintvagent")))
                        result.accept("hint:"+ip,"Samsung TV");
                    else if(response.contains("vidaa"))result.accept("hint:"+ip,"Hisense VIDAA");
                }
            } catch (Exception ignored) {
                // Manual pairing stays available if multicast is blocked.
            } finally {
                if (lock.isHeld()) lock.release();

            }
        },"TV discovery").start();
    }

    private static SecretKey secret() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        String alias = "tv-pairing";
        if (store.containsAlias(alias)) return (SecretKey)store.getKey(alias,null);
        KeyGenerator generator = KeyGenerator.getInstance("AES","AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    static void save(SharedPreferences prefs,String ip,String key) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,secret());
        cipher.updateAAD(ip.getBytes(StandardCharsets.UTF_8));
        String value = Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+"."
                + Base64.encodeToString(cipher.doFinal(key.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        prefs.edit().putString("key:"+ip,value).apply();
    }

    static String read(SharedPreferences prefs,String ip) {
        String value = prefs.getString("key:"+ip,null);
        if (value == null) return null;
        try {
            String[] parts = value.split("\\.");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,Base64.decode(parts[0],0)));
            cipher.updateAAD(ip.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.decode(parts[1],0)),StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }
}
