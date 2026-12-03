package tv.relay.player;

import android.graphics.*;
import android.os.*;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Fetch only currently bound tiles. Recycled tiles never receive a previous logo. */
final class ChannelLogos {
    private final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(4*1024*1024){
        protected int sizeOf(String key,Bitmap image){return image.getByteCount();}
    };
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(3,3,15,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    private final Map<ImageView,Future<?>> tasks=new WeakHashMap<>();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final LruCache<String,Long> failures=new LruCache<>(150);
    void bind(ImageView view,String url){bind(view,url,"");}
    void bind(ImageView view,String primary,String fallback){
        String url=primary.isEmpty()?fallback:primary;
        String key=fallback.isEmpty()||fallback.equals(url)?url:url+"\n"+fallback;
        if(key.equals(view.getTag()))return;
        Future<?> old=tasks.remove(view);if(old!=null){old.cancel(true);workers.purge();}
        view.setTag(key);view.setImageDrawable(null);view.setVisibility(android.view.View.GONE);
        if(!url.startsWith("http://")&&!url.startsWith("https://"))return;
        Bitmap cached=images.get(url);
        if(cached!=null){show(view,cached);return;}
        Long fail=failures.get(key);if(fail!=null&&SystemClock.elapsedRealtime()-fail<120000)return;
        tasks.put(view,workers.submit(()->{
            Bitmap result=null;
            try{result=fetch(url);}catch(Exception ignored){}
            boolean usedFallback=false;
            if(result==null&&!Thread.currentThread().isInterrupted()&&!fallback.equals(url)&&(fallback.startsWith("https://")||fallback.startsWith("http://"))){
                usedFallback=true;result=images.get(fallback);if(result==null)try{result=fetch(fallback);}catch(Exception ignored){}
            }
            if(Thread.currentThread().isInterrupted())return;
            final String imageKey=usedFallback?fallback:url;final Bitmap image=result;
            ui.post(()->{if(workers.isShutdown())return;
                if(image!=null)images.put(imageKey,image);else failures.put(key,SystemClock.elapsedRealtime());
                if(key.equals(view.getTag())){tasks.remove(view);if(image!=null)show(view,image);}
            });
        }));
    }
    private void show(ImageView v,Bitmap b){v.setImageBitmap(b);v.setVisibility(android.view.View.VISIBLE);}
    private static Bitmap fetch(String url)throws Exception{
        HttpURLConnection conn=(HttpURLConnection)new URL(url).openConnection();
        conn.setConnectTimeout(4000);conn.setReadTimeout(5000);conn.setRequestProperty("User-Agent","RelayTV/1.5.1");
        try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){if(Thread.currentThread().isInterrupted()||out.size()+n>1000000)return null;out.write(buf,0,n);}
            byte[] bytes=out.toByteArray();BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);if(opts.outWidth<=0||opts.outHeight<=0)return null;
            opts.inJustDecodeBounds=false;opts.inSampleSize=1;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>384)opts.inSampleSize*=2;
            return BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        }finally{conn.disconnect();}
    }
    void close(){workers.shutdownNow();ui.removeCallbacksAndMessages(null);}
}
