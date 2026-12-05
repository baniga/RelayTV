package tv.relay.player;

import org.json.*;
import java.io.*;
import java.net.*;
import java.text.*;
import java.util.*;
import java.util.regex.*;

final class Catalog {
    static final String LIVE="שידורים חיים", MOVIES="סרטים", SERIES="סדרות", OTHER="ללא קבוצה";
    static final class Source {
        String name="",url="",base="",user="",pass="",guide="",local="",zone="UTC",output="ts";
        JSONArray joins=new JSONArray();
        String browseMarket=null,browseCategory="";boolean browseFavorites;
        final LinkedHashSet<String> guides=new LinkedHashSet<>(),favorites=new LinkedHashSet<>();
        boolean xc(){return !base.isEmpty();}
        JSONObject json() throws JSONException {
            return new JSONObject().put("name",name).put("url",url).put("base",base).put("user",user)
                    .put("pass",pass).put("guide",guide).put("local",local).put("zone",zone).put("output",output).put("joins",joins).put("favorites",new JSONArray(favorites))
                    .put("browseMarket",browseMarket).put("browseCategory",browseCategory).put("browseFavorites",browseFavorites);
        }
        static Source restore(JSONObject j){
            Source s=new Source(); s.name=j.optString("name");s.url=j.optString("url");s.base=j.optString("base");
            s.user=j.optString("user");s.pass=j.optString("pass");s.guide=j.optString("guide");s.local=j.optString("local");
            s.browseMarket=j.isNull("browseMarket")?null:j.optString("browseMarket");s.browseCategory=j.optString("browseCategory","");s.browseFavorites=j.optBoolean("browseFavorites");
            JSONArray favorites=j.optJSONArray("favorites");
            if(favorites!=null)for(int i=0;i<favorites.length();i++)s.favorites.add(favorites.optString(i));
            if(j.optJSONArray("joins")!=null)s.joins=j.optJSONArray("joins");
            s.zone=j.optString("zone","UTC");s.output=j.optString("output","ts");return s;
        }
    }
    static final class Item {
        String guideName="",country="",language="",shift="";
        String genre="",release="",plot="",seasonArt="",seasonPlot="";int episode;
        String logo="",anchorUrl,anchorKey;
        String name="",url="",group=OTHER,kind=LIVE,id="",tvg="",show="",season="",mode="",template="";
        TreeMap<Long,Long> archiveOffsets;
        int days; Map<String,String> headers=new LinkedHashMap<>();
    }
    static final class Program {
        List<String> categories=Collections.emptyList(),inferredCategories;
        String title,stamp,donor="",summary="",episode="",art="";
        long start,end;
        Program(String n,long a,long b,String stamp){title=n; start=a;end=b;this.stamp=stamp;}
    }
    static String http(String raw) throws IOException {
        try {
            URL u=new URL(raw.trim());
            if(!(u.getProtocol().equals("http")||u.getProtocol().equals("https"))||u.getHost().isEmpty())throw new IOException();
            return u.toExternalForm();
        } catch(Exception e){throw new IOException("נדרשת כתובת HTTP או HTTPS תקינה.");}
    }
    static String enc(String s){
        try{return URLEncoder.encode(s,"UTF-8").replace("+","%20");}catch(Exception impossible){throw new AssertionError();}
    }
    static Source account(String base,String user,String pass,String name) throws Exception {
        Source s=new Source(); s.base=http(base).replaceAll("/+$","");s.user=user;s.pass=pass;s.name=name.trim();
        URI uri=new URI(s.base);
        if(uri.getQuery()!=null||uri.getFragment()!=null||user.isEmpty()||pass.isEmpty())throw new IOException("יש להזין כתובת שרת, שם משתמש וסיסמה.");
        if(s.name.isEmpty())s.name=uri.getHost();return s;
    }
    static Source link(String raw,String name) throws Exception{
        URL u=new URL(http(raw)); Source s=new Source();s.url=u.toString();s.name=name.isEmpty()?u.getHost():name;
        if(!u.getPath().endsWith("/get.php")||u.getQuery()==null)return s;
        Map<String,String> query=new HashMap<>();
        for(String pair:u.getQuery().split("&")){
            String[] kv=pair.split("=",2);
            if(kv.length==2)query.put(kv[0],URLDecoder.decode(kv[1],"UTF-8"));
        }
        if(!query.containsKey("username")||!query.containsKey("password"))return s;
        String base=new URL(u,u.getPath().substring(0,u.getPath().lastIndexOf('/')+1)).toString();
        Source xc=account(base,query.get("username"),query.get("password"),s.name);xc.url=s.url;
        if("m3u8".equals(query.get("output")))xc.output="m3u8";return xc;
    }
    static List<Source> links(String input,String label) throws Exception {
        String v=input.trim();List<Source> out=new ArrayList<>();
        if(v.startsWith("{")){
            JSONArray urls=new JSONObject(v).getJSONArray("urls");
            for(int i=0;i<urls.length();i++){
                JSONObject row=urls.getJSONObject(i);
                out.add(link(row.getString("url"),row.optString("name",label)));
            }
        }else out.add(link(v,label));
        if(out.isEmpty())throw new IOException("לא נמצאו מקורות בייבוא.");return out;
    }
    private static final Pattern ATTRIBUTE=Pattern.compile("([\\w-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))");
    private static final Pattern EPISODE=Pattern.compile("(?i)^(.*?)\\s*[. _–-]*\\b(?:s(\\d{1,3})[ ._-]*e(\\d{1,3})|(\\d{1,2})x(\\d{1,3}))\\b.*");
    static Map<String,String> attributes(String line){
        Map<String,String> out=new HashMap<>();Matcher m=ATTRIBUTE.matcher(line);
        while(m.find())out.put(m.group(1).toLowerCase(Locale.ROOT),m.group(2)!=null?m.group(2):m.group(3)!=null?m.group(3):m.group(4));
        return out;
    }
    static int integer(String v,int fallback){try{return Integer.parseInt(v);}catch(Exception e){return fallback;}}
    static String val(Map<String,String> m,String k,String d){return m.containsKey(k)?m.get(k):d;}
    static String resolve(String base,String path)throws IOException{
        if(base==null||base.isEmpty())return http(path);
        return http(new URL(new URL(base),path).toExternalForm());
    }
    static int comma(String s){
        char quote=0;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(quote!=0){if(c==quote)quote=0;}else if(c=='"'||c=='\'')quote=c;else if(c==',')return i;
        }
        return -1;
    }
    static List<Item> m3u(Reader reader,Source source,String origin) throws IOException{
        BufferedReader br=new BufferedReader(reader); List<Item> out=new ArrayList<>();
        Map<String,String> defaults=new HashMap<>();Item item=new Item();String line;
        while((line=br.readLine())!=null){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            line=line.replace("\uFEFF","").trim();
            if(line.isEmpty())continue;
            if(line.startsWith("#EXTM3U")){
                defaults=attributes(line);
                String g=val(defaults,"url-tvg",val(defaults,"x-tvg-url",""));
                source.guides.clear();
                for(String path:g.split(","))if(!path.trim().isEmpty())try{source.guides.add(resolve(origin,path.trim()));}catch(IOException ignored){}
                if(!source.guides.isEmpty())source.guide=source.guides.iterator().next();
            }else if(line.startsWith("#EXTINF:")){
                item=new Item();int split=comma(line);Map<String,String> a=new HashMap<>(defaults);
                a.putAll(attributes(split<0?line:line.substring(0,split)));
                item.name=split<0?"":line.substring(split+1).trim();
                if(item.name.isEmpty())item.name=val(a,"tvg-name","");
                item.genre=val(a,"tvg-genre",val(a,"genre",""));item.release=val(a,"tvg-year",val(a,"year",""));
                item.plot=val(a,"description","");
                String logo=val(a,"tvg-logo","");
                if(!logo.isEmpty())try{item.logo=resolve(origin,logo);}catch(IOException ignored){}
                item.guideName=val(a,"tvg-name","");item.country=val(a,"tvg-country","");
                item.language=val(a,"tvg-language","");item.shift=val(a,"tvg-shift","");
                item.tvg=val(a,"tvg-id","");item.group=val(a,"group-title",OTHER);
                item.mode=val(a,"catchup",val(a,"catchup-type","")).toLowerCase(Locale.ROOT);item.template=val(a,"catchup-source","");
                item.days=integer(val(a,"catchup-days",val(a,"timeshift",val(a,"tvg-rec",""))),0);
                if(item.mode.isEmpty()&&a.containsKey("timeshift"))item.mode="shift";
                if(item.days<=0&&!a.containsKey("catchup-days")&&!a.containsKey("timeshift")&&!a.containsKey("tvg-rec")&&(!item.template.isEmpty()||!item.mode.isEmpty()))item.days=3;
            }else if(line.startsWith("#EXTGRP:"))item.group=line.substring(8).trim();
            else if(line.startsWith("#EXTVLCOPT:http-user-agent="))item.headers.put("User-Agent",line.substring(line.indexOf('=')+1));
            else if(line.startsWith("#EXTVLCOPT:http-referrer="))item.headers.put("Referer",line.substring(line.indexOf('=')+1));
            else if(!line.startsWith("#")){
                try{item.url=resolve(origin,line);}catch(IOException ignored){item=new Item();continue;}
                if(item.name.isEmpty())item.name="ערוץ "+(out.size()+1);
                if(item.group.isEmpty())item.group=OTHER;
                String path=new URL(item.url).getPath().toLowerCase(Locale.ROOT);
                Matcher ep=EPISODE.matcher(item.name);
                if(ep.matches()){
                    item.episode=integer(ep.group(3)!=null?ep.group(3):ep.group(5),0);item.kind=SERIES;item.show=ep.group(1).trim();item.season=String.valueOf(integer(ep.group(2)!=null?ep.group(2):ep.group(4),1));
                }else if(path.contains("/series/")||item.group.matches("(?iu).*(series|סדרות|serien).*")){
                    item.kind=SERIES;item.show=item.group;item.season="1";
                }else if(path.contains("/movie/")||path.matches(".*\\.(mp4|mkv|avi|mov|webm|m4v)$")||
                        item.group.matches("(?iu).*(movies|cinema|vod|סרטים|filme).*"))item.kind=MOVIES;
                out.add(item);item=new Item();
            }
        }
        if(out.isEmpty())throw new IOException("לא נמצאו קישורי וידאו ברשימה.");return out;
    }
    static String format(long seconds,String pattern,TimeZone zone){
        SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.US);f.setTimeZone(zone);return f.format(new Date(seconds*1000));
    }
    static void observeArchiveClock(Item feed,Program listing,SimpleDateFormat utc){
        if(!hasArchive(feed)||listing.stamp==null)return;
        try{
            Date wall=utc.parse(listing.stamp);
            long offset=wall.getTime()/1000-listing.start;
            if(Math.abs(offset)>14*3600||offset%60!=0)return;
            synchronized(feed){
                if(feed.archiveOffsets==null)feed.archiveOffsets=new TreeMap<>();
                feed.archiveOffsets.put(listing.start,offset);
            }
        }catch(java.text.ParseException ignored){}
    }
    static String replayStamp(Item target,Program show){
        if(show.donor.equals(target.id)&&show.stamp!=null)return show.stamp;
        synchronized(target){
        if(target.archiveOffsets==null||target.archiveOffsets.isEmpty())return null;
        Map.Entry<Long,Long> sample=target.archiveOffsets.floorEntry(show.start);
        if(sample==null)sample=target.archiveOffsets.firstEntry();
        return format(show.start+sample.getValue(),"yyyy-MM-dd HH:mm:ss",TimeZone.getTimeZone("UTC"));
        }
    }
    static String timeshift(Source s,Item item,Program p){
        int minutes=(int)Math.max(1,(p.end-p.start+59)/60);
        String stamp=p.stamp!=null&&p.stamp.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}.*")?
                p.stamp.substring(0,16).replace(' ',':'):format(p.start,"yyyy-MM-dd:HH-mm",TimeZone.getTimeZone(s.zone));
        stamp=stamp.substring(0,13)+"-"+stamp.substring(14);
        return s.base+"/timeshift/"+enc(s.user)+"/"+enc(s.pass)+"/"+minutes+"/"+stamp+"/"+enc(item.id)+".ts";
    }
    private static final Pattern XC_STREAM=Pattern.compile("^(https?://[^?#]+?)/(?:live/)?([^/?#]+)/([^/?#]+)/(\\d+)(?:\\.(?:ts|m3u8))?(?:\\?[^#]*)?$",Pattern.CASE_INSENSITIVE);
    private static boolean xcMode(Item i){return i.mode.equals("xc")||i.mode.equals("xtream")||i.mode.equals("xstream");}
    static boolean hasArchive(Item i){
        return i.days>0&&!i.mode.equals("none")&&!i.mode.equals("disabled")&&((xcMode(i)&&XC_STREAM.matcher(i.url).matches())||!i.id.isEmpty()||!i.template.isEmpty()||"shift".equals(i.mode)||"append".equals(i.mode));
    }
    static String archive(Source s,Item i,Program p,long now)throws IOException{
        if(!i.id.isEmpty()&&s.xc())return timeshift(s,i,p);
        if(xcMode(i)&&i.template.isEmpty()){
            Matcher m=XC_STREAM.matcher(i.url);
            if(m.matches())return m.group(1)+"/timeshift/"+m.group(2)+"/"+m.group(3)+"/"+Math.max(1,(p.end-p.start+59)/60)+"/"+format(p.start,"yyyy-MM-dd:HH-mm",TimeZone.getTimeZone(s.zone))+"/"+m.group(4)+".ts";
        }
        String t=i.template;boolean append="append".equals(i.mode)||"shift".equals(i.mode);
        if(t.isEmpty()&&append)t="?utc={utc}&lutc={lutc}";
        if(t.isEmpty())throw new IOException("לערוץ אין כתובת ארכיון נתמכת.");
        long duration=p.end-p.start;
        t=t.replace("${start}","{utc}").replace("${end}","{utcend}").replace("${now}","{lutc}")
                .replace("${timestamp}","{lutc}").replace("${duration}","{duration}")
                .replace("{utc}",""+p.start).replace("{utcend}",""+p.end).replace("{lutc}",""+now).replace("{duration}",""+duration);
        Matcher div=Pattern.compile("\\{duration:(\\d+)\\}").matcher(t);StringBuffer sb=new StringBuffer();
        while(div.find())div.appendReplacement(sb,""+(duration/Math.max(1,integer(div.group(1),1))));
        div.appendTail(sb);t=sb.toString();
        String[] parts={"Y","m","d","H","M","S"},fmt={"yyyy","MM","dd","HH","mm","ss"};
        for(int k=0;k<parts.length;k++)t=t.replace("{"+parts[k]+"}",format(p.start,fmt[k],TimeZone.getTimeZone("UTC")));
        if(t.contains("{"))throw new IOException("תבנית הארכיון של הספק אינה נתמכת.");
        if(append&&!t.startsWith("http")){
            if(t.startsWith("?")&&i.url.contains("?"))t="&"+t.substring(1);
            return http(i.url+t);
        }
        return resolve(i.url,t);
    }
}
