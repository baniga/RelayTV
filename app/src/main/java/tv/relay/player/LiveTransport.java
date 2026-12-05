package tv.relay.player;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.datasource.*;
import java.io.IOException;
import java.util.*;

/** A live MPEG-TS feed has no seekable end. Avoid duration probes that reopen it at the tail. */
final class LiveTransport implements DataSource {
    private final DataSource upstream;
    LiveTransport(DataSource upstream){this.upstream=upstream;}
    @Override public void addTransferListener(TransferListener listener){upstream.addTransferListener(listener);}
    @Override public long open(DataSpec request)throws IOException{
        long length=upstream.open(request);
        return request.position==0&&request.length==C.LENGTH_UNSET?C.LENGTH_UNSET:length;
    }
    @Override public int read(byte[] bytes,int offset,int size)throws IOException{return upstream.read(bytes,offset,size);}
    @Override public Uri getUri(){return upstream.getUri();}
    @Override public Map<String,List<String>> getResponseHeaders(){return upstream.getResponseHeaders();}
    @Override public void close()throws IOException{upstream.close();}
}
