package app.remote.receiver;

import android.view.KeyEvent;

// The helper accepts symbolic button names only, never raw Android input codes.
final class RemoteKeys {
    static int code(String name){
        if(name.length()==1 && name.charAt(0)>='0' && name.charAt(0)<='9')
            return KeyEvent.KEYCODE_0 + (name.charAt(0)-'0');
        return switch(name){
            case "DELETE" -> KeyEvent.KEYCODE_DEL;
            case "CHANNEL_UP" -> KeyEvent.KEYCODE_CHANNEL_UP;
            case "CHANNEL_DOWN" -> KeyEvent.KEYCODE_CHANNEL_DOWN;
            case "INPUT_HUB" -> KeyEvent.KEYCODE_TV_INPUT;
            case "GUIDE" -> KeyEvent.KEYCODE_GUIDE;
            case "MENU" -> KeyEvent.KEYCODE_MENU;
            case "INFO" -> KeyEvent.KEYCODE_INFO;
            case "POWER" -> KeyEvent.KEYCODE_POWER;
            case "RED" -> KeyEvent.KEYCODE_PROG_RED;
            case "GREEN" -> KeyEvent.KEYCODE_PROG_GREEN;
            case "YELLOW" -> KeyEvent.KEYCODE_PROG_YELLOW;
            case "BLUE" -> KeyEvent.KEYCODE_PROG_BLUE;
            default -> KeyEvent.KEYCODE_UNKNOWN;
        };
    }
}
