package tv.relay.player;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.util.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;

/** A local snapshot of the Israeli TVmaze schedule. Broadcast dates and series premieres are distinct. */
final class SeriesSchedule {
    static final class Show {
        final JSONObject data;
        String date=""; int season,episode;
        Show(JSONObject data){this.data=data;}
        String get(String key){return data.optString(key,"");}
        String name(){return get("he").isEmpty()?get("name"):get("he");}
        int id(){return data.optInt("id");}
    }
    static final class Listings {
        final List<Show> week=new ArrayList<>(), premieres=new ArrayList<>();
    }
    static String day(int offset){
        Calendar cal=Calendar.getInstance(TimeZone.getTimeZone("Asia/Jerusalem"));cal.add(Calendar.DATE,offset);
        SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);fmt.setTimeZone(cal.getTimeZone());return fmt.format(cal.getTime());
    }
    static String display(String iso){return iso.length()==10?iso.substring(8)+"."+iso.substring(5,7)+"."+iso.substring(0,4):iso;}
    static Listings select(JSONObject data,String today,String start,String end)throws JSONException{
        Listings out=new Listings();Map<Integer,Show> shows=new LinkedHashMap<>();
        JSONArray entries=data.getJSONArray("shows");
        for(int i=0;i<entries.length();i++){Show s=new Show(entries.getJSONObject(i));shows.put(s.id(),s);}
        JSONArray eps=data.getJSONArray("episodes");
        for(int i=0;i<eps.length();i++){
            JSONArray row=eps.getJSONArray(i);Show s=shows.get(row.getInt(0));String date=row.getString(1);
            if(s==null||date.compareTo(start)<0||date.compareTo(end)>0)continue;
            // Keep today's episode, then the next scheduled episode, then the latest past one.
            if(!s.date.isEmpty() && compareAir(s.date,date,today)<=0)continue;
            s.date=date;s.season=row.optInt(2);s.episode=row.optInt(3);
        }
        for(Show s:shows.values()){
            if(!s.date.isEmpty())out.week.add(s);
            String d=s.get("premiere");if(d.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")&&d.compareTo(today)<=0)out.premieres.add(s);
        }
        Collections.sort(out.week,(a,b)->{int c=compareAir(a.date,b.date,today);return c!=0?c:b.get("premiere").compareTo(a.get("premiere"));});
        Collections.sort(out.premieres,(a,b)->{int n=b.get("premiere").compareTo(a.get("premiere"));return n!=0?n:a.name().compareTo(b.name());});
        return out;
    }
    private static int compareAir(String a,String b,String today){
        boolean pastA=a.compareTo(today)<0,pastB=b.compareTo(today)<0;
        if(pastA!=pastB)return pastA?1:-1;return pastA?b.compareTo(a):a.compareTo(b);
    }
    private final Context app;
    private final AtomicFile file;
    SeriesSchedule(Context app){this.app=app.getApplicationContext();file=new AtomicFile(new File(app.getFilesDir(),"home-schedule.json"));}
    JSONObject read()throws Exception{
        try(InputStream in=file.openRead()){return new JSONObject(Provider.read(in,4*1024*1024));}
        catch(IOException|JSONException missing){try(InputStream in=app.getAssets().open("home/schedule.json")){return new JSONObject(Provider.read(in,4*1024*1024));}}
    }
    static JSONArray array(String path)throws Exception{
        HttpURLConnection conn=(HttpURLConnection)new URL("https://api.tvmaze.com/"+path).openConnection();
        conn.setConnectTimeout(3500);conn.setReadTimeout(5500);conn.setRequestProperty("User-Agent","RelayTV/1.8");
        try(InputStream in=conn.getInputStream()){return new JSONArray(Provider.read(in,2*1024*1024));}finally{conn.disconnect();}
    }
    static JSONObject compact(JSONObject s)throws JSONException{
        JSONObject network=s.optJSONObject("network");if(network==null)network=s.optJSONObject("webChannel");
        if(network==null||network.optJSONObject("country")==null||!"IL".equals(network.getJSONObject("country").optString("code")))return null;
        JSONObject img=s.optJSONObject("image"),external=s.optJSONObject("externals");
        return new JSONObject().put("id",s.getInt("id")).put("name",s.getString("name")).put("network",network.optString("name"))
                .put("poster",img==null?"":img.optString("original")).put("imdb",external==null||external.isNull("imdb")?"":external.optString("imdb"))
                .put("premiere",s.isNull("premiered")?"":s.optString("premiered"));
    }
    JSONObject refresh(JSONObject src)throws Exception{
        if(System.currentTimeMillis()-file.getBaseFile().lastModified()<4*3600000L)return src;
        Map<Integer,JSONObject> shows=new LinkedHashMap<>();
        JSONArray old=src.getJSONArray("shows");for(int i=0;i<old.length();i++){JSONObject s=old.getJSONObject(i);shows.put(s.getInt("id"),s);}
        Map<String,JSONArray> dates=new TreeMap<>();JSONArray episodes=src.getJSONArray("episodes");String cutoff=day(-100);
        for(int i=0;i<episodes.length();i++){JSONArray ep=episodes.getJSONArray(i);String d=ep.getString(1);if(d.compareTo(cutoff)<0)continue;
            if(!dates.containsKey(d))dates.put(d,new JSONArray());dates.get(d).put(ep);}
        boolean changed=false;
        for(int offset:new int[]{0,1,-1,2,-2,3,-3,-5,-6,-4,-12,-19,-26,-33,-40}){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            String date=day(offset);if(offset < -6 && dates.containsKey(date))continue;
            JSONArray rows;try{rows=array("schedule?country=IL&date="+date);}catch(IOException e){if(!changed)return src;break;}
            JSONArray fresh=new JSONArray();
            for(int i=0;i<rows.length();i++){
                JSONObject ep=rows.getJSONObject(i),s=ep.optJSONObject("show");if(s==null||!date.equals(ep.optString("airdate")))continue;
                JSONObject item=compact(s);if(item==null)continue;int id=item.getInt("id");
                JSONObject previous=shows.get(id);String he=previous==null?"":previous.optString("he");
                if(he.isEmpty()&&(previous==null||!previous.optBoolean("aliasChecked")))try{
                    JSONArray names=array("shows/"+id+"/akas");
                    for(int j=0;j<names.length();j++){String name=names.getJSONObject(j).optString("name");if(name.matches(".*[א-ת].*")){he=name;break;}}
                    item.put("aliasChecked",true);
                }catch(IOException ignored){}
                if(previous!=null&&previous.optBoolean("aliasChecked"))item.put("aliasChecked",true);
                item.put("he",he);shows.put(id,item);
                fresh.put(new JSONArray().put(id).put(date).put(ep.optInt("season")).put(ep.optInt("number")));
            }
            dates.put(date,fresh);changed=true;
        }
        if(!changed)return src;
        JSONArray joined=new JSONArray();for(JSONArray list:dates.values())for(int i=0;i<list.length();i++)joined.put(list.get(i));
        JSONObject data=new JSONObject().put("shows",new JSONArray(shows.values())).put("episodes",joined);
        FileOutputStream out=null;try{out=file.startWrite();out.write(data.toString().getBytes("UTF-8"));file.finishWrite(out);}
        catch(IOException failure){if(out!=null)file.failWrite(out);}
        return data;
    }
}
