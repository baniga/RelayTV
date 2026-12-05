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
    private void windowKey(int key){
        android.view.Window.Callback input=screen.getWindow().getCallback();
        input.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,key));
        input.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,key));
    }
    private void titleSections(Bundle results)throws Exception{
        Context ctx=getTargetContext();
        ctx.getSharedPreferences("release-terms",0).edit().putInt("version",1).commit();
        Catalog.Source source=new Catalog.Source();source.name="Live fixture";source.local="live-only-probe.m3u";
        try(PrintWriter w=new PrintWriter(new File(ctx.getFilesDir(),source.local),"UTF-8")){
            w.println("#EXTM3U");w.println("#EXTINF:-1 group-title=\"News\",Live news");w.println("http://127.0.0.1:18878/rolling.m3u8");
        }
        MainActivity main=(MainActivity)startActivitySync(new Intent(ctx,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            Field provider=MainActivity.class.getDeclaredField("provider");provider.setAccessible(true);
            onUi(()->{provider.set(main,new Provider(ctx,source));return null;});
            for(String section:new String[]{Catalog.MOVIES,Catalog.SERIES}){
                ActivityMonitor next=addMonitor(DiscoveryActivity.class.getName(),null,false);
                DiscoveryActivity discovery;
                try{
                    onUi(()->{main.navigate(section);return null;});
                    discovery=(DiscoveryActivity)waitForMonitorWithTimeout(next,18000);
                }finally{removeMonitor(next);}
                if(discovery==null)throw new AssertionError("No title catalogue for "+section);
                try{
                    until(()->{
                        Object grid=field(discovery,"grid");
                        return grid instanceof MediaGrid && ((MediaGrid)grid).isShown() && ((MediaGrid)grid).getCount()>0;
                    },"No visible titles for "+section);
                    results.putInt(Catalog.MOVIES.equals(section)?"movieCards":"seriesCards",
                            onUi(()->((MediaGrid)field(discovery,"grid")).getCount()));
                }finally{runOnMainSync(discovery::finish);waitForIdleSync();}
            }
            Catalog.Source library=new Catalog.Source();library.local="vod-probe.m3u";
            try(PrintWriter w=new PrintWriter(new File(ctx.getFilesDir(),library.local),"UTF-8")){
                w.println("#EXTM3U");w.println("#EXTINF:-1 group-title=\"Cinema\",Fixture film");w.println("http://127.0.0.1:18878/movie/1.mp4");
                w.println("#EXTINF:-1 group-title=\"Series\",Fixture show S01E01");w.println("http://127.0.0.1:18878/series/2.mp4");
            }
            Provider vod=new Provider(ctx,library);
            for(String section:new String[]{Catalog.MOVIES,Catalog.SERIES}){
                onUi(()->{provider.set(main,vod);main.navigate(section);return null;});
                android.widget.ListView list=onUi(()->(android.widget.ListView)field(main,"list"));
                until(()->list.isShown() && list.getCount()==2,"Provider categories missing");
                onUi(()->{list.performItemClick(null,0,0);return null;});
                until(()->field(main,"mediaGrid") instanceof MediaGrid &&
                        ((MediaGrid)field(main,"mediaGrid")).getCount()==1,"Provider title was replaced");
            }
            results.putBoolean("providerVod",true);
        }finally{runOnMainSync(main::finish);waitForIdleSync();}
    }
    private void replayCategories(Bundle results)throws Exception{
        Context ctx=getTargetContext();
        ctx.getSharedPreferences("release-terms",0).edit().putInt("version",1).commit();
        MainActivity main=(MainActivity)startActivitySync(new Intent(ctx,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            until(main::hasWindowFocus,"Catch-up activity did not reach foreground");
            checkReplayCategories(main,results);
        }finally{runOnMainSync(main::finish);waitForIdleSync();}
    }
    private void checkReplayCategories(MainActivity main,Bundle results)throws Exception{
        Field provider=MainActivity.class.getDeclaredField("provider");provider.setAccessible(true);
        Catalog.Source source=new Catalog.Source();source.local="genre-fixture.m3u";source.name="Replay test";
        try(PrintWriter w=new PrintWriter(new File(getTargetContext().getFilesDir(),source.local),"UTF-8")){
            w.println("#EXTM3U");w.println("#EXTINF:-1 catchup=\"shift\" catchup-days=\"2\" group-title=\"News\",Replay channel");
            w.println("http://127.0.0.1:18878/rolling.m3u8");
        }
        Provider feed=new Provider(getTargetContext(),source);
        Channels.Channel channel=feed.channels().get(0);
        long now=System.currentTimeMillis()/1000;
        Catalog.Program match=new Catalog.Program("Fixture match",now-1800,now-900,null);
        match.categories=java.util.Collections.singletonList("ספורט");
        Catalog.Program news=new Catalog.Program("כאן חדשות",now-2700,now-1800,null);
        try(ArchiveStore cache=new ArchiveStore(feed)){cache.put(channel,java.util.Arrays.asList(match,news),now);}
        onUi(()->{provider.set(main,feed);main.navigate(Catalog.LIVE);return null;});
        Method current=MainActivity.class.getDeclaredMethod("current");current.setAccessible(true);
        until(()->field(current.invoke(main),"browser")!=null,"Missing live browser");
        ReplayShelf shelf=onUi(()->{
            ChannelBrowser browser=(ChannelBrowser)field(current.invoke(main),"browser");
            Method open=MainActivity.class.getDeclaredMethod("openShelf",ChannelBrowser.class);open.setAccessible(true);
            open.invoke(main,browser);return (ReplayShelf)field(current.invoke(main),"shelf");
        });
        until(()->((java.util.List<?>)field(shelf,"cards")).size()==2,"Missing cached programmes");
        setInTouchMode(false);waitForIdleSync();
        android.view.View filter=onUi(()->(android.view.View)field(shelf,"genreButton"));
        until(()->filter.isShown()&&filter.getWidth()>0&&main.hasWindowFocus(),"Catch-up filter is not visible in active window");
        onUi(()->{
            if(!filter.requestFocus())throw new AssertionError("Genre filter cannot take focus: "+filter+" touch="+filter.isInTouchMode()+" focus="+main.getCurrentFocus());
            return null;
        });
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);waitForIdleSync();
        until(()->!main.hasWindowFocus(),"Category picker did not open");
        // The TV programme list owns focus, with All categories initially selected.
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN);
        waitForIdleSync();sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
        until(()->!((String)field(shelf,"genre")).isEmpty() && ((java.util.List<?>)field(shelf,"cards")).size()==1,"Category selection did not filter the archive");
        results.putBoolean("catchupCategory",true);
    }
    private void sustainedLive(String origin,Bundle out)throws Exception{
        Catalog.Source source=new Catalog.Source();source.url=origin+"list.m3u";
        Catalog.Item item=new Catalog.Item();item.name="One connection";item.days=1;
        item.mode="shift";item.url=origin+"soak.m3u8";
        Channels.Channel ch=new Channels.Channel(new Channels.Identity(item),item);
        ArrayList<Channels.Channel> channels=new ArrayList<>();channels.add(ch);
        LiveSession session=new LiveSession(new Provider(getTargetContext(),source),channels,"sustained-live");
        session.guides.put(ch,new LiveSession.Guide(java.util.Collections.emptyList()));
        LiveSession.current=session;
        screen=(WatchActivity)startActivitySync(new Intent(getTargetContext(),WatchActivity.class)
                .putExtra("live",true).putExtra("session",session.token)
                .putParcelableArrayListExtra("options",session.options(ch,null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        moving();
        ExoPlayback previous=onUi(this::player);
        int reconnects=0,localSlots=0;long started=SystemClock.elapsedRealtime();
        while(SystemClock.elapsedRealtime()-started<147000){
            SystemClock.sleep(1500);
            ExoPlayback current=onUi(this::player);
            if(current!=null && current!=previous){reconnects++;previous=current;}
            int slots=onUi(()->{
                MinutePreviews cache=(MinutePreviews)field(screen,"previews");
                long last=MinutePreviews.slot(System.currentTimeMillis()/1000);
                int hits=0;for(int i=0;i<6;i++)if(cache.get(last-30*i)!=null)hits++;
                return hits;
            });
            localSlots=Math.max(localSlots,slots);
        }
        moving();
        String counts;
        try(BufferedReader r=new BufferedReader(new InputStreamReader(new java.net.URL(origin+"soak-stats").openStream()))){counts=r.readLine();}
        if(!"2,0".equals(counts)||reconnects!=2||localSlots<2)
            throw new AssertionError("Live recovery or preview regression: server="+counts+" reconnects="+reconnects+" slots="+localSlots);
        out.putString("sustainedLive","147 s, two recovered interruptions, zero archive requests, "+localSlots+" live thumbnails");
    }

    private void transitions(String origin,Bundle out) throws Exception {
        Catalog.Source source=new Catalog.Source();source.url=origin+"list.m3u";
        ArrayList<Channels.Channel> channels=new ArrayList<>();
        for(String name:new String[]{"One","Two","Three"}){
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
        onUi(()->{
            ExoPlayback original=player();
            windowKey(android.view.KeyEvent.KEYCODE_DPAD_UP);
            if((int)field(screen,"cursor")!=0 || player()!=original)throw new AssertionError("Arrow tuned without selection");
            int[] keys={android.view.KeyEvent.KEYCODE_CHANNEL_UP,android.view.KeyEvent.KEYCODE_CHANNEL_DOWN,
                    android.view.KeyEvent.KEYCODE_CHANNEL_DOWN,android.view.KeyEvent.KEYCODE_CHANNEL_UP,android.view.KeyEvent.KEYCODE_CHANNEL_UP};
            int[] expected={1,0,2,0,1};
            for(int i=0;i<keys.length;i++){
                ExoPlayback old=player();windowKey(keys[i]);
                if((int)field(screen,"cursor")!=expected[i] || player()==null || player()==old)
                    throw new AssertionError("Channel key did not tune immediately: "+keys[i]);
            }
            return null;
        });
        out.putBoolean("channelKeys",true);
        moving();assertTrack(out,"afterZap");
        thumbnails(session,channels.get(1),out);
        transitEdges(out);
    }

    private Object field(Object host,String name)throws Exception{
        Field f=host.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(host);
    }
    private String description(android.graphics.Bitmap bitmap){
        if(bitmap==null)return "missing";
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        return w+"x"+h+" center="+Integer.toHexString(bitmap.getPixel(w/2,h/2));
    }
    private void thumbnails(LiveSession session,Channels.Channel channel,Bundle out)throws Exception{
        MinutePreviews cache=onUi(()->(MinutePreviews)field(screen,"previews"));
        SeekFilmstrip strip=onUi(()->(SeekFilmstrip)field(screen,"filmstrip"));
        long now=System.currentTimeMillis()/1000;
        long key=MinutePreviews.slot(now)-600;
        until(()->{
            cache.capture((android.view.SurfaceView)field(screen,"surface"),key);
            return cache.get(key)!=null;
        },"Live thumbnail missing");
        onUi(()->{
            android.graphics.Bitmap image=cache.get(key);
            strip.show(key,key-120,key+120,30,true,"Preview");
            android.widget.ImageView center=((android.widget.ImageView[])field(strip,"images"))[2];
            if(!(center.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) ||
                ((android.graphics.drawable.BitmapDrawable)center.getDrawable()).getBitmap()!=image)
                throw new AssertionError("Filmstrip missed a memory hit");
            strip.hide();return null;
        });
        PreviewArchive archive=new PreviewArchive(session,channel,getTargetContext());
        long first=now-now%300-300+5;
        long before=SystemClock.elapsedRealtime();
        android.graphics.Bitmap a=archive.frame(first,()->true);
        long cold=SystemClock.elapsedRealtime()-before;
        before=SystemClock.elapsedRealtime();
        android.graphics.Bitmap b=archive.frame(first+30,()->true);
        if(a==null || b==null || a.getWidth()>224 || a.getWidth()<100 || a.sameAs(b))
            throw new AssertionError("Expected distinct archive pictures. First="+description(a)+" second="+description(b));
        out.putString("previews","live capture, immediate cache hit, archive "+cold+"/"+(SystemClock.elapsedRealtime()-before)+" ms");
    }
    private void transitEdges(Bundle out)throws Exception{
        android.content.SharedPreferences prefs=getTargetContext().getSharedPreferences("transit-v1",0);
        final int old=prefs.getInt("layout",0);final boolean enabled=prefs.getBoolean("enabled",true);
        android.app.Activity settings=null;
        try{
            onUi(()->{prefs.edit().putBoolean("enabled",true).putInt("layout",3).apply();return null;});
            until(()->{
                android.view.View root=screen.findViewById(android.R.id.content);
                android.view.View tile=(android.view.View)field(field(screen.getApplication(),"watch"),"tile");
                return tile.isAttachedToWindow() && tile.getLeft()==0 && tile.getHeight()==root.getHeight() &&
                    tile.getWidth()>0 && tile.getWidth()<root.getWidth()/4 &&
                    root.getPaddingTop()==0 && root.getPaddingBottom()==0 && root.getPaddingLeft()==0;
            },"Side strip changed the video viewport");
            settings=startActivitySync(new Intent(getTargetContext(),tv.relay.transit.TransitSettings.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final android.app.Activity menu=settings;
            for(int edge:new int[]{3,1,2,4,0}){
                onUi(()->{prefs.edit().putInt("layout",edge).apply();return null;});
                until(()->{
                    Object controller=field(menu.getApplication(),"watch");
                    android.view.View root=menu.findViewById(android.R.id.content);
                    android.view.View tile=(android.view.View)field(controller,"tile");
                    return field(controller,"root")==root && tile.isAttachedToWindow() && tile.getWidth()>0 &&
                        (root.getPaddingLeft()>0)==(edge==3) && (root.getPaddingTop()>0)==(edge==1) &&
                        (root.getPaddingRight()>0)==(edge==4) && (root.getPaddingBottom()>0)==(edge==2);
                },"Incorrect menu padding for edge "+edge);
            }
            onUi(()->{prefs.edit().putBoolean("enabled",false).apply();return null;});
            until(()->field(menu.getApplication(),"watch")==null,"Transit remained enabled");
            out.putBoolean("transitEdges",true);
        }finally{
            onUi(()->{prefs.edit().putBoolean("enabled",enabled).putInt("layout",old).apply();return null;});
            if(settings!=null)runOnMainSync(settings::finish);
        }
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
            replayCategories(out);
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
            try{sustainedLive(origin,out);}finally{closeScreen();}
            titleSections(out);
            status=-1;
        }catch(Throwable failure){out.putString("failure",failure.toString());android.util.Log.e("RelayPlaybackProbe","Playback test",failure);}
        finish(status,out);
    }
}
