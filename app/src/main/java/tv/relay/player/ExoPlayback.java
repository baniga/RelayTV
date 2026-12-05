package tv.relay.player;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import androidx.media3.common.*;
import androidx.media3.common.util.Util;
import androidx.media3.common.text.CueGroup;
import androidx.media3.ui.SubtitleView;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.hls.*;
import androidx.media3.exoplayer.mediacodec.*;
import androidx.media3.exoplayer.source.*;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import java.util.*;

/** One ExoPlayer and one listener lifetime for each channel, episode or preview. */
final class ExoPlayback {
    interface Events { void playing(); void ended(); void failed(String reason); }
    private final Context context;
    private final SurfaceView screen;
    private final TextureView preview;
    private final Events events;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Timeline.Window window=new Timeline.Window();
    private Surface textureSurface;
    private SubtitleView subtitles;
    ExoPlayer video;
    String decoder="";
    private boolean closed, error, firstFrame, live, rolling;
    private long pausedCoordinate=C.TIME_UNSET,initialWindow=C.TIME_UNSET;
    ExoPlayback(Context context,SurfaceView screen,TextureView preview,Events events){
        this.context=context.getApplicationContext();this.screen=screen;this.preview=preview;this.events=events;
    }
    void setSubtitles(SubtitleView view){subtitles=view;}
    void open(Bundle feed,long start,boolean play,boolean software,boolean live){
        this.live=live;rolling=ArchiveDvr.shift(feed);
        try{
            DefaultRenderersFactory renderers=new DefaultRenderersFactory(context).setEnableDecoderFallback(true);
            if(software)renderers.setMediaCodecSelector((mime,secure,tunneling)->{
                List<MediaCodecInfo> available=MediaCodecSelector.DEFAULT.getDecoderInfos(mime,secure,tunneling);
                if(!MimeTypes.isVideo(mime))return available;
                ArrayList<MediaCodecInfo> selected=new ArrayList<>();
                for(MediaCodecInfo codec:available)if(codec.softwareOnly)selected.add(codec);
                return selected;
            });
            DefaultLoadControl buffers=new DefaultLoadControl.Builder()
                .setBufferDurationsMs(preview==null?12000:1500,preview==null?30000:4000,750,1500).build();
            video=new ExoPlayer.Builder(context,renderers).setLoadControl(buffers).build();
            if(preview==null){
                video.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
                video.setVideoSurfaceView(screen);
            }else{
                video.setTrackSelectionParameters(video.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build());
                textureSurface=new Surface(preview.getSurfaceTexture());video.setVideoSurface(textureSurface);
            }
            video.addAnalyticsListener(new AnalyticsListener(){
                @Override public void onVideoDecoderInitialized(EventTime t,String name,long at,long duration){decoder=name;}
            });
            video.addListener(new Player.Listener(){
                @Override public void onCues(CueGroup cues){if(subtitles!=null)subtitles.setCues(cues.cues);}
                @Override public void onRenderedFirstFrame(){firstFrame=true;}
                @Override public void onVideoSizeChanged(VideoSize size){
                    if(screen!=null && size.height>0 && screen.getParent() instanceof androidx.media3.ui.AspectRatioFrameLayout)
                        ((androidx.media3.ui.AspectRatioFrameLayout)screen.getParent()).setAspectRatio(size.width*size.pixelWidthHeightRatio/size.height);
                }
                @Override public void onTimelineChanged(Timeline timeline,int reason){
                    if(initialWindow==C.TIME_UNSET && !timeline.isEmpty() && !timeline.getWindow(0,window).isPlaceholder)
                        initialWindow=window.getPositionInFirstPeriodMs();
                }
                @Override public void onPlaybackStateChanged(int state){
                    if(state==Player.STATE_READY)post(events::playing);
                    else if(state==Player.STATE_ENDED)post(events::ended);
                }
                @Override public void onPlayerError(PlaybackException ex){
                    error=true;post(()->events.failed(ex.getErrorCodeName()));
                }
            });
            video.setMediaSource(source(feed),live?C.TIME_UNSET:Math.max(0,start));
            video.setPlayWhenReady(play); video.prepare();
        }catch(RuntimeException|LinkageError failure){error=true;post(()->events.failed("פתיחת המקור ב־ExoPlayer נכשלה"));}
    }
    private MediaSource source(Bundle feed){
        Uri uri=Uri.parse(feed.getString("url",""));
        Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Bundle opts=feed.getBundle("headers");
        if(opts!=null)for(String key:opts.keySet())headers.put(key,opts.getString(key));
        String agent=headers.remove("User-Agent");
        DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setUserAgent(agent==null?"RelayTV/1.4":agent)
            .setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers);
        int flags=DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES|DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS;
        MediaItem.Builder item=new MediaItem.Builder().setUri(uri);
        if(rolling)item.setLiveConfiguration(new MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build());
        DefaultLoadErrorHandlingPolicy retries=new DefaultLoadErrorHandlingPolicy(){
            @Override public long getRetryDelayMsFor(LoadErrorInfo info){
                if(info.exception instanceof HttpDataSource.InvalidResponseCodeException){
                    int code=((HttpDataSource.InvalidResponseCodeException)info.exception).responseCode;
                    if(code==401||code==403||code==404||code==410||code==456)return C.TIME_UNSET;
                }
                return super.getRetryDelayMsFor(info);
            }
        };
        if(Util.inferContentType(uri)==C.CONTENT_TYPE_HLS)
            return new HlsMediaSource.Factory(http).setExtractorFactory(new DefaultHlsExtractorFactory(flags,true))
                .setLoadErrorHandlingPolicy(retries).createMediaSource(item.build());
        DataSource.Factory input=new DefaultDataSource.Factory(context,http);
        if("relaytg".equals(uri.getScheme()))input=()->new TelegramMedia(context);
        else if(live && uri.getPath()!=null && uri.getPath().toLowerCase(Locale.ROOT).endsWith(".ts"))
            input=()->new LiveTransport(http.createDataSource());
        return new DefaultMediaSourceFactory(input,new DefaultExtractorsFactory().setTsExtractorFlags(flags))
            .setLoadErrorHandlingPolicy(retries).createMediaSource(item.build());
    }
    private void post(Runnable action){ui.post(()->{if(!closed)action.run();});}
    private long windowStart(){
        Timeline timeline=video.getCurrentTimeline();
        return timeline.isEmpty()?0:timeline.getWindow(video.getCurrentMediaItemIndex(),window).getPositionInFirstPeriodMs();
    }
    boolean isSeekable(){return video!=null && video.isCurrentMediaItemSeekable();}
    boolean failed(){return error;}
    boolean hasPicture(){return firstFrame;}
    boolean audioOnly(){return video!=null && video.isPlaying() && video.getVideoFormat()==null && video.getAudioFormat()!=null;}
    Format track(){return video==null?null:video.getVideoFormat();}
    DecoderCounters stats(){DecoderCounters s=video==null?null:video.getVideoDecoderCounters();if(s!=null)s.ensureUpdated();return s;}
    long time(){
        if(video==null)return 0;
        long offset=(live||rolling)&&initialWindow!=C.TIME_UNSET?Math.max(0,windowStart()-initialWindow):0;
        return offset+video.getCurrentPosition();
    }
    long liveOffsetMs(){
        if(video==null || !video.isCurrentMediaItemLive())return 0;
        long offset=video.getCurrentLiveOffset();
        if(offset==C.TIME_UNSET && video.getDuration()!=C.TIME_UNSET)
            offset=video.getDuration()-video.getCurrentPosition();
        return Math.max(0,offset);
    }
    long duration(){return video==null?-1:video.getDuration();}
    void seek(long ms){if(video!=null)video.seekTo(ms);}
    boolean wantsPlay(){return video!=null && video.getPlayWhenReady();}
    boolean holdsPause(){return video!=null && !error && !wantsPlay() && video.getPlaybackState()!=Player.STATE_ENDED &&
        pausedCoordinate!=C.TIME_UNSET && windowStart()<=pausedCoordinate &&
        Math.abs(windowStart()+video.getCurrentPosition()-pausedCoordinate)<1500;}
    void pause(){if(video!=null){video.pause();pausedCoordinate=windowStart()+video.getCurrentPosition();}}
    void play(){if(video!=null)video.play();}
    void close(){
        closed=true;ui.removeCallbacksAndMessages(null);
        if(subtitles!=null)subtitles.setCues(Collections.emptyList());
        if(video!=null){video.release();video=null;}
        if(textureSurface!=null){textureSurface.release();textureSurface=null;}
    }
}
