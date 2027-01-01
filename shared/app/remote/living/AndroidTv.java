package app.remote.living;

import android.os.Handler;
import android.os.Looper;
import android.security.keystore.*;
import android.view.KeyEvent;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;
import static app.remote.living.TvProtocol.*;

public final class AndroidTv {
    public interface Events {
        String version();
        void requestCode();
        void remember(String fingerprint);
        void connected();
        void observed(String id,String label);
        void volume(int value,boolean muted);
        void keyboardFocus(int field);
        void disconnected(String message);
        void status(String message);
    }

    private static final String ALIAS = "android-tv-remote-tls";
    private final Events events;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final String host;
    private final BlockingQueue<String> codes = new ArrayBlockingQueue<>(1);
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private volatile SSLSocket socket;
    private volatile boolean closed, ready;
    private volatile int features, ime, field;
    private String pin;

    public AndroidTv(String host,String pin,Events events) {
        this.host = host;
        this.pin = pin;
        this.events = events;
    }
    public boolean ready() { return ready; }
    public void submit(String code) { codes.offer(code); }
    private void post(Runnable action) { main.post(() -> { if (!closed) action.run(); }); }
    public void close() {
        closed = true;
        ready = false;
        codes.offer("");
        writer.shutdownNow();
        SSLSocket old = socket;
        if (old!=null) new Thread(() -> {
            try { old.close(); } catch (IOException ignored) {}
        },"TV close").start();
    }

