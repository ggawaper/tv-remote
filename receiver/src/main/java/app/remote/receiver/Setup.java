package app.remote.receiver;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import java.util.Set;

public class Setup extends Activity {
    private LinearLayout panel;
    private SharedPreferences prefs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("receiver",MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int edge = (int)(36*getResources().getDisplayMetrics().density);
        panel.setPadding(edge,edge/2,edge,edge);
        panel.setBackgroundColor(0xff15191e);
        scroll.addView(panel);
        setContentView(scroll);
    }

    private void label(String message,int size) {
        TextView view = new TextView(this);
        view.setTextColor(size>20 ? 0xff94f3cf : Color.WHITE);
        view.setTextSize(size);
        view.setText(message);
        view.setPadding(0,8,0,12);
        panel.addView(view);
    }

    private void action(String name,Runnable task) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(name);
        button.setOnClickListener(v -> task.run());
        panel.addView(button);
    }

    private void settings(String screen) {
        try { startActivity(new Intent(screen)); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    @Override protected void onResume() {
        super.onResume();
        showSetup();
    }

    @Override protected void onPause() {
        WebRemote.pin=null;
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        showSetup();
    }

    private void showSetup() {
        panel.removeAllViews();
        label("ТВ Пульт   /   Wi-Fi",26);
        action("Специальные возможности",() -> settings(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        if (prefs.contains("web")) {
            WebRemote.pin=WebRemote.newPin();
            label(WebRemote.address()+"     Код  "+WebRemote.pin,22);
            label("Код действует, пока открыт этот экран. "+WebRemote.status,16);
            action("Отключить Wi-Fi пульт и отозвать доступ",() -> {
                WebRemote.pin=null;
                prefs.edit().remove("web").apply();
                showSetup();
            });
        } else {
            label("Включите службу «ТВ Пульт · Bluetooth» выше. Пульт по Wi-Fi работает без сопряжения Bluetooth. Используйте только доверенную сеть, соединение HTTP без шифрования.",16);
            action("Включить Wi-Fi пульт",() -> {
                prefs.edit().putString("web",java.util.UUID.randomUUID().toString()).apply();
                showSetup();
            });
        }
        label("ТВ Пульт   /   Bluetooth",26);
        label("Сопрягите телефон с ТВ как клавиатуру. Выберите его здесь и включите службу «ТВ Пульт · Bluetooth» в специальных возможностях.",17);
        if (Build.VERSION.SDK_INT>=31 &&
                checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED) {
            action("Разрешить доступ к Bluetooth",() -> requestPermissions(
                    new String[]{android.Manifest.permission.BLUETOOTH_CONNECT},1));
            return;
        }
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager==null ? null : manager.getAdapter();
        if (adapter==null || !adapter.isEnabled()) {
            action("Включить Bluetooth в настройках",() -> settings(Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }
        String selected = prefs.getString("phone","");
        if (!selected.isEmpty()) {
            label("Разрешён телефон "+selected+"     ·     "+Receiver.state,17);
            action("Отключить доступ телефона",() -> {
                prefs.edit().remove("phone").apply();
                showSetup();
            });
        }
        label(getString(R.string.explanation),15);
        action("Обновить список и состояние",this::showSetup);
        Set<BluetoothDevice> paired = adapter.getBondedDevices();
        if (paired.isEmpty()) action("Открыть Bluetooth",() -> settings(Settings.ACTION_BLUETOOTH_SETTINGS));
        for (BluetoothDevice phone : paired) {
            String address = phone.getAddress();
            String title = (phone.getName()==null ? "Устройство" : phone.getName())+" · "+address;
            action(title,() -> new AlertDialog.Builder(this).setTitle("Разрешить управление?")
                    .setMessage(title+" сможет получать список приложений, запускать их и вводить текст.")
                    .setNegativeButton("Отмена",null).setPositiveButton("Разрешить",(d,w) -> {
                        prefs.edit().putString("phone",address).apply();
                        showSetup();
                    }).show());
        }
    }
}
