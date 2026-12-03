package tv.relay.player;

import android.app.*;
import android.widget.*;
import java.util.*;
import java.util.regex.*;

final class CatalogFilters {
    String genre="",year="",term="";int order;
    static final String[] EN={"Action","Adventure","Animation","Biography","Comedy","Crime","Documentary","Drama","Family","Fantasy","History","Horror","Music","Mystery","Reality-TV","Romance","Sci-Fi","Sport","Thriller","War","Western"};
    static final String[] HE={"פעולה","הרפתקאות","אנימציה","ביוגרפיה","קומדיה","פשע","תעודה","דרמה","משפחה","פנטזיה","היסטוריה","אימה","מוזיקה","מסתורין","ריאליטי","רומנטיקה","מדע בדיוני","ספורט","מתח","מלחמה","מערבון"};
    static final String[] TMDB={"28","12","16","","35","80","99","18","10751","14","36","27","10402","9648","10764","10749","878","","53","10752","37"};
    static String tmdb(String genre,String kind){
        int i=Arrays.asList(HE).indexOf(genre);if(i<0)return "";
        if("tv".equals(kind)){if(i==0||i==1)return "10759";if(i==9||i==16)return "10765";if(i==19)return "10768";}
        return TMDB[i];
    }
    static String eng(String genre){int i=Arrays.asList(HE).indexOf(genre);return i<0?genre:EN[i];}
    static String normalize(String s){
        String lower=s.trim().toLowerCase(Locale.ROOT);
        for(int i=0;i<EN.length;i++)if(EN[i].equalsIgnoreCase(s.trim())||HE[i].equals(s.trim()))return HE[i];
        if(lower.contains("תיעוד"))return "תעודה";if(lower.contains("מציאות"))return "ריאליטי";
        if(lower.contains("קומ")&&lower.contains("דרמ"))return "דרמה,קומדיה";
        if(lower.contains("קומ"))return "קומדיה";if(lower.contains("דרמ"))return "דרמה";if(lower.contains("רומנט"))return "רומנטיקה";
        for(String g:HE)if(lower.contains(g))return g;
        return s.trim();
    }
    static Set<String> genres(String raw){
        Set<String> out=new TreeSet<>();for(String g:raw.split("[,|/;]"))for(String n:normalize(g).split(","))if(!n.isEmpty())out.add(n);return out;
    }
    private static final Pattern YEAR=Pattern.compile("(?<![0-9])((?:18|19|20)[0-9]{2})(?![0-9])");
    static String year(String data){Matcher m=YEAR.matcher(data);return m.find()?m.group(1):"";}
    boolean accepts(String date,String genres){return (year.isEmpty()||year.equals(date))&&(genre.isEmpty()||genres(genres).contains(genre));}
    int compare(String a,String b){if(a.isEmpty()||b.isEmpty())return Boolean.compare(a.isEmpty(),b.isEmpty());return order==1?b.compareTo(a):a.compareTo(b);}
    static void chip(LinearLayout bar,String caption,Runnable click){
        Button b=new Button(bar.getContext());b.setTextSize(13);b.setText(caption);b.setOnClickListener(v->click.run());bar.addView(b);
    }
    void controls(Activity a,LinearLayout bar,Collection<String> genres,Collection<String> years,boolean sort,Runnable changed){
        chip(bar,genre.isEmpty()?"ז׳אנר":genre,()->choose(a,"ז׳אנר","כל הז׳אנרים",genres,genre,v->{genre=v;changed.run();}));
        chip(bar,year.isEmpty()?"שנת יציאה":year,()->choose(a,"שנת יציאה","כל השנים",years,year,v->{year=v;changed.run();}));
        if(sort){
            String[] labels={"סדר המקור","מהחדש לישן","מהישן לחדש"};
            chip(bar,labels[order],()->new AlertDialog.Builder(a).setTitle("מיון").setSingleChoiceItems(labels,order,(d,i)->{order=i;d.dismiss();changed.run();}).show());
        }
    }
    interface Pick{void select(String value);}
    private static void choose(Activity a,String label,String all,Collection<String> values,String current,Pick pick){
        List<String> options=new ArrayList<>();options.add(all);options.addAll(values);
        new AlertDialog.Builder(a).setTitle(label).setSingleChoiceItems(options.toArray(new String[0]),Math.max(0,options.indexOf(current)),(d,i)->{
            d.dismiss();pick.select(i==0?"":options.get(i));
        }).show();
    }
}
