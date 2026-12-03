package tv.relay.player;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import java.util.*;

final class PriorityMenu {
    final Activity a;final Provider p;final ChannelIndex index;final List<String> rules;
    final LinkedHashMap<String,String> countries=new LinkedHashMap<>(),categories=new LinkedHashMap<>();
    private PriorityMenu(Activity a,Provider p,ChannelIndex idx){
        this.a=a;this.p=p;this.index=idx;rules=new ArrayList<>(PriorityGuide.rules(p));
        for(ChannelIndex.Market m:idx.markets){
            if(!m.key.isEmpty())countries.put("m:"+m.key,m.label);
            for(String group:m.groups.keySet())categories.put("g:"+group,group);
        }
    }
    static void open(Activity a,Provider p){
        if(p==null){Toast.makeText(a,"יש להוסיף מקור ערוצים תחילה",Toast.LENGTH_SHORT).show();return;}
        ProgressDialog loading=ProgressDialog.show(a,"עדיפות בלוח השידורים","טוען מדינות וקטגוריות…",true,true);
        PriorityGuide.settingsWorker.execute(()->{
            try{ChannelIndex idx=p.channelIndex(new HashSet<>(p.source.favorites));a.runOnUiThread(()->{
                if(a.isFinishing()||a.isDestroyed()||!loading.isShowing())return;loading.dismiss();new PriorityMenu(a,p,idx).home();});}
            catch(Exception e){a.runOnUiThread(()->{if(!a.isDestroyed()){loading.dismiss();Toast.makeText(a,"קטלוג המקור אינו זמין",Toast.LENGTH_SHORT).show();}});}
        });
    }
    void home(){
        List<String> items=new ArrayList<>();if(rules.size()<3){items.add("הוספת מדינה");items.add("הוספת קטגוריה");}
        final int offset=items.size();for(int i=0;i<rules.size();i++){
            String r=rules.get(i),name=r.startsWith("m:")?countries.get(r):categories.get(r);
            items.add((i+1)+"   ·   "+(name==null?r.substring(2):name));
        }
        new AlertDialog.Builder(a).setTitle("עדיפות בלוח השידורים · עד 3 בחירות").setItems(items.toArray(new String[0]),(d,n)->{
            if(n<offset){pick(n==0?countries:categories,n==0?"בחירת מדינה":"בחירת קטגוריה");return;}
            int i=n-offset;
            new AlertDialog.Builder(a).setTitle(items.get(n)).setItems(new String[]{"העברה לעדיפות ראשונה","הסרה"},(dlg,which)->{
                String r=rules.remove(i);if(which==0)rules.add(0,r);home();}).setNegativeButton("חזרה",(dlg,w)->home()).show();
        }).setPositiveButton("שמירה",(d,n)->{PriorityGuide.save(p,rules);Toast.makeText(a,rules.isEmpty()?"טעינת המדריך לפי צפייה":"המדריך מתעדכן ברקע · שבוע אחורה ושבוע קדימה",Toast.LENGTH_LONG).show();}).setNegativeButton("ביטול",null).show();
    }
    void pick(Map<String,String> options,String title){
        LinearLayout box=new LinearLayout(a);box.setOrientation(1);EditText search=new EditText(a);search.setSingleLine(true);search.setHint("חיפוש");box.addView(search);
        ListView list=new ListView(a);box.addView(list,new LinearLayout.LayoutParams(-1,Math.min(a.getResources().getDisplayMetrics().heightPixels/2,600)));
        ArrayList<String> ids=new ArrayList<>();Runnable filter=()->{
            String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);ids.clear();List<String> labels=new ArrayList<>();
            for(Map.Entry<String,String> e:options.entrySet())if(!rules.contains(e.getKey())&&(e.getValue()+" "+e.getKey()).toLowerCase(Locale.ROOT).contains(q)){
                ids.add(e.getKey());labels.add(e.getValue());}
            list.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_list_item_1,labels));
        };
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int af){}public void afterTextChanged(Editable s){filter.run();}public void onTextChanged(CharSequence s,int a,int b,int c){}});
        filter.run();AlertDialog d=new AlertDialog.Builder(a).setTitle(title).setView(box).setNegativeButton("חזרה",(dlg,w)->home()).create();
        list.setOnItemClickListener((v,row,n,id)->{rules.add(ids.get(n));d.dismiss();home();});d.getWindow();d.show();d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);list.requestFocus();
    }
}
