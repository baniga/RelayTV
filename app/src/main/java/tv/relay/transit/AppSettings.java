package tv.relay.transit;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;

public final class AppSettings {
    public interface Entries { void add(String label,Runnable action); }
    public static void entries(Activity a,Entries list,Runnable sources){
        list.add("הגדרות מהטלפון · QR",()->PhoneSettings.open(a));
        list.add("מקורות ופלייליסטים",sources);
        list.add("עדיפות במדריך השידורים",()->tv.relay.player.PriorityGuide.settings(a));
        list.add("תחבורה קרובה",()->a.startActivity(new Intent(a,TransitSettings.class)));
        list.add("חיבורי קטלוג ו־Telegram",()->a.startActivity(new Intent().setClassName(a,"tv.relay.player.DiscoveryActivity").putExtra("connectionSettings",true)));
        list.add("מסך הבית של הטלוויזיה",()->TvHome.open(a));
        list.add("עדכון גרסה",()->a.startActivity(new Intent(a,UpdateActivity.class)));
        list.add("תנאי שימוש ופרטיות",()->legal(a,false));
    }
    static void invoke(Activity a,String method){
        try{java.lang.reflect.Method m=a.getClass().getDeclaredMethod(method);m.setAccessible(true);m.invoke(a);}
        catch(Exception e){Toast.makeText(a,"המסך אינו זמין",Toast.LENGTH_SHORT).show();}
    }
    static String document(Activity a,String file){
        try(java.util.Scanner s=new java.util.Scanner(a.getAssets().open("legal/"+file),"UTF-8").useDelimiter("\\A")){return s.hasNext()?s.next():"";}
        catch(IOException e){return "";}
    }
    static void legal(Activity a,boolean first){
        String message="Relay TV הוא נגן חינמי. זכויות הצפייה תלויות במקורות שהוספת. נתוני מדריך, תחבורה ומיקום עשויים להיות חלקיים או משוערים.\n\n"+
        "השימוש כפוף לרישיון ולהגבלות האחריות המותרות בדין. זכויות צרכניות מחייבות נשמרות.\n\n"+
        document(a,"LICENSE.txt")+"\n\n"+document(a,"PRIVACY.md")+"\n\n"+document(a,"THIRD_PARTY_NOTICES.md");
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("תנאי שימוש ופרטיות").setMessage(message);
        if(first){b.setCancelable(false).setPositiveButton("אישור והמשך",(d,w)->a.getSharedPreferences("release-terms",0).edit().putInt("version",1).apply())
                  .setNegativeButton("יציאה",(d,w)->a.finish());}else b.setPositiveButton("חזרה",null);
        b.show();
    }
}
