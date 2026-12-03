package tv.relay.player;

import java.util.*;
import java.util.regex.*;
import static tv.relay.player.Catalog.Item;
import static tv.relay.player.Channels.Identity;

/** Infer naming conventions from one catalogue. No learned rule is shared between accounts. */
final class PlaylistRules {
    private static final String SEP="\u001f";
    private static final int MIN_EXAMPLES=3;
    private static final Pattern LETTERS=Pattern.compile("[\\p{L}]+");
    private static final Pattern WORD=Pattern.compile("[\\p{L}\\p{N}+]+");
    private static final Pattern NUMBER=Pattern.compile("(?<![\\p{L}\\p{N}+])([0-9]+)(?![\\p{L}\\p{N}])");
    private static final Pattern CATEGORY_PREFIX=Pattern.compile("^(.{1,40}?)(?:\\s*[|:»•]\\s*|\\s+-\\s+)(.+)$");
    private static final Set<String> PROTECTED=new HashSet<>(Arrays.asList(
            "east west north south eastward eastern western northern southern midlands yorkshire border northeast northwest southeast southwest uk usa pacific atlantic central london scotland wales regional international national english french spanish german arabic hebrew russian event box live kids junior plus news sport sports cinema movies drama".split(" ")));
    private static final Set<String> GENERIC=new HashSet<>(Arrays.asList(
            "tv channel one two news music cinema movies drama sport sports kids world local action series general".split(" ")));
    static {
        for(String code:Locale.getISOCountries()){
            Locale country=new Locale("",code);
            addProtected(code);addProtected(country.getDisplayCountry(Locale.ENGLISH));
            try{addProtected(country.getISO3Country());}catch(MissingResourceException ignored){}
        }
        for(String code:Locale.getISOLanguages()){
            Locale language=new Locale(code);
            addProtected(code);
            try{addProtected(language.getISO3Language());}catch(MissingResourceException ignored){}
            addProtected(language.getDisplayLanguage(Locale.ENGLISH));addProtected(language.getDisplayLanguage(language));
        }
    }
    private static void addProtected(String label){
        String value=Channels.key(label);
        if(!value.isEmpty())PROTECTED.add(value);
    }
    private static boolean safeAffix(String[] words,int start,int stop){
        if(stop<=start||stop-start>3)return false;
        for(int i=start;i<stop;i++){
            String word=words[i];
            if(PROTECTED.contains(word)||!LETTERS.matcher(word).matches())return false;
        }
        return !PROTECTED.contains(part(words,start,stop));
    }
    private static boolean distinctive(String body){
        if(body.length()<3||GENERIC.contains(body))return false;
        for(int i=0;i<body.length();i++)if(Character.isLetter(body.charAt(i)))return true;
        return false;
    }
    private static String part(String[] words,int a,int b){
        StringBuilder s=new StringBuilder();for(int i=a;i<b;i++){if(s.length()>0)s.append(' ');s.append(words[i]);}return s.toString();
    }
    private static final class Vote {
        final Set<String> anchors=new HashSet<>(),bodies=new HashSet<>();
        void add(String anchor,String body){
            if(anchors.size()<MIN_EXAMPLES)anchors.add(anchor);
            if(bodies.size()<MIN_EXAMPLES)bodies.add(body);
        }
        boolean learned(){return anchors.size()>=MIN_EXAMPLES&&bodies.size()>=MIN_EXAMPLES;}
    }
    private static void vote(Map<String,Vote> votes,String rule,String anchor,String body){
        Vote v=votes.get(rule);if(v==null){v=new Vote();votes.put(rule,v);}v.add(anchor,body);
    }
    private static void compare(String a,String b,String scope,String anchor,boolean prefix,Set<String> labelled,Map<String,Vote> votes){
        String[] x=a.split(" "),y=b.split(" ");int n=0;
        while(n<x.length&&n<y.length&&x[prefix?x.length-1-n:n].equals(y[prefix?y.length-1-n:n]))n++;
        if(n==0||x.length-n>3||y.length-n>3)return;
        String body=prefix?part(x,x.length-n,x.length):part(x,0,n);
        if(!distinctive(body))return;
        int xa=prefix?0:n,xb=prefix?x.length-n:x.length,ya=prefix?0:n,yb=prefix?y.length-n:y.length;
        if(xb>xa&&!safeAffix(x,xa,xb)||yb>ya&&!safeAffix(y,ya,yb))return;
        if(!prefix&&(xb==xa||yb==ya)){
            String suffix=xb==xa?part(y,ya,yb):part(x,xa,xb);
            if(!labelled.contains(scope+SEP+suffix))return;
        }
        String dir=prefix?"p":"s";
        if(xb>xa)vote(votes,scope+SEP+dir+part(x,xa,xb),anchor,body);
        if(yb>ya)vote(votes,scope+SEP+dir+part(y,ya,yb),anchor,body);
    }
    private static final class Sample {
        final String scope;
        final Set<String> names=new LinkedHashSet<>();
        Sample(String scope){this.scope=scope;}
    }
    private static void register(Map<String,String> owners,String key,String owner){
        String old=owners.get(key);
        if(old==null)owners.put(key,owner);else if(!old.equals(owner))owners.put(key,"");
    }
    private static String categoryPrefix(Identity id,String category){
        Matcher m=CATEGORY_PREFIX.matcher(id.display);
        if(!m.matches())return "";
        String prefix=Channels.key(m.group(1)),body=Channels.key(m.group(2));
        String[] words=prefix.split(" ");
        return prefix.equals(category)&&safeAffix(words,0,words.length)&&distinctive(body)&&id.name.equals(prefix+" "+body)?prefix:"";
    }
    private static String shortenedDisplay(String display,String body){
        String lowered=Channels.key(display);Matcher m=WORD.matcher(display);
        if(lowered.endsWith(" "+body)){
            int remove=lowered.split(" ").length-body.split(" ").length;
            for(int i=0;i<=remove;i++)if(!m.find())return body;
            return display.substring(m.start()).trim();
        }
        if(lowered.startsWith(body+" ")){
            for(int i=0;i<body.split(" ").length;i++)if(!m.find())return body;
            return display.substring(0,m.end()).trim();
        }
        return body;
    }
    static void apply(List<Item> items,IdentityHashMap<Item,Identity> ids){
        Map<String,String> groupKeys=new HashMap<>(),groupMarkets=new HashMap<>();
        Map<String,Sample> samples=new HashMap<>();
        Set<String> labelledSuffixes=new HashSet<>();
        Set<String> present=new HashSet<>();Map<String,String> categoryOwners=new HashMap<>();
        Map<Item,String> marked=new IdentityHashMap<>();
        for(Item item:items){
            Identity id=ids.get(item);String g=item.group;
            if(!groupKeys.containsKey(g)){groupKeys.put(g,Channels.key(g));groupMarkets.put(g,Channels.groupEdition(g));}
            id.market=id.country+SEP+id.lang+SEP+id.shift+SEP+groupMarkets.get(g);
            present.add(id.market+SEP+id.name);
            int end=id.display.length()-1;
            if(end>=2&&(id.display.charAt(end)==')'||id.display.charAt(end)==']')){
                int begin=id.display.lastIndexOf(id.display.charAt(end)==')'?'(': '[');
                if(begin>0)labelledSuffixes.add(id.market+SEP+Channels.key(id.display.substring(begin+1,end)));
            }
            if(!id.guide.isEmpty()){
                String k=id.market+SEP+id.guide;
                Sample sample=samples.get(k);if(sample==null){sample=new Sample(id.market);samples.put(k,sample);}
                if(sample.names.size()<13)sample.names.add(id.name);
            }
            String prefix=categoryPrefix(id,groupKeys.get(g));
            if(!prefix.isEmpty()){
                marked.put(item,prefix);
                register(categoryOwners,id.market+SEP+id.name.substring(prefix.length()+1),prefix);
            }
        }
        Map<String,Vote> votes=new HashMap<>();
        for(Map.Entry<String,Sample> entry:samples.entrySet()){
            Sample s=entry.getValue();if(s.names.size()<2||s.names.size()>12)continue;
            List<String> names=new ArrayList<>(s.names);
            for(int i=0;i<names.size();i++)for(int j=0;j<i;j++){
                compare(names.get(i),names.get(j),s.scope,entry.getKey(),true,labelledSuffixes,votes);
                compare(names.get(i),names.get(j),s.scope,entry.getKey(),false,labelledSuffixes,votes);
            }
        }
        for(Map.Entry<Item,String> entry:marked.entrySet()){
            Identity id=ids.get(entry.getKey());String prefix=entry.getValue(),body=id.name.substring(prefix.length()+1);
            String key=id.market+SEP+body;
            if(present.contains(key)||"".equals(categoryOwners.get(key)))vote(votes,id.market+SEP+"c"+prefix,body,body);
        }
        Map<String,Set<String>> patterns=new HashMap<>();
        for(Map.Entry<String,Vote> e:votes.entrySet())if(e.getValue().learned()){
            int pos=e.getKey().lastIndexOf(SEP);String market=e.getKey().substring(0,pos);
            Set<String> rules=patterns.get(market);if(rules==null){rules=new HashSet<>();patterns.put(market,rules);}
            rules.add(e.getKey().substring(pos+1));
        }
        Map<Item,String> proposed=new IdentityHashMap<>();Map<String,String> proposedBy=new HashMap<>();
        for(Item item:items){
            Identity id=ids.get(item);Set<String> rules=patterns.get(id.market);if(rules==null)continue;
            String name=id.name,body=name;String[] w=name.split(" ");
            for(int length=1;length<w.length&&length<=3;length++){
                String front=part(w,0,length),back=part(w,w.length-length,w.length);
                if(rules.contains("p"+front)||(front.equals(marked.get(item))&&rules.contains("c"+front)))body=part(w,length,w.length);
                else if(rules.contains("s"+back))body=part(w,0,w.length-length);
            }
            if(!body.equals(name)&&distinctive(body)){proposed.put(item,body);register(proposedBy,id.market+SEP+body,name);}
        }
        for(Map.Entry<Item,String> e:proposed.entrySet()){
            Identity id=ids.get(e.getKey());String body=e.getValue(),k=id.market+SEP+body;
            if(present.contains(k)||"".equals(proposedBy.get(k))){id.display=shortenedDisplay(id.display,body);id.name=body;}
        }
        reconcileNumberedGuideIds(items,ids);
    }

