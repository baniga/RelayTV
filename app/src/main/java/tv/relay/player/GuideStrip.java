package tv.relay.player;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

final class GuideStrip extends LinearLayout {
    private final TextView station,nowPlaying,timing,heading,keys,earlier,later,episode,summary;
    private final LinearLayout neighbors;
    private final ProgressBar progress;
    private final Handler timer=new Handler();
    private final Runnable hide=this::close;
    private Channel channel;
    private List<Program> listings=Collections.emptyList();
    private int selected,current;
    private boolean ready,live=true,failed,browsing,reading;
    private long scrubAt;
    private boolean playbackPaused;
    private String playingTitle="";
    private final java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",Locale.getDefault());
    private final java.text.SimpleDateFormat date=new java.text.SimpleDateFormat("dd/MM",Locale.getDefault());

    GuideStrip(Context context){
        super(context);setOrientation(VERTICAL);setGravity(Gravity.RIGHT);setPadding(dp(30),dp(10),dp(30),dp(12));
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xe21d202d,0xfa111a22}));
        station=line(21,0xffedd7a8,true);nowPlaying=line(15,0xffd0dedb,false);
        timing=line(15,0xffa8ccc2,false);heading=line(24,0xffffffff,true);
        episode=line(15,0xffebce91,true);summary=line(17,0xffe6e1ea,false);summary.setSingleLine(false);summary.setMaxLines(2);
        progress=new ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff54dfae));
        addView(progress,new LayoutParams(-1,dp(4)));
        neighbors=new LinearLayout(context);neighbors.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);neighbors.setPadding(0,dp(4),0,dp(2));addView(neighbors,new LayoutParams(-1,-2));
        later=neighbor(Gravity.LEFT);earlier=neighbor(Gravity.RIGHT);neighbors.setVisibility(GONE);keys=line(14,0xffd0dedb,false);keys.setTextDirection(View.TEXT_DIRECTION_RTL);
    }
    private TextView neighbor(int gravity){
        TextView t=new TextView(getContext());t.setTextColor(0xffc7c3d4);t.setTextSize(15);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(gravity|Gravity.CENTER_VERTICAL);neighbors.addView(t,new LayoutParams(0,-2,1));return t;
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView line(int size,int color,boolean bold){
        TextView text=new TextView(getContext());text.setTextColor(color);text.setTextSize(size);text.setGravity(Gravity.RIGHT);
        text.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);text.setSingleLine(true);text.setEllipsize(TextUtils.TruncateAt.END);
        if(bold)text.setTypeface(Typeface.DEFAULT,Typeface.BOLD);addView(text,new LayoutParams(-1,-2));return text;
    }
    void channel(Channel c,List<Program> shows){
        EpgClock.screen(getContext(),c);clock.setTimeZone(EpgClock.zone(c));date.setTimeZone(EpgClock.zone(c));channel=c;browsing=false;scrubAt=0;live=true;playingTitle="";failed=false;setListings(shows,false);show(false);
    }
    void setListings(List<Program> shows,boolean preserve){
        long now=System.currentTimeMillis()/1000;
        Program former=preserve&&selected!=current?selection():null;
        ready=shows!=null;ArrayList<Program> result=new ArrayList<>();
        if(shows!=null)result.addAll(shows);
        if(ready&&channel.days>0&&(result.isEmpty()||result.get(0).end>now)){
            long hour=now-now%3600;
            long limit=result.isEmpty()?hour:Math.min(hour,result.get(0).start);
            ArrayList<Program> hours=new ArrayList<>();
            for(long t=hour-Math.min(366,channel.days)*86400L;t<limit;t+=3600)
                if(t>=now-channel.days*86400L)hours.add(new Program("ארכיון לפי שעה",t,Math.min(t+3600,limit),null));
            result.addAll(0,hours);
        }
        int i=0;while(i<result.size()&&result.get(i).end<=now)i++;
        if(i==result.size()||result.get(i).start>now)result.add(i,new Program("",now,now+1,null));
        current=i;selected=i;listings=result;
        if(former!=null)for(int n=0;n<result.size();n++)if(result.get(n).start==former.start){selected=n;break;}
        render();
    }
    void setPlaybackPaused(boolean paused){
        playbackPaused=paused;
        show(false);
    }
    void mode(boolean isLive,String title){playbackPaused=false;browsing=false;scrubAt=0;live=isLive;playingTitle=title;failed=false;render();}
    void error(boolean value){failed=value;render();if(value)show(true);}
    boolean browsing(){return browsing&&visible();}
    void openGuide(){scrubAt=0;browsing=true;selected=current;show(true);}
    void scrub(long target){browsing=false;scrubAt=target;show(false);}
    void move(int delta){selected=Math.max(0,Math.min(listings.size()-1,selected+delta));show(true);}
    Program at(long time){
        for(Program p:listings)if(p.start<=time&&time<p.end&&!p.title.isEmpty())return p;
        return null;
    }
    Program selection(){return selected>=0&&selected<listings.size()?listings.get(selected):null;}
    boolean onCurrent(){return current==selected;}
    boolean canReplay(){Program p=selection();long now=System.currentTimeMillis()/1000;
        return p!=null&&channel.days>0&&!p.title.isEmpty()&&p.start<now&&p.start>=now-channel.days*86400L;}
    boolean visible(){return getVisibility()==VISIBLE;}
    void show(boolean browsing){setVisibility(VISIBLE);render();timer.removeCallbacks(hide);if(!failed&&!reading&&!playbackPaused)timer.postDelayed(hide,browsing?14000:6500);}
    void reading(boolean value){reading=value;timer.removeCallbacks(hide);if(!value&&browsing())show(true);}
    void close(){reading=false;timer.removeCallbacks(hide);setVisibility(GONE);selected=current;browsing=false;scrubAt=0;}
    private String time(long sec){return clock.format(new Date(sec*1000));}
    private void render(){
        if(channel==null||listings.isEmpty())return;
        if(playbackPaused && !browsing && !failed && scrubAt==0){
            station.setText(channel.name());heading.setText("מושהה");
            nowPlaying.setVisibility(GONE);timing.setText(playingTitle);
            episode.setVisibility(GONE);summary.setVisibility(GONE);neighbors.setVisibility(GONE);
            progress.setVisibility(GONE);keys.setText("OK להמשך צפייה");return;
        }
        Program detail=browsing||live&&scrubAt==0&&!failed?selection():null;
        ProgramDetails.bind(episode,detail==null||detail.episode.equals(detail.title)?"":detail.episode);
        ProgramDetails.bind(summary,detail==null?"":detail.summary);summary.setMaxLines(browsing?2:1);
        neighbors.setVisibility(browsing?VISIBLE:GONE);
        if(browsing){
            earlier.setText(selected>0?"הקודמת  ·  "+listings.get(selected-1).title:"");
            later.setText(selected+1<listings.size()?"הבאה  ·  "+listings.get(selected+1).title:"");
        }
        if(scrubAt>0&&!browsing&&!failed){
            long now=System.currentTimeMillis()/1000,behind=Math.max(0,now-scrubAt);
            station.setText(channel.name());nowPlaying.setVisibility(GONE);
            long minutes=Math.max(1,Math.round(behind/60.0));String lag=minutes==1?"דקה":minutes+" דקות";
            String clockLabel=date.format(new Date(scrubAt*1000))+"   "+time(scrubAt);
            Program match=null;for(Program candidate:listings)if(candidate.start<=scrubAt&&scrubAt<candidate.end){match=candidate;break;}
            String show=match==null?"":match.title;
            String label=ReplayTime.liveEdge(scrubAt,now)?"שידור חי":lag+" מאחורי השידור החי";
            timing.setText(show.isEmpty()?label:clockLabel+"   ·   "+label);
            heading.setText(show.isEmpty()?clockLabel:show);
            progress.setVisibility(VISIBLE);long from=show.isEmpty()?now-channel.days*86400L:match.start,to=show.isEmpty()?now:match.end;
            progress.setProgress((int)Math.max(0,Math.min(1000,1000*(scrubAt-from)/Math.max(1,to-from))));
            keys.setText("שמאלה לאחור    ·    ימינה קדימה    ·    OK להשהיה");return;
        }
        Program p=listings.get(selected),currentShow=listings.get(current);
        station.setText(channel.name()+(live?"   ·   שידור חי":"   ·   צפייה חוזרת"));
        if(!live&&!browsing&&!failed){
            nowPlaying.setVisibility(GONE);heading.setText(playingTitle);
            timing.setText(currentShow.title.isEmpty()?"":"בשידור החי כעת   ·   "+currentShow.title);
            progress.setVisibility(GONE);keys.setText("שמאלה לאחור    ·    ימינה קדימה    ·    OK להשהיה");return;
        }
        String playing=live?currentShow.title:playingTitle;
        nowPlaying.setText(!live?"בצפייה כעת   "+playing:"עכשיו   "+playing);
        nowPlaying.setVisibility(!playing.isEmpty()&&(!live||selected!=current)?VISIBLE:GONE);
        boolean unnamed=p.title.isEmpty();
        heading.setText(failed&&onCurrent()?"השידור אינו זמין כרגע":unnamed?(ready?"אין מידע על התוכנית הנוכחית":"טוען לוח שידורים…"):p.title);
        String label=selected==current?"עכשיו":selected>current?"בהמשך":"שודר";
        timing.setText(unnamed?label:label+"    "+date.format(new Date(p.start*1000))+"    \u200e"+time(p.start)+" – "+time(p.end)+"\u200e");
        boolean meter=selected==current&&!unnamed;
        progress.setVisibility(meter?VISIBLE:GONE);
        if(meter)progress.setProgress((int)Math.min(1000,Math.max(0,(System.currentTimeMillis()/1000-p.start)*1000/Math.max(1,p.end-p.start))));
        String action=failed&&onCurrent()?"OK לפרטי המקורות · OK ארוך לניסיון נוסף":canReplay()?"OK ארוך לצפייה חוזרת":"";
        if(!browsing&&!failed){keys.setText(channel.days>0?"◀ ▶  הזזה בזמן     ·     OK  השהיה     ·     ↑ ↓  ערוצים    ·    INFO  מדריך":"OK  השהיה     ·     ↑ ↓  ערוצים    ·    INFO  מדריך");return;}
        keys.setText((action.isEmpty()?"":action+"     ·     ")+"OK לתקציר    ·    ימינה לקודמת    ·    שמאלה לבאה");
    }
}
