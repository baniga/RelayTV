package tv.relay.player;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.os.*;
import android.util.LruCache;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.player.Catalog.Program;

/** Keep small minute thumbnails for the last two hours of the tuned channel. */
final class MinutePreviews {
    private final File root;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final LruCache<Long,Bitmap> frames=new LruCache<>(121);
    private final Set<Long> missed=new HashSet<>();
    private boolean running;
    private volatile int generation;
    private long checked, retryAfter;
    private boolean spare;
    private File directory;
    private LiveSession session;
    private Channels.Channel channel;
    private final Runnable next=this::next;
    MinutePreviews(Context c){root=new File(c.getCacheDir(),"preview-minutes-v1");}
    void bind(LiveSession s,Channels.Channel c){
        if(session==s&&channel==c)return;
        pause();frames.evictAll();missed.clear();session=s;channel=c;checked=retryAfter=0;
        Catalog.Item item=new Catalog.Item();item.url=s.provider.store.dir.getName()+"/"+Channels.anchor(c.primary());
        directory=new File(root,Channels.anchor(item).substring(2));
    }
    void resume(){if(!running&&channel!=null&&channel.days>0){running=true;ui.postDelayed(next,1500);}}
    void pause(){if(!running)return;running=false;generation++;ui.removeCallbacks(next);}
    void close(){pause();io.shutdownNow();}
    Bitmap get(long sec){return frames.get(minute(sec));}
    static long minute(long t){return t-t%60;}
    private void next(){
        if(!running)return;
        final int ticket=generation;final LiveSession s=session;final Channels.Channel c=channel;final File dir=directory;
        long now=System.currentTimeMillis()/1000,base=minute(now);long target=-1;
        for(int i=1;i<=120;i++){long slot=base-i*60;if(frames.get(slot)==null&&!missed.contains(slot)){target=slot;break;}}
        if(target<0){missed.clear();ui.postDelayed(next,30000);return;}
        long slot=target;boolean check=now>=checked;
        io.execute(()->{
            if(ticket!=generation)return;
            File f=new File(dir,slot+".jpg");Bitmap b=f.isFile()?BitmapFactory.decodeFile(f.getPath()):null;
            boolean allowed=spare;
            if(b==null&&s.provider.source.xc()&&check)allowed=s.provider.sparePreviewConnection();
            boolean fetched=b==null;
            if(ticket==generation&&b==null&&(!s.provider.source.xc()||allowed)&&now>=retryAfter){
                List<Bundle> options=s.options(c,new Program("",slot,Math.min(now,slot+60),null));
                for(Bundle opt:options){if(ticket!=generation||Thread.currentThread().isInterrupted())break;b=extract(opt,slot);if(b!=null)break;}
                if(b!=null)try{
                    dir.mkdirs();File tmp=File.createTempFile("frame-",".tmp",dir);
                    try{try(OutputStream out=new FileOutputStream(tmp)){b.compress(Bitmap.CompressFormat.JPEG,74,out);}android.system.Os.rename(tmp.getPath(),f.getPath());}
                    finally{tmp.delete();}
                    clean(base);
                }catch(Exception ignored){}
            }
            final Bitmap image=b;final boolean permit=allowed;
            ui.post(()->{if(!running||ticket!=generation)return;if(check){checked=now+60;spare=permit;}
                if(image!=null)frames.put(slot,image);else{missed.add(slot);retryAfter=now+20;}
                ui.postDelayed(next,image==null?20000:fetched?10000:600);
            });
        });
    }
    private void clean(long base){
        File[] folders=root.listFiles();if(folders==null)return;
        for(File d:folders){File[] files=d.listFiles();if(files==null)continue;for(File f:files){
            String name=f.getName();if(!name.endsWith(".jpg"))continue;
            try{if(Long.parseLong(name.substring(0,name.length()-4))<base-7200)f.delete();}catch(NumberFormatException ignored){}
        }if(!d.equals(directory))d.delete();}
    }
    private Bitmap extract(Bundle opt,long slot){
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            Map<String,String> headers=new HashMap<>();Bundle h=opt.getBundle("headers");if(h!=null)for(String k:h.keySet())headers.put(k,h.getString(k));
            r.setDataSource(opt.getString("url"),headers);long pos=Math.max(0,slot-opt.getLong("origin"))*1000000L;
            if(Build.VERSION.SDK_INT>=27)return r.getScaledFrameAtTime(pos,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,224,126);
            Bitmap full=r.getFrameAtTime(pos,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);if(full==null)return null;
            Bitmap small=Bitmap.createScaledBitmap(full,224,126,true);if(full!=small)full.recycle();return small;
        }catch(Exception e){return null;}finally{try{r.release();}catch(Exception ignored){}}
    }
}