    /** In a single market, foo.xx and foo7.xx may describe the same named station 7.
     * Require a unique owner for each ID and verify the literal stem in a feed name. */
    private static void reconcileNumberedGuideIds(List<Item> items,IdentityHashMap<Item,Identity> ids){
        Map<String,String> owners=new HashMap<>();Map<String,Set<String>> stationIds=new HashMap<>();
        for(Item item:items){
            Identity id=ids.get(item);if(id.guide.isEmpty())continue;
            register(owners,id.market+SEP+id.guide,id.name);
            String k=id.market+SEP+id.name;Set<String> gs=stationIds.get(k);
            if(gs==null){gs=new HashSet<>();stationIds.put(k,gs);}gs.add(id.guide);
        }
        Map<String,String> substitutions=new HashMap<>();
        for(Item item:items){
            Identity id=ids.get(item);if(id.guide.isEmpty()||id.country.isEmpty())continue;
            String k=id.market+SEP+id.name;
            Set<String> gs=stationIds.get(k);if(gs.size()!=2)continue;
            Matcher n=NUMBER.matcher(id.name);if(!n.find())continue;String num=n.group(1);if(n.find())continue;
            int dot=id.guide.lastIndexOf('.');if(dot<1)continue;
            String stem=id.guide.substring(0,dot),domain=id.guide.substring(dot);
            if(!domain.equalsIgnoreCase("."+id.country)||!stem.endsWith(num))continue;
            String shortStem=stem.substring(0,stem.length()-num.length());
            if(shortStem.length()<3||!LETTERS.matcher(shortStem).matches()||!gs.contains(shortStem+domain))continue;
            if(!id.name.equals(owners.get(id.market+SEP+id.guide))||!id.name.equals(owners.get(id.market+SEP+shortStem+domain)))continue;
            String original=" "+Channels.key(item.name)+" ";
            if(original.contains(" "+shortStem+" ")||original.contains(" "+stem+" "))substitutions.put(id.market+SEP+shortStem+domain,id.guide);
        }
        for(Item item:items){Identity id=ids.get(item);String alias=substitutions.get(id.market+SEP+id.guide);if(alias!=null)id.guide=alias;}
    }
}
