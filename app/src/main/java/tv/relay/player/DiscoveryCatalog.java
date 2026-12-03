package tv.relay.player;

import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

final class DiscoveryCatalog {
    private final String credential;
    DiscoveryCatalog(String credential) { this.credential = credential.trim(); }

    JSONObject get(String path, String... params) throws Exception {
        StringBuilder query = new StringBuilder("?language=he-IL");
        boolean v3 = credential.matches("(?i)[a-f0-9]{32}");
        if (v3) query.append("&api_key=").append(credential);
        for (int i = 0; i < params.length; i += 2)
            query.append('&').append(params[i]).append('=').append(URLEncoder.encode(params[i+1], "UTF-8"));
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.themoviedb.org/3/" + path + query).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setRequestProperty("Accept", "application/json");
        if (!v3) c.setRequestProperty("Authorization", "Bearer " + credential);
        try {
            int status = c.getResponseCode();
            if (status == 401 || status == 403) throw new IOException("מפתח TMDB נדחה. אפשר לעדכן אותו בהגדרות הגילוי.");
            if (status == 429) throw new IOException("TMDB ביקש להמתין. נסה שוב בעוד רגע.");
            if (status != 200) throw new IOException("לא ניתן לטעון את הקטלוג כרגע.");
            try (InputStream in = c.getInputStream()) { return new JSONObject(Provider.read(in, 6 * 1024 * 1024)); }
        } finally { c.disconnect(); }
    }

    enum Scope { ALL, ISRAEL, WORLD }

    static boolean israeli(JSONObject item){
        JSONArray countries=item.optJSONArray("origin_country");
        if(countries!=null)for(int i=0;i<countries.length();i++)if("IL".equals(countries.optString(i)))return true;
        JSONArray production=item.optJSONArray("production_countries");
        if(production!=null)for(int i=0;i<production.length();i++)
            if("IL".equals(value(production.optJSONObject(i),"iso_3166_1")))return true;
        return false;
    }
    private JSONObject scopedPage(String kind,Scope scope,JSONObject response)throws Exception{
        JSONArray all=response.getJSONArray("results");
        ExecutorService workers=Executors.newFixedThreadPool(4);
        try{
            List<Future<Boolean>> keep=new ArrayList<>();
            for(int i=0;i<all.length();i++){
                JSONObject row=all.getJSONObject(i);
                keep.add(workers.submit(()->{
                    JSONObject info=row.has("origin_country")?row:get(kind+"/"+row.getInt("id"));
                    return israeli(info)==(scope==Scope.ISRAEL);
                }));
            }
            JSONArray result=new JSONArray();
            for(int i=0;i<all.length();i++)if(keep.get(i).get())result.put(all.get(i));
            return response.put("results",result);
        }finally{workers.shutdownNow();}
    }

    JSONObject browse(String kind,Scope scope,String term,int page)throws Exception{
        return browse(kind,scope,term,page,new CatalogFilters());
    }
    JSONObject browse(String kind,Scope scope,String term,int page,CatalogFilters filter)throws Exception{
        String p=Integer.toString(page);
        if(!term.isEmpty()){
            JSONObject result=get("search/"+kind,"query",term,"page",p,"include_adult","false");
            return scope==Scope.ALL?result:scopedPage(kind,scope,result);
        }
        String date=kind.equals("tv")?"first_air_date":"primary_release_date";
        List<String> params=new ArrayList<>(Arrays.asList("sort_by",filter.order==0?"popularity.desc":date+(filter.order==1?".desc":".asc"),"page",p,"include_adult","false"));
        if(scope==Scope.ISRAEL)Collections.addAll(params,"with_origin_country","IL");
        if(!filter.year.isEmpty())Collections.addAll(params,date+".gte",filter.year+"-01-01",date+".lte",filter.year+"-12-31");
        if(!filter.genre.isEmpty())Collections.addAll(params,"with_genres",CatalogFilters.tmdb(filter.genre,kind));
        JSONObject result=get("discover/"+kind,params.toArray(new String[0]));
        return scope==Scope.WORLD?scopedPage(kind,scope,result):result;
    }

    static String imdbInput(String text) {
        java.util.regex.Matcher m=java.util.regex.Pattern.compile(
                "(?i)^(?:https?://(?:www\\.|m\\.)?imdb\\.com/title/)?(tt[0-9]{7,12})/?(?:[?#].*)?$").matcher(text.trim());
        return m.matches()?m.group(1).toLowerCase(Locale.ROOT):"";
    }
    JSONObject byImdb(String id) throws Exception {
        return get("find/"+id,"external_source","imdb_id");
    }
    static String value(JSONObject obj, String key) {
        return obj == null || obj.isNull(key) ? "" : obj.optString(key, "").trim();
    }
    static String first(JSONObject obj, String... keys) {
        for (String k : keys) { String s=value(obj,k); if (!s.isEmpty()) return s; }
        return "";
    }
    static String year(JSONObject obj) {
        String date=first(obj,"release_date","first_air_date","air_date");
        return date.length()>=4 ? date.substring(0,4) : "";
    }
    static String imdb(JSONObject obj) {
        String id=value(obj.optJSONObject("external_ids"),"imdb_id");
        if (id.isEmpty()) id=value(obj,"imdb_id");
        return id.matches("tt[0-9]{7,12}") ? id : "";
    }
    static boolean episodeMatches(String label, int season, int episode) {
        if (season < 0) return true;
        String s="0*"+season, e="0*"+episode;
        String pair="(?:s"+s+"[ ._-]*e"+e+"|(?<![0-9])"+s+"x"+e+"|(?:עונה|season)\\s*"+s+"[\\s._,–:-]*(?:פרק|episode)\\s*"+e+")";
        return java.util.regex.Pattern.compile(pair+"(?![0-9])",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(label).find();
    }
}
