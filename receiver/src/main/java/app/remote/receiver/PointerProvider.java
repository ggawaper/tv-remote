package app.remote.receiver;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;

public final class PointerProvider extends ContentProvider {
    static volatile DataOutputStream output;
    static boolean button(String name){
        DataOutputStream stream=output;
        if(stream==null || RemoteKeys.code(name)==0)return false;
        try {
            stream.writeUTF("key:"+name);
            stream.flush();
            return true;
        }catch(IOException e){
            if(output==stream)output=null;
            return false;
        }
    }
    @Override public boolean onCreate(){return true;}
    @Override public synchronized ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if(Binder.getCallingUid()!=2000 || !"r".equals(mode) || !"/events".equals(uri.getPath()))
            throw new SecurityException();
        try {
            ParcelFileDescriptor[] ends=ParcelFileDescriptor.createPipe();
            if(output!=null)output.close();
            output=new DataOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(ends[1]));
            return ends[0];
        }catch(IOException e){throw new FileNotFoundException();}
    }
    public Cursor query(Uri u,String[] p,String w,String[] a,String order){return null;}
    public String getType(Uri u){return null;}
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String w,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String w,String[] a){throw new UnsupportedOperationException();}
}
