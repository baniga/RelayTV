package tv.relay.player;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.lang.reflect.*;

public final class ChannelDrawer {
    private final Activity host;private final FrameLayout root;private final Window window;
    private final Window.Callback original,intercept;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor io=new ThreadPoolExecutor(2,2,10,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    private final Map<Channels.Channel,Future<?>> jobs=new HashMap<>();
    private final Runnable expire=this::hide,load=this::loadVisible;
    private final Field sessionField,cursorField,pendingField,stripField;private final Method tune,closeStrip;
    private LinearLayout panel,items;private TextView count;private LiveSession session;
    private final Map<Channels.Channel,LinearLayout> visible=new LinkedHashMap<>();
    private final ChannelLogos logos=new ChannelLogos();
    private final Map<Channels.Channel,FrameLayout> marks=new HashMap<>();
    private GuideStrip detail;private View playingStrip;private Channels.Channel detailChannel;private LiveSession.Guide shown;
    private Method selectProgram;private boolean choosingTime;private int selected,playing;private long moved;private boolean eatOk,eatBack;
    public static ChannelDrawer attach(Activity a){
        try{return new ChannelDrawer(a);}catch(ReflectiveOperationException e){return null;}
    }
    private static Field f(Class<?> c,String s)throws ReflectiveOperationException{Field f=c.getDeclaredField(s);f.setAccessible(true);return f;}
    private ChannelDrawer(Activity a)throws ReflectiveOperationException{
        host=a;FrameLayout content=a.findViewById(android.R.id.content);root=(FrameLayout)content.getChildAt(0);window=a.getWindow();Class<?> c=a.getClass();
        sessionField=f(c,"session");cursorField=f(c,"cursor");pendingField=f(c,"pendingTime");stripField=f(c,"strip");
        selectProgram=c.getDeclaredMethod("select",Catalog.Program.class,boolean.class);selectProgram.setAccessible(true);
        tune=c.getDeclaredMethod("zap",int.class);tune.setAccessible(true);closeStrip=stripField.getType().getDeclaredMethod("close");closeStrip.setAccessible(true);
        original=window.getCallback();
        intercept=(Window.Callback)Proxy.newProxyInstance(c.getClassLoader(),new Class[]{Window.Callback.class},(p,m,args)->{
            if(m.getName().equals("dispatchKeyEvent")&&handle((KeyEvent)args[0]))return true;
            try{return m.invoke(original,args);}catch(InvocationTargetException e){throw e.getCause();}
        });window.setCallback(intercept);
    }
    private boolean handle(KeyEvent e){
        int k=e.getKeyCode();boolean down=e.getAction()==KeyEvent.ACTION_DOWN,ok=k==23||k==66,back=k==4||k==111;
        if(!down&&((ok&&eatOk)||(back&&eatBack))){eatOk=eatBack=false;return true;}
        if(k==KeyEvent.KEYCODE_CHANNEL_UP || k==KeyEvent.KEYCODE_CHANNEL_DOWN){
            if(down && panel!=null)hide();
            return false; // Let the player tune relative to the channel actually playing.
        }
        boolean up=k==KeyEvent.KEYCODE_DPAD_UP,downward=k==KeyEvent.KEYCODE_DPAD_DOWN;
        if(panel==null&&!up&&!downward)return false;
        try{
            if(up||downward){
                if(!down)return panel!=null;
                if(panel==null){
                    session=(LiveSession)sessionField.get(host);
                    if(session==null||session.channels.isEmpty()||pendingField.getLong(host)>=0)return false;
                    playing=cursorField.getInt(host);selected=playing;playingStrip=(View)stripField.get(host);closeStrip.invoke(playingStrip);playingStrip.setAlpha(0f);open();
                }
                if(e.getRepeatCount()==0||SystemClock.uptimeMillis()-moved>=85){
                    int size=session.channels.size();selected=(selected+(up?-1:1)+size)%size;moved=SystemClock.uptimeMillis();draw();
                }
                idle();return true;
            }
            if(ok){if(!down&&!e.isCanceled()){
                boolean held=e.getEventTime()-e.getDownTime()>=ViewConfiguration.getLongPressTimeout();
                if(held&&detail.canReplay())play(detail.selection());
                else if(choosingTime||held)inspect();else play(null);
            }return true;}
            if(k==KeyEvent.KEYCODE_MENU){if(down&&e.getRepeatCount()==0)zones();return true;}
            if(k==KeyEvent.KEYCODE_INFO){if(down&&e.getRepeatCount()==0)inspect();return true;}
            if(back){if(down){eatBack=true;hide();}return true;}
            if(k==21||k==22){if(down){
                detail.move(k==22?-1:1);choosingTime=true;detail.reading(true);hint();idle();
            }return true;}
        }catch(ReflectiveOperationException ex){hide();return false;}
        return false;
    }
    private void play(Catalog.Program p) throws ReflectiveOperationException {
        Channels.Channel ch=session.channels.get(selected);
        if(p!=null&&session.options(ch,p).isEmpty()){Toast.makeText(host,"השידור אינו זמין בארכיון",Toast.LENGTH_SHORT).show();idle();return;}
        int delta=selected-playing;hide();
        if(delta!=0)tune.invoke(host,delta);
        if(p!=null)selectProgram.invoke(host,p,false);
        else if(delta==0)selectProgram.invoke(host,null,true);
    }
    private void inspect(){
        Catalog.Program p=detail.selection();idle();
        if(p==null||p.title.isEmpty()){Toast.makeText(host,"אין פרטי תוכנית במדריך",Toast.LENGTH_SHORT).show();return;}
        ui.removeCallbacks(expire);
        Runnable replay=detail.canReplay()?()->{try{play(p);}catch(ReflectiveOperationException e){hide();}}:null;
        android.app.Dialog dialog=ProgramDetails.show(host,detailChannel.name(),p,replay,"צפייה חוזרת",replay);
        dialog.setOnDismissListener(d->{if(panel!=null)idle();});
    }
    private void hint(){
        TextView keys=(TextView)detail.getChildAt(detail.getChildCount()-1);
        String action=choosingTime?"OK תקציר":"OK צפייה בערוץ";
        keys.setText("ימינה לקודמת   ·   שמאלה לבאה   ·   "+action+(detail.canReplay()?"   ·   OK ארוך לשידור חוזר":""));
    }
    private void timeline(Channels.Channel ch,LiveSession.Guide g){
        if(panel==null||session.channels.get(selected)!=ch)return;
        if(detailChannel!=ch){detailChannel=ch;shown=g;choosingTime=false;detail.channel(ch,g==null?null:g.programs);detail.openGuide();}
        else if(shown!=g){shown=g;detail.setListings(g==null?null:g.programs,true);}
        detail.reading(true);hint();
    }
    private int dp(float v){return Math.round(v*host.getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,float radius){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));return b;}
    private TextView text(String s,int sp,int color,boolean bold){
        TextView t=new TextView(host);t.setText(s);t.setTextSize(sp);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,1);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);t.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);return t;
    }
    private void open(){
        panel=new LinearLayout(host);panel.setElevation(dp(8));panel.setOrientation(1);panel.setPadding(dp(13),dp(13),dp(15),dp(12));
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xf7192934,0xfa0b151d}));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.max(root.getWidth()/3,dp(232)),-1,Gravity.RIGHT);root.addView(panel,lp);
        panel.addView(text("עכשיו בערוצים",20,0xfff3f6fa,true));count=text("",12,0xffa4bbb9,false);panel.addView(count);
        items=new LinearLayout(host);items.setOrientation(1);panel.addView(items,new LinearLayout.LayoutParams(-1,0,1));
        panel.addView(text("↑ ↓  ערוצים     ·     INFO  פרטים",12,0xffb3cbd2,false));
        detail=new GuideStrip(host);detail.setPadding(dp(18),dp(8),dp(18),dp(9));detail.setElevation(dp(8));
        detail.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xeb172935,0xfc101d28}));
        FrameLayout.LayoutParams stripParams=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);stripParams.rightMargin=lp.width;
        root.addView(detail,stripParams);
        panel.setAlpha(0f);panel.setTranslationX(dp(22));panel.animate().alpha(1f).translationX(0).setDuration(150).start();
    }
    private void idle(){ui.removeCallbacks(expire);ui.postDelayed(expire,12000);}
    private void draw(){
        int total=session.channels.size(),rows=Math.min(total,root.getHeight()/host.getResources().getDisplayMetrics().density>=490?7:5);
        int start=Math.max(0,Math.min(selected-rows/2,total-rows));
        EpgClock.remember(session.channels.get(selected),session.provider);count.setText((selected+1)+" / "+total);items.removeAllViews();visible.clear();
        for(int i=start;i<start+rows;i++){
            Channels.Channel ch=session.channels.get(i);boolean sel=i==selected;
            LinearLayout row=new LinearLayout(host);row.setOrientation(1);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(9),0,dp(9),0);
            if(sel)row.setBackground(shape(0xffc3f6e5,9));
            LinearLayout content=new LinearLayout(host);content.setGravity(Gravity.CENTER_VERTICAL);content.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);row.addView(content,new LinearLayout.LayoutParams(-1,-2));
            LinearLayout words=new LinearLayout(host);words.setOrientation(1);content.addView(words,new LinearLayout.LayoutParams(0,-2,1));
            TextView title=text((i==playing?"●  ":"")+ch.name(),16,sel?0xff122a24:0xfff0f3f5,true);
            TextView prog=text("",13,sel?0xff25473f:0xffa6bcb9,false);words.addView(title);words.addView(prog);prog.setTag("program");
            FrameLayout mark=marks.get(ch);
            if(mark==null){
                mark=new FrameLayout(host);mark.setBackground(shape(0xff304758,8));marks.put(ch,mark);
                String name=ch.name();TextView initials=text(name.substring(0,Math.min(3,name.length())),12,0xffeef4ff,true);initials.setGravity(Gravity.CENTER);mark.addView(initials);
                ImageView icon=new ImageView(host);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);icon.setPadding(dp(3),dp(3),dp(3),dp(3));icon.setBackground(shape(0xff304758,8));mark.addView(icon);
                String primary="",backup="";for(Catalog.Item feed:ch.feeds){String url=feed.logo;if(url==null||!(url.startsWith("http://")||url.startsWith("https://")))continue;
                    if(primary.isEmpty())primary=url;else if(!primary.equals(url)){backup=url;break;}}
                logos.bind(icon,primary,backup);
            }else if(mark.getParent()!=null)((ViewGroup)mark.getParent()).removeView(mark);
            LinearLayout.LayoutParams art=new LinearLayout.LayoutParams(dp(42),dp(34));art.leftMargin=dp(8);content.addView(mark,art);
            View bar=new View(host);bar.setTag("progress");bar.setBackgroundColor(sel?0xff347e67:0xff528f7e);row.addView(bar,new LinearLayout.LayoutParams(1,dp(2)));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);lp.setMargins(0,dp(2),0,dp(2));items.addView(row,lp);visible.put(ch,row);update(ch);
        }
        Iterator<Map.Entry<Channels.Channel,FrameLayout>> artIt=marks.entrySet().iterator();
        while(artIt.hasNext()){Map.Entry<Channels.Channel,FrameLayout> entry=artIt.next();if(!visible.containsKey(entry.getKey())){
            logos.bind((ImageView)entry.getValue().getChildAt(1),"","");artIt.remove();}}
        Iterator<Map.Entry<Channels.Channel,Future<?>>> it=jobs.entrySet().iterator();
        while(it.hasNext()){Map.Entry<Channels.Channel,Future<?>> j=it.next();if(!visible.containsKey(j.getKey())){j.getValue().cancel(true);it.remove();}}
        io.purge();ui.removeCallbacks(load);ui.postDelayed(load,190);
    }
    private void update(Channels.Channel ch){
        LinearLayout row=visible.get(ch);if(row==null)return;LiveSession.Guide g=session.guides.get(ch);long now=System.currentTimeMillis()/1000;
        Catalog.Program nowOn=null;if(g!=null)for(Catalog.Program p:g.programs)if(p.start<=now&&now<p.end){nowOn=p;break;}
        ((TextView)row.findViewWithTag("program")).setText(nowOn!=null?nowOn.title:g!=null&&g.fresh()?"אין מידע במדריך":"טוען לוח שידורים…");
        timeline(ch,g);View bar=row.findViewWithTag("progress");bar.setVisibility(nowOn==null?View.GONE:View.VISIBLE);
        if(nowOn!=null){float pos=(float)(now-nowOn.start)/(nowOn.end-nowOn.start);bar.getLayoutParams().width=Math.max(1,(int)((panel.getLayoutParams().width-dp(46))*pos));bar.requestLayout();}
    }
    private void loadVisible(){
        if(panel==null)return;List<Channels.Channel> order=new ArrayList<>(visible.keySet());
        Channels.Channel first=session.channels.get(selected);order.remove(first);order.add(0,first);LiveSession current=session;
        for(Channels.Channel ch:order){LiveSession.Guide g=session.guides.get(ch);
            if(g!=null&&g.fresh()||jobs.containsKey(ch))continue;
            if(ch!=first&&!PriorityGuide.rules(current.provider).isEmpty()&&!PriorityGuide.priority(current.provider,ch))continue;
            FutureTask<Void> job=new FutureTask<Void>(()->{
                List<Catalog.Program> guides;
                try{guides=current.provider.programs(ch);}catch(Exception unavailable){guides=Collections.emptyList();}
                if(Thread.currentThread().isInterrupted())return null;
                LiveSession.Guide result=new LiveSession.Guide(guides);
                ui.post(()->{if(panel!=null&&session==current&&visible.containsKey(ch)){current.guides.put(ch,result);jobs.remove(ch);update(ch);}});
                return null;
            });jobs.put(ch,job);io.execute(job);
        }
    }
    private void zones(){
        final Channels.Channel c=session.channels.get(selected);final LiveSession current=session;
        ui.removeCallbacks(expire);
        java.util.ArrayList<String> ids=new java.util.ArrayList<>();
        ids.add("");ids.add("UTC");ids.add("Asia/Jerusalem");ids.add("Europe/Vienna");
        String[] all=java.util.TimeZone.getAvailableIDs();Arrays.sort(all);
        for(String id:all)if(id.contains("/")&&!id.startsWith("SystemV/")&&!ids.contains(id))ids.add(id);
        String[] labels=ids.toArray(new String[0]);labels[0]="אוטומטי · לפי נתוני המדריך";
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(host).setTitle("אזור זמן במדריך · "+c.name())
            .setSingleChoiceItems(labels,Math.max(0,ids.indexOf(EpgClock.override(c))),(d,i)->{
                EpgClock.set(c,ids.get(i));current.guides.remove(c);d.dismiss();
                if(panel!=null){if(c==current.channels.get(playing)){
                    try{
                        Method bind=host.getClass().getDeclaredMethod("bindChannel");bind.setAccessible(true);bind.invoke(host);closeStrip.invoke(stripField.get(host));
                    }catch(Exception ignored){}
                }draw();idle();}
            }).setNegativeButton("חזרה",null).create();dialog.setOnDismissListener(d->{if(panel!=null)idle();});dialog.show();
    }
    private void hide(){ui.removeCallbacks(expire);ui.removeCallbacks(load);if(detail!=null){detail.close();root.removeView(detail);detail=null;}detailChannel=null;shown=null;
        if(panel!=null){root.removeView(panel);playingStrip.setAlpha(1f);EpgClock.screen(host,session.channels.get(playing));}
        for(FrameLayout m:marks.values())logos.bind((ImageView)m.getChildAt(1),"","");marks.clear();panel=null;visible.clear();for(Future<?> j:jobs.values())j.cancel(true);jobs.clear();io.purge();}
    public void detach(){hide();logos.close();io.shutdownNow();if(window.getCallback()==intercept)window.setCallback(original);}
}
