package tv.relay.player;

import java.io.*;
import java.util.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

/** Match all requested stations during one streaming pass through an XMLTV document. */
final class ArchiveXml extends DefaultHandler {
    private final Map<String,Set<Channel>> ids=new HashMap<>(),names=new HashMap<>();
    private final Map<Channel,Set<String>> aliases=new IdentityHashMap<>();
    private final Set<Channel> declared=new HashSet<>();
    private final Map<Channel,TreeMap<Long,Program>> result;
    private final long now;
    private final String origin;
    private String channelId="",field="",art="",title="",episode="",summary="";
    private final StringBuilder value=new StringBuilder();
    private String startText,endText;
    private final List<String> categories=new ArrayList<>();
    private Set<Channel> targets;
    private boolean resolved;
    ArchiveXml(List<Channel> channels,Map<Channel,TreeMap<Long,Program>> result,long now,String origin){
        this.result=result;this.now=now;this.origin=origin;
        for(Channel c:channels){
            index(names,Channels.key(c.name()),c);
            for(Item f:c.feeds){index(ids,Channels.guideId(f.tvg),c);index(names,Channels.key(f.guideName),c);index(names,Channels.key(f.name),c);}
        }
    }
    private static void index(Map<String,Set<Channel>> map,String key,Channel c){
        if(key.isEmpty())return;
        Set<Channel> set=map.get(key);if(set==null){set=new HashSet<>();map.put(key,set);}set.add(c);
    }
    void read(InputStream input)throws Exception{
        SAXParserFactory f=SAXParserFactory.newInstance();f.setFeature("http://xml.org/sax/features/external-general-entities",false);
        f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        f.newSAXParser().parse(input,this);
    }
    @Override public InputSource resolveEntity(String pub,String sys){return new InputSource(new StringReader(""));}
    @Override public void startElement(String uri,String local,String tag,Attributes a)throws SAXException{
        if(Thread.currentThread().isInterrupted())throw new SAXException("cancelled");
        if(tag.equals("channel")){
            channelId=a.getValue("id");Set<Channel> direct=ids.get(channelId);if(direct!=null)declared.addAll(direct);
        }else if(tag.equals("programme")){
            if(!resolved){
                for(Map.Entry<Channel,Set<String>> e:aliases.entrySet())if(!declared.contains(e.getKey())&&e.getValue().size()==1)
                    index(ids,e.getValue().iterator().next(),e.getKey());
                resolved=true;
            }
            targets=ids.get(a.getValue("channel"));if(targets==null)return;
            categories.clear();startText=a.getValue("start");endText=a.getValue("stop");title=episode=art=summary="";
        }else if((tag.equals("display-name")&&channelId!=null&&!channelId.isEmpty())||
                targets!=null&&(tag.equals("title")||tag.equals("sub-title")||tag.equals("desc")||tag.equals("category"))){
            field=tag;value.setLength(0);
        }else if(targets!=null&&tag.equals("icon")&&art.isEmpty()){
            String path=a.getValue("src");if(path!=null)try{art=resolve(origin,path);}catch(IOException ignored){}
        }
    }
    @Override public void characters(char[] ch,int off,int len){if(!field.isEmpty()&&value.length()<65536)value.append(ch,off,Math.min(len,65536-value.length()));}
    @Override public void endElement(String uri,String local,String tag){
        if(tag.equals(field)){
            String text=value.toString().trim();field="";
            if(tag.equals("display-name")){
                Set<Channel> matches=names.get(Channels.key(text));
                if(matches!=null&&matches.size()==1){Channel c=matches.iterator().next();Set<String> seen=aliases.get(c);
                    if(seen==null){seen=new HashSet<>();aliases.put(c,seen);}seen.add(channelId);}
            }else if(tag.equals("title")&&title.isEmpty())title=text;
            else if(tag.equals("category"))ReplayGenres.add(categories,text);
            else if(tag.equals("desc")&&summary.isEmpty())summary=text;
            else if(tag.equals("sub-title")&&episode.isEmpty())episode=text;
        }else if(tag.equals("channel"))channelId="";
        else if(tag.equals("programme")&&targets!=null){
            for(Channel c:targets){
                long start=EpgClock.xml(startText,c),end=EpgClock.xml(endText,c);
                if(end<=start)continue;
                long shift=Math.round(Double.parseDouble(c.identity.shift)*3600);
                if(start<=0||start+shift>=now||end+shift>now||start+shift<now-c.days*86400L)continue;
                Program p=new Program(title,start+shift,end+shift,null);p.episode=episode;p.summary=summary;p.art=art;
                if(!categories.isEmpty())p.categories=new ArrayList<>(categories);
                Provider.addProgram(result.get(c),p);EpgClock.tag(Collections.singleton(p),c);
            }
            targets=null;
        }
    }
}
