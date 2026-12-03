package tv.relay.player;

import android.database.sqlite.SQLiteDatabase;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.util.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

/** A single pass per XMLTV document with bounded write transactions. */
final class PriorityXml {
    static void add(Map<String,Set<Channel>> map,String id,Channel c){
        if(id.isEmpty())return;
        Set<Channel> set=map.get(id);if(set==null){set=new HashSet<>();map.put(id,set);}set.add(c);
    }
    static void importGuide(InputStream in,String origin,SQLiteDatabase d,Map<Channel,String> keys)throws Exception{
        Map<String,Set<Channel>> ids=new HashMap<>(),names=new HashMap<>();Map<Channel,Set<String>> aliases=new HashMap<>();
        for(Channel c:keys.keySet()){add(names,Channels.key(c.name()),c);for(Item f:c.feeds){
            add(ids,Channels.guideId(f.tvg),c);add(names,Channels.key(f.guideName),c);add(names,Channels.key(f.name),c);}}
        Set<Channel> exact=new HashSet<>(),targets=null;
        XmlPullParser x=Xml.newPullParser();x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);x.setInput(in,null);
        String station=null,start=null,end=null,title="",episode="",summary="",art="";boolean first=true;int batch=0;
        d.beginTransactionNonExclusive();
        try{
            for(int e=x.next();e!=XmlPullParser.END_DOCUMENT;e=x.next()){
                PriorityGuide.check();String tag=x.getName();
                if(e==XmlPullParser.START_TAG){
                    if(tag.equals("channel")){station=x.getAttributeValue(null,"id");if(ids.containsKey(station))exact.addAll(ids.get(station));}
                    else if(station!=null&&tag.equals("display-name")){
                        Set<Channel> matches=names.get(Channels.key(x.nextText()));if(matches!=null&&matches.size()==1){
                            Channel c=matches.iterator().next();Set<String> seen=aliases.get(c);if(seen==null){seen=new HashSet<>();aliases.put(c,seen);}seen.add(station);}}
                    else if(tag.equals("programme")){
                        if(first){first=false;for(Map.Entry<Channel,Set<String>> a:aliases.entrySet())if(!exact.contains(a.getKey())&&a.getValue().size()==1)add(ids,a.getValue().iterator().next(),a.getKey());}
                        targets=ids.get(x.getAttributeValue(null,"channel"));start=x.getAttributeValue(null,"start");end=x.getAttributeValue(null,"stop");title=episode=summary=art="";
                    }else if(targets!=null){
                        if(tag.equals("title")&&title.isEmpty())title=x.nextText().trim();
                        else if(tag.equals("sub-title")&&episode.isEmpty())episode=x.nextText().trim();
                        else if(tag.equals("desc")&&summary.isEmpty())summary=x.nextText().trim();
                        else if(tag.equals("icon")&&art.isEmpty()){String s=x.getAttributeValue(null,"src");if(s!=null)try{art=resolve(origin,s);}catch(IOException ignored){}}
                    }
                }else if(e==XmlPullParser.END_TAG){
                    if(tag.equals("channel"))station=null;
                    if(tag.equals("programme")&&targets!=null){
                        for(Channel c:targets){
                            long shift=Math.round(Double.parseDouble(c.identity.shift)*3600),a=EpgClock.xml(start,c),b=EpgClock.xml(end,c);
                            if(a<=0||b<=a)continue;Program p=new Program(title,a+shift,b+shift,null);p.episode=episode;p.summary=summary;p.art=art;
                            PriorityGuide.write(d,keys.get(c),p,0);
                        }
                        targets=null;if(++batch>=96){d.setTransactionSuccessful();d.endTransaction();d.beginTransactionNonExclusive();batch=0;}
                    }
                }
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
}
