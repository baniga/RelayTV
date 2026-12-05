package tv.relay.player;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import org.drinkless.tdlib.TdApi;
import java.io.*;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.concurrent.Callable;

/** Exercise the normal WatchActivity routes. Only the Telegram network transport is substituted. */
public final class PlaybackProbe extends Instrumentation {
    private WatchActivity screen;
    private double baselinePictures;
    private long rangeBytes;
    private long largestOffset;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private <T> T onUi(Callable<T> read) throws Exception {
        java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(read);
        runOnMainSync(task);
        return task.get();
    }
    private void until(Callable<Boolean> ready, String why) throws Exception {
        long end = SystemClock.elapsedRealtime() + 35000;
        while (SystemClock.elapsedRealtime() < end) {
            if (onUi(ready)) return;
            SystemClock.sleep(120);
        }
        throw new AssertionError(why);
    }
    private ExoPlayback player() throws Exception {
        Field field = WatchActivity.class.getDeclaredField("player");
        field.setAccessible(true);
        return (ExoPlayback)field.get(screen);
    }
    private void open(String url, boolean live, boolean archive) {
        ArrayList<Bundle> feeds = new ArrayList<>();
        Bundle feed = new Bundle();
        feed.putString("url", url);
        if (archive) feed.putLong("origin", 1000000000L);
        feeds.add(feed);
        Intent intent = new Intent(getTargetContext(), WatchActivity.class)
                .putExtra("live", live).putExtra("title", "Playback test")
                .putParcelableArrayListExtra("options", feeds).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        screen = (WatchActivity)startActivitySync(intent);
    }
    private void closeScreen() { if (screen != null) {runOnMainSync(screen::finish); waitForIdleSync(); screen=null;} }
    private android.view.SurfaceView largestSurface(android.view.View view, android.view.SurfaceView best) {
        if(view instanceof android.view.SurfaceView && view.isShown() &&
            ((android.view.SurfaceView)view).getHolder().getSurface().isValid() &&
            (best==null || view.getWidth()*view.getHeight()>best.getWidth()*best.getHeight()))
            best=(android.view.SurfaceView)view;
        if(view instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)best=largestSurface(group.getChildAt(i),best);
        }
        return best;
    }
    private int picture() throws Exception {
        android.view.SurfaceView surface=onUi(()->largestSurface(screen.getWindow().getDecorView(),null));
        if(surface==null)return 0;
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(64,36,android.graphics.Bitmap.Config.ARGB_8888);
        java.util.concurrent.ArrayBlockingQueue<Integer> result=new java.util.concurrent.ArrayBlockingQueue<>(1);
        android.view.PixelCopy.request(surface,image,result::offer,new android.os.Handler(android.os.Looper.getMainLooper()));
        Integer status=result.poll(3,java.util.concurrent.TimeUnit.SECONDS);
        if(status==null||status!=android.view.PixelCopy.SUCCESS)return 0;
        int[] pixels=new int[64*36];image.getPixels(pixels,0,64,0,0,64,36);image.recycle();
        for(int p:pixels)if((p&0xffffff)>0x202020)return java.util.Arrays.hashCode(pixels);
        return 0;
    }
    private void moving() throws Exception {
        until(()->player()!=null && player().video!=null && player().hasPicture() && player().time()>550, "No video output");
        long deadline=SystemClock.elapsedRealtime()+12000;
        int first=0;
        while(SystemClock.elapsedRealtime()<deadline){
            int next=picture();if(first!=0 && next!=0 && next!=first)return;
            if(next!=0)first=next;SystemClock.sleep(160);
        }
        throw new AssertionError("No visible picture changes");
    }
    private void seekAndPause() throws Exception {
        until(()->player().isSeekable(),"Not seekable");
        onUi(()->{player().seek(45000);return null;});
        until(()->player().time()>=45000,"Forward seek failed");
        onUi(()->{player().seek(6000);return null;});
        until(()->player().time()>=6000 && player().time()<14000,"Backward seek failed");
        onUi(()->{player().pause();return null;});
        SystemClock.sleep(400);
        long before=onUi(()->player().time());
        SystemClock.sleep(750);
        if(Math.abs(onUi(()->player().time())-before)>200)throw new AssertionError("Pause failed");
        onUi(()->{player().play();return null;});
        until(()->player().time()>before+450,"Resume failed");
    }

    private void assertTrack(Bundle out,String step) throws Exception {
        until(()->player().track()!=null && player().track().width>0,"No video format at "+step);
        String format=onUi(()->{
            androidx.media3.common.Format t=player().track();
            Field policy=WatchActivity.class.getDeclaredField("software");policy.setAccessible(true);
            if(policy.getBoolean(screen))throw new AssertionError("Forced software at "+step);
            if(t.width!=1280 || t.height!=720 || (t.frameRate>0 && Math.abs(t.frameRate-25)>0.1))
                throw new AssertionError("Unexpected video format at "+step+" "+t.width+"x"+t.height);
            return t.width+"x"+t.height+(t.frameRate>0?"@"+t.frameRate:" (FPS not signalled)")+" "+player().decoder;
        });
        // Observe the visible surface as well as the stream descriptor. The
        // selected format alone does not measure rendered motion.
        long start=SystemClock.elapsedRealtime();
        int last=0, changes=0, samples=0;
        while(SystemClock.elapsedRealtime()-start<3000){
            int next=picture();
            if(next!=0){
                samples++;
                if(last!=0 && last!=next)changes++;
                last=next;
            }
            SystemClock.sleep(8);
        }
        double rate=changes*1000d/(SystemClock.elapsedRealtime()-start);
        if(step.equals("firstLive"))baselinePictures=rate;
        out.putString(step,String.format(java.util.Locale.ROOT,"%s, %.1f visible changes/s, %d samples",format,rate,samples));
        if(rate<8 || rate<baselinePictures*0.60)
            throw new AssertionError(step+" visible changes/s="+rate+" baseline="+baselinePictures);
    }
    private void remoteKey(int key) throws Exception {
        onUi(()->{
            screen.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,key));
            screen.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,key));
            return null;
        });
    }
    private void transitions(String origin,Bundle out) throws Exception {
        Catalog.Source source=new Catalog.Source();source.url=origin+"list.m3u";
        ArrayList<Channels.Channel> channels=new ArrayList<>();
        for(String name:new String[]{"One","Two"}){
            Catalog.Item item=new Catalog.Item();item.name=name;item.days=1;item.mode="shift";item.url=origin+"rolling.m3u8";
            channels.add(new Channels.Channel(new Channels.Identity(item),item));
        }
        LiveSession session=new LiveSession(new Provider(getTargetContext(),source),channels,"quality-test");
        for(Channels.Channel c:channels)session.guides.put(c,new LiveSession.Guide(java.util.Collections.emptyList()));
        LiveSession.current=session;
        Intent intent=new Intent(getTargetContext(),WatchActivity.class).putExtra("live",true)
                .putExtra("session",session.token).putParcelableArrayListExtra("options",session.options(channels.get(0),null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        screen=(WatchActivity)startActivitySync(intent);
        moving();assertTrack(out,"firstLive");
        ExoPlayback initial=onUi(this::player);
        remoteKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE);
        until(initial::holdsPause,"No native pause");
        long pausedAt=onUi(initial::time);
        SystemClock.sleep(4500);
        if(Math.abs(onUi(initial::time)-pausedAt)>200)throw new AssertionError("Pause advanced");
        remoteKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
        until(()->player()==initial && initial.time()>pausedAt+400,"Resume replaced live stream or stalled");
        moving();assertTrack(out,"resumedLive");
        remoteKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE);
        until(initial::holdsPause,"Second pause failed");
        SystemClock.sleep(21000);
        remoteKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
        Field live=WatchActivity.class.getDeclaredField("live");live.setAccessible(true);
        until(()->player()!=initial && !live.getBoolean(screen),"Expired pause did not reopen catch-up");
        moving();assertTrack(out,"expiredPause");
        long now=System.currentTimeMillis()/1000;
        Method window=WatchActivity.class.getDeclaredMethod("openWindow",long.class,long.class);window.setAccessible(true);
        if(!onUi(()->(Boolean)window.invoke(screen,now-120,now)))throw new AssertionError("Archive unavailable");
        moving();assertTrack(out,"catchup");
        onUi(()->{screen.onBackPressed();return null;});
        // Back first dismisses the channel strip when it is visible.
        if(!onUi(()->live.getBoolean(screen)))onUi(()->{screen.onBackPressed();return null;});
        until(()->live.getBoolean(screen),"Could not return to live");
        moving();assertTrack(out,"returnedLive");
        Method zap=WatchActivity.class.getDeclaredMethod("zap",int.class);zap.setAccessible(true);
        onUi(()->{zap.invoke(screen,1);zap.invoke(screen,-1);zap.invoke(screen,1);return null;});
        moving();assertTrack(out,"afterZap");
    }

    private void fakeTelegram(File input) throws Exception {
        Context context=getTargetContext();
        Constructor<TelegramAccount> ctor=TelegramAccount.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        TelegramAccount account=ctor.newInstance(context);
        account.state=new TdApi.AuthorizationStateReady();
        Field sender=TelegramAccount.class.getDeclaredField("requests");sender.setAccessible(true);
        TdApi.File file=new TdApi.File();file.id=71;file.size=input.length();
        sender.set(account,(TelegramAccount.Requests)(request,callback)->{
            if(request instanceof TdApi.GetMessage){
                TdApi.Message m=new TdApi.Message();TdApi.MessageVideo content=new TdApi.MessageVideo();
                content.video=new TdApi.Video();content.video.video=file;m.content=content;callback.onResult(m);
            } else if(request instanceof TdApi.DownloadFile)callback.onResult(file);
            else if(request instanceof TdApi.ReadFilePart){
                TdApi.ReadFilePart part=(TdApi.ReadFilePart)request;
                try(RandomAccessFile r=new RandomAccessFile(input,"r")){
                    r.seek(part.offset);byte[] bytes=new byte[(int)Math.min(part.count,r.length()-part.offset)];
                    r.readFully(bytes);rangeBytes+=bytes.length;largestOffset=Math.max(largestOffset,part.offset);
                    callback.onResult(new TdApi.Data(bytes));
                }catch(IOException e){callback.onResult(new TdApi.Error(500,"fixture read"));}
            }else throw new AssertionError("Unexpected request");
        });
        Field instance=TelegramAccount.class.getDeclaredField("instance");instance.setAccessible(true);instance.set(null,account);
    }
    @Override public void onStart(){
        Bundle out=new Bundle(); int status=0;
        try{
            String origin="http://127.0.0.1:18878/";
            for(String route:new String[]{"live","archive","vod","telegram"}){
                try{
                    File fixture=new File(getTargetContext().getExternalFilesDir(null),"episode.mp4");
                    if(route.equals("telegram"))fakeTelegram(fixture);
                    String url=route.equals("telegram")?"relaytg://message/42/7":origin+(route.equals("vod")?"episode.mp4":"channel.m3u8");
                    if(route.equals("archive"))url+="?utc=1000000000&lutc=1000000060";
                    open(url,route.equals("live"),route.equals("archive"));moving();
                    if(route.equals("telegram")){
                        out.putLong("telegramBytesAtStartup",rangeBytes);
                        if(rangeBytes>=fixture.length())throw new AssertionError("Downloaded entire Telegram file before playback");
                    }
                    if(route.equals("vod")||route.equals("telegram"))seekAndPause();
                    if(route.equals("telegram")&&largestOffset<fixture.length()/3)throw new AssertionError("No remote range seek");
                    out.putBoolean(route,true);
                } finally { closeScreen(); }
            }
            try{transitions(origin,out);}finally{closeScreen();}
            status=-1;
        }catch(Throwable failure){out.putString("failure",failure.toString());android.util.Log.e("RelayPlaybackProbe","Playback test",failure);}
        finish(status,out);
    }
}
