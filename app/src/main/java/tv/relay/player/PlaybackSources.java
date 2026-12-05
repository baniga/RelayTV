package tv.relay.player;

import android.app.Activity;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import java.io.IOException;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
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
    private WeakReference<TextView> report = new WeakReference<>(null);
    private ArrayList<Bundle> options;
    private int current;
    private Context app;
    private String viewKey;


    static void rendered(Activity host) {
        PlaybackSources trace=screens.get(host);
        if(trace!=null)trace.countView();
    }
    private void countView() {
        if(viewKey==null || options.get(0).getBoolean("countedView"))return;
        ChannelViews.increment(app,viewKey);
        options.get(0).putBoolean("countedView",true);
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

    static void start(Activity host, ArrayList<Bundle> options, int index, LiveSession session, int cursor) {
        if (options == null || index < 0 || index >= options.size()) return;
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
        trace.options=options;
        trace.current=index;
        Bundle feed=options.get(index);
        feed.putInt("feedAttempts",feed.getInt("feedAttempts")+1);
        feed.remove("firstFrame");
        feed.putString("feedState","מתחבר");
        feed.putString("videoStage","ממתין לתמונה");
        trace.refresh();
    }
    static void update(Activity host) {
        PlaybackSources trace=screens.get(host);
        if(trace!=null)trace.refresh();
    }
    private void fail(Bundle feed, String why) {
        feed.putString("feedState", "נכשל");
        feed.putString("feedFailure", why);
        feed.putLong("feedFailureAt", System.currentTimeMillis());
        refresh();
    }

    static void videoFailure(Activity host,String why){
        PlaybackSources trace=screens.get(host);
        if(trace!=null)trace.fail(trace.options.get(trace.current),why);
    }

    static void advance(Activity host) {
        PlaybackSources trace = screens.get(host);
        if (trace == null || trace.current + 1 >= trace.options.size()) return;
        Bundle feed = trace.options.get(trace.current);
        if (!"נכשל".equals(feed.getString("feedState"))) {
            trace.fail(feed, "הנגן לא הצליח להמשיך במקור הנבחר");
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
