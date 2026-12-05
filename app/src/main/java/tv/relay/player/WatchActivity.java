package tv.relay.player;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.ui.AspectRatioFrameLayout;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

public final class WatchActivity extends Activity {
    private ExoPlayback player;
    private SurfaceView surface;
    private androidx.media3.ui.SubtitleView subtitles;
    private MediaController controller;
    private Button tracks;
    private long progressAt, measuredAt;
    private int shownBefore, lastShown, lastLost;
    private long lastTime;
    private boolean software, picture;
    private ExoPlayback pausedSession;
    private long liveAnchorWall, liveAnchorMedia, previewAfter;
    private boolean retriedInput, reconnectPending, suspendBackfill;
    private int liveRetries;
    private long healthySince;
    private final Runnable reconnect=this::reconnectLive;
    private void reconnectLive(){
        reconnectPending=false;
        if(active && live && autoPlay && !options.get(index).containsKey("userPauseMs"))startPlayback(false);
    }
    private final Runnable monitor=this::measure;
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
    private final Runnable tune=this::playOption, fetch=this::loadGuide;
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
        if(active)playOption();
        scrubFailed=false;
    }
    private String title;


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
        FrameLayout root=new FrameLayout(this);surface=new SurfaceView(this);
        AspectRatioFrameLayout frame=new AspectRatioFrameLayout(this);
        frame.addView(surface,new FrameLayout.LayoutParams(-1,-1));subtitles=new androidx.media3.ui.SubtitleView(this);subtitles.setUserDefaultStyle();subtitles.setUserDefaultTextSize();
        frame.addView(subtitles,new FrameLayout.LayoutParams(-1,-1));root.addView(frame,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        surface.setFocusable(true);
        controller=new MediaController(this);
        controller.setMediaPlayer(new Controls());
        controller.setAnchorView(surface);
        tracks=new Button(this);
        tracks.setText("שמע וכתוביות");
        tracks.setOnClickListener(v->chooseTracks());
        tracks.setVisibility(View.GONE);
        root.addView(tracks,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT));
        surface.setOnClickListener(v->{if(session==null)showControls();});
        strip=new GuideStrip(this);root.addView(strip,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));strip.close();
        filmstrip=new SeekFilmstrip(this,new SeekFilmstrip.Source(){
            public Bundle at(long seconds){return previewAt(seconds);}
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
        hideControls();liveStrip();strip.mode(live,title);
        if(failed)strip.error(true);
        if(options.get(index).containsKey("userPauseMs"))strip.setPlaybackPaused(true);
    }
    private void liveStrip(){
        previews.bind(session,channel());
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
    private void zap(int direction){zap(direction,true);}
    private void zap(int direction,boolean debounce){
        int count=session.channels.size();if(count<2&&live){discardSeek();strip.show(false);return;}
        discardSeek();filmstrip.clear();cursor=(cursor+direction+count)%count;
        cancelGuide();generation++;liveStrip();
        select(null,debounce);
    }
    private boolean select(Program program,boolean debounce){
        ArrayList<Bundle> next=session.options(channel(),program);
        if(next.isEmpty()){Toast.makeText(this,"השידור אינו זמין בארכיון",Toast.LENGTH_SHORT).show();return false;}
        discardSeek();recording=program;continuous=false;windowEnd=program==null?0:Math.min(System.currentTimeMillis()/1000,program.end);
        timer.removeCallbacks(tune);closePlayer();
        live=program==null;title=live?channel().name():program.title;failed=false;options=next;index=0;position=live?0:Math.max(0,program.start-origin())*1000;autoPlay=true;
        strip.mode(live,title);strip.show(false);
        if(debounce)timer.postDelayed(tune,120);else playOption();
        return true;
    }
    private long origin(){return options.get(index).getLong("origin");}
    private void shift(int direction,int repeats){
        if(channel().days<=0){strip.openGuide();strip.move(direction>0?-1:1);loadGuide();return;}
        if(pendingTime<0)scrubNow=System.currentTimeMillis()/1000;
        long at=pendingTime>=0?pendingTime:Math.min(scrubNow,viewedTime());
        pendingTime=ReplayTime.target(at,direction,repeats,channel().days,scrubNow);
        if(!ReplayTime.liveEdge(pendingTime,scrubNow))
            pendingTime=Math.max(scrubNow-channel().days*86400L,Math.min(scrubNow,MinutePreviews.slot(pendingTime)));
        strip.close();
        filmstrip.show(pendingTime,scrubNow-channel().days*86400L,scrubNow,30,true,channel().name());
    }
    private void shiftMovie(int direction,int repeats){
        if(episodeOriginMs<0){
            episodeDurationMs=player.duration();
            if(episodeDurationMs<=0||!player.isSeekable())return;
            episodeOriginMs=player.time();episodeWasPlaying=player.wantsPlay();scrubFailed=false;closePlayer();
        }
        long duration=episodeDurationMs;
        long last=Math.max(0,(duration-1)/1000);
        long step=repeats<3?10:repeats<10?30:120;
        long selected=pendingTime>=0?pendingTime:episodeOriginMs/1000;
        pendingTime=Math.max(0,Math.min(last,selected+direction*step));
        hideControls();filmstrip.show(pendingTime,0,last,10,false,title);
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
            if(!live || liveAnchorWall!=0)select(null,false);strip.scrub(now);return;
        }
        if(!live&&!failed&&player!=null&&!ArchiveDvr.shift(options.get(index))&&player.isSeekable()&&target>=origin()&&target<windowEnd
                &&(target-origin())*1000<player.duration()){
            position=(target-origin())*1000;player.seek(position);strip.scrub(target);return;
        }
        if(openWindow(target,now))strip.scrub(target);
    }
    private boolean openWindow(long target,long now){
        String name=channel().name();LiveSession.Guide g=session.guides.get(channel());
        if(g!=null)for(Program pr:g.programs)if(pr.start<=target&&target<pr.end){name=pr.title;break;}
        if(!select(new Program(name,target,ReplayTime.windowEnd(target,now),null),false))return false;
        continuous=true;return true;
    }
    private void closePlayer(){
        timer.removeCallbacks(monitor);timer.removeCallbacks(reconnect);reconnectPending=false;
        if(previews!=null)previews.pause();
        pausedSession=null;
        liveAnchorWall=0;
        if(player!=null){player.close();player=null;}
    }
    private void playOption(){retriedInput=false;liveRetries=0;suspendBackfill=false;startPlayback(false);}
    private void startPlayback(boolean useSoftware){
        closePlayer();
        if(!active)return;
        Bundle feed=options.get(index);
        if(!live && ArchiveDvr.resume(feed))position=0;
        if(!live && ArchiveDvr.shift(feed) && position>0){
            feed.putLong("dvrResumeMs",origin()*1000+position);
            ArchiveDvr.resume(feed);position=0;
        }
        failed=false;
        if(session!=null)strip.error(false);
        PlaybackSources.start(this,options,index,session,cursor);
        software=useSoftware;
        feed.putString("decoder",software?"ExoPlayer · ניסיון תוכנה":"ExoPlayer · בחירה אוטומטית");
        progressAt=measuredAt=SystemClock.elapsedRealtime();
        previewAfter=measuredAt+15000;healthySince=0;
        lastTime=-1;shownBefore=lastShown=lastLost=0;picture=false;
        player=new ExoPlayback(this,surface,null,new ExoPlayback.Events(){
            public void playing(){feed.putString("feedState",autoPlay?"מתנגן":"מושהה");PlaybackSources.update(WatchActivity.this);}
            public void ended(){
                if(feed.containsKey("userPauseMs")){pausedSession=null;return;}
                if(continuous && windowEnd>0 && pendingTime<0){
                    long now=System.currentTimeMillis()/1000;
                    if(ReplayTime.liveEdge(windowEnd,now))select(null,false);else openWindow(windowEnd,now);
                }else if(live)playbackFailure("השידור החי הסתיים");
                else {feed.putString("feedState","השידור הסתיים");PlaybackSources.update(WatchActivity.this);if(session==null)showControls();}
            }
            public void failed(String why){
                if(feed.containsKey("userPauseMs")){pausedSession=null;return;}
                if(liveAnchorWall!=0 && live && session!=null && channel().days>0 &&
                        why.equals("ERROR_CODE_BEHIND_LIVE_WINDOW") && openWindow(livePointMs()/1000,System.currentTimeMillis()/1000))return;
                if(!software && (why.equals("ERROR_CODE_DECODING_FAILED") || why.equals("ERROR_CODE_DECODER_INIT_FAILED"))){
                    if(!live)position=player.time();
                    startPlayback(true);return;
                }
                playbackFailure(why);
            }
        });
        player.setSubtitles(subtitles);
        player.open(feed,live?0:position,autoPlay,software,live);
        timer.postDelayed(monitor,1000);
    }
    private void measure(){
        if(!active||player==null||failed)return;
        long now=SystemClock.elapsedRealtime();
        Bundle feed=options.get(index);
        DecoderCounters stats=player.stats();
        int shown=stats==null?0:stats.renderedOutputBufferCount;
        long time=player.time();
        boolean audioOnly=player.audioOnly();
        boolean progressing=shown>lastShown;
        if(!player.decoder.isEmpty())feed.putString("decoder","ExoPlayer · "+player.decoder);
        boolean audioProgress=audioOnly && !feed.getBoolean("firstFrame") && time>lastTime;
        if(live){
            if(player.wantsPlay() && (progressing||audioProgress)){
                if(healthySince==0)healthySince=now;
                if(now-healthySince>=30000)liveRetries=0;
            }else healthySince=0;
        }
        if(progressing||audioProgress){
            if(!picture){PlaybackSources.rendered(this);picture=true;}
            if(progressing)feed.putBoolean("firstFrame",true);
            progressAt=now;
        }
        if(session!=null && progressing && !filmstrip.isOpen() && player.video.isPlaying())
            previews.capture(surface,viewedTime());
        if(!player.wantsPlay())progressAt=now;
        if(stats!=null && now-measuredAt>=3000){
            int frames=shown-shownBefore;
            int lost=Math.max(0,stats.droppedBufferCount-lastLost);
            Format track=player.track();
            String source=track==null?"":track.width+"×"+track.height+
                    (track.frameRate>0?String.format(Locale.ROOT," · %.1f FPS במקור",track.frameRate):"");
            String output=frames>0?String.format(Locale.ROOT,"%.1f FPS בפלט · %d אבדו",frames*1000.0/(now-measuredAt),lost):"קצב הפלט אינו זמין";
            if(picture)feed.putString("videoStage",source.isEmpty()?output:source+" · "+output);
            if(session!=null && live){
                if(!player.video.isPlaying() || !progressing || lost>1 || player.video.getTotalBufferedDuration()<3000){
                    previews.pause();previewAfter=now+15000;
                }else if(!suspendBackfill && now>=previewAfter)previews.resume();
            }
            lastLost=stats.droppedBufferCount;shownBefore=shown;measuredAt=now;PlaybackSources.update(this);
        }
        lastTime=time;lastShown=shown;
        if((live || feed.containsKey("origin") || index+1<options.size()) && player.wantsPlay() && now-progressAt>=(live && picture?12000:22000)){
            if((!live || liveRetries>0) && !software && player.track()!=null && player.video.isPlaying() && player.video.getTotalBufferedDuration()>2000){
                PlaybackSources.videoFailure(this,"ניסיון פענוח בתוכנה לאחר עצירת הווידאו");
                if(!live)position=player.time();
                startPlayback(true);
            }else playbackFailure("השידור הפסיק להתקדם");
            return;
        }
        if(player!=null)timer.postDelayed(monitor,1000);
    }
    private void playbackFailure(String why){
        if(!active||failed||reconnectPending)return;
        PlaybackSources.videoFailure(this,why);
        if(episodeOriginMs>=0){scrubFailed=true;return;}
        if(index+1<options.size()){advance();return;}
        if(live && autoPlay && liveRetries<5){
            suspendBackfill=true;
            if(previews!=null)previews.pause();
            timer.removeCallbacks(monitor);
            reconnectPending=true;
            timer.postDelayed(reconnect,500L<<liveRetries++);
            return;
        }
        if(!live && !retriedInput && !software){
            retriedInput=true;
            if(!live && player!=null)position=player.time();
            startPlayback(false);return;
        }
        failed=true;
        if(session!=null){strip.error(true);return;}
        error=new AlertDialog.Builder(this).setTitle("הניגון נעצר").setMessage(why)
            .setPositiveButton("נסה שוב",(d,w)->{index=0;playOption();}).setNegativeButton("חזרה",(d,w)->finish()).show();
    }
    private void advance(){
        if(!active||player==null||index+1>=options.size())return;
        PlaybackSources.advance(this);
        long absolute=live?0:options.get(index).containsKey("origin")?viewedTime()*1000:Math.max(position,player.time());
        index++;position=live?0:Math.max(0,absolute-origin()*1000);
        if(!live && ArchiveDvr.shift(options.get(index)))options.get(index).putLong("dvrResumeMs",absolute);
        playOption();
    }
    @Override protected void onStart(){
        super.onStart();if(isFinishing())return;active=true;
        playOption();if(session!=null)timer.postDelayed(fetch,180);timer.postDelayed(tick,8000);
    }
    @Override protected void onStop(){
        if(!live && options!=null && !options.isEmpty())ArchiveDvr.bookmark(player,options.get(index));
        hideControls();
        centerPending=false;if(loadingSynopsis!=null){loadingSynopsis.dismiss();loadingSynopsis=null;}if(synopsis!=null)synopsis.dismiss();
        if(previews!=null)previews.pause();active=false;discardSeek();generation++;cancelGuide();timer.removeCallbacksAndMessages(null);strip.close();
        if(player!=null){if(!live)position=player.time();autoPlay=player.wantsPlay();closePlayer();}
        if(error!=null){error.dismiss();error=null;}super.onStop();
    }
    @Override protected void onDestroy(){if(previews!=null)previews.close();guidePool.shutdownNow();if(isFinishing()&&LiveSession.current==session)LiveSession.current=null;super.onDestroy();}
    @Override public void onSaveInstanceState(Bundle out){
        if(!live && options!=null && !options.isEmpty())ArchiveDvr.bookmark(player,options.get(index));
        super.onSaveInstanceState(out);out.putBundle("broadcast",LiveSession.broadcast(recording));out.putLong("end",windowEnd);out.putBoolean("continuous",continuous);out.putInt("index",index);out.putInt("cursor",cursor);out.putString("title",title);out.putBoolean("live",live);
        out.putParcelableArrayList("options",options);out.putLong("position",episodeOriginMs>=0?episodeOriginMs:!live&&player!=null?player.time():position);
        out.putBoolean("auto",episodeOriginMs>=0?episodeWasPlaying:player!=null?player.wantsPlay():autoPlay);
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
        if(live)return livePointMs()/1000;
        if(player!=null && options.get(index).containsKey("origin"))return ArchiveDvr.absoluteMs(player,options.get(index))/1000;
        long ms=player!=null?player.time():position;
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
    private long livePointMs() {
        long now=System.currentTimeMillis();
        if(player==null)return now;
        return liveAnchorWall==0 ? now-player.liveOffsetMs() :
                Math.min(now,liveAnchorWall+Math.max(0,player.time()-liveAnchorMedia));
    }

    private void setChannelPlaying(boolean play) {
        Bundle feed = options.get(index);
        if (!play) {
            if (!feed.containsKey("userPauseMs")) {
                feed.putLong("userPauseMs",live ? livePointMs() : ArchiveDvr.absoluteMs(player,feed));
                pausedSession=player;
            }
            previews.pause();
            autoPlay = false;
            
            player.pause();
            if (session != null) strip.setPlaybackPaused(true);
            return;
        }
        long point = feed.getLong("userPauseMs", -1);
        feed.remove("userPauseMs");
        autoPlay = true;
        if (session != null) strip.setPlaybackPaused(false);
        boolean held=pausedSession==player && !player.failed() &&
                (!live && !ArchiveDvr.shift(feed) || player.holdsPause());
        pausedSession=null;
        if (point >= 0 && held && live) {
            liveAnchorWall=point;
            liveAnchorMedia=player.time();
        }
        if (point >= 0 && !held) {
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
        measuredAt=progressAt=SystemClock.elapsedRealtime();
        DecoderCounters stats=player.stats();
        if(stats!=null){shownBefore=lastShown=stats.renderedOutputBufferCount;lastLost=stats.droppedBufferCount;}
        previewAfter=measuredAt+15000;healthySince=0;
        if(failed || player.failed())playOption();else player.play();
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
            setChannelPlaying(paused || !player.wantsPlay());
            return true;
        }
        if (key != KeyEvent.KEYCODE_MEDIA_PAUSE && key != KeyEvent.KEYCODE_MEDIA_PLAY
                && key != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false;
        if (down && event.getRepeatCount() == 0) {
            boolean play = key == KeyEvent.KEYCODE_MEDIA_PLAY || (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    && (paused || !player.wantsPlay()));
            if (play != player.wantsPlay() || (play && paused)) setChannelPlaying(play);
        }
        return true;
    }

    private final Runnable hideTracks=()->tracks.setVisibility(View.GONE);
    private void hideControls(){
        if(controller!=null)controller.hide();
        timer.removeCallbacks(hideTracks);if(tracks!=null)tracks.setVisibility(View.GONE);
    }
    private void showControls(){
        if(!active||player==null)return;
        controller.show(4000);tracks.setVisibility(View.VISIBLE);
        timer.removeCallbacks(hideTracks);timer.postDelayed(hideTracks,4000);
    }
    private void chooseTracks(){
        if(player==null||player.video==null)return;
        ExoPlayback owner=player;
        ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        boolean subtitles=false;
        for(Tracks.Group group:owner.video.getCurrentTracks().getGroups()){
            int type=group.getType();
            if(type!=C.TRACK_TYPE_AUDIO && type!=C.TRACK_TYPE_TEXT)continue;
            for(int i=0;i<group.length;i++){
                if(!group.isTrackSupported(i))continue;
                Format format=group.getTrackFormat(i);final int index=i;
                String name=format.label!=null?format.label:format.language!=null?format.language:Integer.toString(i+1);
                labels.add((type==C.TRACK_TYPE_AUDIO?"שמע · ":"כתוביות · ")+name+(group.isTrackSelected(i)?" ✓":""));
                actions.add(()->owner.video.setTrackSelectionParameters(owner.video.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(type,false).setOverrideForType(new TrackSelectionOverride(group.getMediaTrackGroup(),index)).build()));
                subtitles|=type==C.TRACK_TYPE_TEXT;
            }
        }
        if(subtitles){
            labels.add("כיבוי כתוביות");
            actions.add(()->owner.video.setTrackSelectionParameters(owner.video.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build()));
        }
        if(labels.isEmpty()){Toast.makeText(this,"אין רצועות זמינות",Toast.LENGTH_SHORT).show();return;}
        new AlertDialog.Builder(this).setTitle("שמע וכתוביות").setItems(labels.toArray(new String[0]),
            (dialog,i)->{if(player==owner)actions.get(i).run();}).show();
    }
    private final class Controls implements MediaController.MediaPlayerControl{
        public void start(){if(player!=null){if(player.video!=null&&player.duration()>0&&player.time()>=player.duration()-250){position=0;autoPlay=true;playOption();}else player.play();}}
        public void pause(){if(player!=null)player.pause();}
        public int getDuration(){return player==null?0:(int)Math.min(Integer.MAX_VALUE,Math.max(0,player.duration()));}
        public int getCurrentPosition(){return player==null?0:(int)Math.min(Integer.MAX_VALUE,player.time());}
        public void seekTo(int ms){if(player!=null&&player.isSeekable())player.seek(ms);}
        public boolean isPlaying(){return player!=null&&player.video!=null&&player.video.isPlaying();}
        public int getBufferPercentage(){return 0;}
        public boolean canPause(){return true;}
        public boolean canSeekBackward(){return player!=null&&player.isSeekable();}
        public boolean canSeekForward(){return canSeekBackward();}
        public int getAudioSessionId(){return 0;}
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
        if((horizontal||transportKey)&&session==null&&(episodeOriginMs>=0||(player!=null&&player.isSeekable()&&player.duration()>0))&&(transportKey||pendingTime>=0||!controller.isShowing())){
            if(down)shiftMovie(k==KeyEvent.KEYCODE_DPAD_LEFT||k==KeyEvent.KEYCODE_MEDIA_REWIND?-1:1,event.getRepeatCount());
            else if(event.getAction()==KeyEvent.ACTION_UP)filmstrip.releaseKey();
            return true;
        }
        if(session==null){
            if(k==KeyEvent.KEYCODE_CAPTIONS||k==KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK){
                if(down&&event.getRepeatCount()==0)chooseTracks();return true;
            }
            if(center && !controller.isShowing() && getCurrentFocus()!=tracks){if(!down)showControls();return true;}
            if((k==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE||k==KeyEvent.KEYCODE_MEDIA_PLAY||k==KeyEvent.KEYCODE_MEDIA_PAUSE)&&player!=null){
                if(down&&event.getRepeatCount()==0){if(k==KeyEvent.KEYCODE_MEDIA_PAUSE||(k==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE&&player.wantsPlay()))player.pause();else player.play();}
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        if(k==KeyEvent.KEYCODE_CAPTIONS||k==KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK){
            if(down&&event.getRepeatCount()==0)chooseTracks();return true;
        }
        switch(k){
            case KeyEvent.KEYCODE_CHANNEL_UP:case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if(down && event.getRepeatCount()==0)zap(k==KeyEvent.KEYCODE_CHANNEL_UP?1:-1,false);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:case KeyEvent.KEYCODE_DPAD_DOWN:
                if(down)zap(k==KeyEvent.KEYCODE_DPAD_UP?1:-1);return true;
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
                if(down&&event.getRepeatCount()==0&&player!=null){if(player.wantsPlay())player.pause();else player.play();}return true;
            default:return super.dispatchKeyEvent(event);
        }
    }
}
