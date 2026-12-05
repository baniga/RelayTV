package tv.relay.player;

import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.view.TextureView;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.util.VLCVideoLayout;
import org.videolan.libvlc.interfaces.IMedia;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** One native player per tune. Stale callbacks and asynchronous input opens belong to this session only. */
final class VlcPlayback implements AudioManager.OnAudioFocusChangeListener {
    interface Events { void playing(); void ended(); void failed(String reason); }
    private static final ExecutorService cleanup = Executors.newSingleThreadExecutor();
    private static final ExecutorService inputs = Executors.newCachedThreadPool();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Context app;
    private final VLCVideoLayout layout;
    private final TextureView preview;
    private final Events events;
    private final AudioManager audio;
    private LibVLC vlc;
    private Media media;
    MediaPlayer video;
    private ParcelFileDescriptor descriptor;
    private boolean closed, started, wantsPlay, focus, interrupted, error;
    private long requested;
    private int outputs;
    private boolean pausable, paused;
    VlcPlayback(Context context, VLCVideoLayout layout, TextureView preview, Events events) {
        this.app = context.getApplicationContext();
        this.layout = layout;
        this.preview = preview;
        this.events = events;
        audio = (AudioManager)app.getSystemService(Context.AUDIO_SERVICE);
    }
    void open(Bundle feed, long start, boolean play, boolean software) {
        wantsPlay = play;
        requested = Math.max(0, start);
        Uri uri = Uri.parse(feed.getString("url", ""));
        if ("relaytg".equalsIgnoreCase(uri.getScheme())) {
            inputs.execute(() -> {
                try {
                    ParcelFileDescriptor fd = TelegramMedia.open(app, uri);
                    schedule(feed, uri, fd, software);
                } catch (RuntimeException | IOException e) {
                    ui.post(() -> fail("טעינת הווידאו מ־Telegram נכשלה"));
                }
            });
        } else schedule(feed, uri, null, software);
    }
    private void schedule(Bundle feed, Uri uri, ParcelFileDescriptor fd, boolean software) {
        cleanup.execute(() -> ui.post(() -> {
            if (closed) { closeFd(fd); return; }
            descriptor = fd;
            try {
                ArrayList<String> args = new ArrayList<>(Arrays.asList("--no-video-title-show", "--stats", "--network-caching=1500"));
                Bundle headers = feed.getBundle("headers");
                String agent = "RelayTV/1.4", referer = null;
                if (headers != null) for (String key : headers.keySet()) {
                    String value = headers.getString(key);
                    if (value == null || value.contains("\r") || value.contains("\n")) throw new IOException("Invalid header");
                    if ("user-agent".equalsIgnoreCase(key)) agent = value;
                    else if ("referer".equalsIgnoreCase(key)) referer = value;
                    else throw new IOException("Unsupported stream header");
                }
                vlc = new LibVLC(app, args);
                vlc.setUserAgent("RelayTV", agent);
                media = fd == null ? new Media(vlc, uri) : new Media(vlc, fd.getFileDescriptor());
                media.setHWDecoderEnabled(!software, false);
                if (referer != null) media.addOption(":http-referrer=" + referer);
                if (requested > 0) media.addOption(":start-time=" + (requested / 1000.0));
                if (preview != null) { media.addOption(":no-audio"); media.addOption(":no-spu"); }
                video = new MediaPlayer(vlc);
                if (layout != null) video.attachViews(layout, null, true, false);
                else {
                    video.getVLCVout().setVideoView(preview);
                    video.getVLCVout().setWindowSize(Math.max(1,preview.getWidth()), Math.max(1,preview.getHeight()));
                    video.getVLCVout().attachViews();
                }
                video.setMedia(media);
                video.setEventListener(ev -> {
                    if (closed) return;
                    switch (ev.type) {
                        case MediaPlayer.Event.Vout: outputs = ev.getVoutCount(); break;
                        case MediaPlayer.Event.PausableChanged: pausable = ev.getPausable(); break;
                        case MediaPlayer.Event.Paused: paused = true; break;
                        case MediaPlayer.Event.Playing:
                            paused = false;
                            started = true;
                            if (!wantsPlay) video.pause();
                            events.playing(); break;
                        case MediaPlayer.Event.EndReached: events.ended(); break;
                        case MediaPlayer.Event.EncounteredError: fail("LibVLC לא הצליח לנגן את המקור"); break;
                        default: break;
                    }
                });
                if (preview != null || !wantsPlay || acquireFocus()) video.play();
            } catch (IOException | RuntimeException | LinkageError e) { fail("פתיחת המקור ב־LibVLC נכשלה"); }
        }));
    }
    private void fail(String reason) { if (!closed && !error) { error = true; events.failed(reason); } }
    IMedia.Stats stats() { return media == null ? null : media.getStats(); }
    int outputs() { return outputs; }
    boolean isSeekable() { return video != null && video.isSeekable(); }
    boolean failed() { return error; }
    long time() { return started && video != null ? Math.max(0,video.getTime()) : requested; }
    long duration() { return video == null ? -1 : video.getLength(); }
    void seek(long time) { requested = time; if (video != null) video.setTime(time); }
    boolean holdsPause() { return paused && !error; }
    boolean canPause() { return pausable; }
    IMedia.VideoTrack track() { return video == null ? null : video.getCurrentVideoTrack(); }
    boolean wantsPlay() { return wantsPlay; }
    void pause() { if (!wantsPlay) return; wantsPlay = false; interrupted = false; if (started && video != null && video.isPlaying()) video.pause(); }
    void play() { wantsPlay = true; if (video != null && acquireFocus()) video.play(); }
    private boolean acquireFocus() {
        if (!focus) focus = audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!focus) wantsPlay = false;
        return focus;
    }
    @Override public void onAudioFocusChange(int change) {
        if (closed || video == null) return;
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            video.setVolume(100);
            if (interrupted) { interrupted = false; play(); }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) video.setVolume(25);
        else {
            boolean resume = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && wantsPlay;
            pause(); interrupted = resume;
            if (change == AudioManager.AUDIOFOCUS_LOSS) focus = false;
        }
    }
    void close() {
        if (closed) return;
        closed = true;
        if (focus) audio.abandonAudioFocus(this);
        if (video != null) {
            video.setEventListener(null);
            if (layout != null) video.detachViews(); else video.getVLCVout().detachViews();
        }
        cleanup.execute(() -> {
            try {
                if (video != null) { video.stop(); video.release(); }
                if (media != null) media.release();
                if (vlc != null) vlc.release();
            } finally { closeFd(descriptor); }
        });
    }
    private static void closeFd(ParcelFileDescriptor fd) {
        if (fd != null) try { fd.close(); } catch (IOException ignored) {}
    }
}
