package tv.relay.player;

import java.util.*;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import static tv.relay.player.Catalog.Program;

/** XMLTV and native guide labels take precedence over local, offline hints. */
final class ReplayGenres {
    static final String UNKNOWN="ללא סיווג";
    private static final Map<String,String> aliases=new LinkedHashMap<>();
    private static final Pattern episode=Pattern.compile("(?iu)\\bS\\d{1,2}\\s*E\\d{1,3}\\b|(?:עונה|פרק)\\s+\\d+");
    static {
        group("חדשות ואקטואליה","חדשות|אקטואליה|מהדורת החדשות|מהדורה מרכזית|המהדורה המרכזית|מבזק|מבזקי חדשות|news|current affairs|новости");
        group("ספורט","ספורט|כדורגל|כדורסל|ליגת האלופות|ליגת העל|טניס|sports|sport|football|basketball|теннис|спорт|футбол");
        group("ילדים ונוער","ילדים|נוער|לילדים|ילדים ונוער|ילדים ולנוער|kids|children|children's|children's youth programmes|детский");
        group("סרטים","סרט|סרטים|סרט קולנוע|סרט עלילתי|movie|movies|film|feature film|кино");
        group("סדרות","סדרה|סדרות|סדרת|series|tv series|сериал");
        group("תעודה","תעודה|דוקו|סרט תיעודי|סדרה תיעודית|סדרת תעודה|documentary|documentaries|документальный фильм");
        group("דרמה","דרמה|דרמת|drama|драма");
        group("קומדיה","קומדיה|קומדיית|קומית|קומי|סיטקום|comedy|sitcom|комедия");
        group("בידור וריאליטי","בידור|ריאליטי|שעשועון|שעשועונים|entertainment|reality|game show|reality tv");
        group("תרבות ומוזיקה","תרבות|מוזיקה|מוסיקה|קונצרט|פסטיבל הפסנתר|מגזין תרבות|music|culture|arts|музыка");
        group("אוכל ולייף סטייל","בישול|אוכל ולייף סטייל|לייף סטייל|תוכנית אוכל|תכנית אוכל|cooking|food|lifestyle");
        group("מדע וטבע","מדע|טבע|טבע וסביבה|science|nature|wildlife");
        group("כלכלה","כלכלה|עסקים|business|economics|экономика");
        group("מזג אוויר","מזג האוויר|מזג אוויר|תחזית מזג האוויר|weather|погода");
    }
    private static void group(String label,String synonyms){
        aliases.put(Channels.key(label),label);
        for(String word:synonyms.split("\\|"))aliases.put(Channels.key(word),label);
    }
    static List<String> fromListing(JSONObject row){
        List<String> labels=new ArrayList<>();
        for(String key:new String[]{"genre","category","categories"}){
            Object value=row.opt(key);
            if(value instanceof String)add(labels,(String)value);
            else if(value instanceof JSONArray){
                JSONArray items=(JSONArray)value;
                for(int i=0;i<items.length();i++)if(items.opt(i) instanceof String)add(labels,items.optString(i));
            }
        }
        return labels.isEmpty()?Collections.emptyList():labels;
    }
    static void add(List<String> labels,String raw){
        for(String part:raw.split("[,;|/\\n]")){
            String value=part.trim(),key=Channels.key(value);
            if(key.isEmpty()||key.matches("[0-9]+")||key.equals("null")||key.equals("unknown"))continue;
            String label=aliases.get(key);if(label==null)label=value;
            if(!contains(labels,label))labels.add(label);
        }
    }
    static boolean contains(List<String> labels,String label){
        for(String existing:labels)if(existing.equalsIgnoreCase(label))return true;
        return false;
    }
    static List<String> labels(Program p){
        if(!p.categories.isEmpty())return p.categories;
        if(p.inferredCategories!=null)return p.inferredCategories;
        Set<String> hints=new LinkedHashSet<>();
        String name=" "+Channels.key(p.title)+" ";
        // Description prefixes such as "דרמה קומית." describe a programme.
        // Words in undifferentiated plot text are too ambiguous for genre inference.
        String intro=Channels.key(p.summary.substring(0,Math.min(p.summary.length(),120)))+" ";
        for(Map.Entry<String,String> a:aliases.entrySet()){
            if(name.contains(" "+a.getKey()+" ")||intro.startsWith(a.getKey()+" "))hints.add(a.getValue());
        }
        if(hints.isEmpty() && episode.matcher(p.title).find())hints.add("סדרות");
        p.inferredCategories=hints.isEmpty()?Collections.singletonList(UNKNOWN):new ArrayList<>(hints);
        return p.inferredCategories;
    }
}
