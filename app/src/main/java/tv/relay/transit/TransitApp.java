package tv.relay.transit;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class TransitApp extends Application implements Application.ActivityLifecycleCallbacks {
    private TransitWatch watch;
    private Activity foreground;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable stop=()->{if(foreground==null)closeWatch();};
    private final Runnable restart=()->{closeWatch();syncWatch();};
    private final SharedPreferences.OnSharedPreferenceChangeListener changes=(p,key)->{
        if("enabled".equals(key)){syncWatch();return;}
        if("manual".equals(key)||"place".equals(key)){ui.removeCallbacks(restart);ui.post(restart);return;}
        if(watch!=null)watch.layout();
    };
    private void closeWatch(){if(watch!=null){watch.close();watch=null;}}
    private void syncWatch(){
        if(!TransitData.prefs(this).getBoolean("enabled",true)){closeWatch();return;}
        if(foreground==null||foreground.isFinishing())return;
        if(watch==null)watch=new TransitWatch(foreground);else watch.attach(foreground);
    }
    final Map<Activity,tv.relay.player.ChannelDrawer> drawers=new WeakHashMap<>();
    public void onCreate(){super.onCreate();tv.relay.player.EpgClock.initialize(this);tv.relay.player.PriorityGuide.init(this);registerActivityLifecycleCallbacks(this);TransitData.prefs(this).registerOnSharedPreferenceChangeListener(changes);}
    public void onActivityResumed(Activity a){
        String name=a.getClass().getName();
        foreground=a;ui.removeCallbacks(stop);syncWatch();
        if(name.equals("tv.relay.player.WatchActivity")&&!drawers.containsKey(a))drawers.put(a,tv.relay.player.ChannelDrawer.attach(a));
        if(name.equals("tv.relay.player.DiscoveryActivity")&&a.getIntent().getBooleanExtra("connectionSettings",false)){
            a.getIntent().removeExtra("connectionSettings");AppSettings.invoke(a,"settings");
        }
        if(name.equals("tv.relay.player.MainActivity"))a.getWindow().getDecorView().post(()->{
            if(a.isFinishing()||a.isDestroyed())return;tv.relay.player.PriorityGuide.home(a);
            if(a.getPackageName().endsWith(".community")&&a.getSharedPreferences("release-terms",0).getInt("version",0)<1)AppSettings.legal(a,true);
        });
    }
    public void onActivityPaused(Activity a){tv.relay.player.ChannelDrawer d=drawers.remove(a);if(d!=null)d.detach();if(foreground==a){foreground=null;if(watch!=null)watch.detach();ui.postDelayed(stop,1000);}}
    public void onActivityDestroyed(Activity a){onActivityPaused(a);}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
