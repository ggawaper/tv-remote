package app.remote.living;

import android.content.Context;
import android.graphics.*;
import android.view.*;

final class CursorPad extends View {
    interface Events {
        void move(float dx,float dy);
        void scroll(float amount);
        void tap(String gesture);
    }
    private final Events events;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int ink,accent;
    private float lastX,lastY,x=.5f,y=.5f,scroll;
    private boolean multi,drag,moved;
    private final Runnable hold=()->{
        drag=true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    };
    CursorPad(Context context,int ink,int accent,Events events){
        super(context);
        this.ink=ink;this.accent=accent;this.events=events;
        density=getResources().getDisplayMetrics().density;
        setContentDescription("Тачпад");
        setClickable(true);
    }
    void position(float x,float y){this.x=x;this.y=y;invalidate();}
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),d=density;
        paint.setColor(ink);paint.setAlpha(45);
        for(float i=10*d;i<w;i+=16*d)for(float j=10*d;j<h;j+=16*d)c.drawCircle(i,j,d,paint);
        paint.setColor(ink);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(13*d);
        c.drawText(drag?"Отпустите для перетаскивания":"Касание — клик  ·  Два пальца — прокрутка",w/2,h-15*d,paint);
        paint.setColor(accent);paint.setAlpha(60);
        c.drawCircle(w*x,h*y,drag?18*d:12*d,paint);
        paint.setAlpha(255);c.drawCircle(w*x,h*y,5*d,paint);
    }
    @Override public boolean performClick(){super.performClick();events.tap("click");return true;}
    @Override public boolean onTouchEvent(MotionEvent e){
        float px=e.getX(),py=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN -> {
                lastX=px;lastY=py;multi=drag=moved=false;scroll=0;
                postDelayed(hold,500);
            }
            case MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(hold);multi=true;drag=false;invalidate();
                lastY=(py+e.getY(1))/2;
            }
            case MotionEvent.ACTION_MOVE -> {
                if(multi){
                    if(e.getPointerCount()<2)return true;
                    float cy=(py+e.getY(1))/2;
                    scroll+=cy-lastY;lastY=cy;
                    if(Math.abs(scroll)>32*density){
                        events.scroll(Math.signum(scroll)*.24f);scroll=0;
                    }
                }else{
                    float dx=px-lastX,dy=py-lastY;
                    float distance=(float)Math.hypot(dx,dy)/density;
                    if(!moved&&distance<3)return true;
                    moved=true;removeCallbacks(hold);
                    float speed=Math.min(1.7f,.58f+distance*.08f)/getWidth();
                    events.move(dx*speed,dy*speed);
                    lastX=px;lastY=py;
                }
            }
            case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold);
                if(!multi&&e.getActionMasked()==MotionEvent.ACTION_UP){
                    if(drag)events.tap(moved?"drag":"hold");
                    else if(!moved)performClick();
                }
                drag=false;invalidate();
            }
        }
        return true;
    }
    @Override protected void onDetachedFromWindow(){removeCallbacks(hold);super.onDetachedFromWindow();}
}
