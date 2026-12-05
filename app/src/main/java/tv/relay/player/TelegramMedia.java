package tv.relay.player;

import android.content.Context;
import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.datasource.*;
import org.drinkless.tdlib.TdApi;
import java.io.*;
import java.util.List;

/** Media3 byte-range transport. Message identifiers stay valid across process restarts. */
final class TelegramMedia extends BaseDataSource {
    private final Context context;
    private TelegramAccount account;
    private Uri uri;
    private int fileId;
    private long position,end;
    private byte[] block;
    private int cursor;

    TelegramMedia(Context context) { super(true); this.context=context.getApplicationContext(); }
    @Override public long open(DataSpec spec) throws IOException {
        transferInitializing(spec);
        account=TelegramAccount.get(context);
        account.awaitReady();
        List<String> ids=spec.uri.getPathSegments();
        if(!"message".equals(spec.uri.getHost()) || ids.size()!=2)throw new IOException("Invalid Telegram message");
        TdApi.Message msg;
        try{msg=account.call(new TdApi.GetMessage(Long.parseLong(ids.get(0)),Long.parseLong(ids.get(1))));}
        catch(NumberFormatException e){throw new IOException("Invalid Telegram message",e);}
        TdApi.File file=TelegramAccount.media(msg);
        if(file==null || file.size<=0) throw new IOException("הווידאו אינו זמין.");
        fileId=file.id; position=spec.position;
        if(position>file.size) throw new IOException("מיקום הניגון חורג מאורך הקובץ.");
        end=spec.length==C.LENGTH_UNSET?file.size:position+Math.min(spec.length,file.size-position);
        uri=spec.uri;
        transferStarted(spec);
        return end-position;
    }
    @Override public int read(byte[] out,int offset,int length) throws IOException {
        if(length==0) return 0;
        if(position>=end) return C.RESULT_END_OF_INPUT;
        if(block==null || cursor>=block.length) {
            long wanted=Math.min(512*1024L,end-position);
            account.call(new TdApi.DownloadFile(fileId,32,position,wanted,true));
            block=account.call(new TdApi.ReadFilePart(fileId,position,wanted)).data;
            if(block==null || block.length==0) throw new EOFException();
            cursor=0;
        }
        int count=(int)Math.min(Math.min(length,block.length-cursor),end-position);
        System.arraycopy(block,cursor,out,offset,count);
        cursor+=count; position+=count;bytesTransferred(count);
        return count;
    }
    @Override public Uri getUri(){return uri;}
    @Override public void close(){
        block=null;cursor=0;
        if(uri!=null){uri=null;transferEnded();}
    }
}
