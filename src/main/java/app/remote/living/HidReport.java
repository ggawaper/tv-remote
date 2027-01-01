package app.remote.living;

final class HidReport {
    static final int KEYBOARD = 1, MEDIA = 2;
    static final byte[] DESCRIPTOR = {
        // Keyboard: modifiers, reserved byte, six key codes.
        5,1, 9,6, (byte)0xa1,1, (byte)0x85,1,
        5,7, 0x19,(byte)0xe0, 0x29,(byte)0xe7, 0x15,0, 0x25,1,
        0x75,1, (byte)0x95,8, (byte)0x81,2,
        0x75,8, (byte)0x95,1, (byte)0x81,1,
        0x19,0, 0x29,0x65, 0x25,0x65, (byte)0x95,6, (byte)0x81,0, (byte)0xc0,
        // Consumer control: one little-endian 16-bit usage.
        5,0x0c, 9,1, (byte)0xa1,1, (byte)0x85,2,
        0x15,0, 0x26,(byte)0xff,3, 0x19,0, 0x2a,(byte)0xff,3,
        0x75,16, (byte)0x95,1, (byte)0x81,0, (byte)0xc0
    };

    final int id;
    final byte[] data;

    private HidReport(int id,int usage,boolean shift) {
        this.id = id;
        if (id==KEYBOARD) data = new byte[]{(byte)(shift ? 2 : 0),0,(byte)usage,0,0,0,0,0};
        else data = new byte[]{(byte)usage,(byte)(usage>>8)};
    }

    static HidReport key(String key) {
        if (key.length()==1) return character(key.charAt(0));
        int keyboard = switch (key) {
            case "ENTER","RETURN" -> 40;
            case "DELETE" -> 42;
            case "RIGHT" -> 79;
            case "LEFT" -> 80;
            case "DOWN" -> 81;
            case "UP" -> 82;
            default -> 0;
        };
        if (keyboard!=0) return new HidReport(KEYBOARD,keyboard,false);
        int media = switch (key) {
            case "POWER" -> 0x30;
            case "MENU" -> 0x40;
            case "RED" -> 0x69;
            case "GREEN" -> 0x6a;
            case "BLUE" -> 0x6b;
            case "YELLOW" -> 0x6c;
            case "INPUT_HUB" -> 0x82;
            case "GUIDE" -> 0x8d;
            case "CHANNEL_UP" -> 0x9c;
            case "CHANNEL_DOWN" -> 0x9d;
            case "PLAY" -> 0xb0;
            case "PAUSE" -> 0xb1;
            case "FASTFORWARD" -> 0xb3;
            case "REWIND" -> 0xb4;
            case "STOP" -> 0xb7;
            case "MUTE" -> 0xe2;
            case "PLAY_PAUSE" -> 0xcd;
            case "VOLUME_UP" -> 0xe9;
            case "VOLUME_DOWN" -> 0xea;
            case "INFO" -> 0x1bd;
            case "HOME" -> 0x223;
            case "BACK" -> 0x224;
            default -> 0;
        };
        return media==0 ? null : new HidReport(MEDIA,media,false);
    }

    static HidReport character(char c) {
        if (c>='a' && c<='z') return new HidReport(KEYBOARD,4+c-'a',false);
        if (c>='A' && c<='Z') return new HidReport(KEYBOARD,4+c-'A',true);
        String plain = "1234567890 -=[]\\;'`,./";
        String shifted = "!@#$%^&*() _+{}|:\"~<>?";
        int index = plain.indexOf(c);
        boolean shift = index<0;
        if (shift) index = shifted.indexOf(c);
        if (index<0) return null;
        int[] codes = {30,31,32,33,34,35,36,37,38,39,44,45,46,47,48,49,51,52,53,54,55,56};
        return new HidReport(KEYBOARD,codes[index],shift);
    }
}
