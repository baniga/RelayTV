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
    final Activity a;final FrameLayout root;final TransitTile tile;final Locate locate;final View playerRoot;final int[] originalMargins=new int[4];final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    boolean open=true; Place point;long lastGood;
    final ArrayList<GlobalTimetable> schedules=new ArrayList<>();List<Place> vienna;boolean searched;long nextWorldScan;
    final View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot)layout();};
    TransitWatch(Activity activity){
        a=activity;root=a.findViewById(android.R.id.content);playerRoot=root.getChildAt(0);
        FrameLayout.LayoutParams original=(FrameLayout.LayoutParams)playerRoot.getLayoutParams();
        originalMargins[0]=original.leftMargin;originalMargins[1]=original.topMargin;originalMargins[2]=original.rightMargin;originalMargins[3]=original.bottomMargin;
        tile=new TransitTile(a);locate=new Locate(a);root.addView(tile,new FrameLayout.LayoutParams(1,1));root.addOnLayoutChangeListener(resize);layout();
        if(prefs(a).getBoolean("manual",false)){point=chosen(a);begin();}
        else find();
        ui.postDelayed(new Runnable(){public void run(){if(!open)return;tile.rotate();ui.postDelayed(this,7000);}},7000);
    }
    void layout(){
        tile.position(root);
        FrameLayout.LayoutParams bar=(FrameLayout.LayoutParams)tile.getLayoutParams();
        int mode=prefs(a).getInt("layout",0);
        margins(mode==3?bar.width:0,mode==1?bar.height:0,mode==4?bar.width:0,mode==2?bar.height:0);
    }
    void margins(int left,int top,int right,int bottom){
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)playerRoot.getLayoutParams();
        int l=left+originalMargins[0],t=top+originalMargins[1],r=right+originalMargins[2],b=bottom+originalMargins[3];
        if(lp.leftMargin!=l||lp.topMargin!=t||lp.rightMargin!=r||lp.bottomMargin!=b){lp.setMargins(l,t,r,b);playerRoot.setLayoutParams(lp);}
    }
    void find(){
        tile.set(Collections.emptyList(),"מאתר את התחנות…");
        if(!Locate.permitted(a)){
            tile.set(Collections.emptyList(),"לאיתור נדרשת הרשאת מיקום");
            if(!prefs(a).getBoolean("askedLocation",false))ui.post(()->{if(open&&!a.isFinishing())Locate.ask(a);});
            return;
        }
        locate.start(l->{if(!open)return;
            if(l==null){
                tile.set(Collections.emptyList(),"המיקום אינו זמין · ניסיון נוסף בהמשך");ui.postDelayed(this::find,120000);return;
            }
            String label=Locate.caption(l);
            prefs(a).edit().putString("locationStatus",label).apply();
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
            if(vienna==null)vienna=near(a,point);
            if(!vienna.isEmpty()){
                try {List<Board> result=fetch(vienna);if(!result.isEmpty()){lastGood=System.currentTimeMillis();show(result,"");return;}}
                catch(Exception e){GlobalTimetable.check();}
            }
            long now=System.currentTimeMillis();
            if(!searched||now>=nextWorldScan){
                List<GlobalTimetable.Feed> feeds=GlobalTimetable.candidates(a,point);
                schedules.clear();boolean failed=false;int used=0;
                for(GlobalTimetable.Feed f:feeds){
                    GlobalTimetable.check();if(used++>=10||schedules.size()>=2)break;
                    if(schedules.isEmpty())show(Collections.emptyList(),"טוען לוח · "+f.name);
                    try {
                        File z=GlobalTimetable.download(new File(a.getCacheDir(),"gtfs"),f);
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
    void close(){open=false;locate.cancel();ui.removeCallbacksAndMessages(null);worker.shutdownNow();root.removeOnLayoutChangeListener(resize);root.removeView(tile);margins(0,0,0,0);}
}
