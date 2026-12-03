package tv.relay.player;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.player.SeriesSchedule.Show;

final class SeriesHome extends ScrollView {
    interface Open { void show(Show item); }
    private final LinearLayout content;
    private final Open open;private final HebrewText hebrew;
    private final SeriesSchedule feed;
    private final ChannelLogos remote=new ChannelLogos();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Map<Integer,Bitmap> art=new HashMap<>(),wide=new HashMap<>();
    private boolean closed,loading;
    private long checked;
    private String signature="";
    private static final int INK=0xfffaf7f0,MUTED=0xffb7bec1,BG=0xff10181f,ACCENT=0xff8ce6c8;
    SeriesHome(Context c,Open open){
        super(c);hebrew=new HebrewText(c);this.open=open;feed=new SeriesSchedule(c);
        setFillViewport(true);setVerticalScrollBarEnabled(false);setClipToPadding(false);
        content=new LinearLayout(c);content.setOrientation(1);content.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        content.setClipChildren(false);content.setClipToPadding(false);setSmoothScrollingEnabled(true);content.setFocusable(false);addView(content);
        content.addView(label("סדרות בישראל",25,INK,true));refresh();
    }
    void refresh(){
        if(closed||loading||System.currentTimeMillis()-checked<15*60000L)return;
        loading=true;checked=System.currentTimeMillis();
        worker.execute(()->{try{
            JSONObject data=feed.read();publish(data);
            JSONObject updated=feed.refresh(data);if(data!=updated)publish(updated);
        }catch(Exception ignored){}finally{post(()->loading=false);}});
    }
    private void publish(JSONObject db)throws Exception{
        SeriesSchedule.Listings rows=SeriesSchedule.select(db,SeriesSchedule.day(0),SeriesSchedule.day(-6),SeriesSchedule.day(3));
        List<Show> visible=new ArrayList<>(rows.week);visible.addAll(rows.premieres.subList(0,Math.min(16,rows.premieres.size())));
        Map<Integer,Bitmap> bundled=new HashMap<>(),scenes=new HashMap<>();
        for(Show show:visible){if(bundled.containsKey(show.id()))continue;
            try(InputStream in=getContext().getAssets().open("home/"+show.id()+".webp")){BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=2;bundled.put(show.id(),BitmapFactory.decodeStream(in,null,opts));}
            catch(java.io.IOException unavailable){}
            try(InputStream in=getContext().getAssets().open("home/"+show.id()+"-wide.webp")){scenes.put(show.id(),BitmapFactory.decodeStream(in));}
            catch(java.io.IOException unavailable){}
        }
        post(()->{if(!closed){art.putAll(bundled);wide.putAll(scenes);render(rows);}});
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private TextView label(String t,int size,int color,boolean bold){
        TextView v=new TextView(getContext());v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        v.setTextDirection(TEXT_DIRECTION_FIRST_STRONG_RTL);if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return v;
    }
    private FrameLayout card(Show s,String key){
        FrameLayout f=new FrameLayout(getContext());f.setFocusable(true);f.setClickable(true);f.setTag(key);
        boolean hero=key.equals("hero");f.setAlpha(hero?1f:.86f);
        f.setOnClickListener(v->open.show(s));
        f.setOnFocusChangeListener((v,focus)->{
            float scale=focus?(hero?1.012f:1.055f):1f;
            v.animate().cancel();v.animate().scaleX(scale).scaleY(scale).translationY(focus&&!hero?-dp(2):0)
                    .alpha(focus||hero?1f:.86f).setDuration(165).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            v.setTranslationZ(focus?dp(3):0);
        });
        return f;
    }
    private ImageView image(Show s,boolean landscape){
        ImageView v=new ImageView(getContext());v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap b=landscape?wide.get(s.id()):null;if(b==null)b=art.get(s.id());
        if(b!=null)v.setImageBitmap(b);else remote.bind(v,s.get("poster"));
        return v;
    }
    private static String episode(Show s){return s.season>0&&s.episode>0?"עונה "+s.season+"  ·  פרק "+s.episode:"";}
    private String airing(Show s){
        String date=s.date.equals(SeriesSchedule.day(0))?"היום":s.date.equals(SeriesSchedule.day(1))?"מחר":SeriesSchedule.display(s.date);
        return s.get("network")+"   ·   "+date;
    }
    private void render(SeriesSchedule.Listings rows){
        StringBuilder key=new StringBuilder(SeriesSchedule.day(0));for(List<Show> group:Arrays.asList(rows.week,rows.premieres)){
            for(Show s:group)key.append(s.id()).append(s.name()).append(s.date).append(s.season).append(s.episode).append(s.get("premiere")).append(s.get("network")).append(s.get("poster"));key.append('|');}
        if(signature.contentEquals(key))return;signature=key.toString();
        View focused=findFocus();Object selected=focused==null?null:focused.getTag();boolean initial=content.getChildCount()==1;
        content.removeAllViews();
        Show lead=!rows.week.isEmpty()?rows.week.get(0):rows.premieres.isEmpty()?null:rows.premieres.get(0);
        if(lead==null){content.addView(label("לוח הסדרות אינו זמין כרגע",22,INK,true));return;}
        FrameLayout hero=card(lead,"hero");hero.setContentDescription(lead.name()+" · פרטי הסדרה");
        content.addView(hero,new LinearLayout.LayoutParams(-1,dp(188)));hero.setBackgroundColor(0xff0c171d);
        LinearLayout heroImages=new LinearLayout(getContext());heroImages.setLayoutDirection(LAYOUT_DIRECTION_LTR);hero.addView(heroImages,new FrameLayout.LayoutParams(-1,-1));
        ImageView heroArt=image(lead,true);heroImages.addView(heroArt,new LinearLayout.LayoutParams(0,-1,.66f));
        heroImages.addView(new View(getContext()),new LinearLayout.LayoutParams(0,1,.34f));
        View shade=new View(getContext());shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0x000c171d,0x050c171d,0x190c171d,0xcf0c171d,0xff0c171d,0xff0c171d}));
        hero.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        View fade=new View(getContext());fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x000c171d,0xff0c171d}));
        hero.addView(fade,new FrameLayout.LayoutParams(-1,dp(40),Gravity.BOTTOM));
        LinearLayout info=new LinearLayout(getContext());info.setOrientation(1);info.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        info.setPadding(dp(6),dp(8),dp(18),dp(8));hero.addView(info,new FrameLayout.LayoutParams(dp(350),-1,Gravity.RIGHT));
        info.addView(label(lead.date.isEmpty()?"בכורה בישראל":"השבוע בטלוויזיה הישראלית",13,ACCENT,true));
        TextView title=label(lead.name(),35,INK,true);hebrew.bind(title,lead.name(),"",lead.name());title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);info.addView(title);
        info.addView(label(lead.date.isEmpty()?SeriesSchedule.display(lead.get("premiere")):airing(lead),16,INK,false));
        if(!episode(lead).isEmpty())info.addView(label(episode(lead),13,MUTED,false));
        TextView cta=label("פרטי הסדרה  ‹",14,ACCENT,true);cta.setPadding(0,dp(7),0,0);info.addView(cta);
        shelf("הבכורות האחרונות",rows.premieres,false);shelf("משודרות השבוע",rows.week,true);
        TextView source=label("לוח שידורים ותאריכי בכורה · TVmaze",11,MUTED,false);content.addView(source);
        if(isShown()&&(initial||selected!=null)){
            View next=selected==null?hero:content.findViewWithTag(selected);if(next==null)next=hero;next.requestFocus();
        }
    }
    private void shelf(String name,List<Show> shows,boolean weekly){
        if(shows.isEmpty())return;
        TextView h=label(name,19,INK,true);h.setPadding(0,dp(10),0,dp(4));content.addView(h);
        HorizontalScrollView scroll=new HorizontalScrollView(getContext());scroll.setHorizontalScrollBarEnabled(false);
        scroll.setLayoutDirection(LAYOUT_DIRECTION_RTL);content.addView(scroll);
        scroll.setSmoothScrollingEnabled(true);scroll.setClipToPadding(false);scroll.setClipChildren(false);
        LinearLayout strip=new LinearLayout(getContext());strip.setPadding(dp(5),dp(6),dp(5),dp(5));strip.setClipChildren(false);strip.setClipToPadding(false);
        strip.setLayoutDirection(LAYOUT_DIRECTION_RTL);scroll.addView(strip);
        for(Show s:shows.subList(0,Math.min(16,shows.size()))){
            FrameLayout tile=card(s,(weekly?"week":"new")+s.id());String meta=weekly?airing(s):SeriesSchedule.display(s.get("premiere"));
            tile.setContentDescription(s.name()+" · "+meta);
            int width=weekly?173:108,height=weekly?96:151;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(width),-2);lp.leftMargin=dp(10);strip.addView(tile,lp);
            LinearLayout column=new LinearLayout(getContext());column.setOrientation(1);tile.addView(column);
            FrameLayout picture=new FrameLayout(getContext());
            GradientDrawable fill=new GradientDrawable();fill.setColor(BG);fill.setCornerRadius(dp(5));picture.setBackground(fill);picture.setClipToOutline(true);
            column.addView(picture,new LinearLayout.LayoutParams(-1,dp(height)));picture.addView(image(s,weekly),new FrameLayout.LayoutParams(-1,-1));
            TextView t=label(s.name(),15,INK,true);hebrew.bind(t,s.name(),"",s.name());t.setPadding(0,dp(4),0,0);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);column.addView(t);
            TextView d=label(meta,11,MUTED,false);d.setSingleLine(true);column.addView(d);
        }
    }
    void close(){closed=true;hebrew.close();worker.shutdownNow();remote.close();art.clear();wide.clear();}
}
