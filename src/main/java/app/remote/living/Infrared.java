package app.remote.living;

import android.content.Context;
import android.hardware.ConsumerIrManager;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class Infrared {
    private final ConsumerIrManager ir;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy=new AtomicBoolean();
    private final Handler ui=new Handler(Looper.getMainLooper());
    Infrared(Context context){ir=context.getSystemService(ConsumerIrManager.class);}
    boolean available(){
        try{return ir!=null&&ir.hasIrEmitter();}catch(RuntimeException e){return false;}
    }
    void send(int brand,String key,Consumer<String> result){
        int[] pattern=IrCodes.pattern(brand,key);
        if(pattern==null){result.accept("Нет кода этой кнопки в ИК-профиле");return;}
        if(!busy.compareAndSet(false,true))return;
        worker.execute(()->{
            try{
                ir.transmit(IrCodes.frequency(brand),pattern);
                ui.post(()->result.accept("ИК-сигнал отправлен"));
            }catch(RuntimeException e){ui.post(()->result.accept("Не удалось отправить ИК-сигнал"));}
            finally{busy.set(false);}
        });
    }
    void close(){worker.shutdownNow();}
}
