package tv.relay.player;

import android.app.Activity;
import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceView;
import android.os.SystemClock;
import androidx.media3.exoplayer.DecoderCounters;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.view.View;
import android.widget.FrameLayout;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.PlaybackException;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.LoadEventInfo;
import androidx.media3.exoplayer.source.MediaLoadData;
import androidx.media3.ui.PlayerView;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IVLCVout;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** Keep the guide, scrubbing and channel controls on the original playback screen. */
final class InterlacedLive implements Player.Listener, AudioManager.OnAudioFocusChangeListener {
    private static final WeakHashMap<Activity,InterlacedLive> screens = new WeakHashMap<>();
    private final WatchActivity host;
    private final ExoPlayer platform;
    private final PlayerView viewport;
    private final Bundle feed;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable start = this::scheduleOpen;
    private final Runnable expiry = this::retryOrFail;
    private LibVLC engine;
    private Media media;
    private MediaPlayer video;
    private SurfaceView output;
    private static final ExecutorService cleanup = Executors.newSingleThreadExecutor();
    private final FrameProgress platformFrames = new FrameProgress();
    private boolean software, monitoring, nativeStarted;
    private long archiveStartMs=-1, archiveElapsed, lastMediaTime=-1;
    static long archiveTime(Activity host) {
        InterlacedLive s=screens.get(host);
        return s!=null && s.nativeStarted && s.archiveStartMs>=0 ? s.archivePosition() : -1;
    }
    private long archivePosition() {
        long time=video==null ? -1 : video.getTime();
        if(time>=0){
            if(lastMediaTime>=0 && time>lastMediaTime)archiveElapsed+=time-lastMediaTime;
            lastMediaTime=time;
        }
        return archiveStartMs+archiveElapsed;
    }
    private long lastPresentation, lastByteCount;
    private long lastTrafficAt;
    private android.graphics.Bitmap picture;
    private int[] previousPixels;
    private boolean sampling;
    private long sampledAt;
    private float fps;
    private long lastPayload = -1;
    private final Runnable monitor = this::measure;
    private AudioManager audio;
    private boolean ownsFocus, pending, ended, interrupted;
    private float aspect;
    private int lastFrames, lastAudioBuffers, lastDecoded;
    private long cadenceSince;
    private int cadenceShown, cadenceLost;
    private boolean hasVideoOutput;
    private String cadence;

