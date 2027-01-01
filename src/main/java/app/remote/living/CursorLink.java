package app.remote.living;

import android.os.*;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import okhttp3.*;
import org.json.JSONObject;
import static app.remote.living.WebOs.json;

// Only one command in flight. Consecutive moves can replace each other;
// a tap always carries the exact position at the moment it was made.
final class CursorLink {
    private static final OkHttpClient HTTP=new OkHttpClient.Builder()
            .followRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(4,TimeUnit.SECONDS).build();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ArrayDeque<JSONObject> queue=new ArrayDeque<>();
    private final TvLink bluetooth;
    private final String origin;
    private String token;
    private final Consumer<JSONObject> result;
    private boolean sending,closed;
    private Call call;

    CursorLink(TvLink bluetooth,String ip,String token,Consumer<JSONObject> result){
        this.bluetooth=bluetooth;
        this.origin="http://"+ip+":8787";
        this.token=token;
        this.result=result;
    }
    boolean busy(){return sending || !queue.isEmpty();}
    void close(){
        closed=true;
        queue.clear();
        ui.removeCallbacksAndMessages(null);
        if(call!=null)call.cancel();
    }
    void send(JSONObject command){
        if(closed)return;
        String action=command.optString("action");
        if("hide".equals(action))queue.clear();
        if("move".equals(action)&&!queue.isEmpty()&&"move".equals(queue.peekLast().optString("action")))
            queue.removeLast();
        if(queue.size()<8)queue.addLast(command);
        pump();
    }
    private void pump(){
        if(closed||sending||queue.isEmpty())return;
        if(bluetooth!=null&&bluetooth.busy()){
            ui.removeCallbacksAndMessages(null);
            ui.postDelayed(this::pump,20);
            return;
        }
        JSONObject next=queue.removeFirst();
        sending=true;
        if(bluetooth!=null){bluetooth.request(next,this::done);return;}
        Request req=new Request.Builder().url(origin+"/api").header("Origin",origin)
                .header("X-Remote-Token",token==null?"":token)
                .post(RequestBody.create(MediaType.parse("application/json"),
                        next.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))).build();
        call=HTTP.newCall(req);
        call.enqueue(new Callback(){
            public void onFailure(Call c,java.io.IOException e){ui.post(()->done(null));}
            public void onResponse(Call c,Response response){
                try(Response r=response){
                    JSONObject reply=new JSONObject(r.body().string());
                    ui.post(()->done(reply));
                }catch(Exception e){ui.post(()->done(null));}
            }
        });
    }
    private void done(JSONObject reply){
        if(closed)return;
        sending=false;
        if(reply==null||!reply.optBoolean("ok"))queue.clear();
        if(reply!=null&&reply.has("token"))token=reply.optString("token");
        result.accept(reply==null?json("error","Нет связи с приёмником ТВ"):reply);
        pump();
    }
}