    private static synchronized KeyStore identity() throws GeneralSecurityException,IOException {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (!keys.containsAlias(ALIAS)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048)
                    .setCertificateSubject(new X500Principal("CN=TV Remote"))
                    .setCertificateNotAfter(new Date(System.currentTimeMillis()+315360000000L))
                    // Conscrypt supplies the encoded TLS signature block to Android Keystore.
                    .setDigests(KeyProperties.DIGEST_NONE,"SHA-256","SHA-384","SHA-512")
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .build());
            generator.generateKeyPair();
        }
        return keys;
    }

    private static String fingerprint(PublicKey key) throws CertificateException {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(key.getEncoded()));
        } catch (NoSuchAlgorithmException e) { throw new CertificateException(e); }
    }

    private SSLSocket open(KeyStore keys,boolean pairing) throws Exception {
        PrivateKey signingKey = (PrivateKey)keys.getKey(ALIAS,null);
        X509Certificate certificate = (X509Certificate)keys.getCertificate(ALIAS);
        X509KeyManager manager = new X509KeyManager() {
            public String[] getClientAliases(String type,Principal[] issuers) {
                return "RSA".equals(type) ? new String[]{ALIAS} : null;
            }
            public String chooseClientAlias(String[] types,Principal[] issuers,Socket socket) {
                return Arrays.asList(types).contains("RSA") ? ALIAS : null;
            }
            public String[] getServerAliases(String type,Principal[] issuers) { return null; }
            public String chooseServerAlias(String type,Principal[] issuers,Socket socket) { return null; }
            public X509Certificate[] getCertificateChain(String alias) { return new X509Certificate[]{certificate}; }
            public PrivateKey getPrivateKey(String alias) { return signingKey; }
        };
        // Initial pairing authenticates the peer via the code displayed on the TV.
        X509TrustManager trust = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] chain,String auth) throws CertificateException {
                throw new CertificateException();
            }
            public void checkServerTrusted(X509Certificate[] chain,String auth) throws CertificateException {
                if (chain==null || chain.length==0 || (!pairing && !fingerprint(chain[0].getPublicKey()).equals(pin)))
                    throw new CertificateException("TV identity changed");
            }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(new KeyManager[]{manager},new TrustManager[]{trust},null);
        SSLSocket connection = (SSLSocket)context.getSocketFactory().createSocket();
        socket = connection;
        if (closed) { connection.close(); throw new IOException(); }
        connection.connect(new InetSocketAddress(host,pairing ? 6467 : 6466),6000);
        connection.setSoTimeout(12000);
        connection.setTcpNoDelay(true);
        connection.startHandshake();
        return connection;
    }

    private void exchange(SSLSocket connection,int tag,TvProtocol body,int expected) throws IOException {
        pair(tag,body).write(connection.getOutputStream());
        TvProtocol reply = read(connection.getInputStream());
        if (reply.number(2)!=200 || !reply.has(expected)) throw new ProtocolException();
    }

    private void pairDevice(KeyStore keys) throws Exception {
        try (SSLSocket connection = open(keys,true)) {
            exchange(connection,10,msg(1,"atvremote",2,"ТВ Пульт"),11);
            TvProtocol encoding = msg(1,3,2,6);
            exchange(connection,20,msg(1,encoding,3,1),20);
            exchange(connection,30,msg(1,encoding,2,1),31);
            PublicKey server = connection.getSession().getPeerCertificates()[0].getPublicKey();
            PublicKey client = keys.getCertificate(ALIAS).getPublicKey();
            post(events::requestCode);
            String code = codes.poll(90,TimeUnit.SECONDS);
            if (code==null || code.isEmpty()) throw new SocketTimeoutException();
            byte[] secret = proof(client,server,code);
            if (secret==null) throw new ProtocolException();
            exchange(connection,40,msg(1,secret),41);
            pin = fingerprint(server);
            post(() -> events.remember(pin));
        }
    }

    public void start() {
        new Thread(() -> {
            try {
                KeyStore keys = identity();
                if (pin==null) pairDevice(keys);
                try (SSLSocket connection = open(keys,false)) {
                    while (!closed) handle(read(connection.getInputStream()),connection);
                }
            } catch (ProtocolException e) {
                post(() -> events.disconnected("Проверьте код и повторите сопряжение"));
            } catch (SSLException e) {
                android.util.Log.w("TvSession","TLS connection failed",e);
                post(() -> events.disconnected("Проверьте ТВ, нажмите «Забыть ТВ» и подключитесь снова"));
            } catch (Exception e) {
                android.util.Log.w("TvSession","Connection failed",e);
                post(() -> events.disconnected("Нет связи с Android TV · Проверьте Wi-Fi"));
            }
        },"Android TV").start();
    }

    private void handle(TvProtocol frame,SSLSocket connection) throws IOException {
        if (frame.has(1)) {
            features = frame.nested(1).number(1) & FEATURES;
            TvProtocol info = msg(3,1,4,"1",5,"app.remote.living",6,events.version());
            send(msg(1,msg(1,features,2,info)));
        } else if (frame.has(2)) {
            send(msg(2,msg(1,features)));
            connection.setSoTimeout(65000);
            if (!ready) {
                ready = true;
                post(events::connected);
            }
        } else if (frame.has(8)) {
            send(msg(9,msg(1,frame.nested(8).number(1))));
        } else if (frame.has(20)) {
            TvProtocol inject = frame.nested(20);
            TvProtocol app = inject.nested(1);
            ime = app.number(1);
            field = inject.nested(2).number(1);
            String id = app.text(12);
            String title = app.text(10);
            if (id.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) post(() -> events.observed(id,title));
        } else if (frame.has(21)) {
            TvProtocol batch = frame.nested(21);
            if (batch.has(1)) ime = batch.number(1);
            if (batch.has(2)) field = batch.number(2);
        } else if (frame.has(22)) {
            TvProtocol show = frame.nested(22);
            if (show.has(2)) {
                field = show.nested(2).number(1);
                int focused = field;
                post(() -> events.keyboardFocus(focused));
            }
        } else if (frame.has(50)) {
            TvProtocol level = frame.nested(50);
            if (level.number(6)>0 || level.has(7))
                post(() -> events.volume(level.number(7),level.number(8)!=0));
        } else if (frame.has(3)) post(() -> events.status("ТВ отклонил команду"));
    }

    private void send(TvProtocol message) {
        if (closed) return;
        try {
            writer.execute(() -> {
                if (closed) return;
                try { message.write(socket.getOutputStream()); }
                catch (IOException e) { post(() -> events.disconnected("Связь потеряна")); }
            });
        } catch (RejectedExecutionException ignored) { /* Session closed. */ }
    }

    public void key(String name) {
        String androidName = switch (name) {
            case "UP","DOWN","LEFT","RIGHT" -> "DPAD_"+name;
            case "ENTER" -> "DPAD_CENTER";
            case "INPUT_HUB" -> "TV_INPUT";
            case "MUTE" -> "VOLUME_MUTE";
            case "PLAY","PAUSE","STOP","REWIND" -> "MEDIA_"+name;
            case "FASTFORWARD" -> "MEDIA_FAST_FORWARD";
            case "RED","GREEN","YELLOW","BLUE" -> "PROG_"+name;
            case "RETURN" -> "ENTER";
            case "PLAY_PAUSE" -> "MEDIA_PLAY_PAUSE";
            case "DELETE" -> "DEL";
            default -> name;
        };
        int code = KeyEvent.keyCodeFromString("KEYCODE_"+androidName);
        if (code==0 || (features & 2)==0) { events.status("Клавиша недоступна"); return; }
        send(msg(10,msg(1,code,2,3)));
    }

    boolean text(String value) {
        if ((features & 4)==0) return false;
        send(edit(value,ime,field));
        return true;
    }

    void launch(String id) {
        if ((features & 512)==0) { events.status("Запуск приложений недоступен"); return; }
        send(msg(90,msg(1,"market://launch?id="+id)));
        events.status("Запрос запуска отправлен");
    }
}
