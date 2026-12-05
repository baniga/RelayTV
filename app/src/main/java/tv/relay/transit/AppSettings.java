package tv.relay.transit;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;

final class AppSettings {
    static void open(Activity a){
        String[] items={"עדיפות במדריך השידורים","תחבורה קרובה","מקורות ופלייליסטים","חיבורי קטלוג ו־Telegram","תנאי שימוש ופרטיות","מסך הבית של הטלוויזיה","עדכון גרסה","הגדרות מהטלפון · QR"};
        new AlertDialog.Builder(a).setTitle("הגדרות").setItems(items,(d,i)->{
            switch(i){
                case 0:tv.relay.player.PriorityGuide.settings(a);break;
                case 1:a.startActivity(new Intent(a,TransitSettings.class));break;
                case 2:invoke(a,"sourcePage");break;
                case 3:a.startActivity(new Intent().setClassName(a,"tv.relay.player.DiscoveryActivity").putExtra("connectionSettings",true));break;
                case 4:legal(a,false);break;
                case 5:TvHome.open(a);break;
                case 6:a.startActivity(new Intent(a,UpdateActivity.class));break;
                case 7:PhoneSettings.open(a);break;
            }
        }).setNegativeButton("חזרה",null).show();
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
