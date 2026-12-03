package tv.relay.player;
import android.app.*;
import android.content.Context;
import android.text.*;
import android.widget.*;
import android.view.*;
import java.util.*;

final class CategoryPicker {
    interface Pick {void select(int index);}
    static void show(Context ctx,List<String> names,Pick action){
        LinearLayout form=new LinearLayout(ctx);form.setOrientation(1);
        EditText edit=new EditText(ctx);edit.setSingleLine();edit.setHint("חיפוש לפי מדינה או קטגוריה");form.addView(edit);
        ListView list=new ListView(ctx);form.addView(list,new LinearLayout.LayoutParams(-1,(int)(ctx.getResources().getDisplayMetrics().density*225)));
        TextView empty=new TextView(ctx);empty.setText("אין קטגוריות מתאימות");form.addView(empty);list.setEmptyView(empty);
        List<String> keys=new ArrayList<>();for(String name:names)keys.add(Channels.key(name));
        List<Integer> positions=new ArrayList<>();ArrayAdapter<String> rows=new ArrayAdapter<>(ctx,android.R.layout.simple_list_item_1);rows.setNotifyOnChange(false);list.setAdapter(rows);
        Runnable update=()->{positions.clear();rows.clear();String term=Channels.key(edit.getText().toString());
            for(int i=0;i<names.size();i++)if(keys.get(i).contains(term)){positions.add(i);rows.add(names.get(i));}rows.notifyDataSetChanged();};
        edit.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){update.run();}public void afterTextChanged(Editable e){}});
        update.run();AlertDialog dialog=new AlertDialog.Builder(ctx).setTitle("חיפוש קטגוריה").setView(form).setNegativeButton("סגור",null).create();
        list.setOnItemClickListener((p,v,i,id)->{int pos=positions.get(i);dialog.dismiss();action.select(pos);});
        edit.setOnEditorActionListener((v,id,e)->{if(positions.size()==1){dialog.dismiss();action.select(positions.get(0));}else list.requestFocus();return true;});
        dialog.show();
    }
}
