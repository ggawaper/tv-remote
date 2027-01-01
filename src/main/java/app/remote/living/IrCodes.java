package app.remote.living;

final class IrCodes {
    static final String[] brands={"LG","Samsung","Sony"};
    private static final String[] keys=("POWER MUTE VOLUME_UP VOLUME_DOWN CHANNEL_UP CHANNEL_DOWN "+
            "UP DOWN LEFT RIGHT ENTER BACK HOME MENU INPUT_HUB GUIDE INFO RED GREEN YELLOW BLUE "+
            "PLAY PAUSE STOP REWIND FASTFORWARD 0 1 2 3 4 5 6 7 8 9").split(" ");
    private static final int[][] codes={
        {8,9,2,3,0,1, 64,65,7,6,68,40,124,67,11,169,170,114,113,99,97, 176,186,177,143,142,16,17,18,19,20,21,22,23,24,25},
        {2,15,7,11,18,16, 96,97,101,98,104,88,121,26,1,79,31,108,20,21,22, 71,74,70,69,72,17,4,5,6,8,9,10,12,13,14},
        {21,20,18,19,16,17, 116,117,52,51,101,99,96,96,37,-1,58,-1,-1,-1,-1, -1,-1,-1,-1,-1,9,0,1,2,3,4,5,6,7,8}
    };
    static int frequency(int brand){return brand==2?40000:38000;}
    static int[] pattern(int brand,String key){
        int cmd=-1;
        for(int i=0;i<keys.length;i++)if(keys[i].equals(key))cmd=codes[brand][i];
        if(cmd<0)return null;
        if(brand==2){
            // SIRC 12, TV address 1. Three frames spaced 45 ms apart.
            int word=128|cmd;
            int[] p=new int[78];
            for(int offset=0;offset<78;offset+=26){
                p[offset]=2400;p[offset+1]=600;
                int total=3000;
                for(int bit=0;bit<12;bit++){
                    int mark=((word>>bit)&1)==1?1200:600;
                    p[offset+2+2*bit]=mark;p[offset+3+2*bit]=600;
                    total+=mark+600;
                }
                p[offset+25]+=45000-total;
            }
            return p;
        }
        // NEC and Samsung32 send each byte least significant bit first.
        int word=(brand==0?0xfb04:0x0707)|(cmd<<16)|((cmd^255)<<24);
        int[] p=new int[68];
        p[0]=brand==0?9000:4500;p[1]=4500;
        for(int bit=0;bit<32;bit++){
            p[2+bit*2]=560;p[3+bit*2]=((word>>>bit)&1)==0?560:1690;
        }
        p[66]=560;p[67]=10000;
        return p;
    }
}
