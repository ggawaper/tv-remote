package app.remote.living;
import java.util.Arrays;

public final class IrTest {
    public static void main(String[] args) {
        for(int brand=0;brand<3;brand++){
            for(String key:"POWER VOLUME_UP VOLUME_DOWN CHANNEL_UP CHANNEL_DOWN MUTE HOME BACK UP DOWN LEFT RIGHT ENTER 0 1 2 3 4 5 6 7 8 9".split(" ")){
                int[] signal=IrCodes.pattern(brand,key);
                assert signal!=null && signal.length==(brand==2?78:68);
                assert Arrays.stream(signal).min().getAsInt()>0;
                assert Arrays.stream(signal).sum()<200000;
                if(brand==2){
                    for(int i=0;i<78;i+=26)assert Arrays.stream(signal,i,i+26).sum()==45000;
                }
            }
            assert IrCodes.pattern(brand,"INVALID")==null;
        }
        assert decode(0,"POWER")==0xf708fb04;
        assert decode(1,"POWER")==0xfd020707;
        assert decode(1,"VOLUME_UP")==0xf8070707;
        int word=0;
        int[] sony=IrCodes.pattern(2,"POWER");
        for(int i=0;i<12;i++)if(sony[2+i*2]==1200)word|=1<<i;
        assert word==149;
        System.out.println("IR frames OK");
    }
    static int decode(int profile,String key){
        int[] values=IrCodes.pattern(profile,key);
        int value=0;
        for(int i=0;i<32;i++)if(values[3+2*i]>1000)value|=1<<i;
        return value;
    }
}
