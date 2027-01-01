package app.remote.receiver;

import android.os.SystemClock;
import android.view.*;
import java.io.*;
import java.lang.reflect.Method;

// Started explicitly by start-mouse.ps1 as the paired ADB shell user.
// Only pointer gestures and the fixed TV buttons from RemoteKeys are accepted.
public final class MouseHelper {
    private final Object manager;
    private final Method inject;
    private MouseHelper() throws Exception {
        Class<?> type=Class.forName(android.os.Build.VERSION.SDK_INT>=34?
                "android.hardware.input.InputManagerGlobal":"android.hardware.input.InputManager");
        manager=type.getMethod("getInstance").invoke(null);
        inject=type.getMethod("injectInputEvent",InputEvent.class,int.class);
    }
    private void button(String name) throws Exception {
        int code=RemoteKeys.code(name);
        if(code==KeyEvent.KEYCODE_UNKNOWN)return;
        long start=SystemClock.uptimeMillis();
        for(int action:new int[]{KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP}){
            KeyEvent key=new KeyEvent(start,SystemClock.uptimeMillis(),action,code,0,0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_DPAD);
            if(!(Boolean)inject.invoke(manager,key,0))android.util.Log.w("TVMouse","TV key rejected");
        }
    }
    private void event(int action,int x,int y,long start,boolean touch,float scroll) throws Exception {
        MotionEvent.PointerProperties p=new MotionEvent.PointerProperties();
        p.id=0;
        p.toolType=touch?MotionEvent.TOOL_TYPE_FINGER:MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords c=new MotionEvent.PointerCoords();
        c.x=x; c.y=y;
        boolean down=action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_MOVE;
        c.pressure=down?1:0; c.size=1;
        if(scroll!=0)c.setAxisValue(MotionEvent.AXIS_VSCROLL,scroll);
        MotionEvent e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,1,
                new MotionEvent.PointerProperties[]{p},new MotionEvent.PointerCoords[]{c},
                0,0,1,1,0,0,
                touch?InputDevice.SOURCE_TOUCHSCREEN:InputDevice.SOURCE_MOUSE,0);
        try {
            if(!(Boolean)inject.invoke(manager,e,0))throw new IOException("Mouse event rejected");
        } finally {e.recycle();}
    }
    private void perform(String op,int x,int y,int a,int b,boolean touch) throws Exception {
        long start=SystemClock.uptimeMillis();
        if(op.equals("move")){
            if(!touch)event(MotionEvent.ACTION_HOVER_MOVE,x,y,start,false,0);
            return;
        }
        boolean swipe=op.equals("scroll")||op.equals("drag");
        if(!swipe&&!op.equals("click")&&!op.equals("hold"))throw new IOException();
        int fromX=swipe?a:x,fromY=swipe?b:y;
        event(MotionEvent.ACTION_DOWN,fromX,fromY,start,touch,0);
        try {
            if(swipe){
                if(op.equals("drag"))SystemClock.sleep(480);
                for(int i=1;i<=16;i++){
                    SystemClock.sleep(15);
                    event(MotionEvent.ACTION_MOVE,fromX+(x-fromX)*i/16,fromY+(y-fromY)*i/16,start,touch,0);
                }
            }else SystemClock.sleep(op.equals("hold")?650:52);
        } finally {event(MotionEvent.ACTION_UP,x,y,start,touch,0);}
    }
    public static void main(String[] args) throws Exception {
        int uid=Integer.parseInt(args[0]);
        if(android.os.Process.myUid()!=2000||uid<10000) return;
        MouseHelper mouse=new MouseHelper();
        int failures=0;
        while(true){
            Process reader=null;
            try {
                Process lookup=new ProcessBuilder("/system/bin/cmd","package","list","packages","-U","app.remote.receiver").start();
                String pkg=new BufferedReader(new InputStreamReader(lookup.getInputStream())).readLine();
                if(!("package:app.remote.receiver uid:"+uid).equals(pkg))return;
                reader=new ProcessBuilder("/system/bin/content","read","--uri","content://app.remote.receiver.pointer/events").redirectError(ProcessBuilder.Redirect.INHERIT).start();
                DataInputStream in=new DataInputStream(reader.getInputStream());
                while(true){
                    String op=in.readUTF();
                    if(op.equals("stop"))return;
                    if(op.startsWith("key:")){mouse.button(op.substring(4));continue;}
                    failures=0;
                    mouse.perform(op,in.readUnsignedShort(),in.readUnsignedShort(),in.readUnsignedShort(),in.readUnsignedShort(),in.readBoolean());
                }
            }catch(Exception e){
                if(failures++==0)android.util.Log.w("TVMouse","Mouse connection",e);
                SystemClock.sleep(failures<3?900:5000);
            }finally{if(reader!=null)reader.destroy();}
        }
    }
}


