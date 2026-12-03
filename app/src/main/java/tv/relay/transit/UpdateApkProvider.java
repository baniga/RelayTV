package tv.relay.transit;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class UpdateApkProvider extends ContentProvider {
    static final String TYPE="application/vnd.android.package-archive";
    static File directory(Context context){return new File(context.getCacheDir(),"relay-updates");}
    @Override public boolean onCreate(){return true;}
    private File file(Uri uri) {
        String name=uri.getLastPathSegment();
        if(uri.getPathSegments().size()!=1 || name==null || !name.matches("relay-[0-9a-f-]{36}\\.apk"))throw new IllegalArgumentException();
        return new File(directory(getContext()),name);
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new SecurityException();
        return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri){file(uri);return TYPE;}
    @Override public Cursor query(Uri uri,String[] columns,String selection,String[] args,String order) {
        File f=file(uri);
        if(columns==null)columns=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(columns);MatrixCursor.RowBuilder row=cursor.newRow();
        for(String col:columns)row.add(OpenableColumns.SIZE.equals(col)?f.length():OpenableColumns.DISPLAY_NAME.equals(col)?f.getName():null);
        return cursor;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
