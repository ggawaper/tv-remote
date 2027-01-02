package app.remote.receiver;

import android.accessibilityservice.AccessibilityService;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import android.media.AudioManager;
import android.media.tv.*;
import android.view.KeyEvent;
import android.view.accessibility.*;
import app.remote.link.Wire;
import app.remote.living.AndroidTv;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class Receiver extends AccessibilityService implements SharedPreferences.OnSharedPreferenceChangeListener {
    static volatile String state = "Служба выключена";
    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Listener listener;
    private WebRemote web;
    private BrowserPointer pointer;
    private AndroidTv remote;
    private String phase="idle", problem="";
    private void stopRemote() {
        if(remote!=null) remote.close();
        remote=null;
        phase="idle";
        problem="";
    }
    private void connectRemote(boolean pair) {
        stopRemote();
        String identity=pair?null:prefs.getString("localIdentity",null);
        if(!pair && identity==null) return;
        phase="connecting";
        remote=new AndroidTv(WebRemote.localHost(),identity,new AndroidTv.Events(){
            public String version(){return BuildConfig.VERSION_NAME;}
            public void requestCode(){phase="code";}
            public void remember(String id){prefs.edit().putString("localIdentity",id).apply();}
            public void connected(){phase="ready";}
            public void disconnected(String message){
                stopRemote();
                phase="failed";
                problem=message.contains("Забыть ТВ")?"Android TV отклонил соединение. Повторите сопряжение или проверьте службу Android TV Remote.":message;
            }
            public void observed(String id,String label){}
            public void volume(int value,boolean muted){}
            public void keyboardFocus(int field){}
            public void status(String message){problem=message;}
        });
        remote.start();
    }
    private JSONObject webCommand(JSONObject request) throws JSONException {
        String op=request.optString("op");
        if("extended".equals(op)){
            switch(request.optString("action")){
                case "start" -> {if(remote==null) connectRemote(true);}
                case "cancel" -> {if(!"ready".equals(phase)) stopRemote();}
                case "code" -> {
                    String code=request.optString("code");
                    if("code".equals(phase)&&code.matches("[0-9A-Fa-f]{6}")){
                        phase="checking";
                        remote.submit(code);
                    }
                }
            }
        } else if("key".equals(op) && RemoteKeys.code(request.optString("key"))!=0){
            if(PointerProvider.button(request.getString("key")))
                return new JSONObject().put("ok",true).put("via","helper");
            if(remote==null && !"failed".equals(phase)) connectRemote(false);
            if(remote==null||!remote.ready())
                return new JSONObject().put("ok",true).put("needsPair",true).put("phase",phase);
            problem="";
            remote.key(request.getString("key"));
            if(!problem.isEmpty())return new JSONObject().put("error",problem);
        } else return handle(request);
        return new JSONObject().put("ok",true).put("phase",phase).put("problem",problem);
    }

    @Override protected void onServiceConnected() {
        if(pointer==null)pointer=new BrowserPointer(this);
        prefs = getSharedPreferences("receiver",MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(this);
        restartWeb();
        restart();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences store,String key) {
        if ("phone".equals(key)) restart();
        if ("web".equals(key)) restartWeb();
    }

    private void restartWeb() {
        if(pointer!=null) pointer.hide();
        stopRemote();
        if (web!=null) web.close();
        web=null;
        String secret=prefs.getString("web","");
        if (!secret.isEmpty()) {
            connectRemote(false);
            web=new WebRemote(this,secret,request -> {
                FutureTask<JSONObject> task=new FutureTask<>(() -> {
                    if (!secret.equals(prefs.getString("web",""))) throw new IOException();
                    return webCommand(request);
                });
                main.post(task);
                try { return task.get(3,TimeUnit.SECONDS); }
                finally { task.cancel(false); }
            });
            web.start();
        }
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if(pointer!=null && event.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            pointer.windowChanged(event.getPackageName());
    }
    @Override public void onInterrupt() {}

    private void restart() {
        if (listener!=null) listener.shutdown();
        String phone = prefs.getString("phone","");
        listener = null;
        state = "Выберите телефон";
        if (!phone.isEmpty()) {
            listener = new Listener(phone);
            listener.start();
        }
    }

    @Override public void onDestroy() {
        if(pointer!=null) pointer.close();
        stopRemote();
        if (web!=null) web.close();
        if (prefs!=null) prefs.unregisterOnSharedPreferenceChangeListener(this);
        if (listener!=null) listener.shutdown();
        listener = null;
        state = "Служба выключена";
        super.onDestroy();
    }

    private final class Listener extends Thread {
        final String phone;
        volatile BluetoothServerSocket server;
        volatile BluetoothSocket client;
        Listener(String phone) {
            super("Bluetooth TV receiver");
            this.phone = phone;
        }
        void shutdown() {
            interrupt();
            try { if (server!=null) server.close(); } catch (IOException ignored) {}
            try { if (client!=null) client.close(); } catch (IOException ignored) {}
        }
        boolean current() {
            return listener==this && phone.equals(prefs.getString("phone",""));
        }
        @Override public void run() {
            while (current() && !isInterrupted()) {
                try {
                    BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
                    if (adapter==null || !adapter.isEnabled()) throw new IOException();
                    try (BluetoothServerSocket socket = adapter.listenUsingRfcommWithServiceRecord("TV Remote",Wire.SERVICE)) {
                        server = socket;
                        while (current() && !isInterrupted()) {
                            state = "Ожидание телефона";
                            try (BluetoothSocket link = socket.accept()) {
                                client = link;
                                BluetoothDevice device = link.getRemoteDevice();
                                if (!current() || !phone.equals(device.getAddress()) ||
                                        device.getBondState()!=BluetoothDevice.BOND_BONDED) continue;
                                state = "Подключено";
                                try { serve(link); }
                                catch (IOException disconnected) { /* Keep listening for reconnects. */ }
                            } catch (JSONException invalid) {
                                // A new connection starts with a fresh frame.
                            } finally { client = null; }
                        }
                    }
                } catch (IOException | SecurityException e) {
                    if (!current() || isInterrupted()) return;
                    state = "Переподключение Bluetooth";
                    try { Thread.sleep(1000); } catch (InterruptedException stopped) { return; }
                }
            }
        }

        private void serve(BluetoothSocket link) throws IOException,JSONException {
            while (current()) {
                JSONObject request = Wire.read(link.getInputStream());
                FutureTask<JSONObject> task = new FutureTask<>(() -> {
                    if (!current()) throw new IOException();
                    return handle(request);
                });
                main.post(task);
                try {
                    JSONObject reply = task.get(5,TimeUnit.SECONDS);
                    if (current()) Wire.write(link.getOutputStream(),reply);
                } catch (ExecutionException | TimeoutException | InterruptedException e) {
                    task.cancel(false);
                    return;
                }
            }
        }
    }

    private Map<String,ResolveInfo> available() {
        Map<String,ResolveInfo> results = new LinkedHashMap<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER}) {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : getPackageManager().queryIntentActivities(intent,0)) {
                ActivityInfo activity = info.activityInfo;
                if (activity.exported && activity.enabled && !getPackageName().equals(activity.packageName))
                    results.putIfAbsent(activity.packageName,info);
            }
        }
        return results;
    }

    private boolean remoteKey(String key) {
        int action = switch (key) {
            case "HOME" -> GLOBAL_ACTION_HOME;
            case "BACK" -> GLOBAL_ACTION_BACK;
            case "UP" -> GLOBAL_ACTION_DPAD_UP;
            case "DOWN" -> GLOBAL_ACTION_DPAD_DOWN;
            case "LEFT" -> GLOBAL_ACTION_DPAD_LEFT;
            case "RIGHT" -> GLOBAL_ACTION_DPAD_RIGHT;
            case "ENTER","RETURN" -> GLOBAL_ACTION_DPAD_CENTER;
            default -> 0;
        };
        if (action!=0) return performGlobalAction(action);
        AudioManager audio = getSystemService(AudioManager.class);
        int direction = switch (key) {
            case "VOLUME_UP" -> AudioManager.ADJUST_RAISE;
            case "VOLUME_DOWN" -> AudioManager.ADJUST_LOWER;
            case "MUTE" -> AudioManager.ADJUST_TOGGLE_MUTE;
            default -> 0;
        };
        if (direction!=0) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,direction,AudioManager.FLAG_SHOW_UI);
            return true;
        }
        int media = switch (key) {
            case "PLAY" -> KeyEvent.KEYCODE_MEDIA_PLAY;
            case "PLAY_PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            case "PAUSE" -> KeyEvent.KEYCODE_MEDIA_PAUSE;
            case "STOP" -> KeyEvent.KEYCODE_MEDIA_STOP;
            case "FASTFORWARD" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
            case "REWIND" -> KeyEvent.KEYCODE_MEDIA_REWIND;
            default -> 0;
        };
        if (media==0) return false;
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,media));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,media));
        return true;
    }

    private AccessibilityNodeInfo currentField;
    private int fieldId;

    private AccessibilityNodeInfo inputField() {
        AccessibilityNodeInfo focus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focus==null) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root!=null) focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        }
        if (focus!=null && (!focus.isEditable() || focus.isPassword() || !focus.isVisibleToUser()
                || !focus.isEnabled())) focus = null;
        if (!Objects.equals(currentField,focus)) fieldId++;
        currentField = focus;
        return focus;
    }

    // Never open a URI supplied by a remote client. Resolve IDs again on selection.
    private JSONObject inputs(String selected) throws JSONException {
        JSONObject reply=new JSONObject();
        JSONArray list=new JSONArray();
        try {
            TvInputManager manager=getSystemService(TvInputManager.class);
            if(manager==null)return reply.put("error","Список входов недоступен");
            boolean tuner=false;
            Map<String,Integer> counts=new HashMap<>();
            List<TvInputInfo> ports=new ArrayList<>();
            for(TvInputInfo info:manager.getTvInputList()){
                if(info.getParentId()!=null || info.isHidden(this))continue;
                if(info.getType()==TvInputInfo.TYPE_TUNER){tuner=true;continue;}
                if(info.isPassthroughInput())ports.add(info);
            }
            ports.sort(Comparator.comparing(TvInputInfo::getId));
            if(tuner)list.put(new JSONObject().put("id","tuner").put("title","ТВ · Каналы"));
            android.net.Uri uri=tuner && "tuner".equals(selected)?TvContract.Channels.CONTENT_URI:null;
            for(TvInputInfo info:ports){
                String id=info.getId();
                if(id.equals(selected))uri=TvContract.buildChannelUriForPassthroughInput(id);
                CharSequence alias=info.loadCustomLabel(this);
                CharSequence label=info.loadLabel(this);
                String kind=switch(info.getType()){
                    case TvInputInfo.TYPE_HDMI -> "HDMI";
                    case TvInputInfo.TYPE_COMPOSITE -> "AV";
                    case TvInputInfo.TYPE_COMPONENT -> "Компонентный";
                    case TvInputInfo.TYPE_DISPLAY_PORT -> "DisplayPort";
                    case TvInputInfo.TYPE_VGA -> "VGA";
                    default -> "Вход";
                };
                String title=label==null||label.length()==0?kind:label.toString();
                if(!title.toUpperCase(Locale.ROOT).contains(kind.toUpperCase(Locale.ROOT)))title=kind+" · "+title;
                if(alias!=null&&alias.length()>0&&!title.equalsIgnoreCase(alias.toString())){
                    if(kind.equals("AV"))title=alias.toString().equalsIgnoreCase("AV")?"AV":"AV · "+alias;
                    else title+=" · "+alias;
                }
                int index=counts.merge(title,1,Integer::sum);
                if(index>1)title+=" ("+index+")";
                list.put(new JSONObject().put("id",id).put("title",title));
            }
            if(selected==null)return reply.put("ok",true).put("inputs",list);
            if(uri==null)return reply.put("error","Вход недоступен. Обновите список");
            String mime="tuner".equals(selected)?TvContract.Channels.CONTENT_TYPE:TvContract.Channels.CONTENT_ITEM_TYPE;
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return reply.put("ok",true);
        }catch(RuntimeException e){
            return reply.put("error","Используйте меню источников на телевизоре");
        }
    }

    private JSONObject handle(JSONObject request) throws JSONException {
        JSONObject result = new JSONObject();
        switch (request.getString("op")) {
            case "pointer" -> {
                if(pointer==null) pointer=new BrowserPointer(this);
                return pointer.perform(request);
            }
            case "focus" -> {
                // Only report an opaque field identifier. Never copy the TV's text to the phone.
                return result.put("ok",true).put("field",inputField()==null ? 0 : fieldId);
            }
            case "key" -> {
                String key=request.getString("key");
                if(RemoteKeys.code(key)!=0){
                    if(!PointerProvider.button(key))
                        return result.put("error","Запустите помощник пульта на ТВ с компьютера");
                    result.put("via","helper");
                }else if (!remoteKey(key))
                    return result.put("error","Телевизор не поддерживает эту кнопку");
            }
            case "inputs" -> {return inputs(null);}
            case "input" -> {return inputs(request.getString("id"));}
            case "apps" -> {
                JSONArray list = new JSONArray();
                for (Map.Entry<String,ResolveInfo> entry : available().entrySet()) {
                    String title = entry.getValue().loadLabel(getPackageManager()).toString();
                    list.put(new JSONObject().put("id",entry.getKey()).put("title",title));
                }
                result.put("apps",list);
            }
            case "launch" -> {
                ResolveInfo match = available().get(request.getString("id"));
                if (match==null) return result.put("error","Обновите список приложений");
                ActivityInfo activity = match.activityInfo;
                try {
                    startActivity(new Intent(Intent.ACTION_MAIN).setClassName(activity.packageName,activity.name)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
                } catch (ActivityNotFoundException | SecurityException denied) {
                    return result.put("error","ТВ не разрешил запуск");
                }
            }
            case "text","submit" -> {
                AccessibilityNodeInfo focus = inputField();
                if (focus==null || request.optInt("field",fieldId)!=fieldId)
                    return result.put("error","Выберите обычное поле ввода на ТВ");
                if ("submit".equals(request.getString("op"))) {
                    boolean handled = Build.VERSION.SDK_INT>=30 && focus.performAction(
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
                    if (!handled && !remoteKey("RETURN"))
                        return result.put("error","Подтвердите ввод на ТВ");
                } else {
                    Bundle args = new Bundle();
                    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                            request.getString("text"));
                    if (!focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args))
                        return result.put("error","Поле отклонило ввод текста");
                }
            }
            default -> { return result.put("error","Неизвестная команда"); }
        }
        AudioManager audio = getSystemService(AudioManager.class);
        result.put("volume",audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        result.put("muted",audio.isStreamMute(AudioManager.STREAM_MUSIC));
        return result.put("ok",true).put("liveKeyboard",true);
    }
}
