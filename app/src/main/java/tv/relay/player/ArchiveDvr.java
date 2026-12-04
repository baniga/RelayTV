package tv.relay.player;

import android.net.Uri;
import android.os.Bundle;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The position of a player in a rolling HLS window is relative to that window. */
final class ArchiveDvr {
    private static final Pattern START = Pattern.compile("([?&]utc=)([0-9]+)(?=&|#|$)");
    private static final Pattern NOW = Pattern.compile("([?&]lutc=)([0-9]+)(?=&|#|$)");

    static boolean shift(Bundle feed) {
        if (!feed.containsKey("origin")) return false;
        String link=feed.getString("url","");
        Uri uri=Uri.parse(link);
        String path=uri.getPath();
        return path!=null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".m3u8")
                && Long.toString(feed.getLong("origin")).equals(uri.getQueryParameter("utc"))
                && NOW.matcher(link).find();
    }

    static String urlAt(Bundle feed, long seconds) {
        String link=feed.getString("url");
        return replace(NOW,replace(START,link,seconds),System.currentTimeMillis()/1000);
    }
    private static String replace(Pattern pattern,String link,long value){
        Matcher m=pattern.matcher(link);
        if(!m.find())return link;
        return link.substring(0,m.start(2))+value+link.substring(m.end(2));
    }

    static long absoluteMs(Player player, Bundle feed) {
        long origin=feed.getLong("origin")*1000L;
        long pos=Math.max(0,player.getCurrentPosition());
        Timeline timeline=player.getCurrentTimeline();
        int i=player.getCurrentMediaItemIndex();
        if(i>=0 && i<timeline.getWindowCount()){
            Timeline.Window w=timeline.getWindow(i,new Timeline.Window());
            if(w.isDynamic && w.windowStartTimeMs!=C.TIME_UNSET && w.windowStartTimeMs>=origin-120000L)
                return w.windowStartTimeMs+pos;
        }
        return origin+pos;
    }
    static void bookmark(WatchActivity host, Player player, Bundle feed){
        if(player==null || !shift(feed))return;
        long nativeMs=InterlacedLive.archiveTime(host);
        if(nativeMs>=0 || !player.getCurrentTimeline().isEmpty())
            feed.putLong("dvrResumeMs",nativeMs>=0?nativeMs:absoluteMs(player,feed));
    }
    static boolean resume(Bundle feed){
        if(!feed.containsKey("dvrResumeMs") || !shift(feed))return false;
        long seconds=feed.getLong("dvrResumeMs")/1000;
        feed.remove("dvrResumeMs");
        feed.putString("url",urlAt(feed,seconds));
        feed.putLong("origin",seconds);
        return true;
    }
}
