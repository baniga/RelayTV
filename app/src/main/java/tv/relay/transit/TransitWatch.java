package tv.relay.transit;

import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
import android.view.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.transit.TransitData.*;

final class TransitWatch {
    final Context app;
    final TransitTile tile;
    final Locate locate;
    private FrameLayout root;
    private Activity activity;
    private final int[] padding=new int[4];
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    boolean open=true, awaitingPermission; Place point;long lastGood;
    final ArrayList<GlobalTimetable> schedules=new ArrayList<>();List<Place> vienna;boolean searched;long nextWorldScan;
    private final View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot)layout();};
    TransitWatch(Activity host){
        app=host.getApplicationContext();
        tile=new TransitTile(app);locate=new Locate(app);attach(host);
        if(prefs(app).getBoolean("manual",false)){point=chosen(app);begin();}
        else find();
        ui.postDelayed(new Runnable(){public void run(){if(!open)return;tile.rotate();ui.postDelayed(this,7000);}},7000);
    }
    void attach(Activity host){
        if(activity==host)return;
        detach();activity=host;root=host.findViewById(android.R.id.content);
        padding[0]=root.getPaddingLeft();padding[1]=root.getPaddingTop();
        padding[2]=root.getPaddingRight();padding[3]=root.getPaddingBottom();
        root.getOverlay().add(tile);root.addOnLayoutChangeListener(resize);layout();
        if(awaitingPermission && Locate.permitted(app))find();
    }
    void detach(){
        if(root!=null){
            root.removeOnLayoutChangeListener(resize);root.getOverlay().remove(tile);
            root.setPadding(padding[0],padding[1],padding[2],padding[3]);root=null;activity=null;
        }
    }
    void layout(){
        if(root==null || root.getWidth()<28 || root.getHeight()<28)return;
        tile.position(root);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)tile.getLayoutParams();
        android.graphics.Rect bounds=new android.graphics.Rect(lp.leftMargin,lp.topMargin,
                root.getWidth()-lp.rightMargin,root.getHeight()-lp.bottomMargin);
        android.graphics.Rect out=new android.graphics.Rect();
        Gravity.apply(lp.gravity,lp.width,lp.height,bounds,out);
        tile.measure(View.MeasureSpec.makeMeasureSpec(lp.width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(lp.height,View.MeasureSpec.EXACTLY));
        tile.layout(out.left,out.top,out.right,out.bottom);
        // Keep the video viewport at its original aspect ratio. Menus reserve only the occupied edge.
        int mode=activity instanceof tv.relay.player.WatchActivity?0:prefs(app).getInt("layout",0);
        root.setPadding(padding[0]+(mode==3?lp.width:0),padding[1]+(mode==1?lp.height:0),
                padding[2]+(mode==4?lp.width:0),padding[3]+(mode==2?lp.height:0));
        tile.invalidate();
    }
    void find(){
        tile.set(Collections.emptyList(),"מאתר את התחנות…");
        awaitingPermission=!Locate.permitted(app);
        if(awaitingPermission){
            tile.set(Collections.emptyList(),"לאיתור נדרשת הרשאת מיקום");
            if(!prefs(app).getBoolean("askedLocation",false))ui.post(()->{if(open&&activity!=null&&!activity.isFinishing()&&!prefs(app).getBoolean("askedLocation",false))Locate.ask(activity);});
            return;
        }
        locate.start(l->{if(!open)return;
            if(l==null){
                tile.set(Collections.emptyList(),"המיקום אינו זמין · ניסיון נוסף בהמשך");ui.postDelayed(this::find,120000);return;
            }
            String label=Locate.caption(l);
            prefs(app).edit().putString("locationStatus",label).apply();
            tile.area=label.startsWith("אזור משוער")?label:"";
            point=new Place(label,"",l.getLatitude(),l.getLongitude(),null);begin();
        });
    }
    void begin(){
        if(point==null){tile.set(Collections.emptyList(),"בחרו מיקום בהגדרות");return;}
        tile.set(Collections.emptyList(),"מחפש יציאות קרובות…");refresh();
    }
    void refresh(){if(open)worker.execute(this::load);}
    void show(List<Board> all,String message){ui.post(()->{if(open)tile.set(all,message);});}
    void load(){
        long delay=45000;
        try{
            if(vienna==null)vienna=near(app,point);
            if(!vienna.isEmpty()){
                try {List<Board> result=fetch(vienna);if(!result.isEmpty()){lastGood=System.currentTimeMillis();show(result,"");return;}}
                catch(Exception e){GlobalTimetable.check();}
            }
            long now=System.currentTimeMillis();
            if(!searched||now>=nextWorldScan){
                List<GlobalTimetable.Feed> feeds=GlobalTimetable.candidates(app,point);
                schedules.clear();boolean failed=false;int used=0;
                for(GlobalTimetable.Feed f:feeds){
                    GlobalTimetable.check();if(used++>=10||schedules.size()>=2)break;
                    if(schedules.isEmpty())show(Collections.emptyList(),"טוען לוח · "+f.name);
                    try {
                        File z=GlobalTimetable.download(new File(app.getCacheDir(),"gtfs"),f);
                        GlobalTimetable timetable=new GlobalTimetable(z,f.name,point);
                        if(timetable.calls.isEmpty())continue;
                        List<Board> trial=timetable.boards(now);
                        if(!trial.isEmpty()){schedules.add(timetable);show(trial,"");}
                        else if(used==Math.min(feeds.size(),10)&&schedules.isEmpty())schedules.add(timetable);
                    }catch(Exception e){GlobalTimetable.check();failed=true;}
                }
                searched=true;nextWorldScan=now+(schedules.isEmpty()?600000:6*3600000);
                if(schedules.isEmpty()){
                    show(Collections.emptyList(),feeds.isEmpty()?"אין כיסוי באזור":failed?"לוח הנסיעות אינו זמין":"אין יציאות קרובות");return;
                }
            }
            ArrayList<Board> boards=new ArrayList<>();
            for(GlobalTimetable s:schedules)boards.addAll(s.boards(System.currentTimeMillis()));
            Collections.sort(boards,(b,c)->Double.compare(b.stop.meters,c.stop.meters));
            if(!boards.isEmpty())lastGood=now;
            if(!boards.isEmpty()||!schedules.isEmpty())show(boards,"אין יציאות קרובות");
        }catch(Exception e){if(!Thread.currentThread().isInterrupted()&&System.currentTimeMillis()-lastGood>90000)show(Collections.emptyList(),"לוח הנסיעות אינו זמין");}
        finally{if(!Thread.currentThread().isInterrupted())ui.post(()->{if(open)ui.postDelayed(this::refresh,delay);});}
    }
    void close(){open=false;locate.cancel();ui.removeCallbacksAndMessages(null);worker.shutdownNow();detach();}
}
