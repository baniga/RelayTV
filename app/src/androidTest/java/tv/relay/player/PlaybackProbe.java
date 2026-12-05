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
    private VlcPlayback player() throws Exception {
        Field field = WatchActivity.class.getDeclaredField("player");
        field.setAccessible(true);
        return (VlcPlayback)field.get(screen);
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
    private void moving() throws Exception {
        until(()->player()!=null && player().video!=null && player().outputs()>0 && player().time()>550, "No moving video");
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
                    callback.onResult(new TdApi.FilePart(bytes));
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
            status=-1;
        }catch(Throwable failure){out.putString("failure",failure.toString());android.util.Log.e("RelayPlaybackProbe","Playback test",failure);}
        finish(status,out);
    }
}
