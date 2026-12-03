package tv.relay.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.widget.TextView;
import com.google.android.gms.tasks.Task;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.*;
import java.util.*;
import java.util.regex.Pattern;

/** Device-local translations. A recycled tile can only display its current request. */
final class HebrewText {
    private static final Pattern HEBREW=Pattern.compile("[א-ת]"), LATIN=Pattern.compile("[A-Za-z]{2}");
    private final SharedPreferences cache;
    private Translator translator;
    private Task<Void> model;
    private long failedAt;
    private final Map<String,Task<String>> pending=new HashMap<>();
    private boolean closed;
    HebrewText(Context context){cache=context.getSharedPreferences("he-catalog-v1",0);}
    static boolean needs(String value){return !HEBREW.matcher(value).find() && LATIN.matcher(value).find();}
    static String episodeName(String raw,int n){
        String s=raw.trim();
        if(s.matches("(?i)(?:episode|ep|chapter|פרק)\\s*[.#-]?\\s*0*"+n+"") || s.matches("(?i)S[0-9]+E[0-9]+"))return "";
        return s;
    }
    void bind(TextView view,String raw,String prefix,String unavailable){
        Object ticket=new Object();view.setTag(ticket);view.setCompoundDrawablesWithIntrinsicBounds(0,0,0,0);
        if(raw.isEmpty()||!needs(raw)){view.setText(join(prefix,raw));return;}
        String cached=cache.getString(raw,"");
        if(!cached.isEmpty()){translated(view,prefix,cached);return;}
        view.setText(prefix.isEmpty()?unavailable:prefix);
        if(closed || (failedAt!=0 && SystemClock.elapsedRealtime()-failedAt<60000))return;
        if(prefix.isEmpty()&&unavailable.startsWith("התרגום"))view.setText("מכין תרגום לעברית…");
        if(translator==null)translator=Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.HEBREW).build());
        if(model==null || model.isComplete()&&!model.isSuccessful()){
            model=translator.downloadModelIfNeeded(new DownloadConditions.Builder().build());
            model.addOnFailureListener(err->failedAt=SystemClock.elapsedRealtime());
        }
        Task<String> job=pending.get(raw);
        if(job==null){
            job=model.onSuccessTask(ignored->translator.translate(raw));pending.put(raw,job);
            job.addOnCompleteListener(result->{
                pending.remove(raw);
                if(result.isSuccessful() && result.getResult()!=null)
                    cache.edit().putString(raw,result.getResult()).apply();
            });
        }
        job.addOnFailureListener(err->{if(!closed && view.getTag()==ticket)view.setText(prefix.isEmpty()?unavailable:prefix);});
        job.addOnSuccessListener(value->{if(!closed && view.getTag()==ticket)translated(view,prefix,value);});
    }
    private static String join(String prefix,String value){return prefix.isEmpty()?value:value.isEmpty()?prefix:prefix+" · "+value;}
    private static void translated(TextView view,String prefix,String value){
        view.setText(join(prefix,value));view.setCompoundDrawablesWithIntrinsicBounds(0,0,0,R.drawable.google_translate_credit);
    }
    void close(){closed=true;if(translator!=null)translator.close();}
}
