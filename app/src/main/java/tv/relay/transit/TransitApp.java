package tv.relay.transit;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class TransitApp extends Application implements Application.ActivityLifecycleCallbacks {
    final Map<Activity,TransitWatch> watches=new WeakHashMap<>();
    final Map<Activity,tv.relay.player.ChannelDrawer> drawers=new WeakHashMap<>();
    public void onCreate(){super.onCreate();tv.relay.player.EpgClock.initialize(this);tv.relay.player.PriorityGuide.init(this);registerActivityLifecycleCallbacks(this);}
    public void onActivityResumed(Activity a){
        String name=a.getClass().getName();
        if(name.equals("tv.relay.player.WatchActivity")&&!a.isFinishing()&&a.<FrameLayout>findViewById(android.R.id.content).getChildCount()>0&&TransitData.prefs(a).getBoolean("enabled",true)&&!watches.containsKey(a))watches.put(a,new TransitWatch(a));
        if(name.equals("tv.relay.player.WatchActivity")&&!drawers.containsKey(a))drawers.put(a,tv.relay.player.ChannelDrawer.attach(a));
        if(name.equals("tv.relay.player.DiscoveryActivity")&&a.getIntent().getBooleanExtra("connectionSettings",false)){
            a.getIntent().removeExtra("connectionSettings");AppSettings.invoke(a,"settings");
        }
        if(name.equals("tv.relay.player.MainActivity"))a.getWindow().getDecorView().post(()->{
            if(a.isFinishing()||a.isDestroyed())return;tv.relay.player.PriorityGuide.home(a);
            if(a.getPackageName().endsWith(".community")&&a.getSharedPreferences("release-terms",0).getInt("version",0)<1)AppSettings.legal(a,true);
        });
    }
    public void onActivityPaused(Activity a){tv.relay.player.ChannelDrawer d=drawers.remove(a);if(d!=null)d.detach();TransitWatch w=watches.remove(a);if(w!=null)w.close();}
    public void onActivityDestroyed(Activity a){onActivityPaused(a);}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
