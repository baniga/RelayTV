package tv.relay.player;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import org.drinkless.tdlib.TdApi;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.player.DiscoveryCatalog.*;

public final class DiscoveryActivity extends Activity {
    private static final int BG=0xff0c171d, PANEL=0xff192e38, ACCENT=0xff50dfb1, INK=0xfff1f7f5, MUTED=0xffb3c8c8;
    private static final String TITLE="גילוי";
    private final ExecutorService pool=Executors.newFixedThreadPool(2);
    private final ArrayList<Page> history=new ArrayList<>();
    private final ChannelLogos posters=new ChannelLogos();
    private Future<?> job;
    private int generation;
    private DiscoveryKeys keys;
    static final String TITLE_SECTION="tv.relay.player.titleSection";
    private OpenCatalog open;
    private HebrewText hebrew;
    private TelegramAccount telegram;
    private LinearLayout shell,body;
    private GridView grid;
    private Page authPage;
    private enum AuthRoute { ENTRY, ACCOUNT, WATCH }
    private AuthRoute authRoute;
    private Bundle pendingTitle;
    private final Handler authTimer=new Handler(Looper.getMainLooper());
    private final Runnable renderAuth=this::authScreen;
    private final Runnable authListener=()->authTimer.post(renderAuth);
    private AlertDialog editor;
    private LoginField loginField;
    private EditText loginInput;
    private TdApi.AuthorizationState fieldState;
    private TdApi.AuthorizationState changePhoneFrom;
    private String previousPhone="";
    private enum LoginField { PHONE, CODE, PASSWORD }

