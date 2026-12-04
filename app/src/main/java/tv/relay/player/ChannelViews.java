package tv.relay.player;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ChannelViews {
    static final int LIMIT = 16;
    static final String TITLE = "הערוצים הנצפים ביותר";

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences("live_channel_view_counts", Context.MODE_PRIVATE);
    }

    static String key(Channels.Channel channel) {
        Channels.Identity id = channel.identity;
        return channel.country + "\n" + id.name + "\n" + channel.guide + "\n"
                + channel.lang + "\n" + id.shift + "\n" + channel.groupEdition;
    }

    static synchronized void increment(Context context, String key) {
        SharedPreferences prefs = store(context);
        long old = prefs.getLong(key, 0);
        if (old < Long.MAX_VALUE) prefs.edit().putLong(key, old + 1).apply();
    }

    static List<Channels.Channel> top(Context context, List<Channels.Channel> channels) {
        return rank(channels, store(context).getAll());
    }

    static List<Channels.Channel> rank(List<Channels.Channel> channels, Map<String, ?> counts) {
        List<Channels.Channel> result = new ArrayList<>();
        if (counts.isEmpty()) return result;
        Set<String> seen = new HashSet<>();
        for (Channels.Channel channel : channels) {
            String key = key(channel);
            Object count = counts.get(key);
            if (count instanceof Long && (Long) count > 0 && seen.add(key)) result.add(channel);
        }
        Collections.sort(result, (a, b) -> {
            String ka = key(a), kb = key(b);
            int byCount = Long.compare((Long) counts.get(kb), (Long) counts.get(ka));
            if (byCount != 0) return byCount;
            int byName = a.name().compareToIgnoreCase(b.name());
            return byName != 0 ? byName : ka.compareTo(kb);
        });
        return result.subList(0, Math.min(LIMIT, result.size()));
    }
}
