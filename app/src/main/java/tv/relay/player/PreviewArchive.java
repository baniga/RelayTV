package tv.relay.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.effect.Presentation;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.inspector.frame.FrameExtractor;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.concurrent.*;
import androidx.media3.common.util.UriUtil;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.hls.playlist.*;
import java.io.*;
import java.util.*;
import static tv.relay.player.Catalog.Program;

/** Worker-confined snapshot of a short archive playlist. Only the segment containing the requested time is read. */
final class PreviewArchive {
    interface Current { boolean valid(); }
    final LiveSession session;
    final Channels.Channel channel;
    final Context context;
    private HlsMediaPlaylist playlist;
    private long start;
    private DefaultHttpDataSource.Factory http;

    PreviewArchive(LiveSession s,Channels.Channel c,Context context){session=s;channel=c;this.context=context.getApplicationContext();}

    Bitmap frame(long time,Current current) throws IOException {
        return frame(time,current,false);
    }
    private Bitmap frame(long time,Current current,boolean exact) throws IOException {
        if(exact || playlist==null || time<start || (time-start)*1000000>=playlist.durationUs){
            playlist=null;
            long now=System.currentTimeMillis()/1000;
            long from=Math.max(now-channel.days*86400L,exact?time:time-time%300);
            List<Bundle> feeds=session.options(channel,new Program("",from,Math.min(now,from+300),null));
            if(feeds.isEmpty())return null;
            Bundle feed=feeds.get(0);
            Uri uri=Uri.parse(feed.getString("url",""));

            Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            Bundle h=feed.getBundle("headers");
            if(h!=null)for(String key:h.keySet())headers.put(key,h.getString(key));
            String agent=headers.remove("User-Agent");
            http=new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(2500).setReadTimeoutMs(3000).setDefaultRequestProperties(headers)
                    .setUserAgent(agent==null?"RelayTV/1.4":agent);
            if(uri.getPath()==null || !uri.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")){
                if(!exact)return frame(time,current,true);
                return progressive(uri,time-feed.getLong("origin"),current);
            }
            HlsPlaylist manifest=readList(uri,current);
            if(manifest instanceof HlsMultivariantPlaylist){
                HlsMultivariantPlaylist.Variant best=null;
                for(HlsMultivariantPlaylist.Variant variant:((HlsMultivariantPlaylist)manifest).variants){
                    if(best==null || variant.format.bitrate>0 && (best.format.bitrate<=0 || variant.format.bitrate<best.format.bitrate))best=variant;
                }
                if(best==null)return null;
                manifest=readList(best.url,current);
            }
            if(!(manifest instanceof HlsMediaPlaylist))return null;
            HlsMediaPlaylist media=(HlsMediaPlaylist)manifest;
            // A shift URL explicitly anchors its initial snapshot at the requested UTC time.
            if(!media.hasProgramDateTime && !media.hasEndTag && !ArchiveDvr.shift(feed))return null;
            start=media.hasProgramDateTime?media.startTimeUs/1000000:feed.getLong("origin");
            playlist=media;
        }
        long target=(time-start)*1000000;
        if(target<0 || target>=playlist.durationUs)return exact?null:frame(time,current,true);
        for(HlsMediaPlaylist.Segment seg:playlist.segments){
            if(target<seg.relativeStartTimeUs || target>=seg.relativeStartTimeUs+seg.durationUs)continue;
            if(seg.hasGapTag || seg.drmInitData!=null || seg.fullSegmentEncryptionKeyUri!=null || seg.initializationSegment!=null)return null;
            Uri uri=UriUtil.resolveToUri(playlist.baseUri,seg.url);
            DataSpec spec=new DataSpec.Builder().setUri(uri).setPosition(seg.byteRangeOffset).setLength(seg.byteRangeLength).build();
            File f=File.createTempFile("seek-frame-",".ts",context.getCacheDir());
            try{
                try(OutputStream out=new FileOutputStream(f)){read(spec,current,out,3*1024*1024);}
                if(!current.valid())return null;
                long us=target-seg.relativeStartTimeUs;
                Bitmap platform=null;
                MediaMetadataRetriever r=new MediaMetadataRetriever();
                try(FileInputStream in=new FileInputStream(f)){
                    r.setDataSource(in.getFD());
                    platform=scaled(r,us);
                    if(platform!=null && varied(platform))return platform;
                }catch(RuntimeException unsupported){
                    // Some TV firmware cannot read standalone MPEG-TS segments.
                }finally{r.release();}
                if(!current.valid())return null;
                Bitmap fallback=decodeSegment(f,seg.durationUs,us/1000,current);
                return fallback!=null?fallback:platform;
            }finally{f.delete();}
        }
        return null;
    }
    private static boolean varied(Bitmap image){
        int w=image.getWidth(),h=image.getHeight(),first=image.getPixel(0,0);
        for(int y=1;y<h;y+=Math.max(1,h/8))
            for(int x=1;x<w;x+=Math.max(1,w/8))
                if(image.getPixel(x,y)!=first)return true;
        return false;
    }
    private Bitmap decodeSegment(File file,long durationUs,long ms,Current current)throws IOException{
        int flags=DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS|DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES;
        HlsMediaSource.Factory media=new HlsMediaSource.Factory(new DefaultDataSource.Factory(context))
                .setExtractorFactory(new DefaultHlsExtractorFactory(flags,true));
        File list=File.createTempFile("seek-frame-",".m3u8",context.getCacheDir());
        try{
            try(Writer writer=new OutputStreamWriter(new FileOutputStream(list),"UTF-8")){
                writer.write("#EXTM3U\n#EXT-X-TARGETDURATION:"+((durationUs+999999)/1000000)+
                        "\n#EXTINF:"+(durationUs/1000000d)+",\n"+file.getName()+"\n#EXT-X-ENDLIST\n");
            }
            try(FrameExtractor extractor=new FrameExtractor.Builder(context,MediaItem.fromUri(Uri.fromFile(list)))
                    .setMediaSourceFactory(media).setSeekParameters(SeekParameters.CLOSEST_SYNC)
                    .setMediaCodecSelector(MediaCodecSelector.DEFAULT)
                    .setEffects(Collections.singletonList(Presentation.createForHeight(126))).build()){
                ListenableFuture<FrameExtractor.Frame> result=extractor.getFrame(ms);
                long until=android.os.SystemClock.elapsedRealtime()+5000;
                try{
                    while(current.valid() && android.os.SystemClock.elapsedRealtime()<until){
                        try{return result.get(100,TimeUnit.MILLISECONDS).bitmap;}
                        catch(TimeoutException pending){/* Recheck cancellation between waits. */}
                    }
                    return null;
                }catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new InterruptedIOException();}
                catch(ExecutionException unsupported){return null;}
                finally{result.cancel(false);}
            }
        }finally{list.delete();}
    }
    private Bitmap scaled(MediaMetadataRetriever r,long us){
        if(Build.VERSION.SDK_INT>=27)return r.getScaledFrameAtTime(us,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,224,126);
        Bitmap full=r.getFrameAtTime(us,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        if(full==null)return null;
        Bitmap small=Bitmap.createScaledBitmap(full,224,126,true);
        if(small!=full)full.recycle();
        return small;
    }
    // A provider can return an MP4 or transport stream directly. Limit every read,
    // including servers which ignore Range, so seeking cannot download a whole show.
    private Bitmap progressive(Uri uri,long offset,Current current)throws IOException{
        if(offset<0)return null;
        final int block=64*1024;
        android.media.MediaDataSource data=new android.media.MediaDataSource(){
            final byte[] buf=new byte[block];
            long base=-1,size=-1;int count,remaining=3*1024*1024,calls=0;
            public int readAt(long pos,byte[] dst,int dest,int len)throws IOException{
                if(len==0)return 0;
                if(!current.valid() || remaining<=0 || ++calls>256)throw new InterruptedIOException();
                if(size>=0 && pos>=size)return -1;
                if(base<0 || pos<base || pos>=base+count){
                    DefaultHttpDataSource source=http.createDataSource();
                    try{
                        int want=Math.min(remaining,block);
                        // Explicit Range avoids an unbounded client-side skip if a server answers 200.
                        String range="bytes="+pos+"-"+(pos+want-1);
                        DataSpec spec=new DataSpec.Builder().setUri(uri).setHttpRequestHeaders(Collections.singletonMap("Range",range)).build();
                        long length=source.open(spec);
                        if(source.getResponseCode()!=206 && pos!=0)throw new IOException("Archive does not support ranges");
                        if(source.getResponseCode()==200 && length>=0)size=length;
                        for(Map.Entry<String,List<String>> h:source.getResponseHeaders().entrySet()){
                            if(!"Content-Range".equalsIgnoreCase(h.getKey()) || h.getValue().isEmpty())continue;
                            String value=h.getValue().get(0);
                            try{size=Long.parseLong(value.substring(value.lastIndexOf('/')+1));}catch(NumberFormatException ignored){}
                        }
                        base=pos;count=0;
                        while(count<want && current.valid()){
                            int n=source.read(buf,count,want-count);if(n<0)break;
                            count+=n;remaining-=n;
                        }
                        if(!current.valid())throw new InterruptedIOException();
                        if(count==0)return -1;
                    }finally{source.close();}
                }
                int at=(int)(pos-base),n=Math.min(len,count-at);
                System.arraycopy(buf,at,dst,dest,n);return n;
            }
            public long getSize(){return size;}
            public void close(){}
        };
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{r.setDataSource(data);return scaled(r,offset*1000000);}
        finally{try{r.release();}finally{data.close();}}
    }
    private HlsPlaylist readList(Uri uri,Current current)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        Uri resolved=read(new DataSpec(uri),current,bytes,512*1024);
        return new HlsPlaylistParser().parse(resolved,new ByteArrayInputStream(bytes.toByteArray()));
    }
    private Uri read(DataSpec spec,Current current,OutputStream out,int limit)throws IOException{
        if(!current.valid())throw new InterruptedIOException();
        DefaultHttpDataSource source=http.createDataSource();
        try{
            long length=source.open(spec);
            if(length>limit)throw new IOException("Preview exceeds budget");
            byte[] buf=new byte[16384];int total=0,n;
            while(current.valid() && (n=source.read(buf,0,buf.length))!=C.RESULT_END_OF_INPUT){
                total+=n;if(total>limit)throw new IOException("Preview exceeds budget");
                out.write(buf,0,n);
            }
            if(!current.valid())throw new InterruptedIOException();
            return source.getUri();
        }finally{source.close();}
    }
}
