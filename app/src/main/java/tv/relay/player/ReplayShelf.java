package tv.relay.player;

import android.app.*;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;
import static tv.relay.player.ReplayLibrary.Series;

final class ReplayShelf extends LinearLayout {
    interface Actions{void play(Channel c,Program p);void hours(Channel c);void back();void scope();}
    private static final int PAPER=0xfffcf6ff,SOFT=0xffd0c4dd,ACCENT=0xffebce91,INK=0xff171822;
    private static final int[] TONES={0xff453041,0xff253b49,0xff333d38,0xff35334b,0xff4a3830};
    private final Actions actions;
    private final List<Channel> channels=new ArrayList<>();
    private final ExecutorService loader=Executors.newSingleThreadExecutor(),sorter=Executors.newSingleThreadExecutor();
    private Future<?> sorting;
    private final Handler ui=new Handler();
    private final Map<Channel,List<Program>> listings=new IdentityHashMap<>();
    private final ChannelLogos logos=new ChannelLogos();
    private final TextView name,metadata,description,status,empty,stationArt,episode,read;
    private final ImageView art;
    private final GridView grid;
    private final BaseAdapter adapter;
    private final List<TextView> dates=new ArrayList<>();
    private final java.text.SimpleDateFormat stamp=new java.text.SimpleDateFormat("dd/MM  ·  HH:mm",Locale.getDefault());
    private List<Series> cards=Collections.emptyList();
    private String query="",genre="";
    private List<String> genres=Collections.emptyList();
    private final TextView genreButton;
    private Series previewed;
    private int day,complete,version;
    private boolean closed,done,queued,failed;
    private final Runnable rebuildTask=()->{queued=false;rebuild();};

