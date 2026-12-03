package tv.relay.player;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.*;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import org.json.JSONArray;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

public final class PriorityGuide {
    static final long WEEK=7*86400L,REFRESH=4*3600000L;
    static Context app;
    private static Provider active;
    private static Future<?> job;
    private static String task="";
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    static final ExecutorService settingsWorker=Executors.newSingleThreadExecutor();
    static final Handler ui=new Handler(Looper.getMainLooper());
    private static final Map<File,SQLiteDatabase> opened=new HashMap<>();
    public static void init(Context c){app=c.getApplicationContext();}
    static Provider provider(Activity a){
        try{java.lang.reflect.Field f=a.getClass().getDeclaredField("provider");f.setAccessible(true);return (Provider)f.get(a);}
        catch(Exception e){return null;}
    }
    static SharedPreferences prefs(Provider p){return app.getSharedPreferences("guide-rank-"+p.store.dir.getName(),0);}
    static List<String> rules(Provider p){
        ArrayList<String> rules=new ArrayList<>();try{JSONArray a=new JSONArray(prefs(p).getString("rules","[]"));
            for(int i=0;i<a.length();i++)rules.add(a.getString(i));}catch(Exception ignored){}return rules;
    }
    static boolean matches(Channel ch,String rule){
        if(rule.startsWith("m:"))return rule.substring(2).equals(ChannelIndex.marketKey(ch));
        for(Item i:ch.feeds)if(rule.equals("g:"+i.group))return true;
        return false;
    }
    static boolean priority(Provider p,Channel ch){for(String r:rules(p))if(matches(ch,r))return true;return false;}
    static String key(Channel c){return EpgClock.prefKey(c)+"/"+EpgClock.zone(c).getID()+"/"+c.identity.shift;}
    static synchronized SQLiteDatabase db(Provider p){
        File f=new File(p.store.dir,"priority-guide.sqlite");SQLiteDatabase d=opened.get(f);
        if(d!=null&&f.isFile())return d;
        p.store.dir.mkdirs();d=SQLiteDatabase.openOrCreateDatabase(f,null);d.enableWriteAheadLogging();
        d.execSQL("CREATE TABLE IF NOT EXISTS shows (k TEXT,start INTEGER,end INTEGER,title TEXT,episode TEXT,summary TEXT,art TEXT,stamp TEXT,donor TEXT,native INTEGER,PRIMARY KEY(k,start,native))");
        opened.put(f,d);return d;
    }
    static List<Program> read(Provider p,Channel ch){
        long now=System.currentTimeMillis()/1000;TreeMap<Long,Program> hours=new TreeMap<>();
        try(Cursor c=db(p).rawQuery("SELECT title,start,end,episode,summary,art,stamp,donor FROM shows WHERE k=? AND end>? AND start<? ORDER BY native DESC,start",new String[]{key(ch),""+(now-WEEK),""+(now+WEEK)})){
            while(c.moveToNext()){
                Program row=new Program(c.getString(0),c.getLong(1),c.getLong(2),c.getString(6));row.episode=c.getString(3);row.summary=c.getString(4);row.art=c.getString(5);row.donor=c.getString(7);
                Provider.addProgram(hours,row);
            }
        }
        List<Program> out=new ArrayList<>(hours.values());EpgClock.tag(out,ch);return out;
    }
    static void write(SQLiteDatabase d,String key,Program r,int nativeSource){
        long now=System.currentTimeMillis()/1000;if(r.end<=now-WEEK||r.start>=now+WEEK||r.end<=r.start||r.title.trim().isEmpty())return;
        d.execSQL("INSERT OR REPLACE INTO shows VALUES(?,?,?,?,?,?,?,?,?,?)",new Object[]{key,r.start,r.end,r.title,r.episode,r.summary,r.art,r.stamp,r.donor,nativeSource});
    }
    static void nativeRows(Provider p,Channel ch,Provider.GuideUpdate partial) throws Exception {
        TreeMap<Long,Program> rows=p.nativeGuide(ch,System.currentTimeMillis()/1000-WEEK,partial);
        if(rows.isEmpty()||!priority(p,ch))return;
        SQLiteDatabase d=db(p);String k=key(ch);d.beginTransactionNonExclusive();
        try{for(Program r:rows.values())write(d,k,r,1);d.setTransactionSuccessful();}finally{d.endTransaction();}
    }
    // null delegates an explicit request for an unselected channel to its usual provider.
    static List<Program> load(Provider p,Channel ch,Provider.GuideUpdate partial){
        if(app==null||!priority(p,ch))return null;
        EpgClock.remember(ch,p);
        try{
            List<Program> stored=read(p,ch);schedule(p,false);
            if(!stored.isEmpty())return stored;
            nativeRows(p,ch,partial);
            for(int i=0;i<24;i++){
                stored=read(p,ch);if(!stored.isEmpty()||!working(p)||Thread.currentThread().isInterrupted())break;
                Thread.sleep(250);
            }
            return stored;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return Collections.emptyList();}
        catch(Exception e){return null;}
    }
    static synchronized boolean working(Provider p){return job!=null&&!job.isDone()&&active!=null&&active.store.dir.equals(p.store.dir);}
    static void save(Provider p,List<String> rules){
        prefs(p).edit().putString("rules",new JSONArray(rules).toString()).remove("updated").apply();
        schedule(p,true);
    }
    static synchronized void schedule(Provider p,boolean changed){
        if(p==null||app==null)return;
        List<String> ranks=rules(p);String id=p.store.dir.toString()+ranks;
        if(!changed&&working(p)&&task.equals(id))return;
        if(active!=null&&!task.equals(id)&&job!=null)job.cancel(true);
        active=p;task=id;
        if(!changed&&(ranks.isEmpty()||System.currentTimeMillis()-prefs(p).getLong("updated",0)<REFRESH))return;
        job=worker.submit(()->{try{fill(p,ranks);}catch(Exception ignored){}});
    }
    static void check() throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    static void fill(Provider p,List<String> ranks)throws Exception {
        SQLiteDatabase d=db(p);
        if(ranks.isEmpty()){d.delete("shows",null,null);return;}
        ChannelIndex index=p.channelIndex(new HashSet<>(p.source.favorites));LinkedHashSet<Channel> ordered=new LinkedHashSet<>();
        for(String rank:ranks){check();for(Channel c:index.all)if(matches(c,rank))ordered.add(c);}
        Map<Channel,String> keys=new IdentityHashMap<>();
        for(Channel c:ordered){EpgClock.remember(c,p);keys.put(c,key(c));}
        d.beginTransactionNonExclusive();
        try{
            d.execSQL("CREATE TEMP TABLE IF NOT EXISTS wanted (k TEXT PRIMARY KEY)");d.execSQL("DELETE FROM wanted");
            for(String k:keys.values())d.execSQL("INSERT OR IGNORE INTO wanted VALUES(?)",new Object[]{k});
            long now=System.currentTimeMillis()/1000;d.execSQL("DELETE FROM shows WHERE k NOT IN (SELECT k FROM wanted) OR end<=? OR start>=?",new Object[]{now-WEEK,now+WEEK});
            check();d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        Set<String> urls=p.libraryGuides(7);boolean got=false;
        for(String url:urls){
            check();try(InputStream in=Provider.open(url)){PriorityXml.importGuide(in,url,d,keys);got=true;}
            catch(Exception err){check();}
        }
        for(Channel c:ordered){
            check();if(!hasCurrent(d,keys.get(c)))try{nativeRows(p,c,null);}catch(Exception err){check();}
        }
        check();
        if(got||!ordered.isEmpty()&&hasCurrent(d,keys.get(ordered.iterator().next())))
            prefs(p).edit().putLong("updated",System.currentTimeMillis()).apply();
    }
    static boolean hasCurrent(SQLiteDatabase d,String k){
        String now=""+System.currentTimeMillis()/1000;
        try(Cursor c=d.rawQuery("SELECT 1 FROM shows WHERE k=? AND start<=? AND end>? LIMIT 1",new String[]{k,now,now})){return c.moveToFirst();}
    }
    private static final Runnable refresh=new Runnable(){public void run(){Provider p; synchronized(PriorityGuide.class){p=active;}if(p!=null)schedule(p,false);ui.postDelayed(this,REFRESH);}};
    public static void home(Activity a){
        init(a);Provider p=provider(a);if(p!=null)schedule(p,false);ui.removeCallbacks(refresh);ui.postDelayed(refresh,REFRESH);
    }
    public static void settings(Activity a){PriorityMenu.open(a,provider(a));}
}