    private static final class Card {
        final String title,sub,image;
        final Runnable action;
        Card(String t,String s,String i,Runnable a){title=t;sub=s;image=i;action=a;}
    }
    private static final class Page {
        final String title;
        String note="",qr="",credit="";TextView noteView;
        final List<Card> items=new ArrayList<>(),shortcuts=new ArrayList<>();
        Runnable searchSection,reload;
        boolean posters,branding,wide,localNote;
        final List<MediaGrid.Entry> media=new ArrayList<>();
        CatalogFilters filters;Runnable changeFilter;
        List<String> years=new ArrayList<>(),genres=new ArrayList<>();boolean sort;
        void art(String title,String sub,String image,Runnable action){media.add(new MediaGrid.Entry(title,sub,image,action));}
        int selection;
        Page(String t){title=t;}
        void add(String title,String sub,Runnable action){items.add(new Card(title,sub,"",action));}
    }
    private interface Accept<T>{void accept(T result);}
    private Page current(){return history.get(history.size()-1);}
    @Override public void onCreate(Bundle state){
        super.onCreate(state); getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        hebrew=new HebrewText(this);keys=new DiscoveryKeys(this);open=new OpenCatalog(this);
        shell=new LinearLayout(this);shell.setOrientation(1);shell.setBackgroundColor(BG);
        shell.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);shell.setPadding(dp(30),dp(17),dp(30),dp(14));tv.relay.player.Navigation.install(this,shell);
        String section=getIntent().getStringExtra(TITLE_SECTION);
        boolean titleSection="movie".equals(section)||"tv".equals(section);
        if(titleSection)browse(section,Scope.ISRAEL,"",1);
        else home();
        if(getIntent().hasExtra("homeShow")){
            homeShow(getIntent());
        }else if(Build.VERSION.SDK_INT>=26 && account()){
            Bundle target=state==null?null:state.getBundle("telegramTitle");
            if(target!=null)login(AuthRoute.WATCH,target);
            else if(state!=null&&state.getBoolean("manageTelegram"))login(AuthRoute.ACCOUNT,null);

        }
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        if(authPage!=null){
            state.putBundle("telegramTitle",pendingTitle);
            state.putBoolean("manageTelegram",authRoute==AuthRoute.ACCOUNT);
        }
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);return t;
    }
    private GradientDrawable box(int color){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(10));return g;
    }
    private void stopJob(){generation++;if(job!=null)job.cancel(true);job=null;}
    private void push(Page page){
        if(!history.isEmpty()&&grid!=null)current().selection=Math.max(0,grid.getSelectedItemPosition());
        stopJob();history.add(page);draw();
    }
    private void draw(){
        Page p=current();shell.removeAllViews();grid=null;
        TextView heading=text(p.title,27,INK);heading.setSingleLine(true);heading.setEllipsize(android.text.TextUtils.TruncateAt.END);if(p.posters)hebrew.bind(heading,p.title,"",p.title);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        if(p.searchSection==null&&p.filters==null)shell.addView(heading);
        else{
            LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);shell.addView(header);
            header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
            if(p.filters!=null)p.filters.controls(this,header,p.genres,p.years,p.sort,p.changeFilter);
            Button search=new Button(this);search.setText("חיפוש במדור");search.setTextSize(15);
            search.setOnClickListener(v->p.searchSection.run());header.addView(search);
        }
        if(getIntent().hasExtra(TITLE_SECTION) && p.searchSection!=null)
            shell.addView(text("קטלוג גילוי · זמינות הצפייה תלויה במקורות שלך",14,MUTED));
        if(!p.note.isEmpty()){
            TextView detail=text(p.note,16,MUTED);detail.setPadding(0,dp(3),0,dp(8));detail.setMaxLines(p.posters?2:5);p.noteView=detail;if(p.localNote)hebrew.bind(detail,p.note,"","התרגום לעברית אינו זמין כרגע");
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);shell.addView(detail);
        }
        EditText firstField=null;
        if(p==authPage && loginField!=null)firstField=drawLoginField();
        body=new LinearLayout(this);body.setOrientation(0);shell.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        if(!p.qr.isEmpty())body.addView(qr(p.qr),new LinearLayout.LayoutParams(dp(175),dp(175)));
        if(p.branding){
            ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.tmdb);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            shell.addView(logo,new LinearLayout.LayoutParams(dp(95),dp(17)));
            shell.addView(text("This product uses the TMDB API but is not endorsed or certified by TMDB.",10,MUTED));
        }
        if(p.posters){
            body.setOrientation(1);
            if(!p.items.isEmpty()||!p.shortcuts.isEmpty()){
                LinearLayout actions=new LinearLayout(this);body.addView(actions);
                for(Card c:p.shortcuts)CatalogFilters.chip(actions,c.title,c.action);
                for(Card c:p.items)CatalogFilters.chip(actions,c.title,c.action);
            }
            if(!p.media.isEmpty()){
                MediaGrid cards=new MediaGrid(this,p.media,p.wide,posters,hebrew);grid=cards;body.addView(cards,new LinearLayout.LayoutParams(-1,0,1));
                cards.setOnItemLongClickListener((parent,v,i,id)->{
                    MediaGrid.Entry e=p.media.get(i);if(e.detail.isEmpty()||(!p.wide&&e.alternate.isEmpty()))return false;synopsis(e.prefix.isEmpty()?e.name:e.prefix,e.detail);return true;
                });
                cards.requestFocus();cards.setSelection(Math.min(p.selection,p.media.size()-1));
            }
            return;
        }
        if(p.items.isEmpty())return;
        GridView view=new GridView(this);grid=view;
        view.setNumColumns(p.posters?5:p==history.get(0)?3:1);
        view.setHorizontalSpacing(dp(8));view.setVerticalSpacing(dp(6));view.setPadding(dp(3),dp(4),dp(4),dp(4));
        view.setSelector(new ColorDrawable(0x00000000));body.addView(view,new LinearLayout.LayoutParams(0,-1,1));
        view.setAdapter(new BaseAdapter(){
            public int getCount(){return p.items.size();}
            public Card getItem(int i){return p.items.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View recycled,ViewGroup parent){
                Card card=getItem(i);
                LinearLayout tile=(LinearLayout)recycled;
                if(tile==null){
                    tile=new LinearLayout(DiscoveryActivity.this);tile.setOrientation(1);tile.setGravity(Gravity.CENTER_VERTICAL);
                    tile.setPadding(dp(10),dp(5),dp(10),dp(5));
                    tile.setLayoutParams(new AbsListView.LayoutParams(-1,dp(p.posters?160:p==history.get(0)?72:55)));
                    ImageView img=new ImageView(DiscoveryActivity.this);img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    tile.addView(img,new LinearLayout.LayoutParams(-1,0,1));
                    TextView name=text("",p.posters?14:17,INK);name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);tile.addView(name);
                    TextView sub=text("",12,MUTED);sub.setSingleLine(true);sub.setEllipsize(android.text.TextUtils.TruncateAt.END);tile.addView(sub);
                }
                ImageView img=(ImageView)tile.getChildAt(0);posters.bind(img,card.image);
                TextView name=(TextView)tile.getChildAt(1),sub=(TextView)tile.getChildAt(2);
                name.setText(card.title);sub.setText(card.sub);sub.setVisibility(card.sub.isEmpty()?View.GONE:View.VISIBLE);
                boolean selected=view.hasFocus()&&i==view.getSelectedItemPosition();
                tile.setBackground(box(selected?ACCENT:PANEL));
                name.setTextColor(selected?BG:INK);sub.setTextColor(selected?BG:MUTED);
                return tile;
            }
        });
        view.setOnItemClickListener((parent,v,i,id)->p.items.get(i).action.run());
        view.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){p.selection=pos;view.invalidateViews();}
            public void onNothingSelected(AdapterView<?> parent){}
        });
        int initial=p.selection;if(firstField==null)view.requestFocus();else firstField.requestFocus();view.setSelection(Math.min(initial,p.items.size()-1));
    }
    private boolean wordCode(){
        if(!(telegram.state instanceof TdApi.AuthorizationStateWaitCode))return false;
        TdApi.AuthenticationCodeInfo info=((TdApi.AuthorizationStateWaitCode)telegram.state).codeInfo;
        return info!=null && (info.type instanceof TdApi.AuthenticationCodeTypeSmsWord ||
                info.type instanceof TdApi.AuthenticationCodeTypeSmsPhrase);
    }

    private EditText drawLoginField(){
        TdApi.AuthorizationState state=telegram.state;
        boolean phone=loginField==LoginField.PHONE,pass=loginField==LoginField.PASSWORD;
        String old=loginInput!=null && fieldState==state && loginInput.getTag()==loginField
                ?loginInput.getText().toString():phone?previousPhone:"";
        fieldState=state;
        LinearLayout form=new LinearLayout(this);
        form.setGravity(Gravity.CENTER_VERTICAL);form.setPadding(0,dp(9),0,dp(11));shell.addView(form);
        EditText field=new EditText(this);loginInput=field;field.setTag(loginField);
        field.setSingleLine(true);field.setSaveEnabled(false);field.setTextSize(20);field.setTextColor(INK);
        field.setInputType(phone?InputType.TYPE_CLASS_PHONE:pass?
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD:
                wordCode()?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS:InputType.TYPE_CLASS_NUMBER);
        field.setHint(phone?"מספר כולל קידומת מדינה":pass?"סיסמת אימות דו־שלבי":"קוד הכניסה");
        if(!pass)field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setContentDescription(field.getHint());field.setText(old);if(!telegram.problem.isEmpty())field.selectAll();else field.setSelection(old.length());
        form.addView(field,new LinearLayout.LayoutParams(dp(260),dp(50)));
        Button next=new Button(this);next.setText(phone?"המשך":"אישור");next.setTextSize(16);form.addView(next);
        Runnable submit=()->{
            if(telegram.sending || current()!=authPage || field!=loginInput)return;
            String value=field.getText().toString();
            if(value.trim().isEmpty()){field.setError("יש למלא את השדה");field.requestFocus();return;}
            if(phone){
                String number=value.replaceAll("[ ()-]","");
                if(!number.matches("\\+[1-9][0-9]{5,14}")){field.setError("הזן מספר בינלאומי שמתחיל ב־+");field.requestFocus();return;}
                previousPhone=number;
                telegram.auth(new TdApi.SetAuthenticationPhoneNumber(number,null));
            }else if(pass)telegram.auth(new TdApi.CheckAuthenticationPassword(value));
            else telegram.auth(new TdApi.CheckAuthenticationCode(value.trim()));
            android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(ime!=null)ime.hideSoftInputFromWindow(field.getWindowToken(),0);
        };
        next.setOnClickListener(v->submit.run());
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        field.setOnEditorActionListener((v,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE &&
                    !(event!=null && event.getAction()==KeyEvent.ACTION_UP && event.getKeyCode()==KeyEvent.KEYCODE_ENTER))return false;
            submit.run();return true;
        });
        field.requestFocus();return field;
    }

    private ImageView qr(String value){
        ImageView v=new ImageView(this);
        try{
            BitMatrix m=new MultiFormatWriter().encode(value,BarcodeFormat.QR_CODE,300,300);
            int[] pixels=new int[90000];for(int y=0;y<300;y++)for(int x=0;x<300;x++)pixels[y*300+x]=m.get(x,y)?Color.BLACK:Color.WHITE;
            v.setImageBitmap(Bitmap.createBitmap(pixels,300,300,Bitmap.Config.ARGB_8888));
        }catch(WriterException ignored){}
        return v;
    }
    private void home(){
        Page p=new Page(TITLE);
        p.add("סדרות ישראליות","ישראל",()->browse("tv",Scope.ISRAEL,"",1));
        p.add("סרטים ישראליים","ישראל",()->browse("movie",Scope.ISRAEL,"",1));
        p.add("סדרות מהעולם","פופולרי",()->browse("tv",Scope.WORLD,"",1));
        p.add("סרטים מהעולם","פופולרי",()->browse("movie",Scope.WORLD,"",1));
        p.add("חיפוש כותר","שם בעברית או בשפת המקור",()->new AlertDialog.Builder(this).setTitle("חיפוש כותר")
                .setItems(new String[]{"סדרה","סרט","קישור או מזהה IMDb"},(d,i)->{if(i==2) input("חיפוש לפי IMDb","tt…",false,this::findImdb);else input("שם הכותר","",false,value->browse(i==0?"tv":"movie",Scope.ALL,value,1));}).show());
        p.add("חיבורים","קטלוג · Telegram",this::settings);push(p);
    }
    private void settings(){
        Page p=new Page("חיבורים");p.branding=true;
        boolean hasKey=!keys.get("tmdb").isEmpty();
        p.note=hasKey?"הקטלוג הפעיל: TMDB":"הקטלוג הפעיל: Wikidata ו־Cinemeta";
        p.add("TMDB (אופציונלי)",hasKey?"עדכון מפתח":"בחירת TMDB כמקור קטלוג",()->tmdb(this::drawSettings));
        if(hasKey)p.add("מעבר לקטלוג ללא מפתח","Wikidata · Cinemeta",()->{keys.remove("tmdb");drawSettings();});
        boolean connected = telegram != null && telegram.ready();
        p.add(connected ? "חשבון Telegram" : "התחברות ל־Telegram",
                connected ? "החשבון מחובר בטלוויזיה" : "באמצעות מספר טלפון או סריקת קוד",
                () -> login(AuthRoute.ACCOUNT, null));
        push(p);
    }
    private void drawSettings(){history.remove(history.size()-1);settings();}
    private void input(String title,String hint,boolean secret,Accept<String> done){
        input(title,hint,secret,"","המשך",done);
    }
    private void input(String title,String hint,boolean secret,String initial,String action,Accept<String> done){
        EditText edit=new EditText(this);edit.setSingleLine();edit.setHint(hint);
        edit.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        edit.setText(initial);edit.selectAll();
        editor=new AlertDialog.Builder(this).setTitle(title).setView(edit).setNegativeButton("ביטול",null).setPositiveButton(action,null).create();
        AlertDialog dialog=editor;dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{String raw=edit.getText().toString();
            if(raw.trim().isEmpty()){edit.setError("חסר ערך");return;}dialog.dismiss();done.accept(raw);});
    }
    private void tmdb(Runnable next){
        input("מפתח גישה ל־TMDB","API Key או Read Access Token",true,value->{
            try{keys.put("tmdb",value.trim());next.run();}catch(Exception e){toast("שמירת המפתח נכשלה.");}
        });
    }
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private <T>void load(Page page,Callable<T> work,Accept<T> ready){
        stopJob();int ticket=generation;page.reload=()->load(page,work,ready);page.note="טוען…";page.items.clear();page.media.clear();draw();
        job=pool.submit(()->{try{
            T result=work.call();runOnUiThread(()->{
                if(ticket!=generation||isDestroyed()||current()!=page)return;
                page.reload=null;page.note="";ready.accept(result);draw();
            });
        }catch(Exception e){runOnUiThread(()->{
            if(ticket!=generation||isDestroyed()||current()!=page)return;
            page.reload=null;String message=e.getMessage();
            page.note=message!=null&&message.matches("(?s)^[א-ת].*")?message:"טעינת הנתונים נכשלה. בדוק את החיבור ונסה שוב.";
            page.add("נסה שוב","",()->load(page,work,ready));page.add("חיבורים","",this::settings);draw();
        });}});
    }
    private DiscoveryCatalog catalog(){return new DiscoveryCatalog(keys.get("tmdb"));}
    private void browse(String kind,Scope scope,String term,int number){
        browse(kind,scope,term,number,new CatalogFilters());
    }
    private void browse(String kind,Scope scope,String term,int number,CatalogFilters filter){
        boolean publicMode=keys.get("tmdb").isEmpty(),israel=scope==Scope.ISRAEL;
        String section=kind.equals("tv")?(israel?"סדרות ישראליות":"סדרות מהעולם"):(israel?"סרטים ישראליים":"סרטים מהעולם");
        Page p=new Page(term.isEmpty()?section:scope==Scope.ALL?term:section+" · "+term);
        p.posters=true;
        if(getIntent().hasExtra(TITLE_SECTION) && number==1 && term.isEmpty()){
            p.shortcuts.add(new Card(israel?"כותרים מהעולם":"כותרים מישראל","","",()->{
                if(!history.isEmpty()&&current()==p)history.remove(history.size()-1);
                browse(kind,israel?Scope.WORLD:Scope.ISRAEL,"",1);
            }));
        }
        if(scope!=Scope.ALL){
            p.searchSection=()->input("חיפוש · "+section,"שם בעברית או בשפת המקור",false,term,"חפש",
                word->browse(kind,scope,word.trim(),1,copy(filter)));
            if(publicMode||term.isEmpty()){
                p.filters=filter;p.sort=true;
                for(String label:CatalogFilters.HE)if(publicMode||!CatalogFilters.tmdb(label,kind).isEmpty())p.genres.add(label);
                for(int y=Calendar.getInstance().get(Calendar.YEAR)+1;y>=1880;y--)p.years.add(Integer.toString(y));
                p.changeFilter=()->{p.selection=0;browsePage(p,kind,scope,term,1,filter,publicMode);};
            }
        }
        push(p);browsePage(p,kind,scope,term,number,filter,publicMode);
    }
    private static List<String> strings(JSONArray rows){
        List<String> values=new ArrayList<>();for(int i=0;i<rows.length();i++)values.add(rows.optString(i));return values;
    }
    private void browsePage(Page p,String kind,Scope scope,String term,int number,CatalogFilters filter,boolean publicMode){
        load(p,()->publicMode?open.browse(kind,scope,term.trim(),number,filter):catalog().browse(kind,scope,term.trim(),number,filter),data->{
            if(data.has("years")){p.years=strings(data.optJSONArray("years"));p.genres=strings(data.optJSONArray("labels"));}
            JSONArray results=data.optJSONArray("results");
            if(results!=null)for(int i=0;i<results.length();i++){
                JSONObject item=results.optJSONObject(i);if(item==null||value(item,"id").isEmpty())continue;
                String name=first(item,"title","name","original_title","original_name");
                String image=art(item,"poster_path","poster_url");
                p.art(name,year(item),image,()->details(kind,value(item,"id"),name));
            }
            if(p.media.isEmpty())p.note=number<data.optInt("total_pages")?"אין התאמות בעמוד הזה.":"לא נמצאו כותרים.";
            int next=data.optInt("next_page",number<Math.min(500,data.optInt("total_pages"))?number+1:0);
            String browseYear=value(data,"browse_year");
            if(!browseYear.isEmpty())p.note=p.media.isEmpty()?"אין כותרים תואמים לשנת "+browseYear:browseYear;
            if(next>0)p.add(!browseYear.isEmpty()&&next-number>1?"המשך לשנה הבאה ברשימה":"העמוד הבא","",()->browse(kind,scope,term,next,copy(filter)));
        });
    }
    private static CatalogFilters copy(CatalogFilters in){CatalogFilters out=new CatalogFilters();out.genre=in.genre;out.year=in.year;out.order=in.order;return out;}
    private static String art(JSONObject row,String... keys){
        String path=first(row,keys);return path.startsWith("/")?"https://image.tmdb.org/t/p/w342"+path:path;
    }
    private void synopsis(String title,String description){
        TextView full=text("",18,INK);full.setPadding(dp(20),dp(12),dp(20),dp(12));
        hebrew.bind(full,description,"","התרגום לעברית אינו זמין כרגע");ScrollView scroll=new ScrollView(this);scroll.addView(full);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(scroll).setPositiveButton("סגור",null).show();
        if(HebrewText.needs(title))dialog.setTitle("תקציר");
    }
    private void findImdb(String input){
        String id=imdbInput(input);
        if(id.isEmpty()){toast("הזן מזהה tt או קישור לעמוד כותר ב־IMDb.");return;}
        boolean publicMode=keys.get("tmdb").isEmpty();
        Page p=new Page("חיפוש לפי IMDb");push(p);
        load(p,()->publicMode?open.byImdb(id):catalog().byImdb(id),response->{
            for(String kind:new String[]{"movie","tv"}){
                JSONArray items=response.optJSONArray(kind+"_results");
                if(items==null)continue;
                for(int i=0;i<items.length();i++){
                    JSONObject item=items.optJSONObject(i);if(item==null)continue;
                    String name=first(item,"title","name","original_title","original_name");
                    p.add(name,year(item),()->details(kind,value(item,"id"),name));
                }
            }
            if(p.items.isEmpty())p.note="לא נמצא סרט או סדרה עבור מזהה IMDb זה.";
        });
    }
    private void homeShow(Intent intent){
        try{
            SeriesSchedule.Show show=new SeriesSchedule.Show(new JSONObject(intent.getStringExtra("homeShow")));
            showEpisodes(show,intent.getIntExtra("season",0),intent.getIntExtra("episode",0));
        }catch(JSONException invalid){toast("פרטי הסדרה אינם זמינים.");}
    }
    private void showEpisodes(SeriesSchedule.Show show,int featuredSeason,int featuredEpisode){
        Page p=new Page(show.name());p.posters=true;
        if(featuredSeason>0&&featuredEpisode>0)p.shortcuts.add(new Card("עונה "+featuredSeason+" · פרק "+featuredEpisode,"","",
            ()->sources(show.name(),show.get("name"),featuredSeason,featuredEpisode)));
        if(!show.get("imdb").isEmpty())p.shortcuts.add(new Card("IMDb","","",()->imdbPage(show.get("imdb"))));
        push(p);
        load(p,()->SeriesSchedule.array("shows/"+show.id()+"/episodes"),episodes->{
            Map<Integer,List<MediaGrid.Entry>> seasons=new TreeMap<>(Collections.reverseOrder());String today=SeriesSchedule.day(0);
            for(int i=0;i<episodes.length();i++){
                JSONObject e=episodes.optJSONObject(i);if(e==null)continue;String date=value(e,"airdate");
                int season=e.optInt("season"),episode=e.optInt("number");if(season<0||episode<1||date.compareTo(today)>0)continue;
                String image=art(e.optJSONObject("image"),"medium","original");if(image.isEmpty())image=show.get("poster");
                String desc=android.text.Html.fromHtml(first(e,"summary_he","summary")).toString().trim();
                seasons.computeIfAbsent(season,k->new ArrayList<>()).add(new MediaGrid.Entry(HebrewText.episodeName(first(e,"name_he","name"),episode),
                    desc.isEmpty()?SeriesSchedule.display(date):desc,image,"פרק "+episode,()->sources(show.name(),show.get("name"),season,episode)));
            }
            for(Map.Entry<Integer,List<MediaGrid.Entry>> entry:seasons.entrySet()){
                List<MediaGrid.Entry> eps=entry.getValue();String season=seasonName(entry.getKey());
                p.art(season,eps.size()+" פרקים",eps.get(0).image,()->{
                    Page page=new Page(show.name()+" · "+season);page.wide=true;page.posters=true;page.media.addAll(eps);push(page);
                });
            }
            if(p.media.isEmpty())p.note="עדיין אין פרקים עם תאריך שידור.";
        });
    }
    private static String seasonName(int n){return n==0?"פרקים מיוחדים":"עונה "+n;}
    private void details(String kind,String id,String name){
        Page p=new Page(name);push(p);
        load(p,()->id.startsWith("tt")?open.detail(kind,id):catalog().get(kind+"/"+id,"append_to_response","external_ids"),item->{
            p.localNote=true;p.posters=kind.equals("tv");p.note=first(item,"overview_he","overview");String original=first(item,"original_title","original_name");
            if(kind.equals("movie"))p.add("חיפוש מקורות בטלגרם",year(item),()->sources(name,original,-1,-1));
            else{
                JSONArray seasons=item.optJSONArray("seasons");
                if(seasons!=null)for(int i=0;i<seasons.length();i++){
                    JSONObject s=seasons.optJSONObject(i);if(s==null||s.optInt("season_number",-1)<0)continue;
                    int n=s.optInt("season_number");
                    String own=art(s,"poster_path","poster_url");String cover=own.isEmpty()?art(item,"poster_path","poster_url"):own;
                    String count=s.optInt("episode_count")+" פרקים",summary=first(s,"overview_he","overview");
                    MediaGrid.Entry entry=new MediaGrid.Entry(seasonName(n),summary.isEmpty()?count:summary,cover,()->season(id,name,original,n,cover));
                    entry.alternate=count;p.media.add(entry);
                }
            }
            if(kind.equals("tv")&&p.media.isEmpty()){
                p.add("בחירת פרק לפי מספר","רשימת הפרקים אינה זמינה",()->input("עונה ופרק","לדוגמה 2x3",false,v->{
                    java.util.regex.Matcher m=java.util.regex.Pattern.compile("([0-9]{1,3})[xX×]([0-9]{1,4})").matcher(v.trim());
                    if(m.matches()&&Integer.parseInt(m.group(2))>0)sources(name,original,Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)));
                    else toast("הזן מספר עונה, x ומספר פרק.");
                }));
            }
            String imdbId=imdb(item);
            if(!imdbId.isEmpty())p.add("IMDb",original,()->imdbPage(imdbId));
            String article=id.startsWith("tt")?open.article(id):"";
            if(!p.note.isEmpty()||!article.isEmpty())p.add("תקציר מלא","",()->showSummary(p,name));
            if(!article.isEmpty()&&(p.note.isEmpty()||HebrewText.needs(p.note)))pool.submit(()->{
                try{String he=open.hebrewIntro(article);
                    if(!he.isEmpty())runOnUiThread(()->{
                        if(isDestroyed())return;p.note=he;p.credit=article;
                        if(current()==p && p.noteView!=null)hebrew.bind(p.noteView,he,"","");
                    });
                }catch(Exception ignored){}
            });
        });
    }
    private void showSummary(Page p,String name){
        if(p.credit.isEmpty()){synopsis(name,p.note.isEmpty()?"אין תקציר זמין כרגע":p.note);return;}
        new AlertDialog.Builder(this).setTitle("תקציר").setMessage(p.note+"\n\nמתוך ויקיפדיה העברית · CC BY-SA")
            .setPositiveButton("סגור",null).setNeutralButton("הערך והקרדיטים",(dialog,which)->{
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://he.wikipedia.org/wiki/"+Uri.encode(p.credit))));}
                catch(ActivityNotFoundException e){Page article=new Page("ויקיפדיה העברית");article.qr="https://he.wikipedia.org/wiki/"+Uri.encode(p.credit);push(article);}
            }).show();
    }
    private void imdbPage(String id){
        String address="https://www.imdb.com/title/"+id+"/";
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));}
        catch(ActivityNotFoundException e){Page p=new Page("IMDb");p.note="סרוק בטלפון כדי לפתוח את עמוד הכותר.";p.qr=address;push(p);}
    }
    private void season(String id,String name,String original,int season,String cover){
        Page p=new Page(name+" · "+seasonName(season));p.wide=true;p.posters=true;push(p);
        load(p,()->id.startsWith("tt")?open.season(id,season):catalog().get("tv/"+id+"/season/"+season),data->{
            JSONArray episodes=data.optJSONArray("episodes");
            if(episodes!=null)for(int i=0;i<episodes.length();i++){
                JSONObject ep=episodes.optJSONObject(i);if(ep==null)continue;int n=ep.optInt("episode_number",-1);if(n<0)continue;
                String still=art(ep,"still_path","thumbnail");
                String label=HebrewText.episodeName(first(ep,"name_he","name"),n);String desc=first(ep,"overview_he","overview");
                String aired=SeriesSchedule.display(value(ep,"air_date").split("T")[0]);
                MediaGrid.Entry entry=new MediaGrid.Entry(label,desc.isEmpty()?aired:desc,still.isEmpty()?cover:still,"פרק "+n,()->sources(name,original,season,n));
                entry.alternate=aired;entry.backupImage=cover;p.media.add(entry);
            }
            if(p.media.isEmpty())p.note="טרם פורסמה רשימת פרקים לעונה הזו.";
        });
    }
    private void sources(String name,String original,int season,int episode){
        Bundle target=new Bundle();target.putString("name",name);target.putString("original",original);
        target.putInt("season",season);target.putInt("episode",episode);
        if(!account())return;
        if(telegram.ready())searchTitle(target);else login(AuthRoute.WATCH,target);
    }
    private void searchTitle(Bundle target){
        String name=target.getString("name");
        LinkedHashSet<String> terms=new LinkedHashSet<>(Arrays.asList(name,target.getString("original","")));terms.remove("");
        results(name,terms,terms,target.getInt("season"),target.getInt("episode"));
    }
    private void results(String name,Collection<String> terms,Collection<String> titles,int season,int episode){
        Page p=new Page(season<0?name:name+" · עונה "+season+" · פרק "+episode);push(p);
        load(p,()->telegram.search(terms,titles,season,episode),hits->{
            p.note=hits.isEmpty()?"לא נמצאו קובצי וידאו תואמים בקבוצות ובערוצים שלך.":"בחר מקור לצפייה";
            for(TelegramAccount.Hit hit:hits){
                String file=hit.label.isEmpty()?hit.caption:hit.label;
                p.add(file.isEmpty()?name:file,hit.chat,()->play(name,hit));
            }
            p.add("שינוי מילות החיפוש","",()->input("מילות חיפוש בטלגרם","שם חלופי או שם קובץ",false,
                    query->results(name,Collections.singleton(query.trim()),titles,season,episode)));
        });
    }
    private void play(String name,TelegramAccount.Hit hit){
        Bundle option=new Bundle();option.putString("url","relaytg://message/"+hit.chatId+"/"+hit.messageId);
        ArrayList<Bundle> options=new ArrayList<>();options.add(option);
        startActivity(new Intent(this,WatchActivity.class).putExtra("title",name).putParcelableArrayListExtra("options",options));
    }
    private boolean account(){
        try{telegram=TelegramAccount.get(this);return true;}
        catch(Exception e){toast(e.getMessage());return false;}
    }
    private void login(AuthRoute route,Bundle target){
        if(!account())return;
        authRoute=route;pendingTitle=target;
        authPage=new Page(route==AuthRoute.ACCOUNT?"חשבון Telegram":"חיבור Telegram לצפייה");
        push(authPage);
        telegram.listener=authListener;
        authScreen();
    }
    private void detachAuth(){
        authTimer.removeCallbacksAndMessages(null);
        if(telegram!=null && telegram.listener==authListener)telegram.listener=null;
        if(editor!=null && editor.isShowing())editor.dismiss();
        pendingTitle=null;authPage=null;authRoute=null;loginInput=null;fieldState=null;loginField=null;changePhoneFrom=null;previousPhone="";
    }
    private void leaveAuth(){
        history.remove(history.size()-1);
        detachAuth();draw();
    }
    private void authScreen(){
        if(isDestroyed()||isFinishing()||history.isEmpty()||current()!=authPage)return;
        authTimer.removeCallbacks(renderAuth);
        Page p=authPage;p.items.clear();p.qr="";p.note="";loginField=null;
        TdApi.AuthorizationState s=telegram.state;
        if(s!=changePhoneFrom)changePhoneFrom=null;
        if(s instanceof TdApi.AuthorizationStateClosed){
            if(telegram.listener==authListener)telegram.listener=null;
            if(!account())return;
            telegram.listener=authListener;s=telegram.state;
        }
        if(s instanceof TdApi.AuthorizationStateReady){
            if(authRoute!=AuthRoute.ACCOUNT){
                Bundle target=pendingTitle;leaveAuth();
                if(target!=null)searchTitle(target);
                return;
            }
            p.note="החשבון מחובר. בבחירת סרט או פרק Relay TV תחפש בקבוצות ובערוצים שלך.";
            p.add("ניתוק החשבון מהטלוויזיה","",()->new AlertDialog.Builder(this).setMessage("לנתק את חשבון Telegram מהטלוויזיה?")
                    .setNegativeButton("ביטול",null).setPositiveButton("ניתוק",(d,i)->telegram.auth(new TdApi.LogOut())).show());
        }else if(telegram.sending){
            p.note="ממתין לתשובה מ־Telegram…";
        }else if(s instanceof TdApi.AuthorizationStateWaitTdlibParameters){
            if(!telegram.hasCredentials()){
                p.note="חיבור חשבון Telegram עדיין אינו זמין בגרסה הזו.";
                p.add("חזרה", "", this::leaveAuth);
            }else if(!telegram.problem.isEmpty()){
                p.add("נסה שוב","",telegram::configure);
            }else p.note="טוען את החשבון השמור…";
        }else if(s instanceof TdApi.AuthorizationStateWaitPhoneNumber || (s!=null && s==changePhoneFrom)){
            p.note="הזן את מספר הטלפון של חשבון Telegram שלך, כולל קידומת המדינה.";
            loginField=LoginField.PHONE;
            p.add("הצגת קוד לקישור הטלוויזיה","סריקה דרך Telegram בטלפון",()->telegram.auth(new TdApi.RequestQrCodeAuthentication(new long[0])));

        }else if(s instanceof TdApi.AuthorizationStateWaitOtherDeviceConfirmation){
            p.qr=((TdApi.AuthorizationStateWaitOtherDeviceConfirmation)s).link;
            p.note="בטלפון פתח Telegram › הגדרות › מכשירים › קישור מכשיר. סרוק את הקוד ואשר את קישור הטלוויזיה.";
            p.add("מעבר לחיבור במספר טלפון","",()->telegram.auth(new TdApi.Close()));
        }else if(s instanceof TdApi.AuthorizationStateWaitCode){
            TdApi.AuthenticationCodeInfo info=((TdApi.AuthorizationStateWaitCode)s).codeInfo;
            loginField=LoginField.CODE;
            if(info!=null && info.type instanceof TdApi.AuthenticationCodeTypeTelegramMessage)
                p.note="פתח את השיחה עם Telegram בטלפון והזן כאן את הקוד שהתקבל.";
            else if(info!=null && (info.type instanceof TdApi.AuthenticationCodeTypeSms || wordCode()))
                p.note="הזן את קוד הכניסה שקיבלת ב־SMS.";
            else p.note="הזן את קוד הכניסה שקיבלת מ־Telegram.";

            if(info!=null && info.nextType!=null){
                long delay=telegram.stateSince+1000L*info.timeout-SystemClock.elapsedRealtime();
                if(delay<=0)p.add("בקשת קוד נוסף","",this::resend);
                else authTimer.postDelayed(renderAuth,delay+100);
            }
            p.add("שינוי מספר הטלפון","",this::phoneLogin);
        }else if(s instanceof TdApi.AuthorizationStateWaitPassword){
            p.note="בחשבון שלך מופעל אימות דו־שלבי.";
            loginField=LoginField.PASSWORD;
        }else if(s instanceof TdApi.AuthorizationStateWaitEmailAddress){
            p.add("כתובת דוא״ל לאימות","",()->input("דוא״ל","",false,v->telegram.auth(new TdApi.SetAuthenticationEmailAddress(v.trim()))));
        }else if(s instanceof TdApi.AuthorizationStateWaitEmailCode){
            p.add("קוד אימות בדוא״ל","",()->input("קוד שהגיע בדוא״ל","",true,v->telegram.auth(new TdApi.CheckAuthenticationEmailCode(new TdApi.EmailAddressAuthenticationCode(v.trim())))));
            p.add("בקשת קוד נוסף","",this::resend);
        }else if(s instanceof TdApi.AuthorizationStateWaitRegistration || s instanceof TdApi.AuthorizationStateWaitPremiumPurchase){
            p.note="החשבון דורש פעולה נוספת. השלם אותה באפליקציית Telegram בטלפון.";
            p.add("בחירת חשבון אחר","",this::phoneLogin);
        }else p.note="טוען את החיבור לטלגרם…";
        if(!telegram.problem.isEmpty()){
            p.note=telegram.problem+(p.note.isEmpty()?"":"\n"+p.note);
        }
        draw();
    }
    private void resend(){telegram.auth(new TdApi.ResendAuthenticationCode(new TdApi.ResendCodeReasonUserRequest()));}
    private void phoneLogin(){
        changePhoneFrom=telegram.state;authScreen();
    }
    @Override public void onBackPressed(){
        if(history.size()<=1 || (history.size()==2 && getIntent().hasExtra("homeShow"))){super.onBackPressed();return;}
        stopJob();if(current()==authPage)detachAuth();
        history.remove(history.size()-1);
        if(current().reload!=null)current().reload.run();else draw();
    }
    @Override public void onDestroy(){
        detachAuth();
        stopJob();pool.shutdownNow();posters.close();hebrew.close();super.onDestroy();
    }
}
