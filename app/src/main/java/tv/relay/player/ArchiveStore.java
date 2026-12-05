package tv.relay.player;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;
import java.util.*;
import org.json.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

/** A disposable device-side EPG cache, partitioned by playlist and the complete set of guide donors. */
final class ArchiveStore implements Closeable {
    final SQLiteDatabase db;
    private final String source;
    ArchiveStore(Provider p){
        Item key=new Item();key.url=p.source.base+"\n"+p.source.user+"\n"+p.source.url+"\n"+p.source.local+"\n"+p.source.guide;
        source=Channels.anchor(key);
        db=SQLiteDatabase.openOrCreateDatabase(new File(p.files,"archive-cache-v1.db"),null);
        db.execSQL("CREATE TABLE IF NOT EXISTS guides (source TEXT, feeds TEXT, updated INTEGER, data TEXT, PRIMARY KEY(source,feeds))");
        db.delete("guides","updated < ?",new String[]{Long.toString(System.currentTimeMillis()/1000-86400)});
    }
    private String key(Channel c){
        Item k=new Item();StringBuilder s=new StringBuilder(c.identity.shift);for(Item f:c.feeds)s.append('\n').append(Channels.anchor(f)).append('|').append(f.tvg).append('|').append(f.days);
        k.url=s.toString();return Channels.anchor(k);
    }
    List<Program> get(Channel c,long now){
        try(Cursor row=db.rawQuery("SELECT updated,data FROM guides WHERE source=? AND feeds=?",new String[]{source,key(c)})){
            if(!row.moveToFirst())return null;long age=now-row.getLong(0);if(age<0||age>900)return null;
            JSONObject json=new JSONObject(row.getString(1));JSONArray a=json.getJSONArray("shows");
            if(a.length()==0&&age>120)return null;
            List<Program> shows=new ArrayList<>();for(int i=0;i<a.length();i++){
                JSONArray v=a.getJSONArray(i);Program p=new Program(v.getString(0),v.getLong(1),v.getLong(2),v.isNull(3)?null:v.getString(3));
                p.donor=v.getString(4);p.summary=v.optString(5);p.episode=v.optString(6);p.art=v.optString(7);
                JSONArray labels=v.optJSONArray(8);
                if(labels!=null){p.categories=new ArrayList<>();for(int j=0;j<labels.length();j++)ReplayGenres.add(p.categories,labels.optString(j));}
                if(ReplayLibrary.playable(c,p,now))shows.add(p);
            }
            JSONObject clocks=json.optJSONObject("clocks");if(clocks!=null)for(Item f:c.feeds){
                JSONArray clock=clocks.optJSONArray(Channels.anchor(f));if(clock!=null)synchronized(f){
                    if(f.archiveOffsets==null)f.archiveOffsets=new TreeMap<>();
                    for(int i=0;i+1<clock.length();i+=2)f.archiveOffsets.put(clock.getLong(i),clock.getLong(i+1));
                }
            }
            return shows;
        }catch(Exception invalid){return null;}
    }
    void put(Channel c,List<Program> shows,long now){
        try{
            JSONArray a=new JSONArray();for(Program p:shows)a.put(new JSONArray().put(p.title).put(p.start).put(p.end).put(p.stamp).put(p.donor).put(p.summary).put(p.episode).put(p.art).put(new JSONArray(p.categories)));
            JSONObject clocks=new JSONObject();for(Item f:c.feeds)synchronized(f){if(f.archiveOffsets!=null){
                JSONArray v=new JSONArray();Long previous=null;for(Map.Entry<Long,Long> sample:f.archiveOffsets.entrySet()){
                    if(!sample.getValue().equals(previous)){v.put(sample.getKey()).put(sample.getValue());previous=sample.getValue();}
                }clocks.put(Channels.anchor(f),v);
            }}
            String data=new JSONObject().put("shows",a).put("clocks",clocks).toString();
            if(data.length()>320000)return;
            ContentValues values=new ContentValues();values.put("source",source);values.put("feeds",key(c));values.put("updated",now);values.put("data",data);
            db.insertWithOnConflict("guides",null,values,SQLiteDatabase.CONFLICT_REPLACE);
        }catch(Exception ignored){/* Browsing remains available when the cache is full. */}
    }
    public void close(){db.close();}
}
