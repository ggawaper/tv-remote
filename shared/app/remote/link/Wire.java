package app.remote.link;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.*;

public final class Wire {
    public static final UUID SERVICE = UUID.fromString("2718bd9e-ba3a-417a-96dc-a22cbcc3e023");
    private static final int LIMIT = 512 * 1024;
    private Wire() {}

    public static JSONObject read(InputStream stream) throws IOException, JSONException {
        DataInputStream input = new DataInputStream(stream);
        int size = input.readInt();
        if (size<2 || size>LIMIT) throw new IOException("Invalid Bluetooth frame");
        byte[] bytes = new byte[size];
        input.readFully(bytes);
        return new JSONObject(new String(bytes,StandardCharsets.UTF_8));
    }

    public static void write(OutputStream stream, JSONObject message) throws IOException {
        byte[] bytes = message.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length>LIMIT) throw new IOException("Bluetooth frame too large");
        DataOutputStream output = new DataOutputStream(stream);
        output.writeInt(bytes.length);
        output.write(bytes);
        output.flush();
    }
}
