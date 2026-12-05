package tv.relay.player;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Thirty-second samples of the selected channel, retained locally for two hours. */
final class MinutePreviews {
    interface Result { void ready(Bitmap image,boolean mayOpenPlayer); }
    private final File root;
    private final Context app;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final LruCache<Long,Bitmap> frames=new LruCache<>(32);
    private final Set<Long> completed=new HashSet<>();
    private boolean running,closed,foreground,capturing,busy;
    private volatile int generation;
    private long checked,retryAfter,lastCapture=Long.MIN_VALUE;
    private boolean spare;
    private File directory;
    private LiveSession session;
    private Channels.Channel channel;
    private PreviewArchive archive;
    private final Runnable next=this::next;
    MinutePreviews(Context c){app=c.getApplicationContext();root=new File(c.getCacheDir(),"preview-minutes-v1");}
    static long slot(long seconds){return (seconds+15)/30*30;}
    Bitmap get(long seconds){return frames.get(slot(seconds));}
    void bind(LiveSession s,Channels.Channel c){
        if(session==s && channel==c)return;
        pause();generation++;frames.evictAll();completed.clear();session=s;channel=c;
        checked=retryAfter=0;lastCapture=Long.MIN_VALUE;spare=false;
        Catalog.Item item=new Catalog.Item();item.url=s.provider.store.dir.getName()+"/"+Channels.anchor(c.primary());
        directory=new File(root,Channels.anchor(item).substring(2));
        archive=new PreviewArchive(s,c,app);
        io.execute(()->clean(System.currentTimeMillis()/1000));
    }
    void capture(SurfaceView surface,long seconds){
        if(Build.VERSION.SDK_INT<24||closed||channel==null||channel.days<=0||capturing||foreground)return;
        long key=slot(seconds);
        if(Math.abs(key-seconds)>4||lastCapture==key||!surface.getHolder().getSurface().isValid())return;
        Bitmap image=Bitmap.createBitmap(224,126,Bitmap.Config.ARGB_8888);
        File dest=directory;capturing=true;int ticket=generation;
        try{
            PixelCopy.request(surface,image,status->{
                capturing=false;
                if(status!=PixelCopy.SUCCESS||closed||generation!=ticket)return;
                lastCapture=key;remember(key,image);io.execute(()->save(dest,key,image));
            },ui);
        }catch(IllegalArgumentException e){capturing=false;}
    }
    // Plain playlists do not report the connection allowance. Opening catch-up in
    // the background on a single-stream subscription can evict the live session.
    void resume(){if(!running&&!closed&&channel!=null&&channel.days>0&&session.provider.source.xc()){running=true;schedule(1500);}}
    void pause(){if(running){running=false;if(!foreground)generation++;}ui.removeCallbacks(next);}
    void browsing(boolean on){
        if(foreground==on)return;
        foreground=on;generation++;ui.removeCallbacks(next);
        if(!on)schedule(3000);
    }
    void close(){closed=true;generation++;ui.removeCallbacks(next);io.shutdownNow();}
    private void schedule(long ms){ui.removeCallbacks(next);if(running&&!foreground&&!closed)ui.postDelayed(next,ms);}
    private void next(){
        long now=System.currentTimeMillis()/1000;
        if(!running||foreground||closed||channel==null)return;
        if(busy||now<retryAfter){schedule(5000);return;}
        long end=now-now%30;
        for(Iterator<Long> it=completed.iterator();it.hasNext();)if(it.next()<end-7200)it.remove();
        for(long key=end-30;key>=end-3600;key-=30){
            if(!completed.contains(key)){load(key,false,null);return;}
        }
        schedule(15000);
    }
    void request(long seconds,Result result){
        long key=slot(seconds);Bitmap hit=frames.get(key);
        if(hit!=null){result.ready(hit,true);return;}
        load(key,true,result);
    }
    void cancelRequest(){generation++;}
    private void load(long key,boolean interactive,Result callback){
        if(closed||directory==null){if(callback!=null)callback.ready(null,true);return;}
        File dir=directory;LiveSession s=session;PreviewArchive source=archive;
        int ticket=generation;boolean cachedPermit=spare;long expiry=checked;
        if(!interactive)busy=true;
        io.execute(()->{
            Bitmap bitmap=null;boolean permitted=cachedPermit;long now=System.currentTimeMillis()/1000;
            boolean requested=false,checkedCapacity=false;
            long started=SystemClock.elapsedRealtime();
            try{
                if(ticket==generation){
                    File file=new File(dir,key+".jpg");
                    if(file.isFile())bitmap=BitmapFactory.decodeFile(file.getPath());
                    if(bitmap==null && ticket==generation){
                        if(!s.provider.source.xc())permitted=interactive;
                        else if(now>=expiry){permitted=s.provider.sparePreviewConnection();checkedCapacity=true;}
                        if(permitted && ticket==generation){
                            requested=true;bitmap=source.frame(key,()->generation==ticket);
                            if(bitmap!=null && generation==ticket)save(dir,key,bitmap);
                        }
                    }
                }
            }catch(IOException|RuntimeException ignored){}
            Bitmap image=bitmap;boolean allow=permitted,network=requested,refreshCapacity=checkedCapacity;
            long cooldown=Math.max(2000,Math.min(12000,(SystemClock.elapsedRealtime()-started)*8));
            ui.post(()->{
                if(!interactive)busy=false;
                if(closed||generation!=ticket)return;
                if(refreshCapacity){checked=now+60;spare=allow;}
                if(image!=null)remember(key,image);
                if(callback!=null)callback.ready(image,allow);
                else{
                    if(image==null){retryAfter=now+(allow?30:60);if(network)completed.add(key);}
                    schedule(network?cooldown:500);
                }
            });
        });
    }
    void store(long seconds,Bitmap image){
        if(directory==null||closed)return;
        long key=slot(seconds);File dir=directory;remember(key,image);io.execute(()->save(dir,key,image));
    }
    private void remember(long key,Bitmap image){frames.put(key,image);completed.add(key);}
    private void save(File dir,long key,Bitmap image){
        try{
            dir.mkdirs();File tmp=File.createTempFile("frame-",".tmp",dir);
            try{try(OutputStream out=new FileOutputStream(tmp)){if(!image.compress(Bitmap.CompressFormat.JPEG,72,out))return;}
                android.system.Os.rename(tmp.getPath(),new File(dir,key+".jpg").getPath());
            }finally{tmp.delete();}
            if(key%300==0)clean(System.currentTimeMillis()/1000);
        }catch(Exception ignored){}
    }
    private void clean(long now){
        File[] dirs=root.listFiles();if(dirs==null)return;
        for(File d:dirs){
            File[] files=d.listFiles();if(files==null)continue;
            for(File f:files){String n=f.getName();if(n.endsWith(".jpg"))try{
                if(Long.parseLong(n.substring(0,n.length()-4))<now-7200)f.delete();
            }catch(NumberFormatException ignored){}}
            d.delete();
        }
    }
}
