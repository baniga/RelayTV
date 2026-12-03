package tv.relay.player;

import android.os.Bundle;
import java.io.IOException;
import java.util.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

/** Only the visible channel order is shared with the player. Keep large catalogs out of Binder. */
final class LiveSession {
    static LiveSession current;
    final Provider provider;
    final List<Channel> channels;
    final String token;
    final android.util.LruCache<Channel,Guide> guides=new android.util.LruCache<>(12);
    LiveSession(Provider provider,List<Channel> channels,String token){
        this.provider=provider;this.channels=channels;this.token=token;
    }
    static final class Guide {
        final List<Program> programs;
        final long loaded=android.os.SystemClock.elapsedRealtime();
        Guide(List<Program> programs){this.programs=programs;}
        boolean fresh(){return android.os.SystemClock.elapsedRealtime()-loaded<(programs.isEmpty()?60000:300000);}
    }
    static Bundle broadcast(Program p){
        if(p==null)return null;
        Bundle b=new Bundle();b.putString("title",p.title);b.putString("episode",p.episode);b.putString("summary",p.summary);
        b.putLong("start",p.start);b.putLong("end",p.end);b.putString("stamp",p.stamp);b.putString("donor",p.donor);return b;
    }
    static Program restoreBroadcast(Bundle b){
        if(b==null)return null;
        Program p=new Program(b.getString("title",""),b.getLong("start"),b.getLong("end"),b.getString("stamp"));
        p.summary=b.getString("summary","");p.episode=b.getString("episode","");p.donor=b.getString("donor","");return p;
    }
    static Bundle option(Item i,String url){
        Bundle entry=new Bundle(),headers=new Bundle();
        for(Map.Entry<String,String> h:i.headers.entrySet())headers.putString(h.getKey(),h.getValue());
        PlaybackSources.describe(entry,i);
        entry.putString("url",url);entry.putBundle("headers",headers);return entry;
    }
    ArrayList<Bundle> options(Channel channel,Program program){
        ArrayList<Bundle> out=new ArrayList<>();Set<String> seen=new HashSet<>();
        long now=System.currentTimeMillis()/1000;
        for(Item feed:channel.feeds){
            String url=feed.url;
            if(program!=null){
                if(!channel.covers(feed,program.start,now))continue;
                Program window=new Program(program.title,program.start,Math.min(program.end,now),replayStamp(feed,program));
                try{url=archive(provider.source,feed,window,now);}catch(IOException unsupported){continue;}
            }
            if(seen.add(url+"\n"+feed.headers)){
                Bundle entry=option(feed,url);
                if(program!=null){
                    boolean minute=provider.source.xc()&&!feed.id.isEmpty()||((feed.mode.equals("xc")||feed.mode.equals("xtream")||feed.mode.equals("xstream"))&&feed.template.isEmpty());
                    entry.putLong("origin",minute?program.start-program.start%60:program.start);
                }
                out.add(entry);
            }
        }
        return out;
    }
}
