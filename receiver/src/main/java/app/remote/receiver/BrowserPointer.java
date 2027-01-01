package app.remote.receiver;

import android.accessibilityservice.AccessibilityService;
import java.io.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.*;

final class BrowserPointer {
    private final AccessibilityService service;
    private final WindowManager wm;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable timeout=this::hide;
    private final View arrow;
    private final WindowManager.LayoutParams layout;
    private final Point screen=new Point();
    private long checked;
    private String browser="";
    private boolean shown;
    void close(){hide();}

    BrowserPointer(AccessibilityService context) {
        service=context;
        wm=service.getSystemService(WindowManager.class);
        int size=Math.round(32*context.getResources().getDisplayMetrics().density);
        layout=new WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        layout.gravity=Gravity.TOP|Gravity.LEFT;
        arrow=new View(context) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path path=new Path();
            {
                path.moveTo(2,2); path.lineTo(24,16); path.lineTo(15,18);
                path.lineTo(21,27); path.lineTo(16,30); path.lineTo(10,20);
                path.lineTo(3,27); path.close();
                paint.setStrokeJoin(Paint.Join.ROUND);
            }
            @Override protected void onDraw(Canvas c) {
                c.scale(size/32f,size/32f);
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xff94f3cf);c.drawPath(path,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);
                paint.setColor(0xff0a1317);c.drawPath(path,paint);
            }
        };
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void windowChanged(CharSequence pkg) {
        checked=0;
        if(shown && !browser.contentEquals(pkg==null?"":pkg)) hide();
    }
    void hide() {
        timer.removeCallbacks(timeout);
        if(shown) {wm.removeViewImmediate(arrow);shown=false;}
        checked=0;
    }
    private boolean browserVisible(boolean refresh) {
        long now=SystemClock.uptimeMillis();
        if(!refresh && shown && checked!=0 && now-checked<250) return true;
        AccessibilityNodeInfo root=service.getRootInActiveWindow();
        browser=root==null?"":String.valueOf(root.getPackageName());
        checked=now;
        return switch(browser) {
            case "com.yandex.browser.tv","com.tcl.browser","com.hisense.odinbrowser","com.android.chrome","org.mozilla.firefox" -> true;
            default -> false;
        };
    }
    private float coord(JSONObject req,String key,int dimension) throws JSONException {
        return (float)Math.max(1,Math.min(dimension-2,req.getDouble(key)*dimension));
    }
    JSONObject perform(JSONObject req) throws JSONException {
        String action=req.getString("action");
        JSONObject reply=new JSONObject();
        if(action.equals("hide")){hide();return reply.put("ok",true);}
        if(!browserVisible(!action.equals("move"))){
            hide();return reply.put("error","Сначала откройте браузер на ТВ");
        }
        wm.getDefaultDisplay().getRealSize(screen);
        float x=coord(req,"x",screen.x), y=coord(req,"y",screen.y);
        layout.x=Math.round(x-layout.width/16f);
        layout.y=Math.round(y-layout.height/16f);
        if(!shown){wm.addView(arrow,layout);shown=true;}
        else wm.updateViewLayout(arrow,layout);
        timer.removeCallbacks(timeout);
        timer.postDelayed(timeout,12000);
        float a=x,b=y;
        switch(action){
            case "move","click","hold" -> {}
            case "scroll" -> {
                float dy=(float)Math.max(-0.55,Math.min(0.55,req.getDouble("dy")))*screen.y;
                float start=Math.max(screen.y*.19f,Math.min(screen.y*.85f,y-dy/2));
                float end=Math.max(screen.y*.14f,Math.min(screen.y*.92f,start+dy));
                b=start;y=end;
            }
            case "drag" -> {
                a=coord(req,"fromX",screen.x);b=coord(req,"fromY",screen.y);
            }
            default -> {return reply.put("error","Неизвестный жест");}
        }
        try{
            DataOutputStream out=PointerProvider.output;
            if(out==null)throw new IOException();
            out.writeUTF(action);
            out.writeShort(Math.round(x));out.writeShort(Math.round(y));
            out.writeShort(Math.round(a));out.writeShort(Math.round(b));
            out.writeBoolean(false);
            out.flush();
        }catch(IOException e){
            hide();
            android.util.Log.w("TVMouse","Local pointer unavailable",e);
            return reply.put("error","Запустите помощник мыши на ТВ с компьютера");
        }
        return reply.put("ok",true);
    }
}


