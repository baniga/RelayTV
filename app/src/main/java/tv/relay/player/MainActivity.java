package tv.relay.player;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.player.Catalog.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff0c171d, PANEL=0xff14252d, TEXT=0xfff1f7f5, MUTED=0xffa7bbb6, MINT=0xff50dfb1;
    private static final String SOURCES="מקורות צפייה";
    private final List<Source> sources=new ArrayList<>();
    private final ArrayList<Page> stack=new ArrayList<>();
    private final ExecutorService worker=Executors.newCachedThreadPool();
    private Future<?> running;private int generation,selected;private Provider provider;
    private SeriesHome seriesHome;
    private LinearLayout collection;
    private MediaGrid mediaGrid;
    private final ChannelLogos covers=new ChannelLogos();
    private HebrewText hebrew;
    private ListView list;private LinearLayout area,rail;private TextView title,description;
    private CharSequence[] importModes={"קישור M3U או JSON","חשבון Xtream Codes","קובץ M3U או JSON","קישור M3U בלבד"};
    private static final class Row {
        final String text,detail;final Runnable action;Runnable more;
        Row(String t,String d,Runnable a){text=t;detail=d;action=a;}
    }
    private static final class Page {
        final String title,info;final List<Row> rows;int pos;ChannelBrowser browser;ReplayShelf shelf;
        List<MediaGrid.Entry> media;boolean wide,facets;CatalogFilters filter=new CatalogFilters();
        Page(String t,String i,List<Row> r){title=t;info=i;rows=r;}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        try{
            JSONArray a=new JSONArray(getPreferences(0).getString("sources","[]"));
            for(int i=0;i<a.length();i++)sources.add(Source.restore(a.getJSONObject(i)));
        }catch(JSONException ignored){}
        selected=getPreferences(0).getInt("selected",0);if(selected<0||selected>=sources.size())selected=0;
        if(!sources.isEmpty())provider=new Provider(this,sources.get(selected));
        hebrew=new HebrewText(this);layout();home();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasCategory(Intent.CATEGORY_HOME)) home();
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView label(String t,float size,int color){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);return v;
    }
    private void bold(TextView v){v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));}
    private GradientDrawable box(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private StateListDrawable focus(boolean selection){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{selection?android.R.attr.state_selected:android.R.attr.state_focused},box(MINT,8));
        states.addState(new int[]{android.R.attr.state_pressed},box(MINT,8));
        states.addState(new int[]{},box(selection?PANEL:Color.TRANSPARENT,8));return states;
    }
    private void layout(){
        LinearLayout shell=new LinearLayout(this);shell.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);shell.setBackgroundColor(BG);
        shell.setPadding(dp(32),dp(22),dp(32),dp(22));setContentView(shell);
        area=new LinearLayout(this);area.setOrientation(1);area.setPadding(0,0,dp(22),0);
        shell.addView(area,new LinearLayout.LayoutParams(0,-1,1));
        title=label("",30,TEXT);bold(title);title.setMaxLines(1);title.setEllipsize(android.text.TextUtils.TruncateAt.END);area.addView(title);
        description=label("",15,MUTED);description.setPadding(0,dp(3),0,dp(13));area.addView(description);
        list=new ListView(this);list.setId(View.generateViewId());list.setDivider(new ColorDrawable(BG));list.setDividerHeight(dp(4));
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));list.setDrawSelectorOnTop(false);list.setItemsCanFocus(false);
        list.setCacheColorHint(Color.TRANSPARENT);area.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnItemClickListener((p,v,pos,id)->{if(!stack.isEmpty()&&pos<current().rows.size())current().rows.get(pos).action.run();});
        list.setOnItemLongClickListener((parent,v,pos,id)->{
            if(stack.isEmpty()||pos>=current().rows.size())return false;
            Runnable more=current().rows.get(pos).more;if(more==null)return false;more.run();return true;
        });
        list.setOnFocusChangeListener((v,f)->list.invalidateViews());
        rail=new LinearLayout(this);rail.setOrientation(1);rail.setPadding(dp(6),dp(12),0,dp(8));
        shell.addView(rail,0,new LinearLayout.LayoutParams(dp(160),-1));
        TextView brand=label("Relay TV",21,MINT);brand.setSingleLine(true);bold(brand);brand.setGravity(Gravity.CENTER);rail.addView(brand);
        View gap=new View(this);rail.addView(gap,new LinearLayout.LayoutParams(1,dp(18)));
        nav("בית",R.drawable.nav_home,this::home);
        for(String kind:new String[]{LIVE,MOVIES,SERIES})nav(kind,LIVE.equals(kind)?R.drawable.nav_live:MOVIES.equals(kind)?R.drawable.nav_movies:R.drawable.nav_series,()->section(kind));
        nav("גילוי",R.drawable.nav_discover,this::discovery);
        nav("מקורות",R.drawable.nav_sources,this::sourcePage);
        seriesHome=new SeriesHome(this,item->startActivity(new Intent(this,DiscoveryActivity.class)
                .putExtra("homeShow",item.data.toString()).putExtra("airdate",item.date)
                .putExtra("season",item.season).putExtra("episode",item.episode)));
        area.addView(seriesHome,new LinearLayout.LayoutParams(-1,-1));
    }
    private void nav(String t,int icon,Runnable action){
        TextView v=label(t,15,TEXT);v.setSingleLine(true);v.setPadding(dp(5),0,dp(8),0);
        v.setCompoundDrawablesWithIntrinsicBounds(0,0,icon,0);v.setCompoundDrawablePadding(dp(8));
        v.setFocusable(true);v.setClickable(true);v.setBackground(focus(false));
        v.setOnFocusChangeListener((w,f)->{
            v.setTextColor(f?BG:TEXT);v.getCompoundDrawables()[2].setTint(f?BG:MUTED);
            v.animate().translationX(f?-dp(2):0).setDuration(140).start();
        });
        v.setOnClickListener(w->action.run());rail.addView(v,new LinearLayout.LayoutParams(-1,dp(39)));
    }
    private void save(){
        try{
            JSONArray a=new JSONArray();for(Source s:sources)a.put(s.json());
            getPreferences(0).edit().putString("sources",a.toString()).putInt("selected",selected).apply();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    private String lineupCategory="",lineupSearch="";
    private List<Channels.Channel> lineup=Collections.emptyList();
    private Page current(){return stack.get(stack.size()-1);}
    private void cancel(){generation++;if(running!=null)running.cancel(true);running=null;}
    private void clear(){cancel();for(Page p:stack){if(p.browser!=null){area.removeView(p.browser);p.browser.close();}if(p.shelf!=null){area.removeView(p.shelf);p.shelf.close();}}stack.clear();lineup=Collections.emptyList();}
    private void push(String t,String info,List<Row> rows){
        if(!stack.isEmpty())current().pos=Math.max(0,current().media!=null&&mediaGrid!=null?mediaGrid.getSelectedItemPosition():current().browser!=null?current().browser.grid.getSelectedItemPosition():list.getSelectedItemPosition());
        stack.add(new Page(t,info,rows));draw();
    }
    private void replace(String t,String info,List<Row> rows){if(!stack.isEmpty())stack.remove(stack.size()-1);stack.add(new Page(t,info,rows));draw();}
    private List<Row> rows(Row... r){return new ArrayList<>(Arrays.asList(r));}
    private Row row(String t,String d,Runnable action){return new Row(t,d,action);}
    private void draw(){
        Page page=current();
        if(collection!=null){area.removeView(collection);collection=null;mediaGrid=null;}
        if(page.media!=null){drawMedia(page);return;}
        boolean landing=page.title.equals("בית");View custom=landing?seriesHome:page.browser!=null?page.browser:page.shelf;boolean catalog=custom!=null;
        for(int i=0;i<area.getChildCount();i++){View v=area.getChildAt(i);v.setVisibility(catalog?(v==custom?View.VISIBLE:View.GONE):(v==seriesHome||v instanceof ChannelBrowser||v instanceof ReplayShelf?View.GONE:View.VISIBLE));}
        rail.setVisibility(catalog&&!landing?View.GONE:View.VISIBLE);
        rail.getLayoutParams().width=dp(landing?125:160);rail.requestLayout();area.setPadding(0,0,catalog?0:dp(22),0);
        if(landing){seriesHome.refresh();seriesHome.requestFocus();return;}
        if(catalog){if(page.browser!=null)page.browser.restoreFocus(page.pos);return;}
        title.setText(page.title);description.setText(page.info);
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return page.rows.size();}public Row getItem(int i){return page.rows.get(i);}public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                LinearLayout line=(LinearLayout)old;
                if(line==null){
                    line=new LinearLayout(MainActivity.this);line.setOrientation(1);line.setGravity(Gravity.CENTER_VERTICAL);
                    line.setMinimumHeight(dp(54));line.setPadding(dp(16),dp(5),dp(16),dp(5));line.setBackground(focus(true));
                    for(int size:new int[]{18,13}){
                        TextView v=label("",size,TEXT);v.setSingleLine(true);v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        v.setDuplicateParentStateEnabled(true);
                        v.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected},{}},new int[]{BG,size==18?TEXT:MUTED}));
                        line.addView(v);
                    }
                }
                Row r=getItem(i);((TextView)line.getChildAt(0)).setText(r.text);TextView sub=(TextView)line.getChildAt(1);
                sub.setText(r.detail);sub.setVisibility(r.detail.isEmpty()?View.GONE:View.VISIBLE);return line;
            }
        });
        if(!page.rows.isEmpty()){list.requestFocus();list.setSelection(Math.min(page.pos,page.rows.size()-1));}
    }
    private void discovery(){startActivity(new Intent(this,DiscoveryActivity.class));}
    private void home(){
        clear();push("בית","",rows());
    }
    @Override protected void onResume(){super.onResume();if(seriesHome!=null&&seriesHome.isShown())seriesHome.refresh();}
    private void sourcePage(){
        clear();List<Row> r=rows(row("הוספת מקור","קישור, חשבון או קובץ",this::addMenu));
        for(int i=0;i<sources.size();i++){final int index=i;Source s=sources.get(i);r.add(row(s.name,(i==selected?"פעיל   ·   ":"")+(s.xc()?"Xtream Codes":"M3U"),()->sourceActions(index)));}
        push(SOURCES,"בחר מקור כדי להפעיל או להסיר אותו.",r);
    }
    private void sourceActions(int i){
        Source s=sources.get(i);new AlertDialog.Builder(this).setTitle(s.name).setItems(new String[]{"הפעל","רענן קטלוג","הסר מקור"},(d,which)->{
            if(which==0){activate(i);return;}
            if(which==1){refreshSource(i);return;}
            new AlertDialog.Builder(this).setMessage("להסיר את "+s.name+" מהמכשיר?").setNegativeButton("ביטול",null)
                    .setPositiveButton("הסר",(dlg,k)->{removeSource(i);}).show();
        }).show();
    }
    void removeSource(int i){
        Source s=sources.get(i);
        sources.remove(i);
        CatalogueStore removed=new CatalogueStore(getFilesDir(),s);
        boolean shared=false;
        for(Source remaining:sources)if(new CatalogueStore(getFilesDir(),remaining).dir.equals(removed.dir)){shared=true;break;}
        if(!shared)PhoneCatalog.clearCache(worker,removed);
        if(!s.local.isEmpty())new File(getFilesDir(),s.local).delete();
        if(i<selected)selected--;
        selected=Math.max(0,Math.min(selected,sources.size()-1));
        save();provider=sources.isEmpty()?null:new Provider(this,sources.get(selected));sourcePage();
    }
    List<Source> phoneSources(){return sources;}
    int phoneSelected(){return selected;}
    void phoneActivate(int i){activate(i);}
    void phoneRefresh(int i){refreshSource(i);}
    void phoneAppend(List<Source> items){append(items);}
    void phoneSave(){save();}
    private void refreshSource(int i){
        Source old=sources.get(i),copy;
        try{copy=Source.restore(old.json());}catch(JSONException e){msg("לא ניתן לקרוא את הגדרות המקור.");return;}
        Provider fresh=new Provider(this,copy,true);
        Set<String> favorites=new HashSet<>(copy.favorites);
        load("רענון קטלוג",()->fresh.channelIndex(favorites),index->{
            sources.set(i,copy);selected=i;provider=fresh;save();home();push(LIVE,"",rows());liveGrid(index);
        });
    }
    private void activate(int i){selected=i;provider=new Provider(this,sources.get(i));save();home();}
    private void addMenu(){
        new AlertDialog.Builder(this).setTitle("הוספת מקור").setItems(importModes,(d,i)->{
            if(i==2){Intent in=new Intent(Intent.ACTION_OPEN_DOCUMENT);in.addCategory(Intent.CATEGORY_OPENABLE);in.setType("*/*");
                try{startActivityForResult(in,11);}catch(ActivityNotFoundException e){msg("אין בורר קבצים במכשיר. ניתן להדביק קישור או JSON.");}}
            else form(i==1,i==3);
        }).show();
    }
    private EditText field(LinearLayout form,String hint,boolean secret){
        EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setTextSize(17);
        e.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        form.addView(e);SourceFormKeys.prepare(form,e);return e;
    }
    private void form(boolean xc,boolean forceM3u){
        LinearLayout f=new LinearLayout(this);f.setOrientation(1);f.setPadding(dp(20),dp(6),dp(20),dp(6));
        EditText address=field(f,xc?"כתובת השרת כולל http או https":forceM3u?"כתובת רשימת M3U":"הדבק קישור או JSON",false);
        if(!xc){address.setSingleLine(false);address.setMaxLines(3);}
        EditText user=xc?field(f,"שם משתמש",false):null,pass=xc?field(f,"סיסמה",true):null;
        EditText name=field(f,"שם לתצוגה (אופציונלי)",false);
        ScrollView scroll=new ScrollView(this);scroll.addView(f);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(xc?"חשבון Xtream Codes":"הוספת רשימה").setView(scroll)
                .setNegativeButton("ביטול",null).setPositiveButton("שמירה",null).create();
        dialog.show();dialog.getButton(-1).setOnClickListener(v->{
            try{
                String s=address.getText().toString().trim(),n=name.getText().toString().trim();
                List<Source> imported=xc?Collections.singletonList(account(s,user.getText().toString().trim(),pass.getText().toString(),n)):links(s,n);
                if(forceM3u)for(Source x:imported){x.base="";x.user="";x.pass="";}
                dialog.dismiss();append(imported);
            }catch(Exception e){address.setError("בדוק את הכתובת, פרטי החשבון או מבנה ה־JSON.");}
        });
    }
    private void append(List<Source> imported){int first=sources.size();sources.addAll(imported);activate(first);}
    private void msg(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==12&&result==RESULT_OK&&data!=null&&!stack.isEmpty()){
            int pos=data.getIntExtra("cursor",-1);
            if(pos>=0&&current().browser!=null){current().pos=pos;current().browser.restoreFocus(pos);return;}
            return;
        }
        if(request!=11||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        load("ייבוא קובץ",()->{
            try(InputStream original=getContentResolver().openInputStream(uri);BufferedInputStream in=new BufferedInputStream(original)){
                in.mark(4096);byte[] prefix=new byte[2048];int count=in.read(prefix);in.reset();
                if(count<1)throw new IOException("הקובץ ריק.");
                String head=new String(prefix,0,count,"UTF-8").replace("\uFEFF","").trim();
                if(head.startsWith("{"))return links(Provider.read(in,4*1024*1024).replace("\uFEFF",""),"");
                File file=File.createTempFile("playlist-",".m3u",getFilesDir());boolean ok=false;
                try{
                    try(FileOutputStream out=new FileOutputStream(file)){
                        byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
                    }
                    Source s=new Source();s.name="רשימה מקומית "+(sources.size()+1);s.local=file.getName();
                    try(Reader reader=new InputStreamReader(new FileInputStream(file),"UTF-8")){m3u(reader,s,"");}
                    ok=true;return Collections.singletonList(s);
                }finally{if(!ok)file.delete();}
            }
        },this::append);
    }
    private interface Done<T>{void accept(T result);}
    private <T>void load(String heading,Callable<T> work,Done<T> done){
        cancel();final int ticket=generation;push(heading,"טוען…",rows());
        running=worker.submit(()->{try{
            T value=work.call();runOnUiThread(()->{if(ticket==generation&&!isFinishing())done.accept(value);});
        }catch(Exception e){
            final String message=e instanceof IOException&&e.getMessage()!=null&&e.getMessage().matches("(?s)^[א-ת].*")?e.getMessage():"בדוק את החיבור ואת פרטי המקור.";
            runOnUiThread(()->{if(ticket==generation)replace(heading,message,rows(row("נסה שוב","",()->{
                stack.remove(stack.size()-1);load(heading,work,done);
            }),row("מקורות צפייה","",this::sourcePage)));});
        }});
    }
    private void section(String kind){
        if(provider==null){home();addMenu();return;}home();Provider p=provider;
        if(LIVE.equals(kind)){
            Set<String> favorites=new HashSet<>(p.source.favorites);
            load(kind,()->p.channelIndex(favorites),this::liveGrid);return;
        }
        load(kind,()->p.groups(kind),groups->{
            List<Row> r=rows();
            if(groups.size()>2)r.add(row("חיפוש קטגוריה","",()->{
                List<String> ids=new ArrayList<>(groups.keySet()),names=new ArrayList<>(groups.values());
                CategoryPicker.show(this,names,n->browse(p,kind,ids.get(n),names.get(n)));
            }));
            for(Map.Entry<String,String> g:groups.entrySet())r.add(row(g.getValue(),"",()->browse(p,kind,g.getKey(),g.getValue())));
            replace(kind,p.source.name+"   /   קטגוריות",r);
        });
    }
    private void browse(Provider p,String kind,String group,String heading){
        load(heading,()->p.entries(kind,group),items->{
            List<MediaGrid.Entry> rows=new ArrayList<>();
            if(SERIES.equals(kind)&&!p.isApi()){
                Map<String,List<Item>> shows=new LinkedHashMap<>();
                for(Item i:items)shows.computeIfAbsent(i.show,key->new ArrayList<>()).add(i);
                for(Map.Entry<String,List<Item>> groupItems:shows.entrySet()){
                    List<Item> eps=groupItems.getValue();String name=groupItems.getKey();
                    rows.add(titleEntry(name,eps.get(0),heading,()->seasons(name,eps,false)));
                }
            }else for(Item i:items){
                Runnable action=SERIES.equals(kind)?()->load(i.name,()->p.episodes(i),eps->seasons(i.name,eps,true)):()->play(i,i.url,i.name);
                rows.add(titleEntry(i.name,i,heading,action));
            }
            media(heading,rows,false,true,true);
        });
    }
    private MediaGrid.Entry titleEntry(String name,Item item,String category,Runnable open){
        String year=CatalogFilters.year(item.release.isEmpty()?name:item.release);
        String genres=item.genre;
        if(genres.isEmpty())for(String g:CatalogFilters.EN)if(category.toLowerCase(Locale.ROOT).contains(g.toLowerCase(Locale.ROOT)))genres=g;
        if(genres.isEmpty())for(String g:CatalogFilters.HE)if(category.contains(g))genres=g;
        String labels=android.text.TextUtils.join(" · ",CatalogFilters.genres(genres));
        MediaGrid.Entry e=new MediaGrid.Entry(name,year+(year.isEmpty()||labels.isEmpty()?"":" · ")+labels,item.logo,open);
        e.year=year;e.genres=genres;e.summary=item.plot;return e;
    }
    private void media(String heading,List<MediaGrid.Entry> rows,boolean wide,boolean facets,boolean replacing){
        if(replacing&&!stack.isEmpty())stack.remove(stack.size()-1);
        else if(!stack.isEmpty()&&mediaGrid!=null)current().pos=Math.max(0,mediaGrid.getSelectedItemPosition());
        Page page=new Page(heading,"",rows());page.media=rows;page.wide=wide;page.facets=facets;stack.add(page);draw();
    }
    private void drawMedia(Page p){
        for(int i=0;i<area.getChildCount();i++)area.getChildAt(i).setVisibility(View.GONE);
        rail.setVisibility(View.GONE);area.setPadding(0,0,0,0);
        collection=new LinearLayout(this);collection.setOrientation(1);collection.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        area.addView(collection,new LinearLayout.LayoutParams(-1,-1));
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);collection.addView(bar);
        TextView heading=label("",25,TEXT);bold(heading);heading.setSingleLine(true);heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hebrew.bind(heading,p.title,"",p.title);bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        CatalogFilters f=p.filter;List<MediaGrid.Entry> visible=new ArrayList<>();
        Set<String> genres=new TreeSet<>(),years=new TreeSet<>(Collections.reverseOrder());
        for(MediaGrid.Entry e:p.media){
            genres.addAll(CatalogFilters.genres(e.genres));if(!e.year.isEmpty())years.add(e.year);
            if(f.accepts(e.year,e.genres)&&(e.name+" "+e.prefix).toLowerCase(Locale.ROOT).contains(f.term.toLowerCase(Locale.ROOT)))visible.add(e);
        }
        Runnable refresh=()->{p.pos=0;draw();};
        if(p.facets){
            f.controls(this,bar,genres,years,true,refresh);
            if(f.order!=0)Collections.sort(visible,(a,b)->f.compare(a.year,b.year));
        }
        CatalogFilters.chip(bar,f.term.isEmpty()?"חיפוש":"חיפוש · "+f.term,()->{
            EditText q=new EditText(this);q.setSingleLine(true);q.setHint("שם לחיפוש");q.setText(f.term);q.selectAll();
            new AlertDialog.Builder(this).setTitle("חיפוש במדור").setView(q).setNegativeButton("ביטול",null)
                .setPositiveButton("הצג",(d,k)->{f.term=q.getText().toString().trim();refresh.run();}).show();
        });
        if(visible.isEmpty()){collection.addView(label("אין כותרים להצגה",17,MUTED));bar.getChildAt(1).requestFocus();return;}
        mediaGrid=new MediaGrid(this,visible,p.wide,covers,hebrew);collection.addView(mediaGrid,new LinearLayout.LayoutParams(-1,0,1));
        mediaGrid.requestFocus();mediaGrid.setSelection(Math.min(p.pos,visible.size()-1));
        mediaGrid.setOnItemLongClickListener((parent,v,i,id)->{
            MediaGrid.Entry e=visible.get(i);String plot=e.summary.isEmpty()&&p.wide?e.detail:e.summary;if(plot.isEmpty())return false;
            TextView detail=label("",18,TEXT);detail.setPadding(dp(24),dp(14),dp(24),dp(14));hebrew.bind(detail,plot,"","התרגום לעברית אינו זמין כרגע");
            ScrollView scroll=new ScrollView(this);scroll.addView(detail);
            new AlertDialog.Builder(this).setTitle(e.prefix.isEmpty()?"תקציר":e.prefix).setView(scroll).setPositiveButton("סגור",null).show();return true;
        });
    }
    private void seasons(String name,List<Item> episodes,boolean replacing){
        Map<Integer,List<Item>> groups=new TreeMap<>();
        for(Item i:episodes)groups.computeIfAbsent(integer(i.season,1),k->new ArrayList<>()).add(i);
        List<MediaGrid.Entry> seasons=new ArrayList<>();
        for(Map.Entry<Integer,List<Item>> g:groups.entrySet()){
            List<Item> items=g.getValue();List<MediaGrid.Entry> eps=new ArrayList<>();String art="";
            Collections.sort(items,(a,b)->Integer.compare(a.episode,b.episode));
            for(Item i:items){
                String code=i.name.replaceFirst("(?i)^.*?(?:S[0-9]+[ ._-]*E[0-9]+|[0-9]+x[0-9]+)\\s*[-–·:._ ]*","");
                int n=i.episode;
                if(n==0){java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i)(?:E|x)([0-9]+)").matcher(i.name);if(m.find())n=integer(m.group(1),0);}
                String prefix=n>0?"פרק "+n:"";String label=HebrewText.episodeName(code,n);
                MediaGrid.Entry ep=new MediaGrid.Entry(label,i.plot,i.logo,prefix,()->play(i,i.url,i.name));ep.backupImage=i.seasonArt;ep.alternate=CatalogFilters.year(i.release);eps.add(ep);
                if(art.isEmpty())art=i.seasonArt.isEmpty()?i.logo:i.seasonArt;
            }
            String label=g.getKey()==0?"פרקים מיוחדים":"עונה "+g.getKey();
            MediaGrid.Entry season=new MediaGrid.Entry(label,items.size()+" פרקים",art,()->media(label,eps,true,false,false));
            season.summary=items.get(0).seasonPlot;seasons.add(season);
        }
        media(name,seasons,false,false,replacing);
    }
    private void liveGrid(ChannelIndex index){
        Page page=new Page(LIVE,"",rows());
        ChannelBrowser browser=new ChannelBrowser(this,index,provider.source.favorites,new ChannelBrowser.Actions(){
            public void play(Channels.Channel c){rememberGrid(page.browser);channelPlay(c,null);}
            public void tools(Channels.Channel c){rememberGrid(page.browser);choose(c);}
            public void recordings(){openShelf(page.browser);}
            public void favoriteChanged(){save();}
            public void scopeChanged(String market,String group,boolean favorites){
                Source s=provider.source;
                if(Objects.equals(s.browseMarket,market)&&s.browseCategory.equals(group)&&s.browseFavorites==favorites)return;
                s.browseMarket=market;s.browseCategory=group;s.browseFavorites=favorites;save();
            }
            public void home(){MainActivity.this.home();}
        },index.stars);
        
        page.browser=browser;stack.set(stack.size()-1,page);
        area.addView(browser,new LinearLayout.LayoutParams(-1,-1));draw();
    }
    private void openShelf(ChannelBrowser browser){
        rememberGrid(browser);Page page=new Page("צפייה חוזרת","",rows());
        String label=!browser.category.isEmpty()?browser.market.shortLabel(browser.category):browser.market!=null?browser.market.label:
                browser.favorites?"מועדפים":!browser.query.isEmpty()?browser.query:"כל הערוצים";
        page.shelf=new ReplayShelf(this,provider,browser.archiveChannels(),label,new ReplayShelf.Actions(){
            public void play(Channels.Channel c,Program pr){channelPlay(c,pr);}
            public void hours(Channels.Channel c){days(c);}
            public void back(){onBackPressed();}
            public void scope(){
                List<String> names=new ArrayList<>();List<Runnable> picks=new ArrayList<>();
                names.add("כל הערוצים");picks.add(()->browser.choose(null,"",false));
                names.add("מועדפים");picks.add(()->browser.choose(null,"",true));
                for(ChannelIndex.Market m:browser.index.markets){
                    names.add(m.label);picks.add(()->browser.choose(m,"",false));
                    for(String g:m.groups.keySet()){names.add(m.label+" / "+m.shortLabel(g));picks.add(()->browser.choose(m,g,false));}
                }
                CategoryPicker.show(MainActivity.this,names,i->{onBackPressed();picks.get(i).run();openShelf(browser);});
            }
        });
        current().pos=Math.max(0,browser.grid.getSelectedItemPosition());stack.add(page);
        area.addView(page.shelf,new LinearLayout.LayoutParams(-1,-1));draw();
    }
    private String lineupMarket=null;
    private boolean lineupFavorites;
    private void rememberGrid(ChannelBrowser browser){
        lineup=browser.visible;lineupCategory=browser.category;lineupSearch=browser.query;
        lineupFavorites=browser.favorites;lineupMarket=browser.market==null?null:browser.market.key;
    }
    private void choose(Channels.Channel c){
        List<Row> r=rows(row("צפה בשידור חי","",()->channelPlay(c,null)),
                row("לוח שידורים",c.days>0?"בחירת תוכנית לצפייה חוזרת":"תוכניות הערוץ",()->guide(c)));
        if(c.days>0)r.add(row("ארכיון לפי שעה","בחר זמן התחלה",()->days(c)));
        r.add(row("איחוד עם ערוץ נוסף","חיפוש לפי שם",()->manualJoin(c)));
        if(!c.manualKeys.isEmpty())r.add(row("ביטול האיחוד הידני","חזרה לקבוצות שזוהו אוטומטית",()->undoJoins(c)));
        push(c.name(),c.feeds.size()+" מקורות שידור",r);
    }
    private void manualJoin(Channels.Channel current){
        EditText query=new EditText(this);query.setSingleLine(true);query.setHint("שם הערוץ הנוסף");
        new AlertDialog.Builder(this).setTitle("איחוד עם "+current.name()).setView(query).setNegativeButton("ביטול",null)
                .setPositiveButton("חפש",(d,w)->{
                    String term=Channels.key(query.getText().toString());
                    if(term.isEmpty()){msg("יש להזין שם ערוץ.");return;}
                    Provider p=provider;load("בחירת ערוץ לאיחוד",p::channels,channels->{
                        List<Row> matches=rows();
                        for(Channels.Channel other:channels)if(other!=current&&Channels.key(other.name()).contains(term))
                            matches.add(row(other.name(),other.primary().group,()->new AlertDialog.Builder(this)
                                    .setTitle("לאחד את שני הערוצים?").setMessage(current.name()+"  +  "+other.name())
                                    .setNegativeButton("ביטול",null).setPositiveButton("איחוד",(dlg,k)->{
                                        p.source.joins.put(new JSONArray().put(Channels.anchor(current.primary())).put(Channels.anchor(other.primary())));
                                        save();p.invalidateJoins();section(LIVE);
                                    }).show()));
                        if(matches.isEmpty())matches.add(row("חזרה","אין תוצאות",this::onBackPressed));
                        replace("בחירת ערוץ לאיחוד",term,matches);
                    });
                }).show();
    }
    private void undoJoins(Channels.Channel c){
        new AlertDialog.Builder(this).setMessage("לבטל את כל החיבורים הידניים בערוץ הזה?").setNegativeButton("ביטול",null)
                .setPositiveButton("בטל חיבורים",(d,k)->{
                    Source source=provider.source;JSONArray keep=new JSONArray();
                    for(int i=0;i<source.joins.length();i++){JSONArray pair=source.joins.optJSONArray(i);
                        if(pair!=null&&!c.manualKeys.contains(pair.optString(0))&&!c.manualKeys.contains(pair.optString(1)))keep.put(pair);}
                    source.joins=keep;save();provider.invalidateJoins();section(LIVE);
                }).show();
    }
    private void guide(Channels.Channel c){
        EpgClock.remember(c,provider);EpgClock.screen(this,c);
        Provider p=provider;load(c.name(),()->p.programs(c),programs->{
            long now=System.currentTimeMillis()/1000;
            List<Program> past=new ArrayList<>(),next=new ArrayList<>();
            for(Program pr:programs)if(pr.start<now)past.add(pr);else next.add(pr);
            Collections.reverse(past);past.addAll(next);List<Row> r=rows();
            for(Program pr:past){
                boolean replay=c.days>0&&pr.start<now&&pr.start>=now-c.days*86400L;
                String times=local(pr.start,"dd/MM  HH:mm")+" – "+local(pr.end,"HH:mm");
                String status=pr.start>now?"בהמשך":pr.end>now?"עכשיו":replay?"צפייה חוזרת":"שודר";
                Runnable play=replay?()->channelPlay(c,pr):null;
                Row entry=row(pr.title,times+"   ·   "+status+(pr.episode.isEmpty()?"":"   ·   "+pr.episode)+(pr.summary.isEmpty()?"":"   ·   "+pr.summary),
                        ()->ProgramDetails.show(this,c.name(),pr,play,null));
                entry.more=play;r.add(entry);
            }
            if(c.days>0)r.add(row("ארכיון לפי שעה","",()->days(c)));
            if(r.isEmpty())r.add(row("חזרה","",this::onBackPressed));
            replace(c.name(),programs.isEmpty()?"אין תוכניות זמינות בלוח השידורים":"לוח שידורים",r);
        });
    }
    private String local(long sec,String fmt){return format(sec,fmt,EpgClock.screenZone(this));}
    private void days(Channels.Channel i){
        EpgClock.remember(i,provider);EpgClock.screen(this,i);
        long now=System.currentTimeMillis()/1000,earliest=now-i.days*86400L;
        Calendar day=Calendar.getInstance(EpgClock.zone(i));day.set(Calendar.HOUR_OF_DAY,0);day.set(Calendar.MINUTE,0);day.set(Calendar.SECOND,0);day.set(Calendar.MILLISECOND,0);
        List<Row> r=rows();
        for(int n=0;n<=Math.min(i.days,366);n++){
            long begin=day.getTimeInMillis()/1000;Calendar next=(Calendar)day.clone();next.add(Calendar.DATE,1);
            long end=Math.min(now,next.getTimeInMillis()/1000);
            if(end>earliest)r.add(row(local(begin,"dd/MM/yyyy"),"",()->slots(i,begin,end,earliest,now)));
            day.add(Calendar.DATE,-1);
        }push(i.name(),"בחר יום  ·  לפי שעון הערוץ",r);
    }
    private void slots(Channels.Channel i,long begin,long end,long earliest,long now){
        List<Row> r=rows();for(long pos=begin;pos<end;pos+=1800){
            if(pos<earliest)continue;long start=pos;
            Program pr=new Program(i.name(),start,Math.min(start+3600,now),null);
            r.add(row(local(start,"HH:mm (Z)"),"עד "+local(pr.end,"HH:mm"),()->channelPlay(i,pr)));
        }
        if(r.isEmpty())r.add(row("חזרה","אין שעות זמינות ביום זה",this::onBackPressed));
        push(i.name(),local(begin,"dd/MM/yyyy")+"   /   שעת התחלה",r);
    }
    private void channelPlay(Channels.Channel c,Program pr){
        if(!lineup.contains(c)){lineup=Collections.singletonList(c);lineupCategory="";lineupSearch="";}
        LiveSession session=new LiveSession(provider,lineup,UUID.randomUUID().toString());
        ArrayList<Bundle> options=session.options(c,pr);
        if(options.isEmpty()){msg("אין מקור ארכיון זמין לשעה שנבחרה.");return;}
        LiveSession.current=session;
        Intent intent=new Intent(this,WatchActivity.class);
        intent.putExtra("session",session.token);intent.putExtra("cursor",lineup.indexOf(c));intent.putExtra("sourceIndex",selected);
        intent.putExtra("market",lineupMarket);intent.putExtra("favorites",lineupFavorites);
        intent.putExtra("category",lineupCategory);intent.putExtra("search",lineupSearch);
        intent.putExtra("anchor",Channels.anchor(c.primary()));
        intent.putExtra("broadcast",LiveSession.broadcast(pr));
        if(pr!=null)intent.putExtra("position",Math.max(0,pr.start-options.get(0).getLong("origin"))*1000);
        intent.putExtra("end",pr==null?0:Math.min(System.currentTimeMillis()/1000,pr.end));intent.putExtra("library",current().shelf!=null);
        intent.putExtra("title",pr==null?c.name():pr.title);intent.putExtra("live",pr==null);
        intent.putParcelableArrayListExtra("options",options);startActivityForResult(intent,12);
    }
    private void launch(ArrayList<Bundle> options,String title,boolean live){
        Intent intent=new Intent(this,WatchActivity.class);intent.putExtra("title",title);intent.putExtra("live",live);
        intent.putParcelableArrayListExtra("options",options);startActivity(intent);
    }
    private void play(Item i,String url,String name){
        ArrayList<Bundle> options=new ArrayList<>();options.add(LiveSession.option(i,url));launch(options,name,false);
    }
    @Override public void onBackPressed(){
        if(!stack.isEmpty()&&current().shelf!=null){ReplayShelf shelf=current().shelf;shelf.close();area.removeView(shelf);stack.remove(stack.size()-1);draw();return;}
        if(!stack.isEmpty()&&current().browser!=null){if(current().browser.back())return;
            ChannelBrowser b=current().browser;area.removeView(b);b.close();current().browser=null;}
        cancel();if(stack.size()>1){stack.remove(stack.size()-1);draw();}else if(!stack.isEmpty()&&SOURCES.equals(current().title))home();else super.onBackPressed();}
    @Override protected void onDestroy(){for(Page p:stack){if(p.browser!=null)p.browser.close();if(p.shelf!=null)p.shelf.close();}covers.close();if(hebrew!=null)hebrew.close();if(seriesHome!=null)seriesHome.close();cancel();worker.shutdownNow();super.onDestroy();}
}
