package app.remote.living;

import android.os.Handler;
import android.os.Looper;
import org.json.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import okhttp3.*;

final class WebOs {
    interface Events {
        void status(String message);
        void paired(String key);
        void disconnected(String message);
    }
    private final Events events;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS).pingInterval(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false).build();
    private WebSocket control, pointer;
    private boolean registered, pointerReady;
    private final Map<String,Consumer<JSONObject>> pending = new HashMap<>();
    private int sequence;
    private String address;
    private final Runnable timeout = () -> fail("ТВ не ответил. Проверьте адрес и доступ.");

    WebOs(Events events) { this.events = events; }
    boolean ready() { return registered; }

    static JSONObject json(Object... pairs) {
        JSONObject object = new JSONObject();
        try {
            for (int i=0; i<pairs.length; i+=2) object.put((String)pairs[i],pairs[i+1]);
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
        return object;
    }

    void close() {
        main.removeCallbacksAndMessages(null);
        registered = pointerReady = false;
        pending.clear();
        if (pointer != null) pointer.cancel();
        if (control != null) control.cancel();
        pointer = control = null;
    }

    private void fail(String message) {
        close();
        events.disconnected(message);
    }

    void connect(String ip, String key) {
        close();
        address = ip;
        events.status("Подключение к "+ip);
        main.postDelayed(timeout, 9000);
        control = client.newWebSocket(new Request.Builder().url("ws://"+ip+":3000/").build(),
                new WebSocketListener() {
            @Override public void onOpen(WebSocket socket, Response response) {
                main.post(() -> {
                    if (socket != control) return;
                    main.removeCallbacks(timeout);
                    main.postDelayed(timeout, 45000);
                    events.status("Подтвердите доступ на ТВ");
                    JSONArray permissions = new JSONArray(Arrays.asList(
                            "LAUNCH","CONTROL_AUDIO","CONTROL_POWER","CONTROL_INPUT_TV",
                            "CONTROL_INPUT_MEDIA_PLAYBACK","CONTROL_MOUSE_AND_KEYBOARD",
                            "READ_INSTALLED_APPS","READ_APP_STATUS",
                            "READ_CURRENT_CHANNEL","READ_TV_CHANNEL_LIST","READ_INPUT_DEVICE_LIST"));
                    JSONObject manifest = json("manifestVersion",1,"appVersion","0.1",
                            "permissions",permissions);
                    JSONObject payload = json("pairingType","PROMPT","forcePairing",false,
                            "manifest",manifest,"client-key",key);
                    socket.send(json("id","pair","type","register","payload",payload).toString());
                });
            }
            @Override public void onMessage(WebSocket socket, String text) {
                main.post(() -> { if (socket == control) receive(text); });
            }
            @Override public void onFailure(WebSocket socket, Throwable t, Response response) {
                main.post(() -> { if (socket == control) fail("Нет связи с ТВ · Wi-Fi"); });
            }
            @Override public void onClosing(WebSocket socket, int code, String reason) {
                main.post(() -> { if (socket == control) fail("ТВ завершил соединение"); });
            }
        });
    }

    private void receive(String text) {
        JSONObject reply;
        try { reply = new JSONObject(text); }
        catch (JSONException ignored) { return; }
        String id = reply.optString("id");
        String type = reply.optString("type");
        JSONObject payload = reply.optJSONObject("payload");
        if (!registered) {
            if ("error".equals(type)) fail("Нет доступа. Повторите сопряжение");
            else if ("registered".equals(type) && payload != null) {
                registered = true;
                main.removeCallbacks(timeout);
                events.paired(payload.optString("client-key",""));
                openPointer();
            }
            return;
        }
        Consumer<JSONObject> done = pending.remove(id);
        if (done == null) return;
        boolean success = "response".equals(type) && payload != null && payload.optBoolean("returnValue",true);
        done.accept(success ? payload : null);
    }

    void request(String path, JSONObject payload, Consumer<JSONObject> done) {
        if (!registered) { events.status("Сначала подключите ТВ"); return; }
        String id = "r"+(++sequence);
        pending.put(id,done);
        if (!control.send(json("type","request","uri","ssap://"+path,
                "id",id,"payload",payload).toString())) {
            fail("Связь потеряна");
            return;
        }
        main.postDelayed(() -> {
            Consumer<JSONObject> callback = pending.remove(id);
            if (callback != null) callback.accept(null);
        },5000);
    }

    void command(String path, JSONObject payload) {
        request(path,payload,result -> {
            if (result == null) events.status("ТВ не подтвердил команду");
        });
    }

    private void openPointer() {
        request("com.webos.service.networkinput/getPointerInputSocket",json(),reply -> {
            String url = reply == null ? "" : reply.optString("socketPath");
            if (!url.startsWith("ws://"+address+":3000/") && !url.startsWith("ws://"+address+":3001/")) {
                events.status("Навигация недоступна на этом ТВ");
                return;
            }
            pointer = client.newWebSocket(new Request.Builder().url(url).build(),new WebSocketListener() {
                @Override public void onOpen(WebSocket socket, Response response) {
                    main.post(() -> { if (socket == pointer) pointerReady = true; });
                }
                private void lost(WebSocket socket) {
                    main.post(() -> {
                        if (socket != pointer) return;
                        socket.cancel();
                        pointer = null;
                        pointerReady = false;
                    });
                }
                @Override public void onClosing(WebSocket socket,int code,String reason) { lost(socket); }
                @Override public void onFailure(WebSocket socket,Throwable t,Response result) { lost(socket); }
            });
        });
    }

    void button(String key) {
        if (!registered) { events.status("Сначала подключите ТВ"); return; }
        if (pointerReady && pointer.send("type:button\nname:"+key+"\n\n")) return;
        events.status("Навигация пока недоступна");
        if (pointer == null) openPointer();
    }
}
