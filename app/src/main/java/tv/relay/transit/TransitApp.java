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
            ViewGroup root=a.findViewById(android.R.id.content);TextView brand=findBrand(root);
            if(brand==null)return;LinearLayout rail=(LinearLayout)brand.getParent();
            LinearLayout shell=(LinearLayout)rail.getParent();
            if(shell.indexOfChild(rail)>0){ViewGroup.LayoutParams lp=rail.getLayoutParams();shell.removeView(rail);shell.addView(rail,0,lp);}
            for(int i=0;i<rail.getChildCount();i++){
                View v=rail.getChildAt(i);if(!(v instanceof TextView))continue;
                TextView item=(TextView)v;if(!"מקורות".contentEquals(item.getText()))continue;
                item.setText("הגדרות");item.setContentDescription("הגדרות");item.setOnClickListener(clicked->AppSettings.open(a));break;
            }
            if(a.getPackageName().endsWith(".community")&&a.getSharedPreferences("release-terms",0).getInt("version",0)<1)AppSettings.legal(a,true);
        });
    }
    private TextView findBrand(View v){
        if(v instanceof TextView&&((TextView)v).getText().toString().startsWith("Relay TV")&&v.getParent() instanceof LinearLayout){
            LinearLayout p=(LinearLayout)v.getParent();for(int i=0;i<p.getChildCount();i++){View x=p.getChildAt(i);if(x instanceof TextView&&"מקורות".contentEquals(((TextView)x).getText()))return (TextView)v;}
        }
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){TextView t=findBrand(g.getChildAt(i));if(t!=null)return t;}}
        return null;
    }
    public void onActivityPaused(Activity a){tv.relay.player.ChannelDrawer d=drawers.remove(a);if(d!=null)d.detach();TransitWatch w=watches.remove(a);if(w!=null)w.close();}
    public void onActivityDestroyed(Activity a){onActivityPaused(a);}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
