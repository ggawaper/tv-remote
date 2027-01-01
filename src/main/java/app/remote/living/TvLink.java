package app.remote.living;

import android.bluetooth.*;
import android.os.*;
import app.remote.link.Wire;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

final class TvLink {
    private final BluetoothDevice host;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile BluetoothSocket socket;
    private volatile boolean closed;
    private int sequence;

    TvLink(BluetoothDevice host) { this.host = host; }

    private void drop() {
        BluetoothSocket old = socket;
        socket = null;
        if (old!=null) {
            try { old.close(); } catch (IOException ignored) {}
        }
    }

    void close() {
        closed = true;
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        drop();
    }

    private JSONObject exchange(JSONObject request) throws IOException,JSONException {
        BluetoothSocket link = socket;
        if (link==null) {
            link = host.createRfcommSocketToServiceRecord(Wire.SERVICE);
            socket = link;
            if (closed) throw new IOException();
            link.connect();
        }
        Wire.write(link.getOutputStream(),request);
        return Wire.read(link.getInputStream());
    }

    private boolean busy;
    private boolean checkingFocus;
    private Runnable deferred;

    boolean busy() { return busy; }

    private void complete(Consumer<JSONObject> result,JSONObject response) {
        busy = checkingFocus = false;
        Runnable next = deferred;
        deferred = null;
        result.accept(response);
        if (!closed && next!=null && response!=null) next.run();
    }

    void request(JSONObject request,Consumer<JSONObject> result) {
        if (!closed && checkingFocus && deferred==null) {
            deferred = () -> request(request,result);
            return;
        }
        if (closed || busy) {
            result.accept(WebOs.json("error","Дождитесь ответа ТВ и повторите"));
            return;
        }
        busy = true;
        checkingFocus = "focus".equals(request.optString("op"));
        int call = ++sequence;
        Runnable timeout = () -> {
            sequence++;
            drop();
            complete(result,null);
        };
        ui.postDelayed(timeout,10000);
        worker.execute(() -> {
            JSONObject reply;
            try { reply = exchange(request); }
            catch (IOException | JSONException | SecurityException e) {
                if (!closed) android.util.Log.w("TvLink","Bluetooth transport failed",e);
                drop();
                reply = null;
            }
            JSONObject response = reply;
            ui.post(() -> {
                if (closed || sequence!=call) return;
                ui.removeCallbacks(timeout);
                complete(result,response);
            });
        });
    }
}
