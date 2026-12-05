package tv.relay.player;

import android.content.Context;
import android.util.Base64;
import android.util.JsonReader;
import android.util.JsonToken;
import org.json.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;
import javax.xml.parsers.SAXParserFactory;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static tv.relay.player.Catalog.*;

final class Provider {
    final Source source;
    final File files;
    private List<Item> playlist;
    private boolean ready, useApi;
    private List<Channels.Channel> automatic,consolidated;
    private ChannelIndex browserIndex;
    final CatalogueStore store;
    private final boolean refresh;
    private String generation="initial",expectedGeneration;
    private boolean checkedStore;
    private void restore(Set<String> favorites)throws IOException{
        if(checkedStore)return;
        expectedGeneration=store.generation();
        if(!refresh&&store.file.isFile()){
            try{
                CatalogueStore.Snapshot s=store.load(favorites);
                generation=expectedGeneration=s.generation;source.output=s.output;source.zone=s.zone;source.guide=s.guide;
                source.guides.clear();source.guides.addAll(s.guides);playlist=s.playlist;useApi=s.api;ready=true;automatic=s.automatic;
                if(source.joins.toString().equals(s.joins)){consolidated=s.channels;browserIndex=s.index;}
            }catch(InterruptedIOException interrupted){throw interrupted;}
            catch(IOException invalid){/* A complete replacement is committed only after rebuilding. */}
        }
        checkedStore=true;
    }
    private void persist()throws IOException{
        CatalogueStore.Snapshot s=new CatalogueStore.Snapshot();s.generation=generation;s.api=useApi;s.zone=source.zone;s.output=source.output;
        s.guide=source.guide;s.guides.addAll(source.guides);s.joins=source.joins.toString();s.automatic=automatic;s.channels=consolidated;
        s.playlist=playlist;s.index=browserIndex;
        synchronized(CatalogueStore.class){
            if(!Objects.equals(expectedGeneration,store.generation()))return;
            store.save(s);
            if(refresh&&!generation.equals(expectedGeneration)){
                String old=expectedGeneration==null?"initial":expectedGeneration;
                CatalogueStore.remove(new File(store.dir,"queries-"+old));
            }
            expectedGeneration=generation;
        }
    }
    synchronized ChannelIndex channelIndex(Set<String> favorites)throws Exception{
        restore(favorites);
        if(browserIndex==null){
            browserIndex=new ChannelIndex(channels(),favorites);
            try{persist();}catch(IOException e){browserIndex=null;throw e;}
        }
        return browserIndex;
    }
    synchronized void invalidateJoins(){consolidated=null;browserIndex=null;}
    Provider(Context context,Source source){this(context,source,false);}
    Provider(Context context,Source source,boolean refresh){
        this.source=source;this.files=context.getFilesDir();this.refresh=refresh;store=new CatalogueStore(files,source);
        if(refresh)generation=UUID.randomUUID().toString();
    }
    static InputStream open(String url)throws Exception{
        HttpURLConnection conn=(HttpURLConnection)new URL(http(url)).openConnection();
        conn.setConnectTimeout(12000);conn.setReadTimeout(25000);
        conn.setRequestProperty("User-Agent","RelayTV/1.0");conn.setRequestProperty("Accept-Encoding","gzip");
        try{
            int status=conn.getResponseCode();
            if(status<200||status>=300)throw new IOException("השרת החזיר HTTP "+status+".");
            InputStream raw=new FilterInputStream(conn.getInputStream()){
                @Override public void close()throws IOException{try{super.close();}finally{conn.disconnect();}}
            };
            return unpack(raw);
        }catch(Exception e){conn.disconnect();throw e;}
    }
    static InputStream unpack(InputStream in)throws IOException{
        BufferedInputStream b=new BufferedInputStream(in);b.mark(2);int a=b.read(),c=b.read();b.reset();
        return a==31&&c==139?new GZIPInputStream(b):b;
    }
    static String read(InputStream in,int max)throws IOException{
        ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] buf=new byte[16384];int n;
        while((n=in.read(buf))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(o.size()+n>max)throw new IOException("התשובה גדולה מדי. נסה קטגוריה מצומצמת יותר.");
            o.write(buf,0,n);
        }return o.toString("UTF-8");
    }
    private String apiUrl(String action,String extra){
        String url=source.base+"/player_api.php?username="+enc(source.user)+"&password="+enc(source.pass);
        if(!action.isEmpty())url+="&action="+action+extra;
        return url;
    }
    private Object api(String action,String extra)throws Exception{
        try(InputStream in=open(apiUrl(action,extra))){Object out=new JSONTokener(read(in,32*1024*1024)).nextValue();if("get_simple_data_table".equals(action))EpgClock.normalize(out,this);return out;}
    }
    boolean sparePreviewConnection(){
        try{
            JSONObject user=((JSONObject)api("","")).getJSONObject("user_info");
            int max=user.getInt("max_connections");return max==0 || max>Math.max(1,user.getInt("active_cons"));
        }catch(Exception e){return false;}
    }
    synchronized void prepare()throws Exception{
        restore(new HashSet<>(source.favorites));if(ready)return;
        if(source.xc()){
            try{
                JSONObject info=(JSONObject)api("","");JSONObject user=info.optJSONObject("user_info");
                if(user==null||user.optInt("auth",1)!=1)throw new IOException("השרת דחה את פרטי החשבון.");
                JSONObject server=info.optJSONObject("server_info");
                if(server!=null)source.zone=server.optString("timezone","UTC");
                JSONArray formats=user.optJSONArray("allowed_output_formats");
                if(formats!=null&&formats.length()>0){
                    List<String> options=new ArrayList<>();for(int i=0;i<formats.length();i++)options.add(formats.optString(i));
                    if(!options.contains(source.output)&&options.contains("m3u8"))source.output="m3u8";
                }
                ready=useApi=true;return;
            }catch(Exception e){if(source.url.isEmpty())throw e;}
        }
        try(InputStream in=source.local.isEmpty()?open(source.url):new FileInputStream(new File(files,source.local))){
            playlist=m3u(new InputStreamReader(in,"UTF-8"),source,source.url);
        }
        ready=true;
    }
    static String type(String kind){return LIVE.equals(kind)?"live":MOVIES.equals(kind)?"vod":"series";}
    private Object catalogApi(String action,String extra)throws Exception{
        File file=store.queryFile(generation,action,extra);
        if(file.isFile())try(DataInputStream in=CatalogueStore.input(file)){
            String json=CatalogueStore.string(in);if(in.read()!=-1)throw new IOException();
            Object cached=new JSONTokener(json).nextValue();
            if(!(cached instanceof JSONArray)||((JSONArray)cached).length()>0)return cached;
        }catch(IOException|JSONException ignored){}
        Object value=api(action,extra);
        boolean valid=action.equals("get_series_info")?value instanceof JSONObject&&((JSONObject)value).has("episodes"):value instanceof JSONArray;
        if(!valid)throw new IOException("הספק החזיר קטלוג לא תקין.");
        if(value instanceof JSONArray && ((JSONArray)value).length()==0)return value;
        try{CatalogueStore.atomic(file,out->CatalogueStore.string(out,value.toString()));}
        catch(InterruptedIOException e){throw e;}catch(IOException ignored){}
        return value;
    }
    LinkedHashMap<String,String> groups(String kind)throws Exception{
        prepare();LinkedHashMap<String,String> result=new LinkedHashMap<>();result.put("","הכול");
        if(useApi){
            JSONArray a=(JSONArray)catalogApi("get_"+type(kind)+"_categories","");
            for(int i=0;i<a.length();i++){
                JSONObject j=a.optJSONObject(i);if(j!=null)result.put(j.optString("category_id"),j.optString("category_name",OTHER));
            }
        }else {for(Item item:playlist)if(item.kind.equals(kind))result.put(item.group,item.group);}
        return result;
    }
    List<Item> entries(String kind,String group)throws Exception{
        prepare();List<Item> result=new ArrayList<>();
        if(!useApi){
            for(Item i:playlist)if(kind.equals(i.kind)&&(group.isEmpty()||group.equals(i.group)))result.add(i);
            return result;
        }
        boolean isSeries=SERIES.equals(kind);
        String action=isSeries?"get_series":"get_"+type(kind)+"_streams";
        JSONArray a=(JSONArray)catalogApi(action,group.isEmpty()?"":"&category_id="+enc(group));
        for(int k=0;k<a.length();k++){
            JSONObject row=a.optJSONObject(k);if(row==null)continue;Item i=new Item();i.kind=kind;i.name=row.optString("name","");
            i.logo=DiscoveryCatalog.first(row,"cover","stream_icon","poster");i.genre=DiscoveryCatalog.value(row,"genre");
            i.release=DiscoveryCatalog.first(row,"releaseDate","release_date","releasedate","year","first_air_date");
            i.plot=DiscoveryCatalog.first(row,"plot_he","plot","description");i.id=row.optString(isSeries?"series_id":"stream_id","");
            if(i.id.isEmpty())continue;
            if(!isSeries){
                boolean live=LIVE.equals(kind);i.url=stream(live?"live":"movie",i.id,live?source.output:row.optString("container_extension","mp4"));
                if(live&&row.optInt("tv_archive",0)==1)i.days=row.optInt("tv_archive_duration",1);
            }
            result.add(i);
        }return result;
    }
    synchronized List<Channels.Channel> channels()throws Exception{
        prepare();
        if(consolidated!=null)return consolidated;
        if(automatic!=null){consolidated=Channels.joined(automatic,source.joins);return consolidated;}
        List<Item> feeds=playlist;
        if(useApi){
            Map<String,String> groups;
            try{groups=groups(LIVE);}catch(Exception e){if(refresh||Thread.currentThread().isInterrupted())throw e;groups=Collections.emptyMap();}
            feeds=new ArrayList<>();
            try(InputStream in=open(apiUrl("get_live_streams",""));
                JsonReader json=new JsonReader(new InputStreamReader(in,"UTF-8"))){
                json.beginArray();
                while(json.hasNext()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(json.peek()!=JsonToken.BEGIN_OBJECT){json.skipValue();continue;}
                    Item item=new Item();String category="";boolean archived=false;int days=0;
                    json.beginObject();
                    while(json.hasNext()){
                        String k=json.nextName();
                        switch(k){
                            case "stream_id":item.id=scalar(json);break;
                            case "stream_icon":item.logo=scalar(json);break;
                            case "name":item.name=scalar(json);break;
                            case "epg_channel_id":item.tvg=scalar(json);break;
                            case "category_id":category=scalar(json);break;
                            case "tv_archive":String flag=scalar(json);archived="1".equals(flag)||"true".equalsIgnoreCase(flag);break;
                            case "tv_archive_duration":days=integer(scalar(json),0);break;
                            default:json.skipValue();
                        }
                    }
                    json.endObject();
                    if(item.id.isEmpty())continue;
                    item.group=groups.containsKey(category)&&!category.isEmpty()?groups.get(category):OTHER;
                    item.url=stream("live",item.id,source.output);item.days=archived?Math.max(1,days):0;
                    if(item.name.isEmpty())item.name="ערוץ "+item.id;feeds.add(item);
                }
                json.endArray();
            }
        }
        if(refresh&&feeds.isEmpty()&&useApi)throw new IOException("הספק החזיר קטלוג ריק. האינדקס הקודם נשמר.");
        automatic=Channels.build(feeds);consolidated=Channels.joined(automatic,source.joins);return consolidated;
    }
    private static String scalar(JsonReader reader)throws IOException{
        JsonToken token=reader.peek();
        if(token==JsonToken.STRING||token==JsonToken.NUMBER)return reader.nextString();
        if(token==JsonToken.BOOLEAN)return String.valueOf(reader.nextBoolean());
        reader.skipValue();return "";
    }
    boolean isApi(){return useApi;}
    String stream(String area,String id,String ext){
        return source.base+"/"+area+"/"+enc(source.user)+"/"+enc(source.pass)+"/"+enc(id)+"."+enc(ext);
    }
    List<Item> episodes(Item show)throws Exception{
        prepare();JSONObject root=(JSONObject)catalogApi("get_series_info","&series_id="+enc(show.id));
        Object eps=root.opt("episodes");List<Item> out=new ArrayList<>();
        if(eps instanceof JSONObject){
            JSONObject o=(JSONObject)eps;Iterator<String> keys=o.keys();while(keys.hasNext()){String k=keys.next();addSeason(out,o.optJSONArray(k),k);}
        }else if(eps instanceof JSONArray){
            JSONArray arr=(JSONArray)eps;
            for(int i=0;i<arr.length();i++){
                if(arr.opt(i) instanceof JSONArray)addSeason(out,arr.optJSONArray(i),String.valueOf(i+1));
                else addEpisode(out,arr.optJSONObject(i),"1");
            }
        }
        Map<String,String> art=new HashMap<>(),plots=new HashMap<>();JSONArray seasons=root.optJSONArray("seasons");
        if(seasons!=null)for(int n=0;n<seasons.length();n++){JSONObject s=seasons.optJSONObject(n);if(s!=null){
            plots.put(s.optString("season_number"),DiscoveryCatalog.first(s,"overview_he","plot_he","overview","plot"));
            String url=DiscoveryCatalog.first(s,"cover_big","cover");if(!url.isEmpty())art.put(s.optString("season_number"),url);
        }}
        for(Item i:out){String cover=art.get(i.season);String synopsis=plots.get(i.season);if(synopsis!=null)i.seasonPlot=synopsis;i.seasonArt=cover==null?show.logo:cover;if(i.logo.isEmpty())i.logo=i.seasonArt;}
        return out;
    }
    private void addSeason(List<Item> out,JSONArray a,String season){
        if(a!=null)for(int i=0;i<a.length();i++)addEpisode(out,a.optJSONObject(i),season);
    }
    private void addEpisode(List<Item> out,JSONObject j,String season){
        if(j==null||j.optString("id").isEmpty())return;Item i=new Item();
        i.kind=SERIES;i.season=j.optString("season",season);i.name=j.optString("title","");
        JSONObject info=j.optJSONObject("info");i.episode=j.optInt("episode_num");
        i.logo=DiscoveryCatalog.first(info,"movie_image","cover_big","cover");i.plot=DiscoveryCatalog.first(info,"plot_he","plot","overview","description");i.release=DiscoveryCatalog.first(info,"releasedate","release_date","air_date");
        String he=DiscoveryCatalog.first(j,"title_he","name_he");if(!he.isEmpty())i.name=he;
        if(i.name.isEmpty())i.name="פרק "+j.optString("episode_num","");i.url=stream("series",j.optString("id"),j.optString("container_extension","mp4"));out.add(i);
    }
    interface GuideUpdate {void accept(List<Program> partial);}
    List<Program> programs(Channels.Channel channel)throws Exception{return programs(channel,null);}
    List<Program> programs(Channels.Channel channel,GuideUpdate update)throws Exception{
        EpgClock.remember(channel,this);Channels.Channel before=EpgClock.parsing.get();EpgClock.parsing.set(channel);
        try{List<Program> rows=PriorityGuide.load(this,channel,update);if(rows==null)rows=rawPrograms(channel,update);EpgClock.tag(rows,channel);return rows;}finally{EpgClock.restore(before);}
    }
    private List<Program> rawPrograms(Channels.Channel channel,GuideUpdate update)throws Exception{
        long now=System.currentTimeMillis()/1000;
        long earliest=now-Math.max(1,channel.days)*86400L;
        TreeMap<Long,Program> merged=nativeGuide(channel,earliest,update);
        Set<String> ids=new LinkedHashSet<>(),names=new HashSet<>();
        for(Item i:channel.feeds){
            String id=Channels.guideId(i.tvg);if(!id.isEmpty())ids.add(id);
            if(!i.guideName.isEmpty())names.add(Channels.key(i.guideName));
            names.add(Channels.key(i.name));
        }
        names.add(Channels.key(channel.name()));
        boolean past=false;for(Program pr:merged.values())if(pr.start<now){past=true;break;}
        Set<String> guides=new LinkedHashSet<>(source.guides);
        if(!source.guide.isEmpty())guides.add(source.guide);
        if(useApi&&!past&&guides.isEmpty())guides.add(source.base+"/xmltv.php?username="+enc(source.user)+"&password="+enc(source.pass)+"&prev_days="+Math.max(1,channel.days));
        for(String guide:guides){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            try(InputStream in=open(guide)){
                List<Program> result=new ArrayList<>();
                long correction=Math.round(Double.parseDouble(channel.identity.shift)*3600);
                xmltv(in,ids,names,earliest-correction,now+7*86400L-correction,result);
                for(Program pr:result){pr.start+=correction;pr.end+=correction;addProgram(merged,pr);}
            }catch(Exception e){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
        }
        return new ArrayList<>(merged.values());
    }
    TreeMap<Long,Program> nativeGuide(Channels.Channel channel,long earliest,GuideUpdate update)throws Exception{
        EpgClock.remember(channel,this);Channels.Channel before=EpgClock.parsing.get();EpgClock.parsing.set(channel);
        try{TreeMap<Long,Program> rows=rawNative(channel,earliest,update);EpgClock.tag(rows.values(),channel);return rows;}finally{EpgClock.restore(before);}
    }
    private TreeMap<Long,Program> rawNative(Channels.Channel channel,long earliest,GuideUpdate update)throws Exception{
        SimpleDateFormat utc=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));utc.setLenient(false);
        TreeMap<Long,Program> merged=new TreeMap<>();Set<String> seen=new HashSet<>();
        if(useApi){
            for(Item feed:channel.feeds){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(!seen.add(feed.id))continue;
                try{
                    int before=merged.size();
                    JSONObject data=(JSONObject)api("get_simple_data_table","&stream_id="+enc(feed.id));
                    JSONArray list=data.optJSONArray("epg_listings");
                    if(list!=null)for(int n=0;n<list.length();n++){
                        JSONObject r=list.optJSONObject(n);if(r==null)continue;
                        long start=r.optLong("start_timestamp",0),end=r.optLong("stop_timestamp",r.optLong("end_timestamp",0));
                        if(start<earliest||end<=start)continue;
                        String title=decodeTitle(r.optString("title",""));
                        if(title.isEmpty())continue;
                        // has_archive describes this donor's recording, not its scheduling data.
                        Program entry=new Program(title,start,end,r.optString("start",""));
                        entry.summary=decodeTitle(r.optString("description",""));entry.episode=decodeTitle(r.optString("sub_title",""));
                        for(String key:new String[]{"genre","category","categories"}){
                            Object v=r.opt(key);
                            if(v instanceof String || v instanceof JSONArray){
                                List<String> labels=new ArrayList<>(entry.categories);
                                if(v instanceof String)ReplayGenres.add(labels,(String)v);
                                else {JSONArray list=(JSONArray)v;for(int j=0;j<list.length();j++)if(list.opt(j) instanceof String)ReplayGenres.add(labels,list.optString(j));}
                                entry.categories=labels;
                            }
                        }
                        entry.art=r.optString("image",r.optString("cover",""));entry.donor=feed.id;observeArchiveClock(feed,entry,utc);addProgram(merged,entry);
                    }
                    if(update!=null&&merged.size()>before)update.accept(new ArrayList<>(merged.values()));
                }catch(InterruptedIOException interrupted){if(Thread.currentThread().isInterrupted())throw interrupted;}
                catch(Exception unavailable){/* Another copy can provide the guide. */}
            }
        }
        return merged;
    }
    Set<String> libraryGuides(int days){
        Set<String> urls=new LinkedHashSet<>(source.guides);if(!source.guide.isEmpty())urls.add(source.guide);
        if(useApi&&urls.isEmpty())urls.add(source.base+"/xmltv.php?username="+enc(source.user)+"&password="+enc(source.pass)+"&prev_days="+days);
        return urls;
    }
    private static final java.util.regex.Pattern TIME_SLOT=java.util.regex.Pattern.compile(
            "(?i)^time[ -]?shift(?:[ :#_-]*[0-9]{1,2}(?::[0-9]{2})?)?$");
    static void addProgram(TreeMap<Long,Program> merged,Program pr){
        if(pr.title.trim().isEmpty()||pr.end<=pr.start||TIME_SLOT.matcher(pr.title.trim()).matches())return;
        Map.Entry<Long,Program> prev=merged.floorEntry(pr.start),next=merged.ceilingEntry(pr.start);
        if(prev!=null&&prev.getKey()==pr.start){
            Program original=prev.getValue();
            if(original.end==pr.end&&original.title.trim().equalsIgnoreCase(pr.title.trim())
                    &&(original.episode.isEmpty()||pr.episode.isEmpty()||original.episode.equals(pr.episode))){
                if(original.summary.isEmpty()&&!pr.summary.isEmpty()||original.episode.isEmpty()&&!pr.episode.isEmpty()||!original.categories.containsAll(pr.categories)){
                    Program enriched=new Program(original.title,original.start,original.end,original.stamp);
                    List<String> categories=new ArrayList<>(original.categories);
                    for(String label:pr.categories)ReplayGenres.add(categories,label);
                    enriched.categories=categories;
                    enriched.donor=original.donor;enriched.art=original.art;
                    enriched.summary=original.summary.isEmpty()?pr.summary:original.summary;
                    enriched.episode=original.episode.isEmpty()?pr.episode:original.episode;
                    merged.put(original.start,enriched);
                }
            }
            return;
        }
        if(prev!=null&&prev.getValue().end>pr.start||next!=null&&next.getKey()<pr.end)return;
        merged.put(pr.start,pr);
    }
    private static String decodeTitle(String title){
        try{
            String decoded=new String(Base64.decode(title,Base64.DEFAULT),"UTF-8");
            if(!decoded.isEmpty()&&!decoded.contains("\uFFFD")&&!decoded.matches("(?s).*[\\p{Cntrl}&&[^\\r\\n\\t]].*"))return decoded.trim();
        }catch(Exception ignored){}
        return title.trim();
    }
    static long xmlTime(String v){return EpgClock.xml(v,EpgClock.parsing.get());}
    static void xmltv(InputStream in,String id,long earliest,long now,List<Program> out)throws Exception{
        xmltv(in,Collections.singleton(id),Collections.emptySet(),earliest,now,out);
    }
    static void xmltv(InputStream in,Set<String> ids,Set<String> names,long earliest,long latest,List<Program> out)throws Exception{
        SAXParserFactory factory=SAXParserFactory.newInstance();factory.setNamespaceAware(false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        factory.newSAXParser().parse(in,new DefaultHandler(){
            boolean match,display;String currentId="",field="";Program program;long start,end;
            final StringBuilder name=new StringBuilder(),label=new StringBuilder();
            final Set<String> byDisplay=new HashSet<>();
            boolean knownId=false;
            @Override public InputSource resolveEntity(String pub,String sys){return new InputSource(new StringReader(""));}
            @Override public void startElement(String uri,String local,String tag,Attributes a)throws SAXException{
                if(Thread.currentThread().isInterrupted())throw new SAXException();
                if(tag.equals("channel")){
                    currentId=a.getValue("id");if(ids.contains(currentId))knownId=true;
                }else if(tag.equals("display-name")&&currentId!=null&&!currentId.isEmpty()){
                    display=true;label.setLength(0);
                }else if(tag.equals("programme")){
                    String ch=a.getValue("channel");
                    match=ids.contains(ch)||(!knownId&&byDisplay.size()==1&&byDisplay.contains(ch));name.setLength(0);
                    if(match){start=xmlTime(a.getValue("start"));end=xmlTime(a.getValue("stop"));match=start>=earliest&&start<latest&&end>start;}
                    program=match?new Program("",start,end,null):null;
                }else if(match&&(tag.equals("title")||tag.equals("sub-title")||tag.equals("desc"))){field=tag;name.setLength(0);}
            }
            @Override public void characters(char[] ch,int pos,int len){if(!field.isEmpty()&&name.length()<65536)name.append(ch,pos,Math.min(len,65536-name.length()));if(display)label.append(ch,pos,len);}
            @Override public void endElement(String uri,String local,String tag){
                if(tag.equals("display-name")&&display){if(names.contains(Channels.key(label.toString())))byDisplay.add(currentId);display=false;}
                if(tag.equals("channel"))currentId="";
                if(match&&tag.equals(field)){
                    String value=name.toString().trim();field="";
                    if(tag.equals("title")&&program.title.isEmpty())program.title=value;
                    if(tag.equals("sub-title")&&program.episode.isEmpty())program.episode=value;
                    if(tag.equals("desc")&&program.summary.isEmpty())program.summary=value;
                }
                if(tag.equals("programme")&&match){out.add(program);match=false;field="";}
            }
        });
    }
}
