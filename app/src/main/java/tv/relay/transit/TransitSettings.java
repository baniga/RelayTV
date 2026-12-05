package tv.relay.transit;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.location.*;
import android.os.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.net.*;
import org.json.*;
import static tv.relay.transit.TransitData.*;

public final class TransitSettings extends Activity {
    static final int PAPER=0xff0f1b23, CARD=0xff1a2c36, INK=0xfff0f6f7, MUTED=0xffb3c9c7, MINT=0xff95e6cd;
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService local=Executors.newSingleThreadExecutor(),web=Executors.newSingleThreadExecutor();
    SharedPreferences p;LinearLayout menu,results;TextView status;FrameLayout preview;EditText query;Locate locate;
    int page,version,placeTicket;String lastText="";Runnable pending;Future<?> searchJob,webJob;
    public void onCreate(Bundle b){
        super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(5894);p=prefs(this);locate=new Locate(this);home(null);if(autoActive())automatic(false);
    }
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int c){GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(8));return g;}
    LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
    TextView txt(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);t.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);return t;}
    TextView action(LinearLayout dest,String label,Runnable go){
        TextView t=txt(label,16,INK);t.setFocusable(true);t.setClickable(true);t.setPadding(dp(13),dp(6),dp(13),dp(6));t.setMinimumHeight(dp(35));t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);
        StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_focused},bg(MINT));states.addState(new int[]{},bg(CARD));t.setBackground(states);
        t.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused},{}},new int[]{PAPER,INK}));
        t.setOnClickListener(v->go.run());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(4);dest.addView(t,lp);return t;
    }
    LinearLayout base(){LinearLayout l=col();l.setBackgroundColor(PAPER);l.setPadding(dp(28),dp(13),dp(28),dp(13));tv.relay.player.Navigation.install(this,l);return l;}
    void home(String focus){
        page=0;version++;placeTicket++;locate.cancel();LinearLayout root=base();root.addView(txt("תחבורה בקרבת מקום",25,INK));
        LinearLayout shell=new LinearLayout(this);shell.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);root.addView(shell,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout left=col();left.setPadding(0,dp(8),dp(24),0);shell.addView(left,new LinearLayout.LayoutParams(0,-1,1.15f));
        left.addView(txt("תצוגה לדוגמה",15,MUTED));preview=new FrameLayout(this);preview.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff314958,0xff14212c,0xff34534e}));left.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        TransitTile tile=new TransitTile(this);preview.addView(tile,new FrameLayout.LayoutParams(1,1));tile.sample();FrameLayout demo=preview;preview.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot)tile.position(demo);});
        status=txt("≈  שעה מתוכננת     ·     ללא סימון  זמן אמת",13,MUTED);left.addView(status);
        left.addView(txt("Wiener Linien · Stadt Wien (data.wien.gv.at)\nMobility Database · נתוני מפעילי התחבורה\nחיפוש עולמי: Photon · © OpenStreetMap contributors",11,MUTED));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);shell.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));menu=col();menu.setPadding(0,dp(7),0,0);scroll.addView(menu);
        TextView enabled=action(menu,"הצגה בכל המסכים     "+(p.getBoolean("enabled",true)?"פעילה":"כבויה"),()->{
            boolean on=!p.getBoolean("enabled",true);p.edit().putBoolean("enabled",on).apply();home("enabled");if(autoActive())automatic(true);
        });enabled.setTag("enabled");
        Place chosen=chosen(this);boolean manual=p.getBoolean("manual",false)&&chosen!=null;
        TextView place=action(menu,manual?"מיקום ידני     "+chosen.name:"שינוי מיקום ידני",()->{lastText="";picker();});place.setTag("place");
        if(manual)action(menu,"חזרה למיקום אוטומטי",()->{
            p.edit().putBoolean("manual",false).putBoolean("enabled",true).apply();home("place");automatic(true);
        });
        if(!manual&&p.getBoolean("enabled",true)&&!Locate.permitted(this)&&p.getBoolean("askedLocation",false))
            action(menu,"הרשאת מיקום במכשיר",()->{
                if(shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION))Locate.ask(this);
                else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())));
            });
        if(!manual){String info=p.getString("locationStatus","מיקום אוטומטי");status.setText(info+"\nבהיעדר מיקום מהמכשיר, האזור מוערך לפי כתובת IP.");}
        option("layout","אופן התצוגה",new String[]{"פינה מתחלפת","פס עליון","פס תחתון","פס שמאלי","פס ימני"},0);
        if(p.getInt("layout",0)==0)option("corner","פינה",new String[]{"ימין למעלה","שמאל למעלה","ימין למטה","שמאל למטה"},0);
        option("size","גודל התצוגה",new String[]{"קטן","בינוני","גדול"},1);
        option("font","גודל הכתב",new String[]{"קטן","בינוני","גדול"},1);
        option("fg","צבע הכתב",new String[]{"לבן","מנטה","חול","פחם"},0);
        option("bg","צבע הרקע",new String[]{"פחם","כחול","בהיר","שקוף למחצה"},0);
        View target=focus==null?enabled:menu.findViewWithTag(focus);if(target!=null)target.requestFocus();
    }
    void option(String k,String title,String[] names,int fallback){
        int value=p.getInt(k,fallback);TextView t=action(menu,title+"     "+names[value],()->new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names,value,(d,i)->{
            p.edit().putInt(k,i).apply();d.dismiss();home(k);
        }).setNegativeButton("חזרה",null).show());t.setTag(k);
    }
    boolean autoActive(){return page==0&&p.getBoolean("enabled",true)&&!p.getBoolean("manual",false);}
    void automatic(boolean explicit){
        if(!autoActive())return;
        if(!Locate.permitted(this)){
            if(explicit||!p.getBoolean("askedLocation",false))Locate.ask(this);
            else status.setText("לאיתור אוטומטי נדרשת הרשאת מיקום");
            return;
        }
        status.setText("מאתר את מיקום המכשיר…");final int ticket=++placeTicket;
        locate.start(l->{if(isFinishing()||isDestroyed()||!autoActive()||placeTicket!=ticket)return;
            String info=l!=null?Locate.caption(l):locate.systemOn()?"המיקום עדיין אינו זמין. האיתור יתחדש בזמן צפייה.":"שירותי המיקום כבויים במכשיר";
            if(l!=null&&!l.getProvider().equals("ip"))info+=" · דיוק משוער "+Math.round(l.getAccuracy())+" מ׳";
            p.edit().putString("locationStatus",info).apply();status.setText(info);
        });
    }
    public void onRequestPermissionsResult(int code,String[] names,int[] grants){
        super.onRequestPermissionsResult(code,names,grants);
        if(code==42&&autoActive()){if(Locate.permitted(this))automatic(false);else{home("place");status.setText("אפשר לאשר מיקום או לבחור כתובת ידנית");}}
    }
    void picker(){
        page=1;version++;placeTicket++;locate.cancel();LinearLayout root=base();root.addView(txt("איפה לחפש תחנות?",25,INK));
        LinearLayout input=new LinearLayout(this);root.addView(input);input.setGravity(Gravity.CENTER_VERTICAL);
        query=new EditText(this);query.setTextColor(INK);query.setSingleLine(true);query.setSelectAllOnFocus(false);query.setTextSize(17);query.setHintTextColor(MUTED);query.setHint("כתובת, עיר או שם תחנה");query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);input.addView(query,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout buttons=col();input.addView(buttons,new LinearLayout.LayoutParams(dp(140),-2));action(buttons,"חיפוש עולמי",this::world);
        status=txt("כתובות ותחנות בווינה מופיעות תוך כדי הקלדה",13,MUTED);root.addView(status);
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));results=col();scroll.addView(results);
        query.setText(lastText);query.setSelection(lastText.length());query.setOnEditorActionListener((v,id,e)->{if(id==EditorInfo.IME_ACTION_SEARCH){world();return true;}return false;});
        query.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){lastText=s.toString();localResults();}public void afterTextChanged(Editable e){}});
        localResults();query.requestFocus();
    }
    void list(List<Place> places,String note){results.removeAllViews();status.setText(note);for(Place x:places)action(results,x.name+(x.detail.isEmpty()?"":"   ·   "+x.detail),()->confirm(x,true));}
    void localResults(){
        int ticket=++version;if(pending!=null)ui.removeCallbacks(pending);if(searchJob!=null)searchJob.cancel(true);if(webJob!=null)webJob.cancel(true);
        String s=query.getText().toString().trim();results.removeAllViews();
        if(s.isEmpty()){
            ArrayList<Place> recent=new ArrayList<>();try{JSONArray a=new JSONArray(p.getString("recent","[]"));for(int i=0;i<a.length();i++)recent.add(Place.from(a.getJSONObject(i)));}catch(Exception ignored){}
            list(recent,recent.isEmpty()?"הקלידו שם. לחיפוש מחוץ לווינה בחרו ״חיפוש עולמי״.":"מיקומים אחרונים");return;
        }
        pending=()->searchJob=local.submit(()->{try{
            List<Place> hits=TransitData.search(this,s);ui.post(()->{if(page==1&&version==ticket)list(hits,hits.isEmpty()?"לחיפוש כתובת ברחבי העולם בחרו ״חיפוש עולמי״.":"תוצאות בווינה");});
        }catch(Exception e){ui.post(()->{if(page==1&&version==ticket)status.setText("החיפוש המקומי אינו זמין");});}});ui.postDelayed(pending,160);
    }
    void world(){
        String s=query.getText().toString().trim();if(s.length()<2){status.setText("הקלידו לפחות שני תווים");return;}
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(query.getWindowToken(),0);
        int ticket=++version;if(webJob!=null)webJob.cancel(true);status.setText("מחפש בעולם…");results.removeAllViews();
        webJob=web.submit(()->{
            List<Place> hits=new ArrayList<>();boolean answered=false;
            try {
                String url="https://photon.komoot.io/api/?limit=8&q="+URLEncoder.encode(s,"UTF-8");
                HttpURLConnection con=GlobalTimetable.connect(url);try(InputStream in=con.getInputStream()){
                    JSONArray a=new JSONObject(GlobalTimetable.read(in,262144)).getJSONArray("features");
                    for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i),pr=o.getJSONObject("properties");JSONArray xy=o.getJSONObject("geometry").getJSONArray("coordinates");
                        String title=pr.optString("name",pr.optString("street",s));if(pr.has("housenumber"))title=pr.optString("street",title)+" "+pr.optString("housenumber");
                        String city=pr.optString("city",pr.optString("district","")),country=pr.optString("country","");
                        hits.add(new Place(title,(city.isEmpty()||city.equals(title)?"":city+" · ")+country,xy.getDouble(1),xy.getDouble(0),null));
                    }answered=true;
                }finally{con.disconnect();}
            }catch(Exception ignored){}
            if(hits.isEmpty()&&Geocoder.isPresent())try{
                List<Address> matches=new Geocoder(this,Locale.getDefault()).getFromLocationName(s,7);
                if(matches!=null)for(Address ad:matches)if(ad.hasLatitude()&&ad.hasLongitude())hits.add(new Place(ad.getAddressLine(0),ad.getCountryName()==null?"":ad.getCountryName(),ad.getLatitude(),ad.getLongitude(),null));answered=true;
            }catch(Exception ignored){}
            String info=!answered?"שירות החיפוש לא עונה כרגע":hits.isEmpty()?"לא נמצאו מקומות. נסו להוסיף שם עיר.":"בחרו את המיקום המתאים";
            ui.post(()->{if(page==1&&version==ticket){list(hits,info);if(results.getChildCount()>0)results.getChildAt(0).requestFocus();}});
        });
    }
    void confirm(Place place,boolean manual){
        version++;placeTicket++;page=2;LinearLayout root=base();root.addView(txt(place.name,26,INK));root.addView(txt(place.detail,16,MUTED));
        status=txt(String.format(Locale.ROOT,"%.4f, %.4f",place.lat,place.lon),15,MUTED);root.addView(status);
        TextView detail=txt("בודק מקורות תחבורה באזור…",15,INK);root.addView(detail);
        action(root,"הצגת יציאות מכאן",()->save(place,manual)).requestFocus();action(root,"בחירת מקום אחר",this::picker);
        int ticket=version;local.execute(()->{
            try{List<Place> near=TransitData.near(this,place);String text;
                if(!near.isEmpty()){StringBuilder names=new StringBuilder();for(Place x:near){if(names.length()>0)names.append("   ·   ");names.append(x.name).append(" (").append(Math.round(x.meters)).append(" מ׳)");}text=names.toString();}
                else {List<GlobalTimetable.Feed> feeds=GlobalTimetable.candidates(this,place);text=feeds.isEmpty()?"אין מקור תחבורה זמין באזור הזה":"מקור אפשרי: "+feeds.get(0).name+"\nבפתיחה הראשונה יורד לוח מקומי. בחלק מהאזורים הקובץ גדול.";}
                ui.post(()->{if(page==2&&version==ticket)detail.setText(text);});
            }catch(Exception ignored){}
        });
    }
    void save(Place x,boolean manual){
        try{
            JSONArray next=new JSONArray().put(x.json()),old=new JSONArray(p.getString("recent","[]"));
            for(int i=0;i<old.length()&&next.length()<6;i++){Place v=Place.from(old.getJSONObject(i));if(Math.abs(v.lat-x.lat)>.0001||Math.abs(v.lon-x.lon)>.0001)next.put(old.getJSONObject(i));}
            p.edit().putString("recent",next.toString()).putString("place",x.json().toString()).putBoolean("manual",manual).putBoolean("enabled",true).apply();
            home("place");
        }catch(JSONException e){Toast.makeText(this,"שמירת המיקום נכשלה",Toast.LENGTH_SHORT).show();}
    }
    @Override public void onBackPressed(){if(page==2){picker();return;}if(page==1){home("place");return;}super.onBackPressed();}
    @Override public void onDestroy(){version++;placeTicket++;page=-1;ui.removeCallbacksAndMessages(null);locate.cancel();local.shutdownNow();web.shutdownNow();super.onDestroy();}
}
