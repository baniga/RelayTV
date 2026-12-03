package tv.relay.transit;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.system.Os;
import java.io.*;
import java.net.*;
import java.text.*;
import java.util.*;
import org.json.*;

final class TransitData {
    static final class Place {
        final String name,detail,id; final double lat,lon; double meters;
        Place(String n,String d,double y,double x,String i){name=n;detail=d;lat=y;lon=x;id=i;}
        JSONObject json() throws JSONException {return new JSONObject().put("n",name).put("d",detail).put("y",lat).put("x",lon).put("i",id);}
        static Place from(JSONObject j) throws JSONException{return new Place(j.getString("n"),j.getString("d"),j.getDouble("y"),j.getDouble("x"),j.isNull("i")?null:j.optString("i"));}
    }
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("transit-v1",0);}
    static Place chosen(Context c){try{return Place.from(new JSONObject(prefs(c).getString("place","")));}catch(Exception e){return null;}}
    static String key(String s){
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT).replace("ß","ss"),Normalizer.Form.NFKD).replaceAll("[^a-z0-9]","");
    }
    private static SQLiteDatabase index;
    static synchronized SQLiteDatabase db(Context context) throws Exception {
        if(index!=null)return index;
        File dst=new File(context.getFilesDir(),"vienna-places-v1.db");
        if(!dst.isFile()){
            File temp=File.createTempFile("station-",".tmp",context.getFilesDir());
            try {
                try(InputStream in=context.getAssets().open("transit/places.db");OutputStream out=new FileOutputStream(temp)){
                    byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }
                Os.rename(temp.getPath(),dst.getPath());
            }finally{temp.delete();}
        }
        index=SQLiteDatabase.openDatabase(dst.getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        return index;
    }
    private static List<Place> query(Context c,String where,String[] args)throws Exception{
        List<Place> rows=new ArrayList<>();
        try(Cursor cur=db(c).rawQuery("select name,detail,lat,lon,stop from places where "+where,args)){
            while(cur.moveToNext())rows.add(new Place(cur.getString(0),cur.getString(1),cur.getDouble(2),cur.getDouble(3),cur.getString(4)));
        }
        return rows;
    }
    static List<Place> search(Context c,String input)throws Exception{
        String k=key(input.trim());if(k.isEmpty())return Collections.emptyList();
        return query(c,"k like ? order by case when k=? then 0 when stop is not null then 1 else 2 end, length(k),name limit 9",new String[]{k+"%",k});
    }
    static List<Place> near(Context c,Place p)throws Exception{
        List<Place> out=new ArrayList<>();
        for(Place s:query(c,"stop is not null and lat between ? and ? and lon between ? and ?",new String[]{
                ""+(p.lat-.012),""+(p.lat+.012),""+(p.lon-.019),""+(p.lon+.019)})){
            s.meters=Math.hypot((s.lat-p.lat)*111195,(s.lon-p.lon)*111195*Math.cos(Math.toRadians(p.lat)));
            if(s.meters<=1200)out.add(s);
        }
        Collections.sort(out,(a,b)->Double.compare(a.meters,b.meters));
        if(out.size()>3)return new ArrayList<>(out.subList(0,3));return out;
    }
    static final class Trip {
        final String line,dest;final int badge;final long when;final boolean live;
        Trip(String l,String d,long t,boolean r){this(l,d,t,r,0);}
        Trip(String l,String d,long t,boolean r,int color){line=l;dest=d;when=t;live=r;badge=color;}
    }
    static int viennaColor(String line,String type){
        switch(line){case "U1":return 0xffe63032;case "U2":return 0xffa762ac;case "U3":return 0xffed831b;case "U4":return 0xff19965b;case "U6":return 0xff996749;default:
            if(type.contains("Tram"))return 0xffcb424a;
            if(type.contains("Bus"))return 0xff386fb4;
            return 0;
        }
    }
    static final class Board {
        final Place stop; final List<Trip> trips=new ArrayList<>();
        Board(Place p){stop=p;}
    }
    static List<Board> fetch(List<Place> stops)throws Exception{
        LinkedHashMap<String,Board> boards=new LinkedHashMap<>();StringBuilder url=new StringBuilder("https://www.wienerlinien.at/ogd_realtime/monitor?");
        for(Place s:stops){if(boards.containsKey(s.id))continue;boards.put(s.id,new Board(s));url.append("diva=").append(s.id).append('&');}
        if(boards.isEmpty())return Collections.emptyList();
        HttpURLConnection conn=(HttpURLConnection)new URL(url.toString()).openConnection();
        conn.setConnectTimeout(6000);conn.setReadTimeout(8000);conn.setRequestProperty("User-Agent","RelayTV-TransitLab/1.11");conn.setUseCaches(false);
        try(InputStream in=conn.getInputStream();ByteArrayOutputStream o=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){if(o.size()>5*1024*1024)throw new IOException();o.write(buf,0,n);}
            parse(new JSONObject(o.toString("UTF-8")),boards,System.currentTimeMillis());
        }finally{conn.disconnect();}
        List<Board> result=new ArrayList<>();for(Board b:boards.values())if(!b.trips.isEmpty())result.add(b);
        return result;
    }
    static void parse(JSONObject root,Map<String,Board> boards,long now)throws Exception{
        JSONArray ms=root.getJSONObject("data").getJSONArray("monitors");
        SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ",Locale.ROOT);
        for(int i=0;i<ms.length();i++){
            JSONObject m=ms.getJSONObject(i),p=m.getJSONObject("locationStop").getJSONObject("properties");
            Board b=boards.get(p.optString("name"));if(b==null)continue;
            JSONArray ls=m.optJSONArray("lines");if(ls==null)continue;
            for(int j=0;j<ls.length();j++){
                JSONObject l=ls.getJSONObject(j);JSONObject ds=l.optJSONObject("departures");
                JSONArray deps=ds==null?null:ds.optJSONArray("departure");if(deps==null)continue;
                for(int d=0;d<deps.length();d++){
                    JSONObject dep=deps.getJSONObject(d),dt=dep.optJSONObject("departureTime"),v=dep.optJSONObject("vehicle");
                    if(dt==null)continue;
                    String real=dt.optString("timeReal",""),time=real.isEmpty()?dt.optString("timePlanned",""):real;
                    long at;try{at=fmt.parse(time).getTime();}catch(ParseException ignored){continue;}
                    if(at<now-15000)continue;
                    String line=v==null?l.optString("name"):v.optString("name",l.optString("name"));
                    String dest=v==null?l.optString("towards"):v.optString("towards",l.optString("towards"));
                    b.trips.add(new Trip(line,dest,at,!real.isEmpty(),viennaColor(line,l.optString("type"))));
                }
            }
        }
        for(Board b:boards.values()){
            Collections.sort(b.trips,(x,y)->Long.compare(x.when,y.when));
            HashSet<String> seen=new HashSet<>();Iterator<Trip> it=b.trips.iterator();
            while(it.hasNext()){Trip t=it.next();if(!seen.add(t.line+"\n"+t.dest))it.remove();}
        }
    }
}
