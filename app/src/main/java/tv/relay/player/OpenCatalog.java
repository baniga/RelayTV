package tv.relay.player;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static tv.relay.player.DiscoveryCatalog.*;

final class OpenCatalog {
    private static final String CINEMA="https://v3-cinemeta.strem.io/";
    private static final String WIKI="https://www.wikidata.org/w/api.php?format=json&";
    private static final int PAGE=50;
    private static final Set<String> updating=new HashSet<>();
    private final Context app;
    private final Map<String,JSONArray> indexes=new HashMap<>();
    private final Map<String,JSONObject> metadata=new LinkedHashMap<String,JSONObject>(8,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,JSONObject> eldest){return size()>4;}
    };
    private String lastSearch="";
    private List<JSONObject> searchItems;

    OpenCatalog(Context context){app=context.getApplicationContext();}
    static String encode(String s)throws UnsupportedEncodingException{return URLEncoder.encode(s,"UTF-8").replace("+","%20");}
    static JSONObject fetch(String url,int timeout)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setRequestProperty("Accept","application/json");
        c.setRequestProperty("User-Agent","RelayTV/1.7.1 Android TV catalog");
        c.setConnectTimeout(6000);c.setReadTimeout(timeout);
        try{
            int status=c.getResponseCode();
            if(status==404)return new JSONObject();
            if(status==429)throw new IOException("הקטלוג עמוס כרגע. אפשר לנסות שוב בעוד רגע.");
            if(status!=200)throw new IOException("שירות הקטלוג אינו זמין כרגע.");
            try(InputStream in=c.getInputStream()){return new JSONObject(Provider.read(in,14*1024*1024));}
        }finally{c.disconnect();}
    }
    private synchronized JSONArray index(String kind)throws Exception{
        JSONArray cached=indexes.get(kind);if(cached!=null)return cached;
        AtomicFile file=new AtomicFile(new File(app.getFilesDir(),"discovery-il-"+kind+".json"));
        try(InputStream in=file.openRead()){cached=new JSONArray(Provider.read(in,3*1024*1024));}
        catch(IOException|JSONException missing){
            try(InputStream in=app.getAssets().open("discovery/"+kind+".json")){cached=new JSONArray(Provider.read(in,3*1024*1024));}
        }
        indexes.put(kind,cached);refreshLater(kind,file,cached);return cached;
    }
    private void refreshLater(String kind,AtomicFile file,JSONArray previous){
        long now=System.currentTimeMillis(),week=7L*24*3600000;
        long last=Math.max(file.getBaseFile().lastModified(),1796256000000L);
        android.content.SharedPreferences prefs=app.getSharedPreferences("discovery-refresh",0);
        if(now-last<week || now-prefs.getLong(kind,0)<24L*3600000)return;
        synchronized(updating){if(!updating.add(kind))return;}
        prefs.edit().putLong(kind,now).apply();
        new Thread(()->{
            try(InputStream in=app.getAssets().open("discovery/"+kind+".rq")){
                String query=Provider.read(in,10000);
                JSONArray bindings=fetch("https://query.wikidata.org/sparql?format=json&query="+encode(query),60000)
                        .getJSONObject("results").getJSONArray("bindings");
                List<JSONObject> sorted=new ArrayList<>();for(int i=0;i<bindings.length();i++)sorted.add(bindings.getJSONObject(i));
                Collections.sort(sorted,(a,b)->Integer.compare(rank(b),rank(a)));
                Map<String,String> years=new HashMap<>();
                for(int i=0;i<previous.length();i++){JSONArray r=previous.getJSONArray(i);years.put(r.getString(0),r.optString(3));}
                Set<String> seen=new HashSet<>();JSONArray records=new JSONArray();
                for(JSONObject b:sorted){
                    String id=binding(b,"imdb"),he=binding(b,"he"),en=binding(b,"en");
                    if(!valid(id)||(he.isEmpty()&&en.isEmpty())||!seen.add(id))continue;
                    records.put(new JSONArray().put(id).put(he).put(en).put(years.containsKey(id)?years.get(id):""));
                }
                if(records.length()==0)return;
                FileOutputStream out=null;
                try{out=file.startWrite();out.write(records.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}
                catch(IOException e){if(out!=null)file.failWrite(out);}
            }catch(Exception ignored){/* Retain the last complete local catalogue. */}
            finally{synchronized(updating){updating.remove(kind);}}
        },"Wikidata-"+kind).start();
    }
    private static int rank(JSONObject b){JSONObject links=b.optJSONObject("links");return links==null?0:links.optInt("value");}
    private static String binding(JSONObject b,String name){return value(b.optJSONObject(name),"value");}
    private static boolean valid(String id){return id.matches("tt[0-9]{7,12}");}
    private static String type(String kind){return kind.equals("tv")?"series":"movie";}
    private static JSONObject title(String id,String name,String original,String year,String poster)throws JSONException{
        return new JSONObject().put("id",id).put("imdb_id",id).put("name",name.isEmpty()?original:name)
                .put("original_name",original).put("release_date",year).put("poster_url",poster);
    }
    private JSONObject articles;
    synchronized String article(String id){
        if(articles==null)try(InputStream in=app.getAssets().open("discovery/articles.json")){articles=new JSONObject(Provider.read(in,2000000));}
        catch(Exception unavailable){articles=new JSONObject();}
        return articles.optString(id,"");
    }
    String hebrewIntro(String article)throws Exception{
        android.content.SharedPreferences prefs=app.getSharedPreferences("he-intros-v1",0);
        String cached=prefs.getString(article,"");if(!cached.isEmpty())return cached;
        JSONObject data=fetch("https://he.wikipedia.org/w/api.php?action=query&prop=extracts&exintro=1&explaintext=1&exsentences=3&redirects=1&format=json&formatversion=2&titles="+encode(article),4500);
        JSONArray pages=data.optJSONObject("query")==null?null:data.optJSONObject("query").optJSONArray("pages");
        String text=pages==null?"":value(pages.optJSONObject(0),"extract");
        if(!text.isEmpty()&&!HebrewText.needs(text))prefs.edit().putString(article,text).apply();
        return text;
    }
    private final android.util.LruCache<String,JSONArray> maze=new android.util.LruCache<>(5);
    private JSONObject facets;
    private synchronized JSONArray facet(String id){
        if(facets==null)try(InputStream in=app.getAssets().open("discovery/facets.json")){facets=new JSONObject(Provider.read(in,2000000));}
        catch(Exception unavailable){facets=new JSONObject();}
        return facets.optJSONArray(id);
    }
    private JSONObject local(JSONArray row)throws JSONException{
        String id=row.getString(0);JSONArray extra=facet(id);String date=row.optString(3);
        if(date.isEmpty()&&extra!=null)date=extra.optString(0);
        return title(id,row.optString(1),row.optString(2),date,"https://images.metahub.space/poster/small/"+id+"/img")
                .put("genres",extra==null?new JSONArray():extra.optJSONArray(1));
    }
    private static JSONObject remote(JSONObject obj)throws JSONException{
        String id=first(obj,"imdb_id","id");
        return title(id,value(obj,"name"),value(obj,"name"),first(obj,"releaseInfo","year","released"),value(obj,"poster"))
            .put("genres",obj.optJSONArray("genres"));
    }
    static String genres(JSONObject item){
        JSONArray a=item.optJSONArray("genres");List<String> values=new ArrayList<>();
        if(a!=null)for(int i=0;i<a.length();i++)values.add(a.optString(i));return android.text.TextUtils.join(",",values);
    }
    private static JSONObject page(JSONArray results,int pages)throws JSONException{return new JSONObject().put("results",results).put("total_pages",pages);}
    JSONObject browse(String kind,Scope scope,String term,int number)throws Exception{return browse(kind,scope,term,number,new CatalogFilters());}
    JSONObject browse(String kind,Scope scope,String term,int number,CatalogFilters filter)throws Exception{
        if(scope==Scope.ISRAEL){
            JSONArray all=index(kind);List<JSONObject> matches=new ArrayList<>();String q=term.toLowerCase(Locale.ROOT);
            Set<String> years=new TreeSet<>(Collections.reverseOrder()),labels=new TreeSet<>();
            for(int i=0;i<all.length();i++){
                JSONArray row=all.getJSONArray(i);
                if(!q.isEmpty()&&!(row.optString(1)+" "+row.optString(2)).toLowerCase(Locale.ROOT).contains(q))continue;
                JSONObject item=local(row);String year=year(item),genres=genres(item);
                if(!year.isEmpty())years.add(year);labels.addAll(CatalogFilters.genres(genres));
                if(filter.accepts(year,genres))matches.add(item);
            }
            if(filter.order!=0)Collections.sort(matches,(a,b)->filter.compare(year(a),year(b)));
            JSONArray result=new JSONArray();for(int i=(number-1)*PAGE;i<Math.min(number*PAGE,matches.size());i++)result.put(matches.get(i));
            return page(result,(matches.size()+PAGE-1)/PAGE).put("years",new JSONArray(years)).put("labels",new JSONArray(labels));
        }
        if(!term.isEmpty())return search(kind,scope,term,number,filter);
        boolean chronological=filter.order!=0&&filter.year.isEmpty();
        int newest=Calendar.getInstance().get(Calendar.YEAR),oldest=kind.equals("tv")?1960:1920;
        int offset=chronological?(number-1)/10000:0;
        int within=chronological?(number-1)%10000+1:number;
        int browseYear=filter.order==1?newest-offset:oldest+offset;
        String yearKey=chronological?Integer.toString(browseYear):filter.year;
        String catalog=yearKey.isEmpty()?"top":"year";
        List<String> options=new ArrayList<>();
        if(!yearKey.isEmpty())options.add("genre="+yearKey);
        else if(!filter.genre.isEmpty())options.add("genre="+encode(CatalogFilters.eng(filter.genre)));
        if(within>1)options.add("skip="+((within-1)*PAGE));
        String suffix=options.isEmpty()?"":"/"+android.text.TextUtils.join("&",options);
        JSONArray all=fetch(CINEMA+"catalog/"+type(kind)+"/"+catalog+suffix+".json",14000).optJSONArray("metas");if(all==null)all=new JSONArray();
        JSONArray items=new JSONArray();Set<String> israeliIds=scope==Scope.WORLD?indexIds(index(kind)):Collections.emptySet();
        for(int i=0;i<all.length();i++){
            JSONObject row=all.getJSONObject(i),item=remote(row);String id=value(item,"id");
            if(valid(id)&&!(scope==Scope.WORLD&&knownIsraeli(row,israeliIds))&&filter.accepts(year(item),genres(item)))items.put(item);
        }
        int next=all.length()>=PAGE?number+1:0;
        if(chronological&&next==0&&offset<newest-oldest)next=(offset+1)*10000+1;
        return page(items,number).put("next_page",next).put("browse_year",chronological?yearKey:"");
    }
    static Set<String> indexIds(JSONArray rows)throws JSONException{
        Set<String> ids=new HashSet<>();
        for(int i=0;i<rows.length();i++)ids.add(rows.getJSONArray(i).getString(0));
        return ids;
    }
    static boolean knownIsraeli(JSONObject row,Set<String> ids){
        if(ids.contains(first(row,"imdb_id","id")))return true;
        return Arrays.asList(value(row,"country").toLowerCase(Locale.ROOT).split("\\s*[,|/]\\s*")).contains("israel");
    }
    private JSONObject search(String kind,Scope scope,String term,int number,CatalogFilters filter)throws Exception{
        String key=kind+":"+scope+":"+term;List<JSONObject> found;
        synchronized(this){found=key.equals(lastSearch)?searchItems:null;}
        if(found==null){
            LinkedHashMap<String,JSONObject> matches=new LinkedHashMap<>();
            JSONArray rows=index(kind);String q=term.toLowerCase(Locale.ROOT);
            Set<String> excluded=scope==Scope.WORLD?indexIds(rows):Collections.emptySet();
            if(scope!=Scope.WORLD)for(int i=0;i<rows.length();i++){
                JSONArray row=rows.getJSONArray(i);
                if(row.optString(1).toLowerCase(Locale.ROOT).contains(q)||row.optString(2).toLowerCase(Locale.ROOT).contains(q))matches.put(row.getString(0),local(row));
            }
            if(scope!=Scope.ISRAEL && term.matches("(?s).*[א-ת].*"))try{hebrewSearch(kind,term,matches,scope);}catch(InterruptedIOException e){if(Thread.currentThread().isInterrupted())throw e;}catch(Exception ignored){}
            if(scope!=Scope.ISRAEL)try{
                JSONArray other=fetch(CINEMA+"catalog/"+type(kind)+"/top/search="+encode(term)+".json",11000).getJSONArray("metas");
                for(int i=0;i<other.length();i++){
                    JSONObject row=other.getJSONObject(i);
                    if(scope==Scope.WORLD && knownIsraeli(row,excluded))continue;
                    JSONObject item=remote(row);String id=value(item,"id");
                    if(valid(id)&&!matches.containsKey(id))matches.put(id,item);
                }
            }catch(Exception e){if(matches.isEmpty()||Thread.currentThread().isInterrupted())throw e;}
            for(String id:excluded)matches.remove(id);
            found=new ArrayList<>(matches.values());
            synchronized(this){lastSearch=key;searchItems=found;}
        }
        List<JSONObject> matching=new ArrayList<>();for(JSONObject item:found)if(filter.accepts(year(item),genres(item)))matching.add(item);
        if(filter.order!=0)Collections.sort(matching,(a,b)->filter.compare(year(a),year(b)));
        JSONArray result=new JSONArray();for(int i=(number-1)*PAGE;i<Math.min(number*PAGE,matching.size());i++)result.put(matching.get(i));
        return page(result,(matching.size()+PAGE-1)/PAGE);
    }
    private void hebrewSearch(String kind,String term,Map<String,JSONObject> matches,Scope scope)throws Exception{
        JSONArray hits=fetch(WIKI+"action=wbsearchentities&language=he&limit=6&search="+encode(term),6500).getJSONArray("search");
        List<String> ids=new ArrayList<>();
        for(int i=0;i<hits.length();i++){String id=hits.getJSONObject(i).optString("id");if(id.matches("Q[0-9]+"))ids.add(id);}
        if(ids.isEmpty())return;
        JSONObject entities=fetch(WIKI+"action=wbgetentities&props=claims%7Clabels&languages=he%7Cen&ids="+encode(android.text.TextUtils.join("|",ids)),8500).getJSONObject("entities");
        for(String qid:ids){
            JSONObject entity=entities.optJSONObject(qid);if(entity==null)continue;
            JSONObject claims=entity.optJSONObject("claims");if(claims==null)continue;
            if(scope==Scope.WORLD && claims.has("P495")){
                boolean il=false;
                JSONArray countries=claims.getJSONArray("P495");
                for(int i=0;i<countries.length();i++){
                    JSONObject val=countries.getJSONObject(i).getJSONObject("mainsnak").optJSONObject("datavalue");
                    if(val!=null && "Q801".equals(value(val.optJSONObject("value"),"id")))il=true;
                }
                if(il)continue;
            }
            JSONArray classes=claims.optJSONArray("P31"),imdb=claims.optJSONArray("P345");
            if(classes==null||imdb==null)continue;
            boolean usable=false;
            for(int i=0;i<classes.length();i++){
                JSONObject dv=classes.getJSONObject(i).getJSONObject("mainsnak").optJSONObject("datavalue");
                String c=dv==null?"":value(dv.optJSONObject("value"),"id");
                if(kind.equals("tv")?Arrays.asList("Q5398426","Q1259759","Q581714").contains(c):Arrays.asList("Q11424","Q506240","Q24869","Q93204").contains(c))usable=true;
            }
            if(!usable)continue;
            JSONObject labels=entity.getJSONObject("labels");
            for(int i=0;i<imdb.length();i++){
                String id=value(imdb.getJSONObject(i).getJSONObject("mainsnak").optJSONObject("datavalue"),"value");
                if(valid(id)&&!matches.containsKey(id))matches.put(id,local(new JSONArray().put(id).put(binding(labels,"he")).put(binding(labels,"en")).put("")));
            }
        }
    }
    private JSONObject record(String kind,String id)throws Exception{
        JSONArray all=index(kind);
        for(int i=0;i<all.length();i++)if(id.equals(all.getJSONArray(i).optString(0)))return local(all.getJSONArray(i));
        return null;
    }
    private JSONObject meta(String kind,String id)throws Exception{
        if(!valid(id))throw new IOException("מזהה הכותר אינו תקין.");
        String key=kind+":"+id;
        synchronized(metadata){if(metadata.containsKey(key))return metadata.get(key);}
        JSONObject obj=fetch(CINEMA+"meta/"+type(kind)+"/"+id+".json",14000).optJSONObject("meta");
        if(obj==null||!id.equals(first(obj,"imdb_id","id"))||!type(kind).equals(value(obj,"type")))return null;
        synchronized(metadata){metadata.put(key,obj);}return obj;
    }
    JSONObject byImdb(String id)throws Exception{
        JSONObject out=new JSONObject();
        for(String kind:new String[]{"tv","movie"}){
            JSONObject row=record(kind,id);if(row!=null)return out.put(kind+"_results",new JSONArray().put(row));
        }
        // A provider can return an unrelated title when queried with the wrong media type.
        // Resolve the external identifier against Wikidata before probing either metadata endpoint.
        if(!valid(id))return out;
        String query="SELECT DISTINCT ?type ?he ?en WHERE { VALUES (?root ?type) { (wd:Q11424 \"movie\") (wd:Q5398426 \"tv\") } "
                +"?work wdt:P345 \""+id+"\"; wdt:P31/wdt:P279* ?root . "
                +"OPTIONAL { ?work rdfs:label ?he FILTER(LANG(?he)=\"he\") } OPTIONAL { ?work rdfs:label ?en FILTER(LANG(?en)=\"en\") } } LIMIT 2";
        try{
            JSONArray bindings=fetch("https://query.wikidata.org/sparql?format=json&query="+encode(query),7000)
                    .getJSONObject("results").getJSONArray("bindings");
            for(int i=0;i<bindings.length();i++){
                JSONObject b=bindings.getJSONObject(i);
                String kind=binding(b,"type"),he=binding(b,"he"),en=binding(b,"en");
                if((kind.equals("tv")||kind.equals("movie"))&&!(he.isEmpty()&&en.isEmpty()))
                    return out.put(kind+"_results",new JSONArray().put(title(id,he,en,"","")));
            }
        }catch(Exception e){if(Thread.currentThread().isInterrupted())throw e;}
        for(String kind:new String[]{"tv","movie"}){
            JSONObject obj=meta(kind,id);if(obj!=null)return out.put(kind+"_results",new JSONArray().put(remote(obj)));
        }
        return out;
    }
    static SortedMap<Integer,SortedMap<Integer,JSONObject>> episodes(JSONObject m)throws JSONException{
        SortedMap<Integer,SortedMap<Integer,JSONObject>> map=new TreeMap<>();
        JSONArray videos=m==null?null:m.optJSONArray("videos");
        if(videos!=null)for(int i=0;i<videos.length();i++){
            JSONObject v=videos.optJSONObject(i);if(v==null)continue;
            int s=v.optInt("season",-1),n=v.optInt("episode",v.optInt("number",-1));if(s<0||n<=0)continue;
            if(!map.containsKey(s))map.put(s,new TreeMap<>());
            map.get(s).put(n,new JSONObject().put("episode_number",n).put("name",first(v,"name","title")).put("overview",first(v,"overview_he","overview","description")).put("still_path",first(v,"thumbnail","still_path")).put("air_date",first(v,"released","firstAired")));
        }
        return map;
    }
    JSONObject detail(String kind,String id)throws Exception{
        JSONObject row=record(kind,id),m;
        try{m=meta(kind,id);}catch(Exception failed){if(row==null||Thread.currentThread().isInterrupted())throw failed;m=null;}
        if(row==null&&m==null)throw new IOException("פרטי הכותר אינם זמינים כרגע.");
        JSONObject item=row==null?remote(m):row;
        if(m!=null){
            item.put("overview",first(m,"description_he","description"));
            if(!value(m,"poster").isEmpty())item.put("poster_url",value(m,"poster"));
            if(value(item,"original_name").isEmpty())item.put("original_name",value(m,"name"));
            if(value(item,"release_date").isEmpty())item.put("release_date",first(m,"year","released"));
        }
        JSONArray seasons=new JSONArray();
        for(Map.Entry<Integer,SortedMap<Integer,JSONObject>> season:episodes(m).entrySet())
            seasons.put(new JSONObject().put("season_number",season.getKey()).put("episode_count",season.getValue().size()));
        return item.put("seasons",seasons);
    }
    JSONObject season(String id,int season)throws Exception{
        Map<Integer,JSONObject> data=episodes(meta("tv",id)).get(season);
        if(data!=null)try{
            JSONArray extra=maze.get(id);
            if(extra==null){
                JSONObject show=fetch("https://api.tvmaze.com/lookup/shows?imdb="+id,3500);
                if(show.optInt("id")>0){extra=SeriesSchedule.array("shows/"+show.getInt("id")+"/episodes");maze.put(id,extra);}
            }
            if(extra!=null)for(int j=0;j<extra.length();j++){
                JSONObject e=extra.getJSONObject(j);if(e.optInt("season")!=season)continue;
                JSONObject ep=data.get(e.optInt("number"));if(ep==null)continue;
                String photo=first(e.optJSONObject("image"),"medium","original");
                if(!photo.isEmpty())ep.put("still_path",photo);
                if(value(ep,"overview").isEmpty())ep.put("overview",android.text.Html.fromHtml(value(e,"summary")).toString());
                String label=value(e,"name");if(!label.isEmpty()&&!HebrewText.needs(label))ep.put("name_he",label);
            }
        }catch(Exception unavailable){if(Thread.currentThread().isInterrupted())throw unavailable;}
        return new JSONObject().put("episodes",data==null?new JSONArray():new JSONArray(data.values()));
    }
}
