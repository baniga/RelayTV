package tv.relay.player;

import android.app.Activity;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.LoadEventInfo;
import androidx.media3.exoplayer.source.MediaLoadData;
import java.io.IOException;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.HttpDataSource;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.WeakHashMap;

/** Playback diagnostics stay on the TV. Record only outcomes exposed by the active player. */
final class PlaybackSources {
    private static final WeakHashMap<Activity, PlaybackSources> screens = new WeakHashMap<>();
    private WeakReference<Player> player = new WeakReference<>(null);
    private WeakReference<TextView> report = new WeakReference<>(null);
    private Player.Listener listener;
    private AnalyticsListener analytics;
    private final android.os.Handler timeout=new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable firstFrameDeadline;
    private void cancelDeadline(){
        if(firstFrameDeadline!=null)timeout.removeCallbacks(firstFrameDeadline);
        firstFrameDeadline=null;
    }
    private ArrayList<Bundle> options;
    private int current;
    private Context app;
    private String viewKey;
    private WeakReference<androidx.media3.ui.PlayerView> viewport=new WeakReference<>(null);

    static void rendered(Activity host) {
        PlaybackSources trace=screens.get(host);
        if(trace!=null)trace.countView();
    }
    private void countView() {
        if(viewKey==null || options.get(0).getBoolean("countedView"))return;
        ChannelViews.increment(app,viewKey);
        options.get(0).putBoolean("countedView",true);
    }
    private static androidx.media3.ui.PlayerView viewport(View view) {
        if(view instanceof androidx.media3.ui.PlayerView)return (androidx.media3.ui.PlayerView)view;
        if(view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                androidx.media3.ui.PlayerView found=viewport(group.getChildAt(i));
                if(found!=null)return found;
            }
        }
        return null;
    }
    private String playlist, channel;

    static boolean available(Context context) { return screens.containsKey(context); }

    static String label(String value) {
        if (value == null || value.contains("://") || value.contains("/") || value.contains("?") ||
                value.contains("@") || value.contains("=")) return "";
        String clean = value.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").trim();
        return clean.substring(0, Math.min(96, clean.length()));
    }

    static void describe(Bundle option, Catalog.Item item) {
        option.putString("feedName", label(item.name));
        option.putString("feedGroup", label(item.group));
        try {
            String host = new URI(item.url).getHost();
            if (host != null) option.putString("feedHost", host);
        } catch (URISyntaxException ignored) { /* Custom providers may supply non-URI source identifiers. */ }
        if (item.id.matches("[0-9]{1,16}")) option.putString("feedId", item.id);
        else if (item.id.isEmpty()) {
            String anchor = Channels.anchor(item);
            if (anchor.startsWith("m/") && anchor.length() >= 10) option.putString("feedId", anchor.substring(2, 10));
        }
        option.putInt("feedArchiveDays", Catalog.hasArchive(item) ? item.days : 0);
    }

    static void start(Activity host, Player next, ArrayList<Bundle> options, int index, LiveSession session, int cursor) {
        if (next == null || options == null || index < 0 || index >= options.size()) return;
        PlaybackSources trace = screens.get(host);
        if (trace == null) { trace = new PlaybackSources(); screens.put(host, trace); }
        trace.channel = session != null && cursor >= 0 && cursor < session.channels.size()
                ? label(session.channels.get(cursor).name()) : label(host.getIntent().getStringExtra("title"));
        trace.playlist = session == null ? "" : label(session.provider.source.name);
        trace.app=host.getApplicationContext();
        boolean archive=options.get(index).containsKey("origin");
        Bundle first=options.get(0);
        if(!archive && session!=null && cursor>=0 && cursor<session.channels.size())
            first.putString("viewKey",ChannelViews.key(session.channels.get(cursor)));
        trace.viewKey=archive?null:first.getString("viewKey");
        androidx.media3.ui.PlayerView view=viewport(host.findViewById(android.R.id.content));
        trace.viewport=new WeakReference<>(view);
        if(view!=null){
            view.setCustomErrorMessage(null);
            view.setKeepContentOnPlayerReset(!archive);
            if(archive){
                int shutter=host.getResources().getIdentifier("exo_shutter","id",host.getPackageName());
                View cover=view.findViewById(shutter);
                if(cover!=null)cover.setVisibility(View.VISIBLE);
            }
        }
        trace.observe(next, options, index);
        if(archive && view!=null && host instanceof WatchActivity && next instanceof ExoPlayer
                && ArchiveDvr.shift(options.get(index)))
            InterlacedLive.observe((WatchActivity)host,(ExoPlayer)next,view,options.get(index));
        if(host instanceof WatchActivity && session!=null) {
            WatchActivity watch=(WatchActivity)host;
            final PlaybackSources current=trace;
            trace.firstFrameDeadline=()->{
                if(!watch.waitingForLiveVideo(next)||next.getPlayerError()!=null)return;
                androidx.media3.common.Tracks tracks=next.getCurrentTracks();
                if(next.isPlaying() && tracks.isTypeSelected(androidx.media3.common.C.TRACK_TYPE_AUDIO)
                        && !tracks.containsType(androidx.media3.common.C.TRACK_TYPE_VIDEO))return;
                watch.recoverLiveVideo(next,"לא התקבלה תמונת וידאו מהמקור בתוך 22 שניות");
            };
            current.timeout.postDelayed(current.firstFrameDeadline,22000);
        }
    }

    private void observe(Player next, ArrayList<Bundle> entries, int index) {
        cancelDeadline();
        Player previous = player.get();
        if (previous != null && listener != null) previous.removeListener(listener);
        if(previous instanceof ExoPlayer && analytics!=null)((ExoPlayer)previous).removeAnalyticsListener(analytics);
        analytics=null;
        options = entries;
        current = index;
        player = new WeakReference<>(next);
        Bundle feed = entries.get(index);
        feed.putInt("feedAttempts", feed.getInt("feedAttempts") + 1);
        feed.putString("feedState", "מתחבר");
        feed.putString("videoStage","ממתין לנתונים ראשונים");
        if(next instanceof ExoPlayer){
            analytics=new AnalyticsListener(){
                @Override public void onLoadCompleted(EventTime time,LoadEventInfo load,MediaLoadData data){
                    if(analytics!=this || feed.getBoolean("firstFrame"))return;
                    if(data.dataType==C.DATA_TYPE_MANIFEST)feed.putString("videoStage","התקבלה רשימת שידור");
                    if(data.dataType==C.DATA_TYPE_MEDIA)feed.putString("videoStage","התקבלו נתוני מדיה");
                    refresh();
                }
                @Override public void onLoadError(EventTime time,LoadEventInfo load,MediaLoadData data,IOException e,boolean canceled){
                    if(analytics!=this || canceled)return;
                    String what=data.dataType==C.DATA_TYPE_MANIFEST?"רשימת שידור":data.dataType==C.DATA_TYPE_MEDIA?"מקטע מדיה":"בקשת נתונים";
                    String detail=e instanceof HttpDataSource.InvalidResponseCodeException
                            ?"HTTP "+((HttpDataSource.InvalidResponseCodeException)e).responseCode:"שגיאת טעינה";
                    feed.putString("loadError",what+" · "+detail);refresh();
                }
                @Override public void onVideoDecoderInitialized(EventTime time,String decoder,long timestamp,long duration){
                    if(analytics==this){feed.putString("decoder",label(decoder));refresh();}
                }
            };
            ((ExoPlayer)next).addAnalyticsListener(analytics);
        }
        feed.remove("firstFrame");feed.remove("decoder");
        listener = new Player.Listener() {
            @Override public void onRenderedFirstFrame(){
                if(listener==this){countView();cancelDeadline();feed.remove("retriedLivePicture");feed.putBoolean("firstFrame",true);feed.putString("videoStage","הוצגה תמונה");refresh();}
            }
            @Override public void onPlaybackStateChanged(int state) {
                if (listener != this) return;
                if (state == Player.STATE_READY) feed.putString("feedState", "מוכן לניגון");
                else if (state == Player.STATE_BUFFERING) feed.putString("feedState", "ממתין לנתונים");
                else if (state == Player.STATE_ENDED) feed.putString("feedState", "השידור הסתיים");
                refresh();
            }
            @Override public void onIsPlayingChanged(boolean playing) {
                if (listener != this) return;
                if (playing && next.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO)
                        && !next.getCurrentTracks().containsType(C.TRACK_TYPE_VIDEO))countView();
                if (playing) feed.putString("feedState", "מתנגן");
                else if ("מתנגן".equals(feed.getString("feedState"))) feed.putString("feedState", "הניגון נעצר");
                refresh();
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (listener == this) {
                    cancelDeadline();
                    String why=reason(error);
                    fail(feed,why);
                    androidx.media3.ui.PlayerView view=viewport.get();
                    if(view!=null && feed.containsKey("origin") && current+1==options.size())
                        view.setCustomErrorMessage("הצפייה החוזרת נעצרה\n"+why);
                }
            }
        };
        next.addListener(listener);
        refresh();
    }

    static String reason(PlaybackException error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof HttpDataSource.InvalidResponseCodeException) {
                int code = ((HttpDataSource.InvalidResponseCodeException)t).responseCode;
                String detail;
                switch (code) {
                    case 401: detail = "נדרש אימות"; break;
                    case 403: detail = "הגישה נדחתה"; break;
                    case 404: case 410: detail = "המשאב אינו זמין בכתובת שסיפק המקור"; break;
                    case 429: detail = "השרת הגביל את מספר הבקשות"; break;
                    default: detail = "השרת החזיר שגיאה";
                }
                return "HTTP " + code + " · " + detail;
            }
            if (t instanceof UnknownHostException) return "לא ניתן לאתר את השרת (DNS)";
            if (t instanceof SocketTimeoutException) return "פג הזמן להמתנה לתשובת השרת";
        }
        return "שגיאת נגן · " + error.getErrorCodeName();
    }

    private void fail(Bundle feed, String why) {
        feed.putString("feedState", "נכשל");
        feed.putString("feedFailure", why);
        feed.putLong("feedFailureAt", System.currentTimeMillis());
        refresh();
    }

    static void compatibilityStarted(Activity host) {
        PlaybackSources s=screens.get(host);
        if(s==null)return;
        s.cancelDeadline();
        Player previous=s.player.get();
        if(previous!=null && s.listener!=null)previous.removeListener(s.listener);
        if(previous instanceof ExoPlayer && s.analytics!=null)((ExoPlayer)previous).removeAnalyticsListener(s.analytics);
        s.listener=null;
        s.analytics=null;
    }

    static void videoFailure(Activity host,String why){
        PlaybackSources trace=screens.get(host);
        if(trace!=null)trace.fail(trace.options.get(trace.current),why);
    }

    static void advance(Activity host, Player player) {
        PlaybackSources trace = screens.get(host);
        if (trace == null || player == null || trace.current + 1 >= trace.options.size()) return;
        Bundle feed = trace.options.get(trace.current);
        if (!"נכשל".equals(feed.getString("feedState"))) {
            PlaybackException error = player.getPlayerError();
            trace.fail(feed, error != null ? reason(error) : player.getPlaybackState() == Player.STATE_ENDED
                    ? "השידור החי הסתיים במקור" : "הנגן המתין לנתונים במשך 22 שניות");
        }
        Toast.makeText(host, "מקור " + (trace.current + 1) + " · " + feed.getString("feedFailure")
                + "\nעובר למקור " + (trace.current + 2) + " מתוך " + trace.options.size(), Toast.LENGTH_SHORT).show();
    }

    static void show(Activity host) {
        PlaybackSources trace = screens.get(host);
        if (trace == null) return;
        TextView body = new TextView(host);
        body.setGravity(Gravity.RIGHT); body.setTextDirection(View.TEXT_DIRECTION_RTL);
        body.setTextSize(17); body.setTextIsSelectable(false);
        int pad = Math.round(20 * host.getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad / 2, pad, pad);
        ScrollView scroll = new ScrollView(host); scroll.addView(body); scroll.setFocusable(true);
        AlertDialog.Builder builder=new AlertDialog.Builder(host).setTitle("מקורות השידור המתנגן")
                .setView(scroll).setNegativeButton("סגירה",null);
        Bundle selected=trace.options.get(trace.current);
        Uri uri=Uri.parse(selected.getString("url",""));
        Bundle headers=selected.getBundle("headers");
        if(("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))
                && (headers==null||headers.isEmpty()) && !selected.containsKey("origin")){
            builder.setPositiveButton("פתיחה ב־VLC",(dialog,which)->{
                try{
                    host.startActivity(new Intent(Intent.ACTION_VIEW).setPackage("org.videolan.vlc").setDataAndType(uri,"video/*"));
                    host.finish();
                }catch(ActivityNotFoundException|SecurityException e){
                    Toast.makeText(host,"לא ניתן לפתוח את VLC בטלוויזיה",Toast.LENGTH_LONG).show();
                }
            });
        }
        AlertDialog dialog=builder.create();
        trace.report = new WeakReference<>(body);
        trace.refresh();
        dialog.setOnDismissListener(d -> { if (trace.report.get() == body) trace.report.clear(); });
        dialog.show(); scroll.requestFocus();
    }

    private void refresh() {
        TextView view = report.get();
        if (view == null) return;
        StringBuilder text = new StringBuilder(channel);
        if (!playlist.isEmpty()) text.append("\nרשימה: ").append(playlist);
        SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
        for (int i = 0; i < options.size(); i++) {
            Bundle feed = options.get(i);
            text.append("\n\nמקור ").append(i + 1);
            if (i == current) text.append(" · נבחר כעת");
            String state = feed.getString("feedState", "טרם נוסה");
            if (i != current && feed.containsKey("feedFailure")) state = "נכשל";
            text.append(" · ").append(state);
            String name = feed.getString("feedName", ""), group = feed.getString("feedGroup", "");
            if (!name.isEmpty()) text.append("\n").append(name);
            if (!group.isEmpty()) text.append(" · ").append(group);
            String host = feed.getString("feedHost", ""), id = feed.getString("feedId", "");
            if (!host.isEmpty()) text.append("\nשרת: ").append(host);
            if (!id.isEmpty()) text.append(" · מזהה: ").append(id);
            if (feed.getInt("feedAttempts") > 1) text.append(" · ניסיונות: ").append(feed.getInt("feedAttempts"));
            int days = feed.getInt("feedArchiveDays");
            if (days > 0) text.append(" · ארכיון: ").append(days).append(" ימים");
            if (feed.containsKey("videoStage")) text.append("\nוידאו: ").append(feed.getString("videoStage"));
            if (feed.containsKey("decoder")) text.append(" · ").append(feed.getString("decoder"));
            if (feed.containsKey("loadError")) text.append("\nשגיאת טעינה אחרונה: ").append(feed.getString("loadError"));
            if (feed.containsKey("feedFailure")) text.append("\nכשל אחרון ")
                    .append(clock.format(new Date(feed.getLong("feedFailureAt")))).append(" · ").append(feed.getString("feedFailure"));
        }
        view.setText(text.toString().trim());
    }
}
