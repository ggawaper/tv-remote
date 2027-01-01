package app.remote.living;

import android.annotation.*;
import android.bluetooth.*;
import android.content.Context;
import android.os.*;
import java.util.function.Consumer;

@TargetApi(28)
@SuppressLint("MissingPermission")
final class BluetoothRemote implements BluetoothProfile.ServiceListener {
    interface Events {
        void registered();
        void connectedBluetooth(BluetoothDevice host);
        void bluetoothError(String message);
    }
    private final Context context;
    private final BluetoothAdapter adapter;
    private final Events events;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private BluetoothHidDevice hid;
    private BluetoothDevice selected, host;
    private boolean closed, advertising, registrationRequested;
    private final Runnable timeout = () -> fail("Bluetooth не отвечает. Проверьте поддержку HID");

    BluetoothRemote(Context context,BluetoothAdapter adapter,Events events) {
        this.context = context;
        this.adapter = adapter;
        this.events = events;
    }

    void start() {
        ui.postDelayed(timeout,10000);
        try {
            if (!adapter.getProfileProxy(context,this,BluetoothProfile.HID_DEVICE))
                fail("Телефон не поддерживает режим Bluetooth-клавиатуры");
        } catch (RuntimeException e) { fail("Не удалось открыть Bluetooth HID"); }
    }

    private void fail(String message) {
        if (!closed) events.bluetoothError(message);
    }

    @Override public void onServiceConnected(int profile,BluetoothProfile proxy) {
        if (closed) { adapter.closeProfileProxy(profile,proxy); return; }
        hid = (BluetoothHidDevice)proxy;
        BluetoothHidDeviceAppSdpSettings settings = new BluetoothHidDeviceAppSdpSettings(
                "TV Remote","TV keyboard and media controls","TV Remote",
                BluetoothHidDevice.SUBCLASS1_KEYBOARD,HidReport.DESCRIPTOR);
        try {
            registrationRequested = hid.registerApp(settings,null,null,context.getMainExecutor(),callback);
            if (!registrationRequested)
                fail("Профиль Bluetooth-клавиатуры недоступен");
        } catch (RuntimeException e) { fail("Не удалось зарегистрировать пульт"); }
    }
    @Override public void onServiceDisconnected(int profile) {
        hid = null;
        fail("Bluetooth отключён");
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice plugged,boolean available) {
            if (closed) return;
            if (!available) { fail("Профиль Bluetooth отключён"); return; }
            ui.removeCallbacks(timeout);
            events.registered();
        }

        @Override public void onConnectionStateChanged(BluetoothDevice device,int state) {
            if (closed || hid==null) return;
            if (state==BluetoothProfile.STATE_CONNECTED) {
                if (!advertising && !device.equals(selected)) {
                    try { hid.disconnect(device); } catch (SecurityException ignored) {}
                    return;
                }
                advertising = false;
                host = selected = device;
                ui.removeCallbacks(timeout);
                if (release()) events.connectedBluetooth(device);
            } else if (state==BluetoothProfile.STATE_DISCONNECTED && device.equals(selected)) {
                fail("Соединение Bluetooth прервано");
            }
        }

        @Override public void onGetReport(BluetoothDevice device,byte type,byte id,int size) {
            if (closed || hid==null || !device.equals(host)) return;
            try {
                if (type==BluetoothHidDevice.REPORT_TYPE_INPUT && (id==1 || id==2))
                    hid.replyReport(device,type,id,new byte[id==1 ? 8 : 2]);
                else hid.reportError(device,BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
            } catch (SecurityException e) { fail("Нет доступа к Bluetooth"); }
        }
    };

    void allowPairing() {
        advertising = true;
        ui.postDelayed(timeout,125000);
    }

    void connect(BluetoothDevice device) {
        selected = device;
        ui.postDelayed(timeout,15000);
        try {
            if (hid.getConnectionState(device)==BluetoothProfile.STATE_CONNECTED)
                callback.onConnectionStateChanged(device,BluetoothProfile.STATE_CONNECTED);
            else if (!hid.connect(device)) fail("Откройте настройки Bluetooth на ТВ и выберите телефон");
        } catch (RuntimeException e) { fail("Не удалось подключиться к ТВ"); }
    }

    boolean ready() { return !closed && host!=null; }

    private boolean report(int id,byte[] data) {
        if (!ready()) return false;
        try {
            if (hid.sendReport(host,id,data)) return true;
        } catch (SecurityException ignored) {}
        fail("Не удалось отправить команду по Bluetooth");
        return false;
    }

    private boolean tap(HidReport key) {
        return key!=null && report(key.id,key.data) && report(key.id,new byte[key.data.length]);
    }

    void key(String name) { tap(HidReport.key(name)); }
    private boolean release() {
        return report(HidReport.KEYBOARD,new byte[8]) && report(HidReport.MEDIA,new byte[2]);
    }

    void type(String text,Consumer<Boolean> done) {
        for (int i=0;i<text.length();i++) {
            if (HidReport.character(text.charAt(i))==null) { done.accept(false); return; }
        }
        ui.post(new Runnable() {
            int index;
            public void run() {
                if (!tap(HidReport.character(text.charAt(index++)))) return;
                if (index<text.length()) ui.postDelayed(this,45);
                else done.accept(true);
            }
        });
    }

    void stopTyping() {
        if (ready()) ui.removeCallbacksAndMessages(null);
    }

    void close() {
        closed = true;
        ui.removeCallbacksAndMessages(null);
        if (hid==null) return;
        try {
            if (host!=null) {
                hid.sendReport(host,1,new byte[8]);
                hid.sendReport(host,2,new byte[2]);
                hid.disconnect(host);
            }
            if (registrationRequested) hid.unregisterApp();
        } catch (SecurityException ignored) {}
        adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE,hid);
        hid = null;
    }
}
