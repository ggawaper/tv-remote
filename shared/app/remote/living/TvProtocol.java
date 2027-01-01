package app.remote.living;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import java.io.*;
import java.math.BigInteger;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

final class TvProtocol {
    static final int FEATURES = 1 | 2 | 4 | 32 | 64 | 512;
    private static final int MAX_FRAME = 1024 * 1024;
    private final UnknownFieldSet fields;

    private TvProtocol(UnknownFieldSet fields) { this.fields = fields; }

    static TvProtocol msg(Object... pairs) {
        UnknownFieldSet.Builder builder = UnknownFieldSet.newBuilder();
        for (int i=0; i<pairs.length; i+=2) {
            int id = (int)pairs[i];
            Object value = pairs[i+1];
            UnknownFieldSet.Field.Builder field = UnknownFieldSet.Field.newBuilder();
            if (value instanceof Integer n) field.addVarint(n);
            else if (value instanceof String text) field.addLengthDelimited(ByteString.copyFromUtf8(text));
            else if (value instanceof byte[] data) field.addLengthDelimited(ByteString.copyFrom(data));
            else field.addLengthDelimited(((TvProtocol)value).fields.toByteString());
            builder.addField(id,field.build());
        }
        return new TvProtocol(builder.build());
    }

    boolean has(int id) { return fields.hasField(id); }
    int number(int id) {
        List<Long> values = fields.getField(id).getVarintList();
        return values.isEmpty() ? 0 : values.get(0).intValue();
    }
    private ByteString bytes(int id) {
        List<ByteString> values = fields.getField(id).getLengthDelimitedList();
        return values.isEmpty() ? ByteString.EMPTY : values.get(0);
    }
    String text(int id) { return bytes(id).toStringUtf8(); }
    TvProtocol nested(int id) throws IOException {
        return new TvProtocol(UnknownFieldSet.parseFrom(bytes(id)));
    }

    static TvProtocol read(InputStream input) throws IOException {
        int length = 0;
        for (int shift=0;shift<=21;shift+=7) {
            int b = input.read();
            if (b<0) throw new EOFException();
            length |= (b & 127) << shift;
            if (length>MAX_FRAME) throw new IOException("Oversized TV frame");
            if (b<128) {
                byte[] data = new byte[length];
                new DataInputStream(input).readFully(data);
                return new TvProtocol(UnknownFieldSet.parseFrom(data));
            }
        }
        throw new IOException("Invalid TV frame");
    }

    void write(OutputStream out) throws IOException {
        fields.writeDelimitedTo(out);
        out.flush();
    }

    static TvProtocol pair(int field,TvProtocol body) {
        return msg(1,2,2,200,field,body);
    }

    static byte[] proof(PublicKey client,PublicKey server,String code) throws GeneralSecurityException {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        for (PublicKey key : new PublicKey[]{client,server}) {
            if (!(key instanceof RSAPublicKey rsa)) throw new InvalidKeyException();
            for (BigInteger part : new BigInteger[]{rsa.getModulus(),rsa.getPublicExponent()}) {
                byte[] data = part.toByteArray();
                int offset = data[0]==0 ? 1 : 0;
                hash.update(data,offset,data.length-offset);
            }
        }
        hash.update((byte)Integer.parseInt(code.substring(2,4),16));
        hash.update((byte)Integer.parseInt(code.substring(4,6),16));
        byte[] result = hash.digest();
        return (result[0]&255)==Integer.parseInt(code.substring(0,2),16) ? result : null;
    }

    static TvProtocol edit(String text,int ime,int field) {
        TvProtocol value = msg(1,text.length(),2,text.length(),3,text);
        return msg(21,msg(1,ime,2,field,3,msg(1,1,2,value)));
    }
}
