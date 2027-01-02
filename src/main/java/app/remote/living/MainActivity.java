package app.remote.living;

import android.app.*;
import android.bluetooth.*;
import android.content.pm.PackageManager;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static app.remote.living.WebOs.json;

public class MainActivity extends Activity implements WebOs.Events, AndroidTv.Events, BluetoothRemote.Events {
    private boolean light;
    private Infrared infrared;
    private String irId="";
    private int irBrand;
    private boolean irPlaying;
    private boolean irMode(){return !irId.isEmpty();}
    private void activateIr(String id){
        if(!infrared.available()){Toast.makeText(this,"Нет встроенного ИК-передатчика",Toast.LENGTH_LONG).show();return;}
        disconnect();
        irId=id;irBrand=prefs.getInt("brand:"+id,0);irPlaying=false;
        bluetoothMode=bridgeMode=androidMode=false;
        prefs.edit().putString("lastIr",id).remove("lastBluetooth").apply();
        full=prefs.getBoolean("full:"+id,false);
        render();
    }
    private void irSetup(){
        LinearLayout body=group(true);
        body.setPadding(dp(20),dp(10),dp(20),dp(10));
        Spinner profiles=new Spinner(this);
        profiles.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,IrCodes.brands));
        add(body,profiles,52);
        EditText name=new EditText(this);
        name.setHint("Название, например Спальня");name.setSingleLine();
        add(body,name,54);
        TextView hint=label("Направьте верх телефона на ТВ и проверьте громкость. Коды зависят от модели.");
        add(body,hint,-1);
        button(body,"Тест · громкость +",()->infrared.send(profiles.getSelectedItemPosition(),"VOLUME_UP",hint::setText));
        new AlertDialog.Builder(this).setTitle("ИК-пульт").setView(body)
            .setPositiveButton("Сохранить",(d,w)->{
                int brand=profiles.getSelectedItemPosition();
                String id="ir:"+UUID.randomUUID();
                String title=name.getText().toString().trim();
                prefs.edit().putString("name:"+id,title.isEmpty()?IrCodes.brands[brand]:title).putInt("brand:"+id,brand).apply();
                activateIr(id);
            }).setNegativeButton("Отмена",null).show();
    }
    private String profile(){
        return irMode()?irId:(bridgeMode?"bridge:":androidMode?"android:":"lg:")+ip;
    }
    private void rememberProfile(String label){
        if(!prefs.contains("name:"+profile()))prefs.edit().putString("name:"+profile(),label).apply();
    }
    private void chooseProfile(String id){
        if(id.startsWith("ir:")){activateIr(id);return;}
        bridgeMode=id.startsWith("bridge:");
        bridgeTitle=prefs.getString("model:"+id,"Мост ПК");
        androidMode=bridgeMode||id.startsWith("android:");
        connect(id.substring(id.indexOf(':')+1),true);
    }
    private void removeProfile(String id){
        boolean ir=id.startsWith("ir:"),pc=id.startsWith("bridge:"),android=id.startsWith("android:");
        String host=id.substring(id.indexOf(':')+1);
        String dataId=ir||android?id:pc?"bridge:"+prefs.getString("model:"+id,"Мост ПК")+":"+host:host;
        SharedPreferences.Editor edit=prefs.edit().remove("name:"+id).remove("brand:"+id).remove("model:"+id)
            .remove("apps:"+dataId).remove("seen:"+dataId).remove("full:"+dataId);
        if(!ir){
            edit.remove((android?"pin:":pc?"key:bridge:":"key:")+host);
            if(android)edit.remove("key:pointer:"+host);
            if(host.equals(prefs.getString("last","")) && pc==prefs.getBoolean("lastBridge",false)
                    && (pc||android==prefs.getBoolean("lastAndroid",false)))edit.remove("last").remove("lastBridge").remove("lastAndroid");
        }else if(id.equals(prefs.getString("lastIr","")))edit.remove("lastIr");
        edit.apply();
        if(!bluetoothMode && id.equals(profile())){
            disconnect();ip="";irId="";bridgeMode=false;androidMode=true;full=false;render();
        }
    }
    private void editProfile(String id,String name){
        EditText field=new EditText(this);
        field.setText(name);field.setSingleLine();field.selectAll();
        new AlertDialog.Builder(this).setTitle("Название ТВ").setView(field)
            .setPositiveButton("Сохранить",(d,w)->{
                String value=field.getText().toString().trim();
                if(!value.isEmpty())prefs.edit().putString("name:"+id,value).apply();
                render();devices();
            }).setNegativeButton("Отмена",null)
            .setNeutralButton("Забыть",(d,w)->new AlertDialog.Builder(this).setMessage("Удалить «"+name+"» из моих ТВ?")
                .setPositiveButton("Удалить",(a,b)->{removeProfile(id);devices();}).setNegativeButton("Отмена",null).show()).show();
    }
    private int background, surface, accent, ink, muted, onAccent;
    private FrameLayout remoteRoot;
    private TextView connection;
    private String volumeLabel = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final WebOs tv = new WebOs(this);
    private AndroidTv androidTv;
    private boolean androidMode,bridgeMode,bridgeReady;
    private CursorLink bridge;
    private String bridgeTitle="Мост ПК";
    private void startBridge(){
        String token=Devices.read(prefs,"bridge:"+ip);
        bridge=new CursorLink(null,ip,token,reply->{
            if(reply.optBoolean("auth")){bridgeReady=false;bridgeCode();return;}
            if(!reply.optBoolean("ok")){
                stopRepeat();
                status(reply.optString("error","Нет связи с ПК"));
                if(!bridgeReady) Toast.makeText(this,reply.optString("error","Проверьте мост"),Toast.LENGTH_LONG).show();
                return;
            }
            if(reply.has("token")){
                try{Devices.save(prefs,"bridge:"+ip,reply.optString("token"));}
                catch(Exception e){status("Не удалось сохранить код");}
                bridge.send(json("op","apps"));
            }
            if(reply.has("apps")){
                bridgeReady=true;
                bridgeTitle=reply.optString("bridge","Приёмник");
                rememberProfile(bridgeTitle);prefs.edit().putString("model:"+profile(),bridgeTitle).apply();
                full=prefs.getBoolean("full:"+deviceId(),false);
                prefs.edit().putString("last",ip).putBoolean("lastBridge",true).putBoolean("lastAndroid",true).apply();
                render();
                catalog(reply.optJSONArray("apps"),false);
                normalStatus();
            }
        });
        if(token==null)bridgeCode();else bridge.send(json("op","apps"));
    }
    private void bridgeCode(){
        EditText pin=new EditText(this);
        pin.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        pin.setHint("8 цифр");
        editor=new AlertDialog.Builder(this).setTitle("Код с ПК или приёмника ТВ").setView(pin)
          .setPositiveButton("Подключить",(d,w)->{
              if(bridge!=null)bridge.send(json("op","pair","pin",pin.getText().toString().trim()));
          }).setNegativeButton("Отмена",null).show();
    }
    private BluetoothRemote bluetooth;
    private BluetoothDevice selectedHost;
    private boolean receiverOnly;
    private TvLink receiver;
    private CursorLink cursor;
    private CursorPad touchpad;
    private float cx=.5f,cy=.5f,fromX,fromY;
    private long arrowStart;
    private boolean receiverAvailable;
    private LiveKeyboard typing;
    private boolean focusSupported;
    private int lastField;
    private final Runnable checkFocus = this::pollFocus;
    private boolean bluetoothMode, systemPrompt, resumeBluetooth;
    private String bluetoothName = "Bluetooth", bluetoothAddress = "";
    private static final int ACCESS_BT=31, ENABLE_BT=32, PAIR_BT=33;
    private String deviceId() {
        if(irMode())return irId;
        if (bluetoothMode) return "bt:"+bluetoothAddress;
        if(bridgeMode)return "bridge:"+bridgeTitle+":"+ip;
        return androidMode ? "android:"+ip : ip;
    }
    private boolean ready() {
        if(irMode())return !isDestroyed();
        if (bluetoothMode) return receiverOnly ? receiverAvailable : bluetooth!=null && bluetooth.ready();
        if(bridgeMode)return bridgeReady;
        return androidMode ? androidTv!=null && androidTv.ready() : tv.ready();
    }
    private void press(String code) {
        if(irMode()){
            if(code.equals("PLAY_PAUSE"))code=irPlaying?"PAUSE":"PLAY";
            String key=code,id=irId;
            infrared.send(irBrand,key,msg->{
                if(!id.equals(irId)||!active)return;
                if(msg.equals("ИК-сигнал отправлен")){
                    if(key.equals("PLAY")||key.equals("PAUSE"))irPlaying=key.equals("PLAY");
                    normalStatus();
                }else{stopRepeat();status(msg);Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
            });return;
        }
        if (!ready()) { status("Сначала подключите ТВ"); return; }
        if(bridgeMode){bridge.send(json("op","key","key",code));return;}
        if (receiverOnly) {
            receiver.request(json("op","key","key",code),reply -> {
                if (reply==null) bluetoothError("Приёмник отключился. Подключитесь снова");
                else if (accepted(reply)) status("Bluetooth · Приёмник");
            });
        }
        else if (bluetoothMode) bluetooth.key(code);
        else if (androidMode) androidTv.key(code);
        else tv.button(code);
    }

    private void step(String key,String path) {
        if (irMode() || bluetoothMode || androidMode) press(key);
        else tv.command(path,json());
    }
    private final Map<String,String> apps = new LinkedHashMap<>();
    private final List<String> favorites = new ArrayList<>();
    private SharedPreferences prefs;
    private String ip;
    private TextView state;
    private LinearLayout panel, shortcuts;
    private Button held;
    private AlertDialog editor;
    private boolean full, active, connecting, powerOff, launching;
    private int retries;
    private final Runnable reconnect = () -> connect(ip,false);

    private int dp(int value) {
        return Math.round(value*getResources().getDisplayMetrics().density);
    }

    private LinearLayout group(boolean vertical) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void add(LinearLayout parent, View view, int height) {
        boolean row = parent.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(row ? 0 : -1,
                height<0 ? -2 : dp(height), row ? 1 : 0);
        int gap = dp(compact() ? 2 : 3);
        params.setMargins(dp(3),gap,dp(3),gap);
        parent.addView(view,params);
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout line = group(false);
        add(parent,line,-1);
        return line;
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(muted);
        view.setTextSize(14);
        return view;
    }

    private GradientDrawable rounded(int color,int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private void paint(Button key,int color,int textColor,int radius) {
        int ripple = light ? 0x335246d9 : 0x5594f3cf;
        key.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(ripple),
                rounded(color,radius),rounded(Color.WHITE,radius)));
        key.setTextColor(textColor);
    }

    private void style(Button button,boolean selected) {
        paint(button,selected ? accent : surface,selected ? onAccent : ink,light ? 15 : 28);
    }

    private Button button(LinearLayout parent,String name,Runnable action) {
        Button button = new Button(this);
        button.setStateListAnimator(null);
        button.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        button.setLetterSpacing(0);
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setAllCaps(false);
        button.setText(name);
        button.setTextSize(name.length()>9 ? 13 : 16);
        button.setPadding(dp(3),0,dp(3),0);
        button.setMaxLines(2);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setOnClickListener(v -> action.run());
        style(button,false);
        add(parent,button,48);
        return button;
    }

    private void stopRepeat() {
        if (held == null) return;
        ui.removeCallbacksAndMessages(held);
        held.setPressed(false);
        held = null;
    }

    private Button repeat(LinearLayout parent,String title,String description,int interval,Runnable action) {
        Button key = button(parent,title,action);
        key.setTextSize(23);
        key.setContentDescription(description);
        key.setOnTouchListener((v,event) -> {
            int type = event.getActionMasked();
            if (type==MotionEvent.ACTION_DOWN && held==null) {
                if (!ready()) { devices(); return true; }
                held = key;
                arrowStart=SystemClock.uptimeMillis();
                v.getParent().requestDisallowInterceptTouchEvent(true);
                v.setPressed(true);
                key.performClick();
                Runnable task = new Runnable() {
                    public void run() {
                        if (held!=key || !ready()) return;
                        action.run();
                        ui.postAtTime(this,key,SystemClock.uptimeMillis()+interval);
                    }
                };
                ui.postAtTime(task,key,SystemClock.uptimeMillis()+(cursor!=null?200:400));
            } else if (held==key && (type==MotionEvent.ACTION_UP || type==MotionEvent.ACTION_CANCEL
                    || event.getX()<0 || event.getX()>=v.getWidth() || event.getY()<0 || event.getY()>=v.getHeight())) {
                stopRepeat();
            }
            return true;
        });
        return key;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if(getResources().getConfiguration().smallestScreenWidthDp<600)
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        prefs = getSharedPreferences("remote",MODE_PRIVATE);
        infrared=new Infrared(this);
        if(infrared.available())irId=prefs.getString("lastIr","");
        irBrand=prefs.getInt("brand:"+irId,0);
        light = prefs.getBoolean("porcelain",false);
        applyPalette();
        ip = prefs.getString("last","");
        androidMode = prefs.getBoolean("lastAndroid",ip.isEmpty());
        bluetoothAddress = prefs.getString("lastBluetooth","");
        bluetoothMode = Build.VERSION.SDK_INT>=28 && !bluetoothAddress.isEmpty();
        bridgeMode=!irMode()&&!bluetoothMode && prefs.getBoolean("lastBridge",false);
        if(bridgeMode)bridgeTitle=prefs.getString("model:"+profile(),"Мост ПК");
        full = prefs.getBoolean("full:"+deviceId(),false);
        remoteRoot = new FrameLayout(this);
        setContentView(remoteRoot);
        render();
        if (!irMode() && ip.isEmpty() && !bluetoothMode) devices();
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        if (systemPrompt||irMode()) return;
        if (bluetoothMode) {
            if (bluetooth==null && receiver==null && !bluetoothAddress.isEmpty())
                openBluetooth(true,prefs.getBoolean("direct:"+bluetoothAddress,false));
        } else if (!ip.isEmpty() && !powerOff) connect(ip,true);
    }
    @Override protected void onPause() {
        stopRepeat();
        if(cursor!=null)cursor.send(json("op","pointer","action","hide"));
        if (typing!=null) typing.close();
        if (bluetooth!=null && editor!=null && editor.isShowing() && bluetooth.ready()) editor.dismiss();
        super.onPause();
    }
    @Override protected void onStop() {
        active = false;
        if (!systemPrompt) disconnect();
        super.onStop();
    }

    @Override protected void onDestroy() {
        disconnect();
        infrared.close();
        super.onDestroy();
    }

    private void disconnect() {
        closeInputs();
        stopRepeat();
        closeCursor();
        ui.removeCallbacks(checkFocus);
        focusSupported = false;
        lastField = 0;
        if (typing!=null) typing.close();
        ui.removeCallbacks(reconnect);
        if (editor!=null) editor.dismiss();
        tv.close();
        if(bridge!=null)bridge.close();
        bridge=null;bridgeReady=false;
        if (receiver!=null) receiver.close();
        receiver = null;
        selectedHost = null;
        receiverOnly = false;
        receiverAvailable = false;
        if (bluetooth!=null) bluetooth.close();
        bluetooth = null;
        if (androidTv!=null) androidTv.close();
        androidTv = null;
        loading = launching = connecting = false;
        volumeLabel = "";
        apps.clear();
        favorites.clear();
        if (shortcuts!=null) shortcuts.removeAllViews();
    }

    private boolean compact() {
        return getResources().getConfiguration().screenHeightDp < (full ? 830 : 750);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if(remoteRoot!=null) render();
    }

    private boolean tablet(){
        android.content.res.Configuration c=getResources().getConfiguration();
        return c.screenWidthDp>=600 && c.screenHeightDp>=440;
    }

    private LinearLayout smartPanel() {
        LinearLayout layout = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec,int heightSpec) {
                // Fit the whole remote, including newly loaded shortcuts and multiline status text.
                super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                int height = getMeasuredHeight();
                float scale = height==0 ? 1f : Math.min(1f,MeasureSpec.getSize(heightSpec)/(float)height);
                setScaleX(scale);
                setScaleY(scale);
            }
        };
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private void applyPalette() {
        background = light ? 0xfffbfaf7 : 0xff15191e;
        surface = light ? 0xffebebef : 0xff262c33;
        accent = light ? 0xff5246d9 : 0xff94f3cf;
        ink = light ? 0xff202036 : 0xfff7fbff;
        muted = light ? 0xff575970 : 0xffaab8c0;
        onAccent = light ? Color.WHITE : 0xff102c27;
        setTheme(light ? R.style.Porcelain : R.style.Graphite);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(light ?
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
    }

    private LinearLayout strip(LinearLayout parent,int top) {
        LinearLayout line = group(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);
        params.topMargin = dp(compact() ? top/3 : top);
        parent.addView(line,params);
        return line;
    }

    private void icon(Button key,int resource,String description,int size,int color,int degrees) {
        Drawable image = getDrawable(resource).mutate();
        image.setTint(color);
        if (degrees!=0) {
            RotateDrawable rotated = new RotateDrawable();
            rotated.setDrawable(image);
            rotated.setFromDegrees(degrees);
            rotated.setToDegrees(degrees);
            rotated.setLevel(10000);
            image = rotated;
        }
        image.setBounds(0,0,dp(size),dp(size));
        SpannableString symbol = new SpannableString(" ");
        symbol.setSpan(new android.text.style.ImageSpan(image),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        key.setText(symbol);
        key.setIncludeFontPadding(false);
        key.setTextSize(1);
        key.setContentDescription(description);
    }

    private void render() {
        stopRepeat();
        applyPalette();
        remoteRoot.removeAllViews();
        remoteRoot.setBackgroundColor(background);
        panel = smartPanel();
        int width=tablet()?Math.min(dp(1180),getResources().getDisplayMetrics().widthPixels):-1;
        remoteRoot.addView(panel,new FrameLayout.LayoutParams(width,-1,Gravity.CENTER));
        panel.setPadding(dp(15),dp(compact() ? 5 : 12),dp(15),dp(compact() ? 4 : 12));
        LinearLayout header = strip(panel,0);
        LinearLayout device = group(true);
        add(header,device,-1);
        String name = bluetoothMode ? bluetoothName : ip.isEmpty() ? "Подключить ТВ" :
                bridgeMode ? bridgeTitle : androidMode ? "Android TV" : "LG webOS";
        if(!bluetoothMode&&(irMode()||!ip.isEmpty()))name=prefs.getString("name:"+profile(),name);
        TextView title = label(name+"  ▾");
        title.setGravity(Gravity.START);
        title.setTextSize(21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(ink);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        connection = label("");
        connection.setGravity(Gravity.START);
        connection.setTextSize(13);
        device.addView(title);
        device.addView(connection);
        device.setMinimumHeight(dp(48));
        device.setOnClickListener(v -> devices());
        Button power = button(header,"",this::power);
        power.getLayoutParams().width = dp(48);
        ((LinearLayout.LayoutParams)power.getLayoutParams()).weight = 0;
        icon(power,R.drawable.ic_power,"Выключить ТВ",25,0xfffa6161,0);

        LinearLayout modes = row(panel);
        if(tablet()){
            LinearLayout.LayoutParams modeParams=(LinearLayout.LayoutParams)modes.getLayoutParams();
            modeParams.width=dp(488);
            modeParams.gravity=Gravity.CENTER_HORIZONTAL;
        }
        modes.setBackground(rounded(surface,light ? 16 : 28));
        modes.setPadding(dp(1),dp(1),dp(1),dp(1));
        ((LinearLayout.LayoutParams)modes.getLayoutParams()).topMargin = dp(compact() ? 4 : 10);
        style(button(modes,"Smart",() -> mode(false)),!full && cursor==null);
        style(button(modes,"Полный",() -> mode(true)),full);
        if(!irMode()&&!bridgeMode&&(androidMode||bluetoothMode)) style(button(modes,"Курсор",this::cursorMode),cursor!=null);
        state = label("");
        state.setMinHeight(dp(compact() ? 20 : 28));
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(panel,state,-1);
        normalStatus();

        shortcuts = group(true);
        if(tablet()){
            tabletPanel();
            return;
        }
        if(cursor!=null){
            cursorPanel();
            return;
        }
        if (light) panel.addView(shortcuts);
        if (full) numbers();
        else navigation(panel);
        Button keyboard = button(strip(panel,6),"Клавиатура",this::keyboard);
        keyboard.setTextSize(15);
        Drawable keyboardIcon = getDrawable(R.drawable.ic_keyboard).mutate();
        keyboardIcon.setTint(ink);
        keyboardIcon.setBounds(0,0,dp(22),dp(22));
        SpannableString caption = new SpannableString("   Клавиатура");
        caption.setSpan(new android.text.style.ImageSpan(keyboardIcon),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        keyboard.setText(caption);
        keyboard.setContentDescription("Клавиатура");
        if(irMode()){keyboard.setText("Сменить ТВ");keyboard.setContentDescription("Сменить ТВ");keyboard.setOnClickListener(v->devices());}
        LinearLayout nav = strip(panel,3);
        icon(key(nav,"","BACK"),R.drawable.ic_back,"Назад",22,ink,0);
        icon(key(nav,"","HOME"),R.drawable.ic_home,"Домой",22,ink,0);
        icon(button(nav,"",this::playPause),R.drawable.ic_playpause,"Воспроизведение или пауза",25,ink,0);

        LinearLayout controls = strip(panel,6);
        rocker(controls,true);
        LinearLayout middle = group(true);
        controls.addView(middle,new LinearLayout.LayoutParams(0,-2,1));
        key(middle,"Без звука","MUTE").setTextSize(15);
        button(middle,"Ещё",this::more);
        rocker(controls,false);
        if (!light) panel.addView(shortcuts);
        drawApps();
    }

    private void normalStatus() {
        if(irMode()){connection.setText("ИК · "+IrCodes.brands[irBrand]);state.setText("Направьте телефон на телевизор");return;}
        connection.setText(ready() ? "Подключено · "+(bluetoothMode ? "Bluetooth" : "Wi-Fi") :
                connecting ? "Подключение…" : "Нет подключения");
        state.setText(!ready() ? "Выберите телевизор" : cursor!=null ? "Стрелки двигают курсор · OK нажимает" : full ? "Введите номер канала" :
                !volumeLabel.isEmpty() ? volumeLabel : bluetoothMode ? "" : ip);
    }

    @Override public void volume(int value,boolean silence) {
        volumeLabel = silence ? "Звук выключен" : "Громкость "+value;
        if (!full && ready()) normalStatus();
    }

    private void numbers() {numbers(panel);}
    private void numbers(LinearLayout panel) {
        for (int n=1;n<=9;n+=3) {
            LinearLayout line = strip(panel,0);
            for (int digit=n;digit<n+3;digit++) key(line,""+digit,""+digit).setTextSize(19);
        }
        LinearLayout bottom = strip(panel,0);
        icon(key(bottom,"","DELETE"),R.drawable.ic_erase,"Удалить цифру",22,ink,0);
        key(bottom,"0","0").setTextSize(19);
        key(bottom,"OK","ENTER").setTextSize(18);
        LinearLayout more = strip(panel,5);
        key(more,"Источник","INPUT_HUB").setTextSize(13);
        key(more,"Телегид","GUIDE").setTextSize(13);
        key(more,"Меню","MENU").setTextSize(13);
    }

    private void navigation(LinearLayout parent) {
        LinearLayout pad = group(true);
        int cell = Math.min(70,Math.max(52,(getResources().getConfiguration().screenWidthDp-54)/3));
        if(tablet()){
            android.content.res.Configuration cfg=getResources().getConfiguration();
            int columns=full && cfg.screenWidthDp>=920 && cfg.screenWidthDp>cfg.screenHeightDp?3:2;
            cell=Math.min(132,Math.min((cfg.screenWidthDp/columns-56)/3,Math.max(72,(cfg.screenHeightDp-310)/3)));
        }
        int size = 3*cell+12;
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(light ? -1 : dp(size),dp(size));
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.setMargins(dp(3),0,dp(3),dp(4));
        parent.addView(pad,params);
        pad.setPadding(dp(6),dp(6),dp(6),dp(6));
        pad.setBackground(rounded(light ? 0xffefedff : surface,light ? 24 : size/2));
        String[] codes = {"","UP","","LEFT","ENTER","RIGHT","","DOWN",""};
        String[] names = {"","Вверх","","Влево","OK","Вправо","","Вниз",""};
        int[] rotation = {0,0,0,-90,0,90,0,180,0};
        for (int i=0;i<9;i+=3) {
            LinearLayout line = strip(pad,0);
            for (int j=i;j<i+3;j++) {
                String code = codes[j];
                if (code.isEmpty()) { add(line,new Space(this),cell-6); continue; }
                boolean ok = code.equals("ENTER");
                Button key;
                if(cursor!=null)key=ok?button(line,"OK",()->pointer("click",0)):
                        repeat(line,"",names[j],32,()->cursorArrow(code));
                else key=ok?key(line,"OK",code):repeat(line,"",names[j],120,()->press(code));
                int inset = light ? dp(3) : 0;
                LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0,dp(cell)-2*inset,1);
                layout.setMargins(inset,inset,inset,inset);
                key.setLayoutParams(layout);
                paint(key,ok ? accent : light ? Color.WHITE : surface,ok ? onAccent : ink,light ? 15 : 40);
                if (ok) key.setTextSize(19);
                else icon(key,R.drawable.ic_up,names[j],23,ink,rotation[j]);
            }
        }
    }

    private void rocker(LinearLayout parent,boolean sound) {
        LinearLayout column = group(true);
        add(parent,column,-1);
        column.setBackground(rounded(surface,light ? 15 : 28));
        for (boolean up : new boolean[]{true,false}) {
            String name = sound ? (up ? "Громче" : "Тише") : (up ? "Следующий канал" : "Предыдущий канал");
            String code = (sound ? "VOLUME_" : "CHANNEL_")+(up ? "UP" : "DOWN");
            String path = (sound ? "audio/volume" : "tv/channel")+(up ? "Up" : "Down");
            Button control = repeat(column,up ? "+" : "−",name,sound ? 120 : 250,() -> step(code,path));
            control.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(48)));
            if (up) {
                TextView text = label(sound ? "Звук" : "Канал");
                text.setTextSize(13);
                column.addView(text,new LinearLayout.LayoutParams(-1,dp(18)));
            }
        }
    }

    private Button key(LinearLayout parent,String title,String code) {
        return button(parent,title,code.equals("INPUT_HUB")?this::inputMenu:()->press(code));
    }

    private AlertDialog inputsDialog;
    private CursorLink inputLink;
    private void closeInputs(){
        if(inputsDialog!=null)inputsDialog.dismiss();
        inputsDialog=null;
        if(inputLink!=null)inputLink.close();
        inputLink=null;
    }
    private void inputMenu(){
        if(!ready()){devices();return;}
        stopRepeat();
        if(editor!=null&&editor.isShowing())editor.dismiss();
        closeInputs();
        LinearLayout box=group(true);
        box.setPadding(dp(16),dp(8),dp(16),dp(12));
        TextView hint=label("Загрузка входов…");
        add(box,hint,-1);
        LinearLayout rows=group(true);
        box.addView(rows);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Источник сигнала").setView(scroll)
                .setNegativeButton("Отмена",null)
                .setNeutralButton("Меню на ТВ",(d,w)->press("INPUT_HUB")).show();
        inputsDialog=dialog;
        dialog.setOnDismissListener(d->{if(inputsDialog==dialog){
            inputsDialog=null;
            if(inputLink!=null)inputLink.close();
            inputLink=null;
        }});
        boolean direct=androidMode&&!bridgeMode&&!bluetoothMode&&!irMode();
        Runnable basic=()->{
            if(inputsDialog!=dialog)return;
            rows.removeAllViews();
            if(!direct){
                hint.setText("Этот режим не передаёт список входов. Откройте меню на ТВ и выберите источник стрелками.");
                return;
            }
            hint.setText("Стандартные команды Android TV. Набор разъёмов зависит от модели.");
            String[] titles={"ТВ · Каналы","HDMI 1","HDMI 2","HDMI 3","HDMI 4","AV 1","AV 2","Компонентный 1","Компонентный 2","VGA"};
            String[] codes={"TV","TV_INPUT_HDMI_1","TV_INPUT_HDMI_2","TV_INPUT_HDMI_3","TV_INPUT_HDMI_4",
                "TV_INPUT_COMPOSITE_1","TV_INPUT_COMPOSITE_2","TV_INPUT_COMPONENT_1","TV_INPUT_COMPONENT_2","TV_INPUT_VGA_1"};
            for(int i=0;i<codes.length;i++){
                String code=codes[i];
                button(rows,titles[i],()->{dialog.dismiss();press(code);});
            }
        };
        boolean lg=!bluetoothMode&&!irMode()&&!androidMode&&!bridgeMode;
        java.util.function.Consumer<JSONObject> reply=response->{
            if(inputsDialog!=dialog)return;
            JSONArray items=response==null?null:response.optJSONArray(lg?"devices":"inputs");
            if(items==null||items.length()==0){basic.run();return;}
            rows.removeAllViews();
            hint.setText("Выберите вход");
            for(int i=0;i<items.length();i++){
                JSONObject item=items.optJSONObject(i);
                if(item==null)continue;
                String id=item.optString("id","");
                if(id.isEmpty())continue;
                String title=item.optString(lg?"label":"title",id);
                if(lg&&!title.equalsIgnoreCase(id))title=id+" · "+title;
                button(rows,title,()->{
                    if(inputsDialog!=dialog||!rows.isEnabled())return;
                    rows.setEnabled(false);hint.setText("Переключение…");
                    java.util.function.Consumer<JSONObject> done=result->{
                        if(inputsDialog!=dialog)return;
                        if(result!=null&&(lg||result.optBoolean("ok"))){dialog.dismiss();return;}
                        rows.setEnabled(true);
                        hint.setText("ТВ не подтвердил переключение. Попробуйте «Меню на ТВ».");
                    };
                    if(lg)tv.request("tv/switchInput",json("inputId",id),done);
                    else if(bluetoothMode)receiver.request(json("op","input","id",id),done);
                    else{
                        inputLink.close();
                        inputLink=new CursorLink(null,ip,inputToken(),done);
                        inputLink.send(json("op","input","id",id));
                    }
                });
            }
            if(rows.getChildCount()==0)basic.run();
        };
        if(lg)tv.request("tv/getExternalInputList",json(),reply);
        else if(bluetoothMode&&receiver!=null&&receiverAvailable)receiver.request(json("op","inputs"),reply);
        else if((direct||bridgeMode)&&inputToken()!=null){
            inputLink=new CursorLink(null,ip,inputToken(),reply);
            inputLink.send(json("op","inputs"));
        }else basic.run();
    }
    private String inputToken(){
        String token=Devices.read(prefs,(bridgeMode?"bridge:":"pointer:")+ip);
        if(token==null&&!bridgeMode)token=Devices.read(prefs,"bridge:"+ip);
        return token;
    }

    private boolean lgPlaying;
    private void playPause() {
        if (irMode() || androidMode || bluetoothMode) press("PLAY_PAUSE");
        else if (ready()) {
            tv.request(lgPlaying ? "media.controls/pause" : "media.controls/play",json(),reply -> {
                if (reply!=null) lgPlaying = !lgPlaying;
                else status("ТВ не подтвердил команду");
            });
        } else devices();
    }

    private void more() {
        LinearLayout box = group(true);
        box.setPadding(dp(12),dp(8),dp(12),dp(12));
        if (full) navigation(box);
        mediaRow(box);
        actionRows(box);
        button(box,light ? "Тема · Перейти на Графит" : "Тема · Перейти на Фарфор",() -> {
            editor.dismiss();
            light = !light;
            prefs.edit().putBoolean("porcelain",light).apply();
            render();
        });
        ScrollView container = new ScrollView(this);
        container.addView(box);
        editor = new AlertDialog.Builder(this).setTitle("Ещё").setView(container)
                .setNegativeButton("Закрыть",null).show();
        editor.setOnDismissListener(d -> stopRepeat());
    }
    private void mediaRow(LinearLayout box){
        LinearLayout media = row(box);
        String[] keys = {"REWIND","PLAY","PAUSE","STOP","FASTFORWARD"};
        String[] symbols = {"◀◀","▶","Ⅱ","■","▶▶"};
        String[] names = {"Назад","Воспроизвести","Пауза","Стоп","Вперёд"};
        for (int i=0;i<keys.length;i++) key(media,symbols[i],keys[i]).setContentDescription(names[i]);
    }
    private void actionRows(LinearLayout box){
        LinearLayout actions = row(box);
        key(actions,"Меню","MENU");
        key(actions,"Инфо","INFO");
        key(actions,"Источник","INPUT_HUB");
        LinearLayout colors = row(box);
        String[] codes = {"RED","GREEN","YELLOW","BLUE"};
        int[] tint = {0xffff5656,0xff23b775,0xffe6ac20,0xff528bfa};
        for (int i=0;i<4;i++) {
            Button color = key(colors,"●",codes[i]);
            color.setContentDescription(codes[i]);
            color.setTextColor(tint[i]);
        }
    }
    private void closeCursor() {
        if(cursor==null)return;
        CursorLink old=cursor;
        cursor=null;
        touchpad=null;
        old.send(json("op","pointer","action","hide"));
        ui.postDelayed(old::close,500);
    }

    private void cursorMode(){
        if(!ready()){devices();return;}
        if(bluetoothMode && (receiver==null||!receiverAvailable)){
            status("Подключите Bluetooth-приёмник на ТВ");
            return;
        }
        if(!bluetoothMode&&!Devices.local(ip)){status("Укажите локальный IP телевизора");return;}
        closeCursor();
        full=false;
        String token=bluetoothMode?null:Devices.read(prefs,"pointer:"+ip);
        CursorLink[] current=new CursorLink[1];
        cursor=current[0]=new CursorLink(bluetoothMode?receiver:null,ip,token,response->{
            if(cursor!=current[0])return;
            if(response.has("token")){
                try {Devices.save(prefs,"pointer:"+ip,response.optString("token"));}
                catch(Exception e){status("Не удалось сохранить подключение");}
                pointer("move",0);
            }else if(response.optBoolean("auth")){
                stopRepeat();
                cursorCode();
            }else if(!response.optBoolean("ok")){
                stopRepeat();
                status(response.optString("error","Проверьте приёмник"));
            }else normalStatus();
        });
        render();
        if(!bluetoothMode && token==null)cursorCode();
        else pointer("move",0);
    }
    private void cursorCode(){
        if(editor!=null&&editor.isShowing())return;
        EditText code=new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setSaveEnabled(false);
        code.setHint("8 цифр с телевизора");
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        editor=new AlertDialog.Builder(this).setTitle("Курсор по Wi-Fi")
                .setMessage("На ТВ откройте «ТВ Пульт · Приёмник» и включите Wi-Fi пульт. Используйте только домашнюю сеть (HTTP).")
                .setView(code).setPositiveButton("Подключить",null)
                .setNegativeButton("Отмена",(d,w)->mode(false))
                .setOnCancelListener(d->mode(false)).show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String pin=code.getText().toString();
            if(pin.length()!=8){code.setError("Нужно 8 цифр");return;}
            editor.dismiss();
            if(cursor!=null)cursor.send(json("op","pair","pin",pin));
        });
    }
    private void pointer(String action,float scroll){
        if(cursor==null)return;
        cursor.send(json("op","pointer","action",action,"x",cx,"y",cy,
                "dy",scroll,"fromX",fromX,"fromY",fromY));
        if(touchpad!=null)touchpad.position(cx,cy);
    }
    private void cursorMove(float dx,float dy){
        cx=Math.max(.002f,Math.min(.998f,cx+dx));
        cy=Math.max(.002f,Math.min(.998f,cy+dy*16f/9));
        pointer("move",0);
    }
    private void cursorArrow(String key){
        long elapsed=SystemClock.uptimeMillis()-arrowStart;
        float delta=held==null||elapsed<180?.004f:Math.min(.022f,.005f+elapsed/50000f);
        cursorMove(key.equals("LEFT")?-delta:key.equals("RIGHT")?delta:0,
                key.equals("UP")?-delta:key.equals("DOWN")?delta:0);
    }
    private LinearLayout tabletColumn(LinearLayout line) {
        LinearLayout col=group(true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        lp.setMargins(dp(8),0,dp(8),0);
        line.addView(col,lp);
        return col;
    }

    private void tabletPanel(){
        android.content.res.Configuration cfg=getResources().getConfiguration();
        boolean wide=cfg.screenWidthDp>cfg.screenHeightDp;
        boolean three=full && wide && cfg.screenWidthDp>=920;
        panel.addView(shortcuts);
        drawApps();
        LinearLayout workspace=strip(panel,wide?12:24);
        if(full)numbers(tabletColumn(workspace));
        navigation(tabletColumn(workspace));
        if(cursor!=null){
            cursorControls(wide?tabletColumn(workspace):panel);
            return;
        }
        LinearLayout controls;
        if((full&&!three)||(!full&&!wide)){
            LinearLayout lower=strip(panel,16);
            controls=tabletColumn(lower);
            LinearLayout aux=tabletColumn(lower);
            mediaRow(aux);
            actionRows(aux);
        }else controls=tabletColumn(workspace);
        LinearLayout nav=strip(controls,4);
        icon(key(nav,"","BACK"),R.drawable.ic_back,"Назад",24,ink,0);
        icon(key(nav,"","HOME"),R.drawable.ic_home,"Домой",24,ink,0);
        icon(button(nav,"",this::playPause),R.drawable.ic_playpause,"Воспроизведение или пауза",25,ink,0);
        LinearLayout rockers=strip(controls,5);
        rocker(rockers,true);
        LinearLayout middle=group(true);
        rockers.addView(middle,new LinearLayout.LayoutParams(0,-2,1));
        key(middle,"Без звука","MUTE").setTextSize(13);
        icon(button(middle,"",this::keyboard),R.drawable.ic_keyboard,"Клавиатура",24,ink,0);
        rocker(rockers,false);
        if(wide&&(!full||three))mediaRow(controls);
        button(strip(controls,5),"Ещё",this::more);
        if(three){
            LinearLayout bottom=strip(panel,6);
            key(bottom,"Инфо","INFO");
            int[] tint={0xffff5656,0xff23b775,0xffe6ac20,0xff528bfa};
            String[] codes={"RED","GREEN","YELLOW","BLUE"};
            for(int i=0;i<4;i++){
                Button b=key(bottom,"●",codes[i]);
                b.setContentDescription(codes[i]);b.setTextColor(tint[i]);
            }
        }
    }

    private void cursorPanel(){
        navigation(panel);
        cursorControls(panel);
        panel.addView(shortcuts);
        drawApps();
    }
    private void cursorControls(LinearLayout panel){
        touchpad=new CursorPad(this,muted,accent,new CursorPad.Events(){
            public void move(float dx,float dy){cursorMove(dx,dy);}
            public void scroll(float amount){pointer("scroll",amount);}
            public void tap(String gesture){pointer(gesture,0);}
        });
        touchpad.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){fromX=cx;fromY=cy;}
            return false;
        });
        touchpad.setBackground(rounded(surface,22));
        touchpad.position(cx,cy);
        int h=getResources().getConfiguration().screenHeightDp;
        add(panel,touchpad,tablet()?Math.max(176,Math.min(360,h/3)):Math.max(124,Math.min(218,h-555)));
        LinearLayout mouse=strip(panel,4);
        icon(button(mouse,"",()->pointer("scroll",.38f)),R.drawable.ic_up,"Прокрутить вверх",21,ink,0);
        style(button(mouse,"Клик",()->pointer("click",0)),true);
        button(mouse,"Центр",()->{cx=cy=.5f;pointer("move",0);});
        icon(button(mouse,"",()->pointer("scroll",-.38f)),R.drawable.ic_up,"Прокрутить вниз",21,ink,180);
        LinearLayout tools=strip(panel,0);
        icon(key(tools,"","BACK"),R.drawable.ic_back,"Назад",22,ink,0);
        icon(button(tools,"",this::keyboard),R.drawable.ic_keyboard,"Клавиатура",22,ink,0);
        icon(key(tools,"","HOME"),R.drawable.ic_home,"Домой",22,ink,0);
    }

    private void mode(boolean value) {
        closeCursor();
        full = value;
        prefs.edit().putBoolean("full:"+deviceId(),full).apply();
        render();
    }

    private void power() {
        if(irMode()){press("POWER");return;}
        if (!ready()) { devices(); return; }
        new AlertDialog.Builder(this).setMessage("Выключить телевизор?")
                .setNegativeButton("Отмена",null).setPositiveButton("Выключить",(d,w) -> {
                    if (bluetoothMode) { press("POWER"); return; }
                    powerOff = true;
                    if (androidMode) { powerOff=!bridgeMode;press("POWER"); return; }
                    tv.request("system/turnOff",json(),reply -> {
                        if (reply == null) powerOff = false;
                        status(reply==null ? "Выключение не подтверждено" : "ТВ выключается");
                    });
                }).show();
    }

    private void devices() {
        stopRepeat();
        LinearLayout box = group(true);
        box.setPadding(dp(14),0,dp(14),0);
        LinearLayout savedList=group(true);
        box.addView(savedList);
        TextView scan=label("Ищем телевизоры в Wi-Fi…");
        add(box,scan,-1);
        LinearLayout found=group(true);
        box.addView(found);
        boolean hasIr=infrared.available();
        Button irButton=button(box,hasIr?"Добавить ИК-пульт":"ИК-передатчик не обнаружен",()->{});
        irButton.setEnabled(hasIr);
        Button btButton = button(box,"Bluetooth · Клавиатура и пульт",() -> {});
        btButton.setVisibility(Build.VERSION.SDK_INT>=28 ? View.VISIBLE : View.GONE);
        btButton.setTextColor(accent);
        Button directButton = button(box,"Bluetooth · Приёмник на ТВ",() -> {});
        directButton.setVisibility(btButton.getVisibility());
        directButton.setTextColor(accent);
        TextView info = label("Включите ТВ и подключите его к той же сети Wi-Fi.");
        add(box,info,-1);
        RadioGroup platform = new RadioGroup(this);
        platform.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton androidChoice = new RadioButton(this);
        androidChoice.setText("Android TV");
        androidChoice.setId(View.generateViewId());
        RadioButton lgChoice = new RadioButton(this);
        lgChoice.setText("LG webOS");
        lgChoice.setId(View.generateViewId());
        platform.addView(androidChoice);
        platform.addView(lgChoice);
        RadioButton pc=new RadioButton(this);
        pc.setText("Мост");
        pc.setId(View.generateViewId());
        platform.addView(pc);
        platform.check(bridgeMode ? pc.getId() : androidMode ? androidChoice.getId() : lgChoice.getId());
        box.addView(platform);
        EditText address = new EditText(this);
        address.setHint("IP телевизора или ПК");
        TextView help=label("Мост · IP компьютера с TV Bridge или приёмника ТВ. Samsung, LG, VIDAA, Apple TV, Яндекс ТВ и Салют ТВ. Только домашняя сеть (HTTP).");
        add(box,help,-1);
        help.setVisibility(bridgeMode?View.VISIBLE:View.GONE);
        platform.setOnCheckedChangeListener((g,id)->help.setVisibility(id==pc.getId()?View.VISIBLE:View.GONE));
        address.setSingleLine();
        address.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        address.setText(ip);
        add(box,address,54);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Мои ТВ").setView(scroll)
                .setPositiveButton("Подключить",null).setNegativeButton("Закрыть",null)
                .show();
        irButton.setOnClickListener(v->{dialog.dismiss();irSetup();});
        btButton.setOnClickListener(v -> {
            dialog.dismiss();
            openBluetooth(false,false);
        });
        directButton.setOnClickListener(v -> {
            dialog.dismiss();
            openBluetooth(false,true);
        });
        dialog.getButton(-1).setOnClickListener(v -> {
            String host = address.getText().toString().trim();
            if (!Devices.local(host)) { address.setError("Введите локальный IPv4"); return; }
            dialog.dismiss();
            bridgeMode=pc.isChecked();
            bridgeTitle="Мост ПК";
            androidMode = bridgeMode || androidChoice.isChecked();
            connect(host,true);
        });
        // Keep previously paired devices without changing their credentials.
        Set<String> profiles=new TreeSet<>();
        for(String key:prefs.getAll().keySet()){
            if(key.startsWith("name:"))profiles.add(key.substring(5));
            else if(key.startsWith("pin:")&&Devices.local(key.substring(4)))profiles.add("android:"+key.substring(4));
            else if(key.startsWith("key:")&&Devices.local(key.substring(4)))profiles.add("lg:"+key.substring(4));
            else if(key.startsWith("key:bridge:")&&Devices.local(key.substring(11)))profiles.add(key.substring(4));
        }
        if(!profiles.isEmpty())add(savedList,label("Нажмите для подключения · удерживайте для настройки"),-1);
        for(String id:profiles){
            String host=id.substring(id.indexOf(':')+1);
            boolean ir=id.startsWith("ir:");
            String model=ir?"ИК · "+IrCodes.brands[prefs.getInt("brand:"+id,0)]:
                id.startsWith("android:")?"Android TV":id.startsWith("lg:")?"LG webOS":"Мост";
            String name=prefs.getString("name:"+id,model);
            String details=ir?model:(name.equals(model)?"":model+" · ")+host;
            Button row=button(savedList,(!bluetoothMode&&ready()&&profile().equals(id)?"✓ ":"")+name+" · "+details,
                ()->{dialog.dismiss();chooseProfile(id);});
            row.setOnLongClickListener(v->{dialog.dismiss();editProfile(id,name);return true;});
        }
        Set<String> seen=new HashSet<>(profiles);
        java.util.function.BiConsumer<String,String> show=(id,title)->runOnUiThread(()->{
            if(!dialog.isShowing()||isDestroyed()||!seen.add(id))return;
            String host=id.substring(id.indexOf(':')+1);
            button(found,title+" · "+host,()->{
                if(id.startsWith("hint:")){
                    pc.setChecked(true);
                    address.setText("");
                    help.setText(title+" · "+host+"\nЗапустите Start-TV.cmd на ПК, затем введите IP компьютера.");
                    return;
                }
                dialog.dismiss();
                chooseProfile(id);
            });
        });
        Devices.discover(getApplicationContext(),show);
        Runnable stopScan=Devices.search(this,show);
        Runnable finish=()->{
            stopScan.run();
            scan.setText(found.getChildCount()==0?"Других ТВ не найдено · можно указать IP":"Найдено в сети · нажмите для подключения");
        };
        ui.postDelayed(finish,8500);
        dialog.setOnDismissListener(d->{ui.removeCallbacks(finish);stopScan.run();});
    }

    private BluetoothAdapter adapter() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        return manager==null ? null : manager.getAdapter();
    }

    private void openBluetooth(boolean restore,boolean direct) {
        irId="";prefs.edit().remove("lastIr").apply();
        if (Build.VERSION.SDK_INT<28) return;
        disconnect();
        receiverOnly = direct;
        bridgeMode=false;
        bluetoothMode = true;
        resumeBluetooth = restore;
        bluetoothName = "Bluetooth";
        render();
        status("Подготовка Bluetooth…");
        BluetoothAdapter adapter = adapter();
        if (adapter==null) { bluetoothError("Bluetooth недоступен на телефоне"); return; }
        if (Build.VERSION.SDK_INT>=31) {
            String[] access = direct ? new String[]{android.Manifest.permission.BLUETOOTH_CONNECT}
                    : new String[]{android.Manifest.permission.BLUETOOTH_CONNECT,
                    android.Manifest.permission.BLUETOOTH_ADVERTISE};
            for (String permission : access) {
                if (checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED) {
                    systemPrompt = true;
                    requestPermissions(access,ACCESS_BT);
                    return;
                }
            }
        }
        if (!adapter.isEnabled()) {
            promptBluetooth(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE_BT);
            return;
        }
        if (direct) { registered(); return; }
        bluetooth = new BluetoothRemote(this,adapter,this);
        bluetooth.start();
    }

    private void promptBluetooth(Intent intent,int code) {
        try {
            systemPrompt = true;
            startActivityForResult(intent,code);
        } catch (ActivityNotFoundException | SecurityException e) {
            systemPrompt = false;
            bluetoothError("Телефон не разрешил настройку Bluetooth");
        }
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code!=ACCESS_BT) return;
        systemPrompt = false;
        if (results.length>0 && Arrays.stream(results).allMatch(r -> r==PackageManager.PERMISSION_GRANTED))
            openBluetooth(resumeBluetooth,receiverOnly);
        else bluetoothError("Для Bluetooth разрешите доступ к устройствам поблизости");
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code!=ENABLE_BT && code!=PAIR_BT) return;
        systemPrompt = false;
        if (code==ENABLE_BT) {
            if (result==RESULT_OK) openBluetooth(resumeBluetooth,receiverOnly);
            else bluetoothError("Bluetooth выключен");
        } else if (result<=0) bluetoothError("Видимость телефона отменена");
        else if (bluetooth!=null && !bluetooth.ready()) {
            status("На ТВ выберите телефон в списке аксессуаров");
        }
    }

    @Override public void registered() {
        BluetoothAdapter adapter = adapter();
        if (adapter==null) { bluetoothError("Bluetooth выключен"); return; }
        LinearLayout box = group(true);
        box.setPadding(dp(16),0,dp(16),dp(10));
        add(box,label(receiverOnly ? "Выберите сопряжённый ТВ с запущенным приложением «ТВ Пульт · Приёмник»."
                : "На ТВ откройте «Пульты и аксессуары» → «Добавить устройство». Включите видимость и выберите телефон на ТВ."),-1);
        Button discover = button(box,"Видимость телефона на 2 минуты",() -> {
            editor.dismiss();
            bluetooth.allowPairing();
            promptBluetooth(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120),PAIR_BT);
        });
        style(discover,true);
        if (receiverOnly) discover.setVisibility(View.GONE);
        Set<BluetoothDevice> paired;
        try { paired = adapter.getBondedDevices(); }
        catch (SecurityException e) { bluetoothError("Нет доступа к Bluetooth"); return; }
        if (!receiverOnly && !paired.isEmpty()) add(box,label("Или выберите ранее сопряжённый ТВ"),-1);
        if (receiverOnly && paired.isEmpty()) add(box,label("Сначала выполните сопряжение в настройках Bluetooth"),-1);
        for (BluetoothDevice device : paired) {
            if (resumeBluetooth && device.getAddress().equals(bluetoothAddress)) {
                status("Подключаем Bluetooth…");
                selectedHost = device;
                if (receiverOnly) connectedBluetooth(device);
                else bluetooth.connect(device);
                return;
            }
            String name = device.getName();
            button(box,(name==null ? "Устройство" : name)+" · "+device.getAddress(),() -> {
                editor.dismiss();
                status("Подключаем Bluetooth…");
                selectedHost = device;
                if (receiverOnly) connectedBluetooth(device);
                else bluetooth.connect(device);
            });
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        status("Выберите устройство Bluetooth");
        editor = new AlertDialog.Builder(this).setTitle(receiverOnly ? "Bluetooth · Приёмник" : "Bluetooth · HID").setView(scroll)
                .setNegativeButton("Отмена",(d,w) -> bluetoothError("Подключение отменено"))
                .setOnCancelListener(d -> bluetoothError("Подключение отменено"))
                .setNeutralButton("Забыть выбор",(d,w) -> {
                    prefs.edit().remove("lastBluetooth").remove("full:bt:"+bluetoothAddress)
                            .remove("apps:bt:"+bluetoothAddress).apply();
                    bluetoothAddress = "";
                    bluetoothError("Выберите телевизор");
                }).show();
    }

    @Override public void connectedBluetooth(BluetoothDevice host) {
        if (receiver!=null) return;
        selectedHost = host;
        receiver = new TvLink(host);
        bluetoothAddress = host.getAddress();
        String name = host.getName();
        bluetoothName = name==null ? "Bluetooth" : name;
        if (!receiverOnly) prefs.edit().putString("lastBluetooth",bluetoothAddress)
                .putBoolean("direct:"+bluetoothAddress,false).apply();
        full = prefs.getBoolean("full:"+deviceId(),false);
        render();
        status(receiverOnly ? "Подключаем приёмник…" : "Подключено · Bluetooth");
        loadApps(false);
    }

    @Override public void bluetoothError(String message) {
        if (active && selectedHost!=null && !receiverOnly) {
            BluetoothDevice host = selectedHost;
            disconnect();
            receiverOnly = true;
            connectedBluetooth(host);
            status("Подключаем приёмник по Bluetooth…");
            return;
        }
        disconnect();
        render();
        status(message);
    }

    private void connect(String host,boolean reset) {
        irId="";prefs.edit().remove("lastIr").apply();
        disconnect();
        bluetoothMode = false;
        prefs.edit().remove("lastBluetooth").apply();
        if (reset) retries = 0;
        powerOff = false;
        ip = host;
        full = prefs.getBoolean("full:"+deviceId(),false);
        render();
        if(bridgeMode){startBridge();return;}
        connecting = true;
        if (androidMode) {
            status("Подключение · Android TV");
            androidTv = new AndroidTv(ip,prefs.getString("pin:"+ip,null),this);
            androidTv.start();
        } else tv.connect(ip,Devices.read(prefs,ip));
    }

    @Override public String version() { return BuildConfig.VERSION_NAME; }
    @Override public void requestCode() {
        EditText code = new EditText(this);
        code.setSingleLine();
        code.setHint("6 символов с экрана ТВ");
        code.setSaveEnabled(false);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6),new InputFilter.AllCaps()});
        editor = new AlertDialog.Builder(this).setTitle("Код Android TV").setView(code)
                .setPositiveButton("Подключить",null)
                .setNegativeButton("Отмена",(d,w) -> disconnected("Сопряжение отменено"))
                .setOnCancelListener(d -> disconnected("Сопряжение отменено")).show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = code.getText().toString();
            if (!value.matches("[0-9A-Fa-f]{6}")) { code.setError("Нужно 6 символов"); return; }
            androidTv.submit(value);
            editor.dismiss();
        });
    }

    @Override public void remember(String fingerprint) {
        prefs.edit().putString("pin:"+ip,fingerprint).apply();
    }

    @Override public void connected() {
        rememberProfile("Android TV");
        retries = 0;
        connecting = false;
        prefs.edit().putString("last",ip).putBoolean("lastAndroid",true).remove("lastBridge").apply();
        status("Подключено · Android TV");
        try {
            JSONObject seen = new JSONObject(prefs.getString("seen:"+deviceId(),"{}"));
            for (Iterator<String> ids=seen.keys();ids.hasNext();) {
                String id = ids.next();
                apps.put(id,seen.optString(id,id));
            }
        } catch (JSONException ignored) {}
        restoreFavorites();
        drawApps();
    }

    @Override public void observed(String id,String label) {
        String title = label.isEmpty() ? apps.getOrDefault(id,id) : label;
        if (title.equals(apps.get(id))) return;
        apps.put(id,title);
        prefs.edit().putString("seen:"+deviceId(),new JSONObject(apps).toString()).apply();
        if (favorites.contains(id)) drawApps();
    }

    @Override public void status(String message) {
        normalStatus();
        if (!message.startsWith("Подключено ·") && !message.startsWith("Bluetooth · Приёмник"))
            state.setText(message);
    }
    @Override public void paired(String key) {
        rememberProfile("LG webOS");
        connecting = false;
        retries = 0;
        prefs.edit().putString("last",ip).putBoolean("lastAndroid",false).remove("lastBridge").apply();
        status("Подключено · LG webOS");
        if (!key.isEmpty()) {
            try { Devices.save(prefs,ip,key); }
            catch (Exception e) { status("Подключено без сохранения ключа"); }
        }
        loadApps(false);
    }
    @Override public void disconnected(String message) {
        boolean retry = active && !powerOff && retries<3 && (!connecting || retries>0)
                && !message.startsWith("Нет доступа");
        disconnect();
        status(powerOff ? "ТВ выключен" : message);
        drawApps();
        if (retry) {
            status("Восстанавливаем связь…");
            ui.postDelayed(reconnect,1000L << retries++);
        }
    }

    private void drawApps() {
        if(irMode()){shortcuts.removeAllViews();return;}
        shortcuts.removeAllViews();
        LinearLayout heading = strip(shortcuts,light ? 0 : 4);
        TextView title = label("Приложения");
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setTextColor(ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        add(heading,title,48);
        Button edit = button(heading,favorites.isEmpty() ? "Выбрать" : "Настроить",() -> {
            if (!ready()) devices();
            else if (bluetoothMode || !androidMode) loadApps(true);
            else if(bridgeMode && apps.isEmpty())status("Нет доступных источников");
            else if (apps.isEmpty()) status("Откройте нужное приложение на ТВ");
            else picker();
        });
        edit.setTextSize(14);
        edit.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        paint(edit,Color.TRANSPARENT,accent,16);
        LinearLayout line = strip(shortcuts,0);
        for (String id : favorites) {
            if (!apps.containsKey(id)) continue;
            Button shortcut = button(line,appTitle(id),() -> {
                if (bluetoothMode) {
                    if (launching || !ready()) return;
                    launching = true;
                    receiver.request(json("op","launch","id",id),reply -> {
                        launching = false;
                        if (accepted(reply)) status("Запрос запуска отправлен · "+appTitle(id));
                    });
                    return;
                }
                if(bridgeMode){if(ready())bridge.send(json("op","launch","id",id));return;}
                if (androidMode) { if (ready()) androidTv.launch(id); return; }
                if (launching) return;
                launching = true;
                tv.request("system.launcher/launch",json("id",id),reply -> {
                    launching = false;
                    status(reply==null ? "Запуск не подтверждён" : "Открыто · "+appTitle(id));
                });
            });

            shortcut.setContentDescription(appTitle(id));
            shortcut.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            shortcut.setMaxLines(1);
            int[] colors=shortcutColors(id,false);
            paint(shortcut,colors[0],colors[1],light ? 15 : 28);
            shortcut.setOnLongClickListener(v->{editColors(id);return true;});
        }
    }

    private int[] shortcutColors(String id,boolean auto){
        String key="shortcut:"+id;
        if(!auto && prefs.contains(key+":bg") && prefs.contains(key+":fg"))
            return new int[]{prefs.getInt(key+":bg",0),prefs.getInt(key+":fg",0)};
        String name=(id+" "+appTitle(id)).toLowerCase(Locale.ROOT);
        if(name.contains("youtube music")||name.contains("youtube.tv.music")||name.contains("youtube.music")||name.contains("youtubemusic"))return new int[]{0xff32131E,0xffFF8893};
        if(name.contains("youtube"))return new int[]{0xffC60818,0xffFFFFFF};
        if(name.contains("netflix"))return new int[]{0xff100E12,0xffFF4956};
        if(name.contains("кинопоиск")||name.contains("kinopoisk"))return new int[]{0xffFF702D,0xff201109};
        if(name.contains("vk видео")||name.contains("vkvideo")||name.contains("vk.video")||name.contains("вконтакте")||name.contains("vk video"))return new int[]{0xff0064D8,0xffFFFFFF};
        if(name.contains("rutube")||name.contains("рутуб"))return new int[]{0xff192231,0xffFFFFFF};
        if(name.contains("ivi")||name.contains("иви"))return new int[]{0xffB70850,0xffFFFFFF};
        if(name.contains("wink"))return new int[]{0xffFF894A,0xff231405};
        if(name.contains("okko"))return new int[]{0xff5820AA,0xffFFFFFF};
        if(name.contains("premium.start")||name.contains("start.ru")||name.contains("ru.start")||name.contains("старт"))return new int[]{0xffC6193A,0xffFFFFFF};
        if(name.contains("spotify"))return new int[]{0xff1ED760,0xff092311};
        if(name.contains("twitch"))return new int[]{0xff6C30C6,0xffFFFFFF};
        if(name.contains("prime video")||name.contains("amazon.avod"))return new int[]{0xff0F2639,0xff61D5FF};
        if(name.contains("disney"))return new int[]{0xff173B83,0xffFFFFFF};
        if(name.contains("yandex.music")||name.contains("яндекс музыка")||name.contains("яндекс.музыка"))return new int[]{0xffFFDD45,0xff191204};
        if(name.contains("yandex.browser")||name.contains("яндекс браузер"))return new int[]{0xffFFF1EB,0xffB71900};
        if(name.contains("tcl.browser")||name.contains("browsehere"))return new int[]{0xff116357,0xffFFFFFF};
        if(name.contains("odinbrowser")||name.contains("hi browser"))return new int[]{0xff234A98,0xffFFFFFF};
        if(name.contains("google play")||name.contains("android.vending"))return new int[]{0xffE5F6F1,0xff02584D};
        if(name.contains("settings")||name.contains("настройки"))return new int[]{0xff394451,0xffFFFFFF};
        if(name.contains("telegram"))return new int[]{0xff106491,0xffFFFFFF};
        if(name.contains("кион")||name.contains("kion"))return new int[]{0xff31223B,0xffEBB4FF};
        if(name.contains("смотрим")||name.contains("smotrim"))return new int[]{0xff174A96,0xffFFFFFF};
        int[] palette={0xffA9E9DA,0xffFBBD9F,0xffCEC0FA,0xffA9D4FF,0xffF4CCDA,0xffF6DE91,0xffA2DFEF,0xffC7EBAC};
        int index=0;
        for(byte b:id.getBytes(java.nio.charset.StandardCharsets.UTF_8))index=(index*31+(b&255))%palette.length;
        return new int[]{palette[index],0xff17202D};
    }
    private void editColors(String id){
        String key="shortcut:"+id;
        LinearLayout box=group(true);
        box.setPadding(dp(16),dp(10),dp(16),dp(12));
        Button sample=button(box,appTitle(id),()->{});
        sample.setClickable(false);
        int[] pair=shortcutColors(id,false);
        EditText[] fields=new EditText[2];
        TextView warning=label("");
        boolean[] reset={false};
        Runnable preview=()->{
            paint(sample,pair[0],pair[1],16);
            double a=Color.luminance(pair[0]),b=Color.luminance(pair[1]);
            warning.setText((Math.max(a,b)+.05)/(Math.min(a,b)+.05)<4.5?"Название может быть трудно прочитать":"");
        };
        int[] swatches={0xff101318,0xffffffff,0xff858e99,0xffd10c22,0xffff732e,0xffffcf4a,
                        0xff86ebbf,0xff0f765d,0xff70bcff,0xff1061cb,0xff7443cf,0xffee569c};
        for(int i=0;i<2;i++){
            int n=i;
            LinearLayout header=row(box);
            TextView title=label(i==0?"Фон кнопки":"Название");
            title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            add(header,title,44);
            EditText field=fields[i]=new EditText(this);
            field.setSingleLine();
            field.setTextSize(15);
            field.setHint("#RRGGBB");
            field.setText(String.format(Locale.ROOT,"#%06X",pair[n]&0xffffff));
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7),new InputFilter.AllCaps()});
            field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setSelectAllOnFocus(true);
            add(header,field,48);
            field.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence t,int a,int b,int c){}
                public void onTextChanged(CharSequence t,int a,int b,int c){}
                public void afterTextChanged(Editable t){
                    reset[0]=false;
                    if(t.toString().matches("#?[0-9a-fA-F]{6}")){
                        pair[n]=Color.parseColor("#"+t.toString().replace("#",""));
                        field.setError(null);
                        preview.run();
                    }
                }
            });
            LinearLayout line=null;
            for(int j=0;j<swatches.length;j++){
                if(j%6==0)line=strip(box,0);
                int color=swatches[j];
                String hex=String.format(Locale.ROOT,"#%06X",color&0xffffff);
                Button chip=button(line,"",()->field.setText(hex));
                chip.setContentDescription((n==0?"Фон ":"Текст ")+hex);
                paint(chip,color,ink,12);
                chip.getLayoutParams().height=dp(36);
            }
        }
        add(box,warning,-1);
        preview.run();
        button(box,"Вернуть автоцвета",()->{
            int[] defaults=shortcutColors(id,true);
            for(int i=0;i<2;i++)fields[i].setText(String.format(Locale.ROOT,"#%06X",defaults[i]&0xffffff));
            reset[0]=true;
        });
        ScrollView scroll=new ScrollView(this);
        scroll.addView(box);
        editor=new AlertDialog.Builder(this).setTitle("Цвета ярлыка").setView(scroll)
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            for(EditText f:fields)if(!f.getText().toString().matches("#?[0-9A-Fa-f]{6}")){
                f.setError("Введите 6 цифр или букв A–F");f.requestFocus();return;
            }
            SharedPreferences.Editor edit=prefs.edit();
            if(reset[0])edit.remove(key+":bg").remove(key+":fg");
            else edit.putInt(key+":bg",pair[0]).putInt(key+":fg",pair[1]);
            edit.apply();
            editor.dismiss();
            drawApps();
        });
    }

    private String appTitle(String id) {
        String title = apps.getOrDefault(id,id);
        if (!title.equals(id)) return title;
        return switch (id) {
            case "com.google.android.tv.remote.service" -> "Пульт Android TV";
            case "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx" -> "Главный экран";
            case "com.google.android.youtube.tv" -> "YouTube";
            case "com.netflix.ninja" -> "Netflix";
            case "com.android.tv.settings" -> "Настройки ТВ";
            case "app.remote.receiver" -> "ТВ Пульт · Приёмник";
            default -> {
                String last = id.substring(id.lastIndexOf('.')+1).replace('_',' ');
                yield last.isEmpty() ? id : Character.toUpperCase(last.charAt(0))+last.substring(1);
            }
        };
    }

    private boolean loading;
    private boolean accepted(JSONObject response) {
        receiverAvailable = response!=null;
        if (response==null) {
            status("Проверьте «ТВ Пульт · Приёмник» на ТВ");
            return false;
        }
        if (!response.optBoolean("ok")) {
            status(response.optString("error","Команда отклонена"));
            return false;
        }
        if (response.has("volume")) volume(response.optInt("volume"),response.optBoolean("muted"));
        return true;
    }

    private void loadApps(boolean edit) {
        if (loading) { status("Загружаем приложения…"); return; }
        loading = true;
        if (bluetoothMode) {
            if (edit) status("Загружаем приложения по Bluetooth…");
            receiver.request(json("op","apps"),reply -> {
                loading = false;
                if (accepted(reply)) {
                    if (reply.optBoolean("liveKeyboard") && !focusSupported) {
                        focusSupported = true;
                        ui.post(checkFocus);
                    }
                    if (receiverOnly) prefs.edit().putString("lastBluetooth",bluetoothAddress)
                            .putBoolean("direct:"+bluetoothAddress,true).apply();
                    status("Bluetooth · Приёмник подключён");
                    catalog(reply.optJSONArray("apps"),edit);
                } else if (receiverOnly && reply==null) {
                    bluetoothError("Нет связи с приёмником Bluetooth");
                } else if (reply==null && edit) {
                    editor = new AlertDialog.Builder(this).setTitle("Приёмник Android TV")
                            .setMessage("Установите «ТВ Пульт · Приёмник» на телевизор. Выберите этот телефон и включите службу в специальных возможностях ТВ.")
                            .setPositiveButton("Повторить",(d,w) -> { if (ready() && bluetoothMode) loadApps(true); })
                            .setNegativeButton("Закрыть",null).show();
                } else if (reply==null) status("Bluetooth · Базовые кнопки");
            });
            return;
        }
        tv.request("com.webos.applicationManager/listLaunchPoints",json(),reply -> {
            JSONArray items = reply==null ? null : reply.optJSONArray("launchPoints");
            if (items!=null) catalog(items,edit);
            else tv.request("com.webos.applicationManager/listApps",json(),fallback ->
                    catalog(fallback==null ? null : fallback.optJSONArray("apps"),edit));
        });
    }

    private void catalog(JSONArray items,boolean edit) {
        loading = false;
        if (items==null) { status("ТВ не передал список приложений"); return; }
        apps.clear();
        for (int i=0;i<items.length();i++) {
            JSONObject item = items.optJSONObject(i);
            if (item==null || !item.optBoolean("visible",true)) continue;
            String id = item.optString("id","");
            String title = item.optString("title","");
            if (!id.isEmpty() && !title.isEmpty()) apps.put(id,title);
        }
        restoreFavorites();
        drawApps();
        if (apps.isEmpty()) status("Нет доступных приложений");
        else if (edit) picker();
        else if (!bluetoothMode && !bridgeMode) status("Подключено · LG webOS");
    }

    private void restoreFavorites() {
        favorites.clear();
        try {
            JSONArray saved = new JSONArray(prefs.getString("apps:"+deviceId(),"[]"));
            for (int i=0;i<saved.length();i++) {
                String id = saved.optString(i);
                if (apps.containsKey(id)) favorites.add(id);
            }
        } catch (JSONException ignored) {}
    }

    private void picker() {
        ArrayList<String> selection = new ArrayList<>(favorites);
        LinearLayout box = group(true);
        EditText search = new EditText(this);
        box.setPadding(dp(16),dp(8),dp(16),0);
        if (androidMode && !bluetoothMode && !bridgeMode) add(box,label("Откройте приложение на ТВ, затем обновите этот список."),-1);
        search.setHint("Поиск по названию");
        search.setSingleLine();
        add(box,search,52);
        LinearLayout list = group(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        add(box,scroll,-1);
        Runnable refresh = new Runnable() {
          @Override public void run() {
            list.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (String id : apps.keySet()) {
                String name = appTitle(id);
                if (!name.toLowerCase(Locale.ROOT).contains(query)) continue;
                int index = selection.indexOf(id);
                Button choice = button(list,(index<0 ? "＋ " : (index+1)+" · ")+name,() -> {
                    if (!selection.remove(id)) {
                        if (selection.size()==4) {
                            Toast.makeText(MainActivity.this,"Сначала снимите одну отметку",Toast.LENGTH_SHORT).show();
                            return;
                        }
                        selection.add(id);
                    }
                    run();
                });
                style(choice,index>=0);
            }
          }
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable s) { refresh.run(); }
        });
        refresh.run();
        editor = new AlertDialog.Builder(this).setTitle("До 4 приложений").setView(box)
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w) -> {
                    favorites.clear();
                    favorites.addAll(selection);
                    prefs.edit().putString("apps:"+deviceId(),new JSONArray(selection).toString()).apply();
                    drawApps();
                }).show();
    }

    private void pollFocus() {
        if (!active || !focusSupported || receiver==null) return;
        if (held!=null || receiver.busy() || (cursor!=null&&cursor.busy()) || (typing!=null && typing.sending)) {
            ui.postDelayed(checkFocus,350);
            return;
        }
        receiver.request(json("op","focus"),reply -> {
            if (reply==null) {
                focusSupported = false;
                if (typing!=null) typing.close();
                if (receiverOnly) bluetoothError("Потеряна связь с приёмником");
                else receiverAvailable = false;
                return;
            }
            int field = reply.optInt("field");
            if (field!=lastField) {
                if (typing!=null && typing.target!=field) typing.close();
                if (field==0 || hasWindowFocus()) {
                    lastField = field;
                    if (field!=0) keyboardFocus(field);
                }
            }
            if (focusSupported) ui.postDelayed(checkFocus,typing==null ? 700 : 450);
        });
    }

    @Override public void keyboardFocus(int field) {
        if (!active || !ready() || typing!=null || !hasWindowFocus() ||
                (editor!=null && editor.isShowing())) return;
        keyboard();
    }

    private void keyboard() {
        if(irMode()){devices();return;}
        if(bridgeMode){status("В режиме моста клавиатура недоступна");return;}
        if (!ready()) { devices(); return; }
        if (typing!=null) return;
        if (receiverOnly && focusSupported && lastField==0) {
            status("Сначала выберите поле ввода на ТВ");
            return;
        }
        stopRepeat();
        typing = new LiveKeyboard();
        typing.show();
    }

    private final class LiveKeyboard {
        final boolean link = bluetoothMode && (receiverOnly || (receiverAvailable && (!focusSupported || lastField!=0)));
        final int target = link ? lastField : 0;
        final EditText input = new EditText(MainActivity.this);
        final TextView hint = label(link ? "Ввод сразу заменяет текст в поле на ТВ" :
                bluetoothMode ? "Выберите английскую раскладку US на ТВ" : "Введите текст для активного поля на ТВ");
        final Runnable update = this::flush;
        AlertDialog dialog;
        Button enter;
        String sent = "";
        boolean sending, submitting;

        void show() {
            LinearLayout box = group(true);
            box.setPadding(dp(18),dp(10),dp(18),dp(14));
            add(box,hint,-1);
            input.setSingleLine();
            input.setHint("Поиск или текст");
            input.setSaveEnabled(false);
            input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            input.setTextColor(ink);
            input.setHintTextColor(muted);
            add(box,input,56);
            LinearLayout actions = row(box);
            button(actions,"Очистить",() -> input.setText(""));
            enter = button(actions,"Ввод на ТВ",this::submit);
            style(enter,true);
            input.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
                public void onTextChanged(CharSequence s,int start,int before,int count) {}
                public void afterTextChanged(Editable value) {
                    if (typing!=LiveKeyboard.this) return;
                    ui.removeCallbacks(update);
                    ui.postDelayed(update,85);
                }
            });
            input.setOnEditorActionListener((view,action,event) -> {
                if (event!=null && event.getAction()!=KeyEvent.ACTION_DOWN) return true;
                submit();
                return true;
            });
            dialog = new AlertDialog.Builder(MainActivity.this).setTitle("Клавиатура").setView(box)
                    .setNegativeButton("Закрыть",null).create();
            editor = dialog;
            dialog.setOnDismissListener(d -> dispose());
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            input.requestFocus();
            dialog.show();
        }

        void close() {
            dispose();
            dialog.dismiss();
        }

        private void dispose() {
            if (typing!=this) return;
            typing = null;
            ui.removeCallbacks(update);
            if (bluetooth!=null) bluetooth.stopTyping();
            sent = "";
            input.getText().clear();
        }

        void submit() {
            if (submitting || typing!=this) return;
            submitting = true;
            enter.setEnabled(false);
            ui.removeCallbacks(update);
            flush();
        }

        void failed(String reason) {
            if (typing!=this) return;
            submitting = sending = false;
            enter.setEnabled(true);
            hint.setText(reason);
        }

        void delivered(String value) {
            if (typing!=this) return;
            sending = false;
            sent = value;
            hint.setText("Текст передан на ТВ");
            if (submitting || !value.contentEquals(input.getText())) {
                ui.removeCallbacks(update);
                ui.post(update);
            }
        }

        private void sendToReceiver(String value,boolean confirm) {
            JSONObject request = json("op",confirm ? "submit" : "text");
            try {
                if (target!=0) request.put("field",target);
                if (!confirm) request.put("text",value);
            } catch (JSONException e) { throw new IllegalStateException(e); }
            receiver.request(request,reply -> {
                if (typing!=this) return;
                if (reply==null) failed("Проверьте связь с ТВ");
                else if (!reply.optBoolean("ok")) failed(reply.optString("error","ТВ отклонил ввод"));
                else if (confirm) close();
                else delivered(value);
            });
        }

        private void flush() {
            if (typing!=this || sending || !ready()) return;
            String value = input.getText().toString();
            boolean confirm = sent.equals(value);
            if (confirm && !submitting) return;
            sending = true;
            if (link && (focusSupported || !confirm)) {
                sendToReceiver(value,confirm);
            } else if (confirm) {
                if (bluetoothMode || androidMode) press("RETURN");
                else tv.command("com.webos.service.ime/sendEnterKey",json());
                close();
            } else if (!bluetoothMode && !androidMode) {
                tv.request("com.webos.service.ime/insertText",json("text",value,"replace",true),reply -> {
                    if (reply!=null) delivered(value);
                    else failed("ТВ отклонил ввод");
                });
            } else {
                editSuffix(value);
            }
        }

        // Key-based transports edit the tail, including corrections made by the phone IME.
        private void editSuffix(String value) {
            int prefix = 0;
            while (prefix<sent.length() && prefix<value.length() &&
                    sent.codePointAt(prefix)==value.codePointAt(prefix))
                prefix += Character.charCount(sent.codePointAt(prefix));
            String suffix = value.substring(prefix);
            if (bluetoothMode && !suffix.matches("[ -~]*")) {
                failed("Для кириллицы выберите Bluetooth с приёмником или Wi-Fi");
                return;
            }
            for (int i=sent.codePointCount(prefix,sent.length()); i>0; i--) press("DELETE");
            if (suffix.isEmpty()) delivered(value);
            else if (bluetoothMode) bluetooth.type(suffix,ok -> {
                if (ok) delivered(value);
                else failed("Проверьте раскладку ТВ");
            });
            else if (androidTv.text(suffix)) delivered(value);
            else failed("ТВ не поддерживает ввод текста");
        }
    }
}

