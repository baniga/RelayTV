package tv.relay.player;

import java.text.Normalizer;
import org.json.JSONArray;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import static tv.relay.player.Catalog.*;

/** A feed is a distributor's playable stream. A channel can have several such feeds. */
final class Channels {
    private static final Pattern QUALITY = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:full[ -]?hd|uhd|fhd|hd|sd|[48]k|(?:3840|2160|1080|720|576|480)[pi](?:25|30|50|60)?|(?:24|25|30|50|60)\\s?fps|hevc|h[. ]?26[45]|avc|backup(?:\\s*#?\\d+)?|catch[ -]?up|ᴴᴰ)(?![\\p{L}\\p{N}])");
    private static final Pattern JUNK = Pattern.compile("[^\\p{L}\\p{N}+]+");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Pattern BORDER = Pattern.compile("^[\\s|.:_-]+|[\\s|.:_-]+$");
    private static final Pattern EMPTY_BRACKETS = Pattern.compile("\\[\\s*\\]|\\(\\s*\\)|\\{\\s*\\}");
    private static final Pattern PREFIX = Pattern.compile("^\\s*[\\[|]?(\\p{L}{2,16})\\s*[\\]|:]+\\s*");
    private static final Pattern EDITION = Pattern.compile("(?iu)(?<![\\p{L}\\d])(?:event|world cup|box|east|west|north|south|pacific|mountain|central|eastern|western|scotland|wales|london|national|international|regional|english|german|arabic|hebrew|russian|french|spanish|עברית|ערבית|רוסית|אנגלית|\\+\\s*\\d+|\\d+)(?![\\p{L}\\d])");
    private static final Map<String,String> COUNTRIES=new HashMap<>();
    static {
        for(String row:("IL Israel ישראל ISR;AT Austria Österreich AUT;DE Germany Deutschland DEU;GB UK United_Kingdom GBR;US USA United_States;CA Canada CAN;CH Switzerland CHE;FR France FRA;IT Italy Italia ITA;ES Spain ESP;AU Australia AUS;IE Ireland IRL;TR Turkey TUR;NL Netherlands NLD;BE Belgium BEL;BR Brazil BRA;IN India IND;PL Poland POL;CZ Czechia CZE;SK Slovakia SVK;HU Hungary HUN;RU Russia RUS;UA Ukraine UKR;RO Romania ROU;BG Bulgaria BGR;GR Greece GRC;RS Serbia SRB;HR Croatia HRV;PT Portugal PRT;MX Mexico MEX;AR Argentina ARG;NZ New_Zealand NZL;SE Sweden SWE;NO Norway NOR;DK Denmark DNK;FI Finland FIN").split(";")){
            String[] parts=row.split(" ");for(String p:parts)COUNTRIES.put(p.replace('_',' ').toLowerCase(Locale.ROOT),parts[0]);
        }
    }
    static String key(String s){
        return JUNK.matcher(Normalizer.normalize(s,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }
    static String guideId(String s){
        String id=s.trim();
        switch(id.toLowerCase(Locale.ROOT)){case "":case "null":case "none":case "0":case "-":case "n/a":case "unknown":case "ts":return "";default:return id;}
    }
    private static String flag(String text){
        String s=text.trim();
        if(s.codePointCount(0,s.length())<2)return "";
        int a=s.codePointAt(0),b=s.codePointAt(Character.charCount(a));
        if(a<0x1f1e6||a>0x1f1ff||b<0x1f1e6||b>0x1f1ff)return "";
        return ""+(char)('A'+a-0x1f1e6)+(char)('A'+b-0x1f1e6);
    }
    private static String scope(String group){
        String flag=flag(group);if(!flag.isEmpty())return flag;
        String s=key(group);String whole=COUNTRIES.get(s);if(whole!=null)return whole;
        int split=s.indexOf(' ');if(split>0){String first=COUNTRIES.get(s.substring(0,split));if(first!=null)return first;}
        return "";
    }
    private static String marks(String text){
        Matcher m=EDITION.matcher(text);StringBuilder out=new StringBuilder();
        while(m.find())out.append('|').append(m.group().replace(" ","").toLowerCase(Locale.ROOT));return out.toString();
    }
    private static boolean compatible(String a,String b){return a.isEmpty()||b.isEmpty()||a.equals(b);}
    private static final Pattern CARRIER=Pattern.compile("^(?:yes|hot|partner tv|screen tv|free tv|cellcom tv) +");
    private static final Pattern SPORT=Pattern.compile("sport [1-6](?: (?:plus|max|live|gold|stars))?");
    private static String israeliStation(String clean){
        String station=CARRIER.matcher(key(clean)).replaceFirst("");
        switch(station){
            case "11":case "kan 11":case "כאן 11":return "כאן 11";
            case "12":case "12 keshet":case "keshet 12":case "קשת 12":return "קשת 12";
            case "13":case "13 reshet":case "reshet 13":case "רשת 13":return "רשת 13";
            case "14":case "channel 14":case "עכשיו 14":return "עכשיו 14";
            case "makan":case "kan 33 makan":case "makan 33":case "מכאן 33":return "מכאן 33";
            default:
                if(SPORT.matcher(station).matches())return station.toUpperCase(Locale.ROOT);
                return clean;
        }
    }
    static final class Identity {
        String display,name,guide,market;
        final String country,lang,edition,shift,alias;
        Identity(String display,String name,String guide,String market,String country,String lang,String edition,String shift,String alias){
            this.display=display;this.name=name;this.guide=guide;this.market=market;this.country=country;
            this.lang=lang;this.edition=edition;this.shift=shift;this.alias=alias;
        }
        Identity(Item item){
            String raw=Normalizer.normalize(item.name.replace("ᴿᴬᵂ"," ").replace("◉"," "),Normalizer.Form.NFKC).trim();
            String countryTag=flag(raw);if(!countryTag.isEmpty())raw=raw.substring(4).trim();
            Matcher prefix=PREFIX.matcher(raw);
            if(prefix.find()){
                String tag=COUNTRIES.get(prefix.group(1).toLowerCase(Locale.ROOT));
                if(tag!=null){countryTag=tag;raw=raw.substring(prefix.end());}
                else if("TV".equalsIgnoreCase(prefix.group(1))&&"IL".equals(scope(item.group)))raw=raw.substring(prefix.end());
            }
            String clean=EMPTY_BRACKETS.matcher(QUALITY.matcher(raw).replaceAll(" ")).replaceAll(" ");
            clean=BORDER.matcher(SPACE.matcher(clean).replaceAll(" ")).replaceAll("");
            String countryAttr=key(item.country);
            country=!countryAttr.isEmpty()?(COUNTRIES.containsKey(countryAttr)?COUNTRIES.get(countryAttr):countryAttr):!countryTag.isEmpty()?countryTag:scope(item.group);
            if("IL".equals(country))clean=israeliStation(clean);
            display=clean.isEmpty()?item.name:clean;
            name=key(display).replaceAll("\\s*\\+\\s*","+");
            guide=guideId(item.tvg).toLowerCase(Locale.ROOT);alias=key(item.guideName);
            lang=key(item.language);edition=marks(display);shift=offset(item.shift);
        }
        private static String offset(String s){
            try{return String.valueOf(Double.parseDouble(s));}catch(Exception e){return "0.0";}
        }
        int specificity(){return (guide.isEmpty()?0:4)+(country.isEmpty()?0:2)+(lang.isEmpty()?0:1);}
        boolean sameFeedName(Identity b){
            if(name.equals(b.name))return true;
            if(guide.isEmpty()||!guide.equals(b.guide)||!edition.equals(b.edition))return false;
            if(name.replace(" ","").equals(b.name.replace(" ","")))return true;
            if(differentScripts(name,b.name))return true;
            // Accept abbreviations backed by the same guide ID, e.g. ABC / Alpha Broadcasting Corporation.
            return initials(name).equals(b.name)||initials(b.name).equals(name)||
                    ((!alias.isEmpty()&&(alias.equals(b.name)||alias.equals(b.alias))||(!b.alias.isEmpty()&&b.alias.equals(name)))&&
                     !name.startsWith(b.name+" ")&&!b.name.startsWith(name+" "));
        }
        private static boolean differentScripts(String a,String b){
            // A shared provider guide ID supports a translated name when the edition markers agree.
            int first=script(a),second=script(b);
            return first!=0&&second!=0&&first!=second;
        }
        private static int script(String s){
            int result=0;
            for(int i=0;i<s.length();i++){
                char c=s.charAt(i);if(!Character.isLetter(c))continue;
                int type=c<128?1:(c>=0x590&&c<=0x5ff)?2:(c>=0x600&&c<=0x6ff)?3:(c>=0x400&&c<=0x52f)?4:0;
                if(type==0||result!=0&&type!=result)return 0;result=type;
            }
            return result;
        }
        private static String initials(String s){
            String[] words=s.split(" ");if(words.length<2)return "";
            StringBuilder v=new StringBuilder();for(String w:words)if(!w.isEmpty())v.append(w.charAt(0));return v.toString();
        }
    }
    static final class Channel {
        final List<Item> feeds=new ArrayList<>();
        final Identity identity;
        String guide,country,lang,groupEdition;int days;
        final Set<String> manualKeys=new HashSet<>();
        final Set<String> endpoints=new HashSet<>();
        Channel(Identity identity){this.identity=identity;}
        Channel(Identity identity,Item first){this.identity=identity;guide="";country="";lang="";groupEdition="";add(identity,first);}
        boolean accepts(Identity other,String ge,boolean sameEndpoint){
            return (identity.sameFeedName(other)||sameEndpoint&&identity.edition.equals(other.edition))&&identity.shift.equals(other.shift)&&compatible(guide,other.guide)&&
                    compatible(country,other.country)&&compatible(lang,other.lang)&&compatible(groupEdition,ge);
        }
        void add(Identity id,Item item){
            if(guide.isEmpty())guide=id.guide;if(country.isEmpty())country=id.country;if(lang.isEmpty())lang=id.lang;
            if(groupEdition.isEmpty())groupEdition=groupEdition(item.group);
            // Keep even repeated endpoints if guide or archive metadata differ.
            String signature=item.url+"\n"+item.headers+"\n"+id.guide+"\n"+item.guideName+"\n"+item.mode+"\n"+item.template+"\n"+item.days;
            if(endpoints.add(signature))feeds.add(item);
            if(hasArchive(item))days=Math.max(days,item.days);
        }
        String name(){return identity.display;}
        Item primary(){return feeds.get(0);}
        boolean covers(Item item,long start,long now){return hasArchive(item)&&start<now&&start>=now-item.days*86400L;}
    }
    static String groupEdition(String group){
        // Regional and language markers in category names are meaningful. Package numbers are not.
        return marks(group).replaceAll("\\|[0-9]+(?=\\||$)","");
    }
    static List<Channel> build(List<Item> items){
        List<Item> ordered=new ArrayList<>();IdentityHashMap<Item,Identity> ids=new IdentityHashMap<>();
        for(Item item:items)if(LIVE.equals(item.kind)){ordered.add(item);ids.put(item,new Identity(item));}
        PlaylistRules.apply(ordered,ids);
        Collections.sort(ordered,(a,b)->Integer.compare(ids.get(b).specificity(),ids.get(a).specificity()));
        Map<String,Set<Channel>> byName=new HashMap<>(),byGuide=new HashMap<>(),byGuideName=new HashMap<>(),byEndpoint=new HashMap<>();
        List<Channel> result=new ArrayList<>();
        for(Item item:ordered){
            Identity id=ids.get(item);String ge=groupEdition(item.group);LinkedHashSet<Channel> candidates=new LinkedHashSet<>();
            String compound=id.guide+"\n"+id.name;
            Set<Channel> same=id.guide.isEmpty()?byName.get(id.name):byGuideName.get(compound);if(same!=null)candidates.addAll(same);
            Set<Channel> tagged=id.guide.isEmpty()?null:byGuide.get(id.guide);
            if(tagged!=null&&tagged.size()<=24)candidates.addAll(tagged);
            String endpoint=item.url+"\n"+item.headers;Set<Channel> identical=byEndpoint.get(endpoint);
            if(identical!=null)candidates.addAll(identical);
            Channel match=null,exact=null;int count=0,exactCount=0;
            for(Channel c:candidates)if(c.accepts(id,ge,identical!=null&&identical.contains(c))){
                match=c;count++;
                if(c.guide.equals(id.guide)&&c.country.equals(id.country)&&c.lang.equals(id.lang)&&c.groupEdition.equals(ge)){exact=c;exactCount++;}
            }
            if(count!=1)match=exactCount==1?exact:null;
            if(match==null){match=new Channel(id,item);result.add(match);}else match.add(id,item);
            index(byEndpoint,endpoint,match);index(byName,id.name,match);if(!id.guide.isEmpty()){
                index(byGuideName,compound,match);
                if(tagged==null||tagged.size()<=24)index(byGuide,id.guide,match);
            }
        }
        for(Channel c:result){
            Collections.sort(c.feeds,(a,b)->Integer.compare(hasArchive(b)?b.days:0,hasArchive(a)?a.days:0));
            c.endpoints.clear();
        }
        Collections.sort(result,(a,b)->a.name().compareToIgnoreCase(b.name()));return result;
    }
    static String anchor(Item feed){
        if(!feed.id.isEmpty())return "xc/"+feed.id;
        if(feed.url.equals(feed.anchorUrl)&&feed.anchorKey!=null)return feed.anchorKey;
        try{
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(feed.url.getBytes(StandardCharsets.UTF_8));
            StringBuilder key=new StringBuilder("m/");for(byte b:hash)key.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
            feed.anchorUrl=feed.url;feed.anchorKey=key.toString();return feed.anchorKey;
        }catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static int root(int[] parent,int index){
        while(parent[index]!=index){parent[index]=parent[parent[index]];index=parent[index];}return index;
    }
    static List<Channel> joined(List<Channel> automatic,JSONArray links){
        if(links.length()==0)return automatic;
        Map<String,Integer> index=new HashMap<>();Set<String> wanted=new HashSet<>();
        for(int i=0;i<links.length();i++){JSONArray pair=links.optJSONArray(i);if(pair!=null&&pair.length()==2){wanted.add(pair.optString(0));wanted.add(pair.optString(1));}}
        int[] parent=new int[automatic.size()];
        for(int n=0;n<parent.length;n++){
            parent[n]=n;
            for(Item feed:automatic.get(n).feeds){String key=anchor(feed);if(wanted.contains(key))index.put(key,n);}
        }
        for(int i=0;i<links.length();i++){
            JSONArray pair=links.optJSONArray(i);if(pair==null)continue;Integer a=index.get(pair.optString(0)),b=index.get(pair.optString(1));
            if(a!=null&&b!=null)parent[root(parent,b)]=root(parent,a);
        }
        Map<Integer,List<Channel>> sets=new LinkedHashMap<>();
        for(int i=0;i<parent.length;i++){
            int n=root(parent,i);List<Channel> set=sets.get(n);
            if(set==null){set=new ArrayList<>();sets.put(n,set);}set.add(automatic.get(i));
        }
        List<Channel> out=new ArrayList<>();
        for(Map.Entry<Integer,List<Channel>> e:sets.entrySet()){
            List<Channel> set=e.getValue();Channel first=automatic.get(e.getKey());
            if(set.size()==1){out.add(first);continue;}
            Channel merged=new Channel(first.identity,first.primary());
            for(Channel c:set)for(Item feed:c.feeds){
                merged.add(new Identity(feed),feed);String k=anchor(feed);if(wanted.contains(k))merged.manualKeys.add(k);
            }
            Collections.sort(merged.feeds,(a,b)->Integer.compare(hasArchive(b)?b.days:0,hasArchive(a)?a.days:0));
            merged.endpoints.clear();out.add(merged);
        }
        Collections.sort(out,(a,b)->a.name().compareToIgnoreCase(b.name()));return out;
    }
    private static void index(Map<String,Set<Channel>> map,String key,Channel c){
        Set<Channel> list=map.get(key);if(list==null){list=new LinkedHashSet<>();map.put(key,list);}list.add(c);
    }
}