    ReplayShelf(Context ctx,Provider provider,List<Channel> scope,String scopeName,Actions actions){
        super(ctx);this.actions=actions;for(Channel c:scope)if(c.days>0)channels.add(c);
        setOrientation(VERTICAL);setLayoutDirection(View.LAYOUT_DIRECTION_LTR);setBackgroundColor(0xff10151c);
        HorizontalScrollView headerScroll=new HorizontalScrollView(ctx);
        headerScroll.setHorizontalScrollBarEnabled(false);headerScroll.setFillViewport(true);
        headerScroll.setFocusable(false);addView(headerScroll,new LayoutParams(-1,dp(41)));
        LinearLayout head=new LinearLayout(ctx);head.setGravity(Gravity.CENTER_VERTICAL);
        headerScroll.addView(head,new HorizontalScrollView.LayoutParams(-2,-1));
        button(head,"חזרה",actions::back);button(head,"חיפוש תוכנית",this::search);genreButton=button(head,"קטגוריית תוכנית",this::chooseGenre);
        genreButton.setFocusableInTouchMode(true);genreButton.setMaxWidth(dp(160));button(head,scopeName,actions::scope);
        TextView title=text(25,PAPER,true);title.setText("ספריית צפייה חוזרת");head.addView(title,new LayoutParams(0,-1,1));
        LinearLayout hero=new LinearLayout(ctx);hero.setGravity(Gravity.CENTER_VERTICAL);hero.setPadding(dp(18),dp(10),dp(18),dp(10));
        GradientDrawable heroBg=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xff342a43,0xff352a35,0xff1d2831});heroBg.setCornerRadius(dp(13));hero.setBackground(heroBg);
        hero.setMinimumHeight(dp(129));LayoutParams hp=new LayoutParams(-1,LayoutParams.WRAP_CONTENT);hp.topMargin=dp(6);hp.bottomMargin=dp(6);addView(hero,hp);
        FrameLayout artwork=new FrameLayout(ctx);hero.addView(artwork,new LayoutParams(dp(135),-1));
        stationArt=text(26,ACCENT,true);stationArt.setGravity(Gravity.CENTER);stationArt.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        artwork.addView(stationArt,new FrameLayout.LayoutParams(-1,-1));
        art=new ImageView(ctx);art.setScaleType(ImageView.ScaleType.FIT_CENTER);art.setBackgroundColor(0xff342a43);
        artwork.addView(art,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout copy=new LinearLayout(ctx);copy.setOrientation(VERTICAL);copy.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);hero.addView(copy,new LayoutParams(0,-1,1));
        metadata=text(14,ACCENT,true);name=text(26,PAPER,true);episode=text(15,ACCENT,false);description=text(16,SOFT,false);description.setSingleLine(false);description.setMaxLines(2);
        for(TextView t:new TextView[]{metadata,name,episode,description})copy.addView(t,new LayoutParams(-1,-2));
        LinearLayout filters=new LinearLayout(ctx);filters.setGravity(Gravity.CENTER_VERTICAL);addView(filters,new LayoutParams(-1,dp(39)));
        button(filters,"לפי שעה",this::byHour);read=button(filters,"מועדי שידור",()->{if(previewed!=null)open(previewed);});
        for(String label:new String[]{"כל הימים","היום","אתמול"}){final int index=dates.size();dates.add(button(filters,label,()->{day=index;rebuild();}));}
        status=text(13,SOFT,false);filters.addView(status,new LayoutParams(0,-1,1));
        FrameLayout body=new FrameLayout(ctx);addView(body,new LayoutParams(-1,0,1));
        grid=new GridView(ctx);grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(183));grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);grid.setHorizontalSpacing(dp(7));grid.setVerticalSpacing(dp(7));
        grid.setSelector(android.R.color.transparent);body.addView(grid);
        empty=text(17,SOFT,false);empty.setSingleLine(false);empty.setGravity(Gravity.CENTER);body.addView(empty);grid.setEmptyView(empty);
        adapter=new BaseAdapter(){public int getCount(){return cards.size();}public Series getItem(int i){return cards.get(i);}public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){Tile t=old==null?new Tile():(Tile)old;t.bind(getItem(i));return t;}};
        grid.setAdapter(adapter);
        grid.setOnItemLongClickListener((parent,v,i,id)->{Series s=cards.get(i);play(s,s.newest());return true;});
        grid.setOnKeyListener((v,k,e)->{
            if(k!=KeyEvent.KEYCODE_INFO||gridPosition()<0)return false;
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)details(cards.get(gridPosition()));return true;
        });grid.setOnItemClickListener((p,v,i,id)->details(cards.get(i)));
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int i,long id){if(i>=0&&i<cards.size())preview(cards.get(i));}public void onNothingSelected(AdapterView<?> p){}});
        grid.setOnFocusChangeListener((v,f)->grid.invalidateViews());
        updateStatus();preview(null);loader.submit(()->{
            boolean problem=false;
            try{ReplayLibrary.load(provider,channels,(c,programs,finished)->ui.post(()->{
                if(closed)return;listings.put(c,programs);if(finished)complete++;schedule();
            }));}catch(Exception e){problem=!Thread.currentThread().isInterrupted();}
            final boolean error=problem;ui.post(()->{if(!closed){done=true;failed=error;schedule();}});
        });
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(int size,int color,boolean bold){
        TextView t=new TextView(getContext());t.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);return t;
    }
    private GradientDrawable shape(int color,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(8));if(border!=0)d.setStroke(dp(2),border);return d;}
    private StateListDrawable background(int normal,boolean selected){
        StateListDrawable d=new StateListDrawable();d.addState(new int[]{android.R.attr.state_focused},shape(0xff48414e,ACCENT));
        if(selected)d.addState(new int[]{android.R.attr.state_selected},shape(0xff48414e,ACCENT));d.addState(new int[]{},shape(normal,0));return d;
    }
    private TextView button(LinearLayout row,String label,Runnable click){
        TextView t=text(14,PAPER,true);t.setText(label);t.setFocusable(true);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),0,dp(10),0);t.setBackground(background(0xff25303a,false));
        t.setOnClickListener(v->click.run());LayoutParams lp=new LayoutParams(-2,dp(31));lp.rightMargin=dp(5);row.addView(t,lp);return t;
    }
    private String when(Program p){return Catalog.format(p.start,"dd/MM  ·  HH:mm",EpgClock.forProgram(p,getContext()));}
    private String logo(Series s){if(!s.newest().art.isEmpty())return s.newest().art;for(Item f:s.channel.feeds)if(f.logo.startsWith("http"))return f.logo;return "";}
    private final class Tile extends LinearLayout{
        final TextView channel,title,time;
        Tile(){super(ReplayShelf.this.getContext());setOrientation(VERTICAL);setGravity(Gravity.CENTER_VERTICAL);setPadding(dp(12),dp(7),dp(12),dp(7));setLayoutParams(new AbsListView.LayoutParams(-1,dp(81)));
            channel=text(12,ACCENT,true);title=text(17,PAPER,true);time=text(12,SOFT,false);for(TextView t:new TextView[]{channel,title,time})addView(t,new LayoutParams(-1,-2));}
        void bind(Series s){
            Program p=s.newest();channel.setText(s.channel.name());title.setText(p.title);
            time.setText(s.broadcasts.size()>1?s.broadcasts.size()+" שידורים   ·   "+when(p):when(p));
            setBackground(background(TONES[(s.channel.name().hashCode()&Integer.MAX_VALUE)%TONES.length],grid.hasFocus()));setContentDescription(p.title+" "+s.channel.name());
        }
    }
    private int gridPosition(){int i=grid.getSelectedItemPosition();return i>=0&&i<cards.size()?i:-1;}
    private void play(Series s,Program p){
        if(ReplayLibrary.playable(s.channel,p,System.currentTimeMillis()/1000)){actions.play(s.channel,p);return;}
        Toast.makeText(getContext(),"חלון הצפייה בשידור הסתיים",Toast.LENGTH_SHORT).show();rebuild();
    }
    private void details(Series s){
        ProgramDetails.show(getContext(),s.channel.name(),s.newest(),()->play(s,s.newest()),
                s.broadcasts.size()>1?()->open(s):null);
    }
    private void preview(Series s){
        previewed=s;Program p=s==null?null:s.newest();
        read.setVisibility(s!=null&&s.broadcasts.size()>1?VISIBLE:GONE);
        ProgramDetails.bind(episode,p==null||p.episode.equals(p.title)?"":p.episode);
        ProgramDetails.bind(description,p==null?"":p.summary);
        if(s==null){stationArt.setText("");metadata.setText("");name.setText(channels.isEmpty()?"אין ארכיון בבחירה הזאת":done?"ספריית השידורים":"אוסף את לוח השידורים…");description.setText("");logos.bind(art,"");return;}
        List<String> labels=ReplayGenres.labels(p);
        String genreLabel=TextUtils.join(", ",labels);
        if(p.categories.isEmpty()&&!labels.contains(ReplayGenres.UNKNOWN))genreLabel+=" (משוער)";
        stationArt.setText(s.channel.name());metadata.setText(s.channel.name()+"  ·  "+when(p)+"  ·  "+genreLabel);name.setText(p.title);
        logos.bind(art,logo(s));
    }
    private void open(Series s){
        List<Program> valid=new ArrayList<>();for(Program p:s.broadcasts)if(ReplayLibrary.playable(s.channel,p,System.currentTimeMillis()/1000))valid.add(p);
        if(valid.isEmpty()){Toast.makeText(getContext(),"חלון הצפייה בשידור הסתיים",Toast.LENGTH_SHORT).show();rebuild();return;}
        if(valid.size()==1){Program p=valid.get(0);ProgramDetails.show(getContext(),s.channel.name(),p,()->play(s,p),null);return;}
        String[] times=new String[valid.size()];for(int i=0;i<times.length;i++){Program p=valid.get(i);times[i]=when(p)+(p.episode.isEmpty()?"":"   ·   "+p.episode);}
        AlertDialog pick=new AlertDialog.Builder(getContext()).setTitle(s.newest().title+"   ·   OK לתקציר, לחיצה ארוכה לצפייה").setItems(times,null).create();
        pick.show();ListView airings=pick.getListView();
        airings.setOnItemClickListener((parent,v,i,id)->{
            Program p=valid.get(i);ProgramDetails.show(getContext(),s.channel.name(),p,()->{pick.dismiss();play(s,p);},null);
        });
        airings.setOnItemLongClickListener((parent,v,i,id)->{pick.dismiss();play(s,valid.get(i));return true;});
    }
    private void chooseGenre(){
        List<String> options=new ArrayList<>(genres);
        if(!genre.isEmpty()&&!options.contains(genre))options.add(genre);
        options.add(0,"כל הקטגוריות");
        int selected=genre.isEmpty()?0:options.indexOf(genre);
        AlertDialog picker=new AlertDialog.Builder(getContext()).setTitle("קטגוריית תוכנית").setSingleChoiceItems(
                options.toArray(new String[0]),selected,(dialog,index)->{
                    genre=index==0?"":options.get(index);
                    genreButton.setText(genre.isEmpty()?"קטגוריית תוכנית":genre);
                    dialog.dismiss();rebuild();
                }).setNegativeButton("ביטול",null).create();
        picker.setOnShowListener(ignored->{
            ListView choices=picker.getListView();
            choices.setFocusableInTouchMode(true);choices.requestFocus();choices.setSelection(selected);
        });
        picker.show();
    }
    private void search(){
        EditText edit=new EditText(getContext());edit.setSingleLine();edit.setHint("שם תוכנית, פרק, ערוץ או קטגוריה");edit.setText(query);edit.selectAll();
        AlertDialog d=new AlertDialog.Builder(getContext()).setTitle("חיפוש בספרייה").setView(edit).setNegativeButton("ביטול",null)
            .setNeutralButton("נקה",(a,b)->{query="";rebuild();}).setPositiveButton("חיפוש",(a,b)->{query=edit.getText().toString().trim();rebuild();}).create();
        edit.setOnEditorActionListener((v,id,e)->{d.getButton(-1).performClick();return true;});d.show();
    }
    private void byHour(){if(channels.isEmpty())return;List<String> names=new ArrayList<>();for(Channel c:channels)names.add(c.name());
        new AlertDialog.Builder(getContext()).setTitle("ארכיון לפי שעה").setItems(names.toArray(new String[0]),(d,i)->actions.hours(channels.get(i))).show();}
    private void schedule(){if(!queued){queued=true;ui.postDelayed(rebuildTask,220);}}
    private void updateStatus(){
        for(int i=0;i<dates.size();i++)dates.get(i).setTextColor(i==day?ACCENT:PAPER);
        String total=cards.size()==1?"תוכנית אחת":cards.size()+" תוכניות";status.setText(done?(cards.isEmpty()?total:total+"   ·   OK לתקציר, לחיצה ארוכה לצפייה"):total+"   ·   "+complete+"/"+channels.size()+" ערוצים");
        empty.setText(channels.isEmpty()?"בחר מדינה או קטגוריה עם ערוצי ארכיון":!done?"טוען תוכניות…":failed?"טעינת הלוח נכשלה":!query.isEmpty()||!genre.isEmpty()||day!=0?"אין תוכניות מתאימות לסינון":"אין תוכניות עם שמות בלוח. הארכיון זמין לפי שעה.");
    }
    private void rebuild(){
        if(closed)return;int request=++version;long now=System.currentTimeMillis()/1000;
        Calendar date=Calendar.getInstance();date.set(Calendar.HOUR_OF_DAY,0);date.set(Calendar.MINUTE,0);date.set(Calendar.SECOND,0);date.set(Calendar.MILLISECOND,0);long midnight=date.getTimeInMillis()/1000;
        date.add(Calendar.DATE,-1);long from=day==0?0:day==1?midnight:date.getTimeInMillis()/1000,until=day==2?midnight:now+1;
        Map<Channel,List<Program>> copy=new IdentityHashMap<>(listings);String term=query,category=genre;
        if(sorting!=null)sorting.cancel(true);sorting=sorter.submit(()->{
            Set<String> available=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            List<Series> sorted=ReplayLibrary.browse(copy,term,category,from,until,now,available);ui.post(()->{
                if(closed||request!=version)return;
                genres=new ArrayList<>(available);
                int at=Math.max(0,grid.getSelectedItemPosition());Series old=at<cards.size()?cards.get(at):null;boolean first=cards.isEmpty();
                cards=sorted;if(old!=null)for(int i=0;i<cards.size();i++)if(cards.get(i).channel==old.channel&&cards.get(i).newest().title.equals(old.newest().title)){at=i;break;}
                at=Math.min(at,cards.size()-1);adapter.notifyDataSetChanged();updateStatus();
                if(at>=0){grid.setSelection(at);if(first&&!hasFocus())grid.requestFocus();preview(cards.get(at));}else preview(null);
            });
        });
    }
    void close(){closed=true;loader.shutdownNow();sorter.shutdownNow();ui.removeCallbacksAndMessages(null);logos.close();}
}
