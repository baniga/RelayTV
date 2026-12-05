package tv.relay.player;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.ui.PlayerView;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

public final class WatchActivity extends Activity {
    private ExoPlayer player;
    private PlayerView surface;
    private GuideStrip strip;
    private AlertDialog error;
    private Dialog synopsis;
    private boolean centerPending;
    private Program recording;
    private Dialog loadingSynopsis;
    private long requestedTime;
    private LiveSession session;
    private final Handler timer=new Handler();
    private final ThreadPoolExecutor guidePool=new ThreadPoolExecutor(2,2,15,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    private Future<?> guideJob;
    private final Runnable stalled=this::advance, tune=this::playOption, fetch=this::loadGuide;
    private final Runnable tick=new Runnable(){public void run(){
        if(session!=null&&strip.visible()){
            LiveSession.Guide guide=session.guides.get(channel());
            if(guide!=null)strip.setListings(guide.programs,true);
            loadGuide();
        }
        timer.postDelayed(this,8000);
    }};
    private ArrayList<Bundle> options;
    private int index,cursor,generation;
    private boolean live,autoPlay=true,active,failed;
    private long position,windowEnd,pendingTime=-1;
    private boolean continuous;
    private MinutePreviews previews;
    private SeekFilmstrip filmstrip;
    private long scrubNow;
    private boolean swallowCenterUp,episodeWasPlaying;
    private long episodeOriginMs=-1,episodeDurationMs;
    private boolean scrubFailed;
    private void discardSeek(){
        if(episodeOriginMs>=0){finishEpisodeSeek(episodeOriginMs);return;}
        pendingTime=-1;if(filmstrip!=null&&filmstrip.isOpen())filmstrip.hide();
    }
    private void finishEpisodeSeek(long targetMs){
        pendingTime=-1;filmstrip.hide();episodeOriginMs=-1;position=targetMs;autoPlay=episodeWasPlaying;
        if(player==null)return;
        View output=surface.getVideoSurfaceView();
        if(output instanceof SurfaceView)player.setVideoSurfaceView((SurfaceView)output);
        else if(output instanceof TextureView)player.setVideoTextureView((TextureView)output);
        if(scrubFailed||player.getPlayerError()!=null)playOption();
        else{player.seekTo(targetMs);player.setPlayWhenReady(autoPlay);}
        scrubFailed=false;
    }
    private String title;
    private Player.Listener listener;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN);
        Bundle data=state==null?getIntent().getExtras():state;
        options=data.getParcelableArrayList("options");if(options==null||options.isEmpty()){finish();return;}
        live=data.getBoolean("live");title=data.getString("title","");index=data.getInt("index");
        recording=LiveSession.restoreBroadcast(data.getBundle("broadcast"));
        windowEnd=data.getLong("end");continuous=data.getBoolean("continuous");
        cursor=data.getInt("cursor");position=data.getLong("position");autoPlay=data.getBoolean("auto",true);
        String token=getIntent().getStringExtra("session");
        if(token!=null&&LiveSession.current!=null&&token.equals(LiveSession.current.token))session=LiveSession.current;
        FrameLayout root=new FrameLayout(this);surface=new PlayerView(this);
        surface.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);surface.setKeepContentOnPlayerReset(true);
        surface.setControllerShowTimeoutMs(4000);surface.setShowSubtitleButton(true);root.addView(surface);
        strip=new GuideStrip(this);root.addView(strip,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));strip.close();
        filmstrip=new SeekFilmstrip(this,new SeekFilmstrip.Source(){
            public Bundle at(long seconds){return previewAt(seconds);}
            public androidx.media3.exoplayer.source.MediaSource media(Bundle option){return mediaSource(option,false,false);}
            public ExoPlayer episodePlayer(){return episodeOriginMs>=0?player:null;}
            public void commit(){commitSeek();}
        });
        previews=new MinutePreviews(this);filmstrip.minutes=previews;root.addView(filmstrip,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        setContentView(root);surface.requestFocus();
        if(session!=null)bindChannel();
        else if(token!=null)restoreSession(token,data.getString("anchor",getIntent().getStringExtra("anchor")));
    }
    private void restoreSession(String token,String anchor){
        guidePool.execute(()->{
            try{
                JSONArray sources=new JSONArray(getSharedPreferences("MainActivity",MODE_PRIVATE).getString("sources","[]"));
                Source source=Source.restore(sources.getJSONObject(getIntent().getIntExtra("sourceIndex",0)));
                Provider provider=new Provider(this,source);
                String category=getIntent().getStringExtra("category"),term=getIntent().getStringExtra("search");
                List<Channel> visible=new ArrayList<>();int found=-1;
                ChannelIndex index=provider.channelIndex(source.favorites);
                String market=getIntent().getStringExtra("market");boolean favorites=getIntent().getBooleanExtra("favorites",false);
                for(Channel c:index.search(index.all,term==null?"":term)){
                    if(market!=null&&!market.equals(ChannelIndex.marketKey(c))||favorites&&!index.stars.contains(c))continue;
                    if(category!=null&&!category.isEmpty()&&!category.equals(c.primary().group))continue;
                    if(Channels.anchor(c.primary()).equals(anchor))found=visible.size();
                    visible.add(c);
                }
                if(found<0)return;
                final int at=found;runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    cursor=at;session=new LiveSession(provider,visible,token);LiveSession.current=session;bindChannel();
                });
            }catch(Exception ignored){/* The saved stream can still play while the source is unavailable. */}
        });
    }
    private Channel channel(){return session.channels.get(cursor);}
    private void bindChannel(){
        surface.setUseController(false);liveStrip();strip.mode(live,title);
        if(failed)strip.error(true);
        if(options.get(index).containsKey("userPauseMs"))strip.setPlaybackPaused(true);
    }
    private void liveStrip(){
        previews.bind(session,channel());if(active&&live)previews.resume();
        LiveSession.Guide cached=session.guides.get(channel());
        strip.channel(channel(),cached==null?null:cached.programs);
        timer.removeCallbacks(fetch);if(active)timer.postDelayed(fetch,180);
    }
    private void cancelGuide(){
        if(guideJob!=null){guideJob.cancel(true);guideJob=null;guidePool.purge();}
        timer.removeCallbacks(fetch);
    }
    private void loadGuide(){
        if(!active||session==null||guideJob!=null)return;
        Channel target=channel();LiveSession.Guide cached=session.guides.get(target);
        if(cached!=null&&cached.fresh())return;
        int ticket=generation;LiveSession source=session;
        guideJob=guidePool.submit(()->{
            List<Program> result;
            try{result=source.provider.programs(target,partial->runOnUiThread(()->{
                if(active&&generation==ticket&&session==source&&channel()==target){
                    strip.setListings(partial,true);finishSynopsisLoad(false);
                }
            }));}catch(Exception unavailable){result=Collections.emptyList();}
            if(Thread.currentThread().isInterrupted())return;
            LiveSession.Guide entry=new LiveSession.Guide(result);
            runOnUiThread(()->{
                if(!active||generation!=ticket||session!=source||channel()!=target)return;
                guideJob=null;source.guides.put(target,entry);strip.setListings(entry.programs,true);finishSynopsisLoad(true);
            });
        });
    }
    private void zap(int direction){
        int count=session.channels.size();if(count<2&&live){discardSeek();strip.show(false);return;}
        discardSeek();filmstrip.clear();cursor=(cursor+direction+count)%count;
        cancelGuide();generation++;liveStrip();
        select(null,true);
    }
    private boolean select(Program program,boolean debounce){
        ArrayList<Bundle> next=session.options(channel(),program);
        if(next.isEmpty()){Toast.makeText(this,"השידור אינו זמין בארכיון",Toast.LENGTH_SHORT).show();return false;}
        discardSeek();recording=program;continuous=false;windowEnd=program==null?0:Math.min(System.currentTimeMillis()/1000,program.end);
        timer.removeCallbacks(tune);timer.removeCallbacks(stalled);detachListener();
        live=program==null;title=live?channel().name():program.title;failed=false;options=next;index=0;position=live?0:Math.max(0,program.start-origin())*1000;autoPlay=true;
        if(live)previews.resume();else previews.pause();strip.mode(live,title);strip.show(false);
        if(debounce)timer.postDelayed(tune,120);else playOption();
        return true;
    }
    private long origin(){return options.get(index).getLong("origin");}
    private void shift(int direction,int repeats){
        if(channel().days<=0){strip.openGuide();strip.move(direction>0?-1:1);loadGuide();return;}
        if(pendingTime<0)scrubNow=System.currentTimeMillis()/1000;
        long at=pendingTime>=0?pendingTime:Math.min(scrubNow,viewedTime());
        pendingTime=ReplayTime.target(at,direction,repeats,channel().days,scrubNow);
        strip.close();
        filmstrip.show(pendingTime,scrubNow-channel().days*86400L,scrubNow,60,true,channel().name());
    }
    private void shiftMovie(int direction,int repeats){
        if(episodeOriginMs<0){
            episodeDurationMs=player.getDuration();
            if(episodeDurationMs<=0||!player.isCurrentMediaItemSeekable())return;
            episodeOriginMs=player.getCurrentPosition();episodeWasPlaying=player.getPlayWhenReady();scrubFailed=false;player.pause();
        }
        long duration=episodeDurationMs;
        long last=Math.max(0,(duration-1)/1000);
        long step=repeats<3?10:repeats<10?30:120;
        long selected=pendingTime>=0?pendingTime:episodeOriginMs/1000;
        pendingTime=Math.max(0,Math.min(last,selected+direction*step));
        surface.hideController();filmstrip.show(pendingTime,0,last,10,false,title);
    }
    private Bundle previewAt(long seconds){
        if(session==null){if(scrubFailed)return null;Bundle opt=new Bundle(options.get(index));opt.putLong("previewMs",seconds*1000);return opt;}
        if(seconds>=scrubNow)return null;
        long now=System.currentTimeMillis()/1000;
        ArrayList<Bundle> archive=session.options(channel(),new Program("",seconds,Math.min(seconds+90,now),null));
        if(archive.isEmpty())return null;
        Bundle opt=archive.get(0);opt.putLong("previewMs",Math.max(0,seconds-opt.getLong("origin"))*1000);return opt;
    }
    private void commitSeek(){
        long target=pendingTime;
        if(episodeOriginMs>=0){finishEpisodeSeek(target<0?episodeOriginMs:target*1000);return;}
        discardSeek();if(target<0||!active||player==null||session==null)return;
        long now=System.currentTimeMillis()/1000;target=Math.max(target,now-channel().days*86400L);
        if(ReplayTime.liveEdge(target,scrubNow)){
            if(!live)select(null,false);strip.scrub(now);return;
        }
        if(!live&&!failed&&player!=null&&!ArchiveDvr.shift(options.get(index))&&player.isCurrentMediaItemSeekable()&&target>=origin()&&target<windowEnd
                &&player.getDuration()!=C.TIME_UNSET&&(target-origin())*1000<player.getDuration()){
            position=(target-origin())*1000;player.seekTo(position);strip.scrub(target);return;
        }
        if(openWindow(target,now))strip.scrub(target);
    }
    private boolean openWindow(long target,long now){
        String name=channel().name();LiveSession.Guide g=session.guides.get(channel());
        if(g!=null)for(Program pr:g.programs)if(pr.start<=target&&target<pr.end){name=pr.title;break;}
        if(!select(new Program(name,target,ReplayTime.windowEnd(target,now),null),false))return false;
        continuous=true;return true;
    }
    boolean waitingForLiveVideo(Player attempt) {
        return active && live && !failed && session!=null && player==attempt && player.getPlayWhenReady()
                && pendingTime<0 && !isFinishing() && !isDestroyed();
    }
    void recoverLiveVideo(Player attempt,String why) {
        if(!waitingForLiveVideo(attempt))return;
        PlaybackSources.videoFailure(this,why);
        if(index+1<options.size()){advance();return;}
        Bundle feed=options.get(index);
        if(!feed.getBoolean("retriedLivePicture")) {
            feed.putBoolean("retriedLivePicture",true);
            Toast.makeText(this,"טרם התקבלה תמונה. מתחבר מחדש לשידור החי…",Toast.LENGTH_SHORT).show();
            playOption();return;
        }
        player.stop();failed=true;strip.error(true);
        Toast.makeText(this,why,Toast.LENGTH_LONG).show();
        feed.remove("retriedLivePicture");
    }
    private void detachListener(){if(player!=null&&listener!=null){player.removeListener(listener);listener=null;}}
    void compatibilityStarted() {
        timer.removeCallbacks(stalled);
        detachListener();
        PlaybackSources.compatibilityStarted(this);
    }

    void compatibilityStopped() {
        if (index + 1 < options.size()) advance(); else playOption();
    }

    private void playOption(){
        InterlacedLive.close(this);
        if(!active||player==null)return;
        if(!live && ArchiveDvr.resume(options.get(index)))position=0;
        timer.removeCallbacks(stalled);detachListener();failed=false;if(session!=null)strip.error(false);

        listener=new Player.Listener(){
            @Override public void onPlaybackStateChanged(int state){
                if(listener!=this)return;
                timer.removeCallbacks(stalled);
                if(state==Player.STATE_ENDED&&continuous&&windowEnd>0){
                    Player.Listener attempt=this;
                    timer.post(()->{if(listener!=attempt||!active||pendingTime>=0)return;
                        long now=System.currentTimeMillis()/1000;
                        if(ReplayTime.liveEdge(windowEnd,now))select(null,false);else openWindow(windowEnd,now);
                    });return;
                }
                if(index+1<options.size()&&(state==Player.STATE_ENDED&&live||state==Player.STATE_BUFFERING&&player.getPlayWhenReady()))
                    timer.postDelayed(stalled,state==Player.STATE_ENDED?0:22000);
            }
            @Override public void onPlayerError(PlaybackException ex){
                if(listener!=this||!active)return;
                if(episodeOriginMs>=0){scrubFailed=true;return;}
                Player.Listener attempt=this;
                timer.post(()->{if(listener!=attempt||!active)return;
                    if(index+1<options.size()){advance();return;}
                    failed=true;
                    if(session!=null){strip.error(true);return;}
                    error=new AlertDialog.Builder(WatchActivity.this).setTitle("הניגון נעצר").setMessage("השידור אינו זמין כרגע.")
                        .setPositiveButton("נסה שוב",(d,w)->{index=0;playOption();}).setNegativeButton("חזרה",(d,w)->finish()).show();
                });
            }
        };
        PlaybackSources.start(this,player,options,index,session,cursor);
        player.setPlayWhenReady(autoPlay);
        if(live && InterlacedLive.startLive(this,player,surface,options.get(index)))return;
        player.setMediaSource(mediaSource(options.get(index),live,index+1<options.size()),live ? C.TIME_UNSET : position);
        player.addListener(listener);player.prepare();
    }
    private androidx.media3.exoplayer.source.MediaSource mediaSource(Bundle option,boolean isLive,boolean fallback){
        Bundle b=option.getBundle("headers");Map<String,String> headers=new HashMap<>();
        if(b!=null)for(String key:b.keySet())headers.put(key,b.getString(key));
        DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setUserAgent("RelayTV/1.4").setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers);
        String url=option.getString("url");
        String path=android.net.Uri.parse(url).getPath();
        DataSource.Factory transport=isLive&&path!=null&&path.toLowerCase(Locale.ROOT).endsWith(".ts")
                ?()->new LiveTransport(http.createDataSource()):http;
        if ("relaytg".equals(android.net.Uri.parse(url).getScheme())) transport=()->new TelegramMedia(this);
        DefaultMediaSourceFactory media=new DefaultMediaSourceFactory(transport);
        androidx.media3.exoplayer.hls.HlsMediaSource.Factory hls=null;
        if((isLive || option.containsKey("origin")) && transport==http && androidx.media3.common.util.Util.inferContentType(android.net.Uri.parse(url))==C.CONTENT_TYPE_HLS) {
            hls=new androidx.media3.exoplayer.hls.HlsMediaSource.Factory(http)
                    .setExtractorFactory(new androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory(
                            androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES,true));
        }
        if(fallback || option.containsKey("origin")) {
            DefaultLoadErrorHandlingPolicy policy=new DefaultLoadErrorHandlingPolicy(){
            @Override public long getRetryDelayMsFor(LoadErrorInfo info){
                if(info.exception instanceof HttpDataSource.InvalidResponseCodeException){
                    int code=((HttpDataSource.InvalidResponseCodeException)info.exception).responseCode;
                    if(code==401||code==403||code==404||code==410||code==456)return C.TIME_UNSET;
                }
                return super.getRetryDelayMsFor(info);
            }
            };
            media.setLoadErrorHandlingPolicy(policy);
            if(hls!=null)hls.setLoadErrorHandlingPolicy(policy);
        }
        MediaItem item=MediaItem.fromUri(url);
        return hls==null?media.createMediaSource(item):hls.createMediaSource(item);
    }
    private void advance(){
        if(!active||player==null||index+1>=options.size())return;
        PlaybackSources.advance(this,player);
        long absolute=live?0:options.get(index).containsKey("origin")?viewedTime()*1000:Math.max(position,player.getCurrentPosition());
        index++;position=live?0:Math.max(0,absolute-origin()*1000);
        if(!live && ArchiveDvr.shift(options.get(index)))options.get(index).putLong("dvrResumeMs",absolute);
        playOption();
    }
    @Override protected void onStart(){
        super.onStart();if(isFinishing())return;active=true;
        player=new ExoPlayer.Builder(this).build();surface.setPlayer(player);
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        playOption();if(session!=null&&live)previews.resume();if(session!=null)timer.postDelayed(fetch,180);timer.postDelayed(tick,8000);
    }
    @Override protected void onStop(){
        if(!live && options!=null && !options.isEmpty())ArchiveDvr.bookmark(this,player,options.get(index));
        InterlacedLive.close(this);
        centerPending=false;if(loadingSynopsis!=null){loadingSynopsis.dismiss();loadingSynopsis=null;}if(synopsis!=null)synopsis.dismiss();
        if(previews!=null)previews.pause();discardSeek();active=false;generation++;cancelGuide();timer.removeCallbacksAndMessages(null);strip.close();
        if(player!=null){if(!live&&listener!=null)position=player.getCurrentPosition();autoPlay=player.getPlayWhenReady();
            detachListener();surface.setPlayer(null);player.release();player=null;}
        if(error!=null){error.dismiss();error=null;}super.onStop();
    }
    @Override protected void onDestroy(){if(previews!=null)previews.close();guidePool.shutdownNow();if(isFinishing()&&LiveSession.current==session)LiveSession.current=null;super.onDestroy();}
    @Override public void onSaveInstanceState(Bundle out){
        if(!live && options!=null && !options.isEmpty())ArchiveDvr.bookmark(this,player,options.get(index));
        super.onSaveInstanceState(out);out.putBundle("broadcast",LiveSession.broadcast(recording));out.putLong("end",windowEnd);out.putBoolean("continuous",continuous);out.putInt("index",index);out.putInt("cursor",cursor);out.putString("title",title);out.putBoolean("live",live);
        out.putParcelableArrayList("options",options);out.putLong("position",episodeOriginMs>=0?episodeOriginMs:!live&&player!=null&&listener!=null?player.getCurrentPosition():position);
        out.putBoolean("auto",episodeOriginMs>=0?episodeWasPlaying:player!=null?player.getPlayWhenReady():autoPlay);
        if(session!=null)out.putString("anchor",Channels.anchor(channel().primary()));
    }
    @Override public void onBackPressed(){
        if(pendingTime>=0){discardSeek();return;}
        if(session!=null){
            if(strip.visible()){strip.close();return;}
            if(!live&&getIntent().getBooleanExtra("library",false)){finish();return;}
            if(!live){select(null,false);return;}
            setResult(RESULT_OK,new Intent().putExtra("cursor",cursor));
        }
        super.onBackPressed();
    }
    private long viewedTime(){
        long paused = options.get(index).getLong("userPauseMs", -1);
        if (paused >= 0) return paused / 1000;
        if(live)return System.currentTimeMillis()/1000;
        long nativeMs=InterlacedLive.archiveTime(this);
        if(nativeMs>=0)return nativeMs/1000;
        if(player!=null && options.get(index).containsKey("origin"))return ArchiveDvr.absoluteMs(player,options.get(index))/1000;
        long ms=player!=null&&listener!=null?player.getCurrentPosition():position;
        return origin()+Math.max(0,ms)/1000;
    }
    private Program viewedProgram(long at){
        Program listed=strip.at(at);
        if(!live&&!continuous&&recording!=null&&recording.start<=at&&at<=recording.end){
            if(!recording.summary.isEmpty()||listed==null||!listed.title.equals(recording.title))return recording;
        }
        return listed;
    }
    private boolean replayable(Program p){
        long now=System.currentTimeMillis()/1000;
        return p!=null&&p.start>0&&p.start<now&&channel().days>0&&p.start>=now-channel().days*86400L;
    }
    private void readFromPlayback(){
        if(failed && PlaybackSources.available(this)){PlaybackSources.show(this);return;}
        discardSeek();requestedTime=viewedTime();Program p=viewedProgram(requestedTime);
        LiveSession.Guide guide=session.guides.get(channel());
        if(p!=null&&!p.summary.isEmpty()||guide!=null&&guide.fresh()){showPlaybackSynopsis(p);return;}
        final Dialog pending=new AlertDialog.Builder(this).setMessage("טוען את תקציר התוכנית…").create();
        loadingSynopsis=pending;pending.setOnDismissListener(d->{if(loadingSynopsis==pending)loadingSynopsis=null;});
        pending.show();loadGuide();
    }
    private void finishSynopsisLoad(boolean complete){
        if(loadingSynopsis==null||!loadingSynopsis.isShowing())return;
        Program p=viewedProgram(requestedTime);
        if(!complete&&(p==null||p.summary.isEmpty()))return;
        loadingSynopsis.dismiss();loadingSynopsis=null;showPlaybackSynopsis(p);
    }
    private void showPlaybackSynopsis(Program program){
        Program chosen=program!=null?program:new Program("פרטי השידור",0,0,null);
        strip.close();synopsis=ProgramDetails.show(this,channel().name(),chosen,
                replayable(chosen)?()->select(chosen,false):null,"לוח שידורים",()->{strip.openGuide();loadGuide();});
        synopsis.setOnDismissListener(d->{if(synopsis==d)synopsis=null;});
    }
    private void readSynopsis(){
        Program chosen=strip.selection();if(chosen==null)return;
        strip.reading(true);synopsis=ProgramDetails.show(this,channel().name(),chosen,strip.canReplay()?()->select(chosen,false):null,null);
        synopsis.setOnDismissListener(d->{synopsis=null;strip.reading(false);});
    }
    private long pausePointMs(Bundle feed) {
        if (!live) {
            long nativeTime = InterlacedLive.archiveTime(this);
            return nativeTime >= 0 ? nativeTime : ArchiveDvr.absoluteMs(player, feed);
        }
        long current = System.currentTimeMillis();
        long offset = player.getCurrentLiveOffset();
        return offset == C.TIME_UNSET ? current : current - Math.max(0, offset);
    }

    private boolean pauseWindowExpired(Bundle feed, long point) {
        Timeline timeline = player.getCurrentTimeline();
        int at = player.getCurrentMediaItemIndex();
        if (at >= 0 && at < timeline.getWindowCount()) {
            Timeline.Window window = timeline.getWindow(at, new Timeline.Window());
            if (!window.isDynamic) return false;
            if (window.windowStartTimeMs != C.TIME_UNSET) return point < window.windowStartTimeMs;
        }
        return player.getPlayerError() != null;
    }

    private void setChannelPlaying(boolean play) {
        Bundle feed = options.get(index);
        if (!play) {
            if (!feed.containsKey("userPauseMs")) feed.putLong("userPauseMs", pausePointMs(feed));
            autoPlay = false;
            timer.removeCallbacks(stalled);
            player.pause();
            if (session != null) strip.setPlaybackPaused(true);
            return;
        }
        long point = feed.getLong("userPauseMs", -1);
        feed.remove("userPauseMs");
        autoPlay = true;
        if (session != null) strip.setPlaybackPaused(false);
        if (point >= 0 && pauseWindowExpired(feed, point)) {
            long now = System.currentTimeMillis() / 1000;
            if (live && session != null && channel().days > 0 && openWindow(point / 1000, now)) return;
            if (ArchiveDvr.shift(feed)) {
                feed.putLong("dvrResumeMs", point);
                playOption();
                return;
            }
            if (live) {
                Toast.makeText(this, "נקודת ההשהיה כבר אינה זמינה. חוזר לשידור החי", Toast.LENGTH_SHORT).show();
                playOption();
                return;
            }
        }
        player.play();
    }

    private boolean pauseKey(KeyEvent event) {
        if (!active || player == null || options == null || options.isEmpty()) return false;
        Bundle feed = options.get(index);
        if (!live && !feed.containsKey("origin")) return false;
        int key = event.getKeyCode();
        boolean paused = feed.containsKey("userPauseMs");
        if (failed && !paused) return false;
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean center = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
        if (center) {
            if (session == null || pendingTime >= 0 || swallowCenterUp || strip.browsing()) return false;
            if (down || event.getAction() != KeyEvent.ACTION_UP || event.isCanceled()
                    || event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()) return false;
            centerPending = false;
            setChannelPlaying(paused || !player.getPlayWhenReady());
            return true;
        }
        if (key != KeyEvent.KEYCODE_MEDIA_PAUSE && key != KeyEvent.KEYCODE_MEDIA_PLAY
                && key != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false;
        if (down && event.getRepeatCount() == 0) {
            boolean play = key == KeyEvent.KEYCODE_MEDIA_PLAY || (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    && (paused || !player.getPlayWhenReady()));
            if (play != player.getPlayWhenReady() || (play && paused)) setChannelPlaying(play);
        }
        return true;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return pauseKey(event) || playbackKeys(event);
    }
    private boolean playbackKeys(KeyEvent event){
        if(!active)return super.dispatchKeyEvent(event);
        int k=event.getKeyCode();boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(k==KeyEvent.KEYCODE_MENU && PlaybackSources.available(this)){
            if(!down && !event.isCanceled())PlaybackSources.show(this);
            return true;
        }
        boolean center=k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER;
        if(center&&swallowCenterUp){
            if(!down)swallowCenterUp=false;return true;
        }
        if(center&&pendingTime>=0){
            if(down){swallowCenterUp=true;commitSeek();}return true;
        }
        if(pendingTime>=0&&(k==KeyEvent.KEYCODE_BACK||k==KeyEvent.KEYCODE_ESCAPE)){
            if(!down)discardSeek();return true;
        }
        boolean horizontal=k==KeyEvent.KEYCODE_DPAD_LEFT||k==KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean transportKey=k==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD||k==KeyEvent.KEYCODE_MEDIA_REWIND;
        if((horizontal||transportKey)&&session==null&&player!=null&&(episodeOriginMs>=0||(player.isCurrentMediaItemSeekable()&&player.getDuration()>0))&&(transportKey||pendingTime>=0||!surface.isControllerFullyVisible()
                ||getCurrentFocus() instanceof androidx.media3.ui.TimeBar)){
            if(down)shiftMovie(k==KeyEvent.KEYCODE_DPAD_LEFT||k==KeyEvent.KEYCODE_MEDIA_REWIND?-1:1,event.getRepeatCount());
            else if(event.getAction()==KeyEvent.ACTION_UP)filmstrip.releaseKey();
            return true;
        }
        if(session==null)return super.dispatchKeyEvent(event);
        switch(k){
            case KeyEvent.KEYCODE_DPAD_UP:case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if(down)zap(k==KeyEvent.KEYCODE_DPAD_UP||k==KeyEvent.KEYCODE_CHANNEL_UP?1:-1);return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:case KeyEvent.KEYCODE_DPAD_RIGHT:
                if(down){
                    if(strip.browsing()){strip.move(k==KeyEvent.KEYCODE_DPAD_RIGHT?-1:1);loadGuide();}
                    else shift(k==KeyEvent.KEYCODE_DPAD_LEFT?-1:1,event.getRepeatCount());
                }else if(event.getAction()==KeyEvent.ACTION_UP)filmstrip.releaseKey();return true;
            case KeyEvent.KEYCODE_INFO:
                if(down&&event.getRepeatCount()==0){
                    if(strip.browsing()&&ProgramDetails.available(strip.selection()))readSynopsis();
                    else{discardSeek();strip.openGuide();loadGuide();}
                }return true;
            case KeyEvent.KEYCODE_ENTER:case KeyEvent.KEYCODE_DPAD_CENTER:
                if(down){
                    if(event.getRepeatCount()==0)centerPending=true;
                }else if(event.getAction()==KeyEvent.ACTION_UP&&centerPending){
                    centerPending=false;if(event.isCanceled())return true;
                    if(event.getEventTime()-event.getDownTime()>=ViewConfiguration.getLongPressTimeout()){
                        Program chosen=strip.browsing()?strip.selection():viewedProgram(viewedTime());
                        if(replayable(chosen))select(chosen,false);
                        else if(failed){index=0;playOption();}
                    }else if(strip.browsing())readSynopsis();
                    else readFromPlayback();
                }return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:case KeyEvent.KEYCODE_MEDIA_REWIND:
                if(down)shift(k==KeyEvent.KEYCODE_MEDIA_REWIND?-1:1,event.getRepeatCount());else if(event.getAction()==KeyEvent.ACTION_UP)filmstrip.releaseKey();return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if(down&&event.getRepeatCount()==0&&player!=null){if(player.getPlayWhenReady())player.pause();else player.play();}return true;
            default:return super.dispatchKeyEvent(event);
        }
    }
}
