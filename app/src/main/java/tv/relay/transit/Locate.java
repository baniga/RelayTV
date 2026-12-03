package tv.relay.transit;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import android.provider.Settings;
import java.net.HttpURLConnection;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

final class Locate implements LocationListener {
    interface Result { void done(Location location); }
    private static final long HOUR=3600000L;
    private static final ExecutorService network=Executors.newCachedThreadPool();
    final Handler timer=new Handler(Looper.getMainLooper());
    final LocationManager manager;
    final Context context;
    private Result callback;
    private Location best;
    private int generation;
    private Future<?> lookup;

    Locate(Context c){context=c.getApplicationContext();manager=(LocationManager)c.getSystemService(Context.LOCATION_SERVICE);}
    static boolean permitted(Context c){
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
               c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    }
    static void ask(Activity a){
        TransitData.prefs(a).edit().putBoolean("askedLocation",true).apply();
        a.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},42);
    }
    boolean systemOn(){
        if(manager==null)return false;
        if(Build.VERSION.SDK_INT>=28)return manager.isLocationEnabled();
        return Settings.Secure.getInt(context.getContentResolver(),Settings.Secure.LOCATION_MODE,0)!=0;
    }
    void start(Result r){
        cancel();callback=r;best=null;
        if(!permitted(context)||!systemOn()){finish(null);return;}
        List<String> providers=new ArrayList<>(manager.getAllProviders());
        boolean requested=false;
        for(String provider:providers){
            try{
                if(!manager.isProviderEnabled(provider))continue;
                consider(manager.getLastKnownLocation(provider));
                manager.requestLocationUpdates(provider,1000,0,this,Looper.getMainLooper());
                if(!LocationManager.PASSIVE_PROVIDER.equals(provider))requested=true;
            }catch(SecurityException|IllegalArgumentException ignored){}
        }
        if(best!=null && best.getAccuracy()<=150 && age(best)<600000){finish(best);return;}
        if(!requested){fallback();return;}
        timer.postDelayed(this::fallback,25000);
    }
    static long age(Location l){
        long t=l.getElapsedRealtimeNanos();return t>0?TimeUnit.NANOSECONDS.toMillis(SystemClock.elapsedRealtimeNanos()-t):System.currentTimeMillis()-l.getTime();
    }
    void consider(Location l){
        if(l==null||!l.hasAccuracy()||l.getAccuracy()<=0||l.getAccuracy()>5000)return;
        long age=age(l);
        if(age<0||age>24*HOUR)return;
        if(best==null||age+HOUR<age(best)||(age<=age(best)+HOUR&&l.getAccuracy()<=best.getAccuracy()))best=l;
    }
    public void onLocationChanged(Location l){consider(l);if(callback!=null&&best!=null&&best.getAccuracy()<=150&&age(best)<600000)finish(best);}
    public void onProviderDisabled(String provider){}
    public void onProviderEnabled(String provider){}
    public void onStatusChanged(String provider,int status,Bundle extras){}
    private void fallback(){
        if(callback==null)return;
        if(!permitted(context)||!systemOn()){finish(null);return;}
        if(best!=null){finish(best);return;}
        Location cached=cached();
        if(cached!=null){finish(cached);return;}
        final int ticket=generation;
        lookup=network.submit(()->{
            Location city=null;
            try{
                HttpURLConnection c=GlobalTimetable.connect("https://ipwho.is/?fields=success,latitude,longitude,city");
                try(InputStream in=c.getInputStream()){
                    JSONObject j=new JSONObject(GlobalTimetable.read(in,8192));
                    if(j.optBoolean("success")&&!j.optString("city").isEmpty()){
                        double lat=j.getDouble("latitude"),lon=j.getDouble("longitude");
                        if(Math.abs(lat)<=90&&Math.abs(lon)<=180){
                            city=new Location("ip");city.setLatitude(lat);city.setLongitude(lon);city.setTime(System.currentTimeMillis());
                            Bundle extras=new Bundle();extras.putString("city",j.getString("city"));city.setExtras(extras);
                        }
                    }
                }finally{c.disconnect();}
            }catch(Exception ignored){}
            final Location result=city;
            timer.post(()->{if(generation==ticket&&callback!=null)finish(best!=null?best:result);});
        });
    }
    static String caption(Location l){
        if("ip".equals(l.getProvider()))return "אזור משוער · "+(l.getExtras()!=null?l.getExtras().getString("city",""):"");
        return l.getAccuracy()>1200?"אזור משוער לפי המכשיר":"מיקום המכשיר";
    }
    private Location cached(){
        try{
            JSONObject j=new JSONObject(TransitData.prefs(context).getString("autoFix",""));
            boolean ip=j.getBoolean("ip");long t=j.getLong("time"),age=System.currentTimeMillis()-t;
            if(age<0||age>(ip?HOUR:24*HOUR))return null;
            Location l=new Location(ip?"ip":"saved");l.setLatitude(j.getDouble("lat"));l.setLongitude(j.getDouble("lon"));l.setTime(t);
            if(ip){Bundle b=new Bundle();b.putString("city",j.getString("city"));l.setExtras(b);}else l.setAccuracy((float)j.getDouble("accuracy"));
            return l;
        }catch(Exception e){return null;}
    }
    private void finish(Location l){
        if(!permitted(context)||!systemOn())l=null;
        if(l!=null)try{
            boolean ip="ip".equals(l.getProvider());
            JSONObject j=new JSONObject().put("time",l.getTime()).put("ip",ip).put("lat",l.getLatitude()).put("lon",l.getLongitude())
                .put("accuracy",l.getAccuracy()).put("city",ip&&l.getExtras()!=null?l.getExtras().getString("city",""):"");
            TransitData.prefs(context).edit().putString("autoFix",j.toString()).apply();
        }catch(Exception ignored){}
        Result r=callback;cancel();if(r!=null)r.done(l);
    }
    void cancel(){
        generation++;callback=null;timer.removeCallbacksAndMessages(null);if(lookup!=null){lookup.cancel(true);lookup=null;}
        if(manager!=null)try{manager.removeUpdates(this);}catch(RuntimeException ignored){}
    }
}