    private InterlacedLive(WatchActivity host, ExoPlayer platform, PlayerView viewport, Bundle feed) {
        this.host=host; this.platform=platform; this.viewport=viewport; this.feed=feed;
    }
    static void observe(WatchActivity host, ExoPlayer player, PlayerView view, Bundle feed) {
        if(!compatible(feed))return;
        attach(host,player,view,feed);
    }
    static boolean startLive(WatchActivity host,ExoPlayer player,PlayerView view,Bundle feed){
        if(!compatible(feed))return false;
        InterlacedLive session=attach(host,player,view,feed);
        session.scheduleOpen();
        return true;
    }
    static boolean compatible(Bundle feed){
        Uri uri=Uri.parse(feed.getString("url",""));
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || feed.getBoolean("skipCompatibilityOnce")) {
            feed.remove("skipCompatibilityOnce");
            return false;
        }
        Bundle headers=feed.getBundle("headers");
        if(headers!=null) for(String k:headers.keySet()) {
            if(!"user-agent".equalsIgnoreCase(k) && !"referer".equalsIgnoreCase(k)) return false;
            String value=headers.getString(k);
            if(value==null || value.contains("\r") || value.contains("\n")) return false;
        }
        return true;
    }
    private static InterlacedLive attach(WatchActivity host,ExoPlayer player,PlayerView view,Bundle feed){
        InterlacedLive viewSession=new InterlacedLive(host,player,view,feed);
        screens.put(host,viewSession);
        player.addListener(viewSession);
        player.addAnalyticsListener(viewSession.formats);
        return viewSession;
    }
    static void close(Activity host) {
        InterlacedLive s=screens.remove(host);
        if(s!=null) s.release();
    }
    private final AnalyticsListener formats = new AnalyticsListener() {
        @Override public void onLoadCompleted(EventTime time, LoadEventInfo load, MediaLoadData data) {
            if (data.dataType == C.DATA_TYPE_MEDIA && load.bytesLoaded > 0) {
                lastPayload = SystemClock.elapsedRealtime();
            }
        }
        @Override public void onVideoInputFormatChanged(EventTime time, Format format, DecoderReuseEvaluation evaluation) {
            maybeOpen(format);
        }
    };
    private void maybeOpen(Format format) {
        if (ended || nativeStarted) return;
        boolean avc = "video/avc".equals(format.sampleMimeType) && format.drmInitData == null;
        if (!avc) {
            monitoring = false;
            platformFrames.reset();
            main.removeCallbacks(monitor);
            return;
        }
        fps = format.frameRate;
        if (!monitoring) {
            monitoring = true;
            main.post(monitor);
        }
    }

    @Override public void onTracksChanged(Tracks tracks) {
        if (ended || nativeStarted) return;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < group.length; i++) {
                if (group.isTrackSelected(i)) { maybeOpen(group.getTrackFormat(i)); return; }
            }
        }
        monitoring = false;
        platformFrames.reset();
        main.removeCallbacks(monitor);
    }

    @Override public void onPlayerError(PlaybackException error) {
        if (ended || nativeStarted || pending || !monitoring) return;
        if (error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                || error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED) {
            pending = true;
            host.compatibilityStarted();
            main.post(start);
        }
    }

    private void measure() {
        if (ended) return;
        long now = SystemClock.elapsedRealtime();
        if (nativeStarted && video != null) {
            if (archiveStartMs>=0)archivePosition();
            if (platform.getPlayWhenReady() && output != null) {
                org.videolan.libvlc.interfaces.IMedia.Stats stats = media.getStats();
                int shown = stats == null ? 0 : stats.displayedPictures;
                if (stats != null) recordCadence(now, shown, stats.lostPictures);
                // Some direct-to-surface codecs do not increment the display counter.
                boolean directProgress = shown == 0 && !software && hasVideoOutput && stats != null
                        && stats.decodedVideo > lastDecoded;
                if (shown > lastFrames || directProgress) {
                    lastPresentation = now;
                    if(!feed.getBoolean("firstFrame"))PlaybackSources.rendered(host);
                    feed.putBoolean("firstFrame", true);
                    feed.putString("videoStage", cadence == null ? "הוצגה תמונה" : cadence);
                }
                // Direct codec output on some devices does not report displayedPictures.
                if (shown == lastFrames && now - lastPresentation >= 2000) sampleSurface(now);
                lastFrames = shown;
                if (stats != null) {
                    if (stats.demuxReadBytes > lastByteCount) lastTrafficAt = now;
                    lastByteCount = stats.demuxReadBytes;
                    lastDecoded = stats.decodedVideo;
                }
                boolean freshBytes = lastTrafficAt > 0 && now - lastTrafficAt <= 2500;
                // A radio service has no video frames. Audio output is progress for that service.
                if (video.getVideoTracksCount()==0 && stats!=null && stats.playedAbuffers>lastAudioBuffers) {
                    lastPresentation=now;
                    if(!feed.getBoolean("firstFrame"))PlaybackSources.rendered(host);
                    feed.putBoolean("firstFrame",true);
                }
                if(stats!=null)lastAudioBuffers=stats.playedAbuffers;
                // Late frames still show progress. Reopening on a low average frame
                // rate interrupts a working channel and can make a slow decoder worse.
                boolean expectingPictures = lastFrames > 0 || lastDecoded > 0 || hasVideoOutput;
                if (now - lastPresentation >= (freshBytes && !software && expectingPictures ? 10000 : 22000)) {
                    android.util.Log.w("RelayVideo", "No video progress: decoded=" + lastDecoded
                            + " displayed=" + lastFrames + " receiving=" + freshBytes);
                    if (freshBytes) retryOrFail(); else fail();
                    return;
                }
            }
        } else if (monitoring && !pending) {
            DecoderCounters counters = platform.getVideoDecoderCounters();
            long buffered = platform.getTotalBufferedDuration();
            boolean freshPayload = lastPayload >= 0 && now - lastPayload < 8000;
            if (counters != null && platform.getPlayWhenReady() && viewport.isShown()
                    && (platform.isPlaying() || buffered >= 750 || freshPayload)) {
                counters.ensureUpdated();
                boolean frozen = platformFrames.frozen(now, counters.renderedOutputBufferCount,
                        platform.getCurrentPosition(), buffered, lastPayload);
                if (frozen || platformFrames.stalled(now, counters.queuedInputBufferCount,
                        counters.renderedOutputBufferCount, counters.droppedBufferCount, fps)) {
                    // After a confirmed freeze, avoid selecting the same Android codec through VLC.
                    software = frozen || feed.containsKey("origin");
                    pending = true;
                    main.post(start);
                    return;
                }
            } else platformFrames.reset();
        }
        main.postDelayed(monitor, 750);
    }

    private void recordCadence(long now, int shown, int lost) {
        if (cadenceSince == 0 || shown < cadenceShown || lost < cadenceLost) {
            cadenceSince = now;
            cadenceShown = shown;
            cadenceLost = lost;
            return;
        }
        long elapsed = now - cadenceSince;
        if (elapsed < 5000) return;
        cadence = shown == 0 ? null : String.format(java.util.Locale.ROOT,
                "%.1f FPS · %d פריימים אבדו ב־%.1f שניות",
                (shown - cadenceShown) * 1000d / elapsed, lost - cadenceLost, elapsed / 1000d);
        if (cadence != null) feed.putString("videoStage", cadence);
        cadenceSince = now;
        cadenceShown = shown;
        cadenceLost = lost;
    }

    private void sampleSurface(long now) {
        if (android.os.Build.VERSION.SDK_INT < 24 || sampling || now - sampledAt < 1200 ||
                !output.getHolder().getSurface().isValid()) return;
        SurfaceView target = output;
        sampledAt = now;
        sampling = true;
        if (picture == null) picture = android.graphics.Bitmap.createBitmap(24, 16, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Bitmap sample = picture;
        try {
            android.view.PixelCopy.request(target, sample, status -> {
                if (ended || output != target) return;
                sampling = false;
                if (status != android.view.PixelCopy.SUCCESS) return;
                int[] pixels = new int[24 * 16];
                sample.getPixels(pixels, 0, 24, 0, 0, 24, 16);
                if (previousPixels != null && !Arrays.equals(previousPixels, pixels)) {
                    lastPresentation = SystemClock.elapsedRealtime();
                    if(!feed.getBoolean("firstFrame"))PlaybackSources.rendered(host);
                    feed.putBoolean("firstFrame", true);
                    feed.putString("videoStage", cadence == null ? "הוצגה תמונה" : cadence);
                }
                previousPixels = pixels;
            }, main);
        } catch (IllegalArgumentException surfaceGone) {
            sampling = false;
        }
    }

    private void retryOrFail() {
        if (ended) return;
        if (!nativeStarted || software) { fail(); return; }
        software = true;
        disposeVideo();
        scheduleOpen();
    }

    private void scheduleOpen() {
        // Queue behind native teardown, including a player owned by the previous activity.
        // open() checks ended on the UI thread, so a superseded tune cannot start.
        cleanup.execute(() -> main.post(this::open));
    }

    private void open() {
        if(ended) return;
        try {
            String agent="RelayTV/1.4",referer=null;
            Bundle headers=feed.getBundle("headers");
            if(headers!=null) for(String k:headers.keySet()) {
                if("user-agent".equalsIgnoreCase(k)) agent=headers.getString(k);
                if("referer".equalsIgnoreCase(k)) referer=headers.getString(k);
            }
            ArrayList<String> options = new ArrayList<>(Arrays.asList(
                    "--no-video-title-show", "--network-caching=1500", "--stats"));
            if (feed.containsKey("origin")) options.add("--vout=android_display,any");
            else options.add("--avcodec-skiploopfilter=1");
            engine = new LibVLC(host.getApplicationContext(), options);
            engine.setUserAgent("RelayTV",agent);
            String link=feed.getString("url");
            if(ArchiveDvr.shift(feed)){
                if(archiveStartMs<0)archiveStartMs=ArchiveDvr.absoluteMs(platform,feed);
                link=ArchiveDvr.urlAt(feed,(archiveStartMs+archiveElapsed)/1000);
                lastMediaTime=-1;
                software=true;
            }
            media=new Media(engine,Uri.parse(link));
            media.setHWDecoderEnabled(!software,false);
            if(referer!=null) media.addOption(":http-referrer="+referer);
            video=new MediaPlayer(engine);
            video.setMedia(media);
            output=new SurfaceView(host);
            output.setZOrderMediaOverlay(true);
            output.setFocusable(false);
            viewport.addView(output,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
            viewport.addOnLayoutChangeListener(resize);
            IVLCVout vout=video.getVLCVout();
            vout.setVideoView(output);
            MediaPlayer attempt = video;
            vout.attachViews((out,w,h,vw,vh,sn,sd)->{
                if(ended||video != attempt) return;
                aspect=vw>0 && vh>0 ? (float)vw/vh*(sn>0 && sd>0?(float)sn/sd:1) : 0;
                fit();
            });
            video.setEventListener(event -> {
                if(ended || video != attempt) return;
                switch(event.type) {
                    case MediaPlayer.Event.Vout:
                        hasVideoOutput = event.getVoutCount() > 0;
                        break;
                    case MediaPlayer.Event.EncounteredError:
                        android.util.Log.w("RelayVideo", "LibVLC playback error");
                        main.removeCallbacks(expiry); main.post(expiry); break;
                    case MediaPlayer.Event.EndReached:
                        android.util.Log.i("RelayVideo", "Stream ended");
                        main.post(() -> { if (!ended && video == attempt) fail(); });
                        break;
                    case MediaPlayer.Event.Playing:
                        feed.putString("feedState","מתנגן");
                        break;
                    case MediaPlayer.Event.Paused: feed.putString("feedState","מושהה"); break;
                    default: break;
                }
            });
            if (!nativeStarted) {
                host.compatibilityStarted();
                nativeStarted = true;
                platform.stop();
            }
            View old=viewport.getVideoSurfaceView();
            if(old!=null) old.setVisibility(View.INVISIBLE);
            feed.putString("decoder", software ? "VideoLAN · תוכנה" : "VideoLAN · אוטומטי");
            feed.putString("feedState","מתחבר");
            audio=(AudioManager)host.getSystemService(Context.AUDIO_SERVICE);
            if(platform.getPlayWhenReady()) resume();
            fit();
            main.removeCallbacks(monitor);
            main.post(monitor);
        } catch(RuntimeException | LinkageError unavailable) {
            android.util.Log.w("RelayVideo","Compatibility initialization failed: "+unavailable.getClass().getName());
            fail();
        }
    }
    private void deadline() {
        lastPresentation = SystemClock.elapsedRealtime();
        lastTrafficAt = 0;
        cadenceSince = 0;
        cadence = null;
    }
    private final View.OnLayoutChangeListener resize=(v,a,b,c,d,e,f,g,h)->fit();
    private void fit() {
        if(video==null||output==null||ended) return;
        int w=viewport.getWidth(),h=viewport.getHeight();
        if(w<=0||h<=0) return;
        video.getVLCVout().setWindowSize(w,h);
        int ow=aspect>0 ? Math.min(w,Math.round(h*aspect)) : -1;
        int oh=aspect>0 ? Math.min(h,Math.round(w/aspect)) : -1;
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)output.getLayoutParams();
        if(p.width!=ow||p.height!=oh){p.width=ow;p.height=oh;output.setLayoutParams(p);}
    }
    private void resume() {
        if(audio!=null&&!ownsFocus)
            ownsFocus=audio.requestAudioFocus(this,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if(!ownsFocus){platform.pause(); return;}
        video.play();deadline();
    }
    @Override public void onPlayWhenReadyChanged(boolean play,int reason) {
        if(video==null||ended)return;
        if(play) resume(); else { main.removeCallbacks(expiry);video.pause(); }
    }
    @Override public void onAudioFocusChange(int change) {
        if(ended||video==null)return;
        if(change==AudioManager.AUDIOFOCUS_GAIN) {
            video.setVolume(100);
            if(interrupted){interrupted=false;platform.play();}
        } else if(change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) video.setVolume(25);
        else {
            interrupted=change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && platform.getPlayWhenReady();
            if(change==AudioManager.AUDIOFOCUS_LOSS) ownsFocus=false;
            platform.pause();
        }
    }
    private void fail() {
        if(ended)return;
        if(archiveStartMs>=0)feed.putLong("dvrResumeMs",archivePosition());
        feed.putBoolean("skipCompatibilityOnce",true);
        PlaybackSources.videoFailure(host,"הפענוח התואם נעצר");
        close(host);
        host.compatibilityStopped();
    }
    private void disposeVideo() {
        main.removeCallbacks(monitor);
        main.removeCallbacks(expiry);
        viewport.removeOnLayoutChangeListener(resize);
        MediaPlayer oldPlayer = video;
        Media oldMedia = media;
        LibVLC oldEngine = engine;
        video = null; media = null; engine = null;
        if (oldPlayer != null) {
            oldPlayer.setEventListener(null);
            oldPlayer.setVolume(0);
            if (oldPlayer.getVLCVout().areViewsAttached()) oldPlayer.getVLCVout().detachViews();
        }
        if (output != null) viewport.removeView(output);
        output = null;
        lastFrames = 0; lastByteCount = 0; lastDecoded = 0; lastAudioBuffers = 0;
        hasVideoOutput = false; aspect = 0;
        picture = null; previousPixels = null; sampling = false; sampledAt = 0;
        deadline();
        if (oldEngine != null || oldPlayer != null || oldMedia != null) cleanup.execute(() -> {
            try {
                if (oldPlayer != null) {
                    try { oldPlayer.stop(); }
                    finally { oldPlayer.release(); }
                }
            }
            finally {
                try { if (oldMedia != null) oldMedia.release(); }
                finally { if (oldEngine != null) oldEngine.release(); }
            }
        });
    }

    private void release() {
        ended=true;
        main.removeCallbacksAndMessages(null);platform.removeListener(this);platform.removeAnalyticsListener(formats);
        if(ownsFocus && audio!=null) audio.abandonAudioFocus(this);
        disposeVideo();
        View old=viewport.getVideoSurfaceView();
        if(old!=null)old.setVisibility(View.VISIBLE);
    }
}
