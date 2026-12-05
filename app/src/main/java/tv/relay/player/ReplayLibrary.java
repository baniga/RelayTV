package tv.relay.player;

import java.io.*;
import java.util.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

final class ReplayLibrary {
    interface Update {void accept(Channel channel,List<Program> programs,boolean complete);}
    static boolean playable(Channel c,Program p,long now){
        if(p.start<=0||p.end<=p.start||p.end>now||p.title.trim().isEmpty())return false;
        for(Item f:c.feeds)if(c.covers(f,p.start,now))return true;
        return false;
    }
    static void load(Provider provider,List<Channel> scope,Update update)throws Exception{
        long now=System.currentTimeMillis()/1000;int days=0;
        List<Channel> missing=new ArrayList<>();Map<Channel,TreeMap<Long,Program>> guides=new IdentityHashMap<>();
        ArchiveStore store=null;
        try{
            try{store=new ArchiveStore(provider);}catch(android.database.SQLException ignored){}
            for(Channel c:scope){
                check();if(c.days<=0)continue;List<Program> known=store==null?null:store.get(c,now);
                if(known!=null){update.accept(c,known,true);continue;}
                missing.add(c);days=Math.max(days,c.days);guides.put(c,new TreeMap<>());
            }
            if(missing.isEmpty())return;
            for(String url:provider.libraryGuides(days)){
                check();
                try(InputStream in=Provider.open(url)){new ArchiveXml(missing,guides,now,url).read(in);}
                catch(Exception e){check();}
            }
            for(Channel c:missing){
                check();TreeMap<Long,Program> collected=guides.get(c);
                if(!collected.isEmpty()&&provider.isApi())update.accept(c,new ArrayList<>(collected.values()),false);
                if(!provider.isApi()){finish(c,collected,now,store,update);}
            }
            if(provider.isApi())for(Channel c:missing){
                check();TreeMap<Long,Program> nativeShows=provider.nativeGuide(c,now-c.days*86400L,null);
                for(Program p:guides.remove(c).values())Provider.addProgram(nativeShows,p);
                finish(c,nativeShows,now,store,update);
            }
        }finally{if(store!=null)store.close();}
    }
    private static void finish(Channel c,TreeMap<Long,Program> rows,long now,ArchiveStore store,Update update)throws InterruptedIOException{
        check();List<Program> programs=new ArrayList<>();
        for(Program p:rows.values())if(playable(c,p,now))programs.add(p);
        if(store!=null)store.put(c,programs,now);update.accept(c,programs,true);
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    static final class Series {
        final Channel channel;final List<Program> broadcasts=new ArrayList<>();
        Series(Channel channel){this.channel=channel;}
        Program newest(){return broadcasts.get(0);}
    }
    static List<Series> browse(Map<Channel,List<Program>> listings,String query,long from,long until,long now){
        return browse(listings,query,"",from,until,now,new HashSet<>());
    }
    static List<Series> browse(Map<Channel,List<Program>> listings,String query,String genre,long from,long until,long now,Set<String> available){
        String[] words=Channels.key(query).split(" ");List<Series> out=new ArrayList<>();
        for(Map.Entry<Channel,List<Program>> entry:listings.entrySet()){
            if(Thread.currentThread().isInterrupted())return Collections.emptyList();
            Channel c=entry.getKey();Map<String,Series> grouped=new HashMap<>();
            for(Program p:entry.getValue()){
                if(p.start<from||p.start>=until||!playable(c,p,now))continue;
                List<String> labels=ReplayGenres.labels(p);available.addAll(labels);
                if(!genre.isEmpty() && !ReplayGenres.contains(labels,genre))continue;
                if(!query.isEmpty()){
                    String match=Channels.key(p.title+" "+p.episode+" "+c.name()+" "+labels);boolean keep=true;
                    for(String word:words)if(!match.contains(word)){keep=false;break;}if(!keep)continue;
                }
                String id=Channels.key(p.title);if(id.isEmpty())id=p.title;
                Series show=grouped.get(id);if(show==null){show=new Series(c);grouped.put(id,show);out.add(show);}show.broadcasts.add(p);
            }
        }
        for(Series s:out)Collections.sort(s.broadcasts,(a,b)->Long.compare(b.start,a.start));
        Collections.sort(out,(a,b)->{int cmp=Long.compare(b.newest().start,a.newest().start);if(cmp!=0)return cmp;
            cmp=a.newest().title.compareToIgnoreCase(b.newest().title);return cmp!=0?cmp:a.channel.name().compareToIgnoreCase(b.channel.name());});
        return out;
    }
}
