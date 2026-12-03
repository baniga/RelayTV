package tv.relay.player;

import java.util.*;
import static tv.relay.player.Channels.Channel;

final class ChannelIndex {
    static final class Market {
        final String key,label;
        final List<Channel> channels=new ArrayList<>();
        final SortedMap<String,List<Channel>> groups=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        String shortLabel(String group){
            int cut=group.indexOf('|');String name=cut<0?group:group.substring(cut+1).trim();
            String normalized=java.text.Normalizer.normalize(name.replace("ᴿᴬᵂ","RAW"),java.text.Normalizer.Form.NFKC);
            return normalized.replaceFirst("(?i)\\s+(?:FHD|HD|UHD)/RAW$","").trim();
        }
        Market(String key,String label){this.key=key;this.label=label;}
    }
    final Set<Channel> stars=Collections.newSetFromMap(new IdentityHashMap<>());
    final List<Channel> all;
    final List<Market> markets=new ArrayList<>();
    final Map<Channel,String> searchable=new IdentityHashMap<>();
    private static final java.util.regex.Pattern DIVIDER=java.util.regex.Pattern.compile("^\\s*#{3,}.*#{3,}\\s*$");
    private static final Set<String> COUNTRY_CODES=new HashSet<>(Arrays.asList(Locale.getISOCountries()));
    static String marketKey(Channel c){
        String group=c.primary().group;
        int pipe=group.indexOf('|');
        String family=pipe>0?group.substring(0,pipe).trim().toUpperCase(Locale.ROOT):"";
        if("UK".equals(family))return "GB";
        if(COUNTRY_CODES.contains(family))return family;
        return c.country.isEmpty()?family:c.country;
    }
    ChannelIndex(int count){all=new ArrayList<>(count);}
    ChannelIndex(List<Channel> channels,Set<String> saved){
        all=new ArrayList<>(channels.size());Map<String,Market> byKey=new HashMap<>();
        for(Channel c:channels){
            // Providers frequently list a decorated section heading as a stream.
            boolean divider=true;
            for(Catalog.Item f:c.feeds)if(!DIVIDER.matcher(f.name).matches()){divider=false;break;}
            if(divider)continue;
            all.add(c);
            if(!saved.isEmpty())for(Catalog.Item feed:c.feeds)if(saved.contains(Channels.anchor(feed))){stars.add(c);break;}
            String key=marketKey(c);Market market=byKey.get(key);
            if(market==null){
                String label=key.isEmpty()?"קטגוריות נוספות":key;
                if(key.matches("[A-Z]{2}"))label=new Locale("",key).getDisplayCountry(new Locale("he"));
                market=new Market(key,label);byKey.put(key,market);markets.add(market);
            }
            market.channels.add(c);
            String group=c.primary().group;
            List<Channel> subset=market.groups.get(group);
            if(subset==null){subset=new ArrayList<>();market.groups.put(group,subset);}subset.add(c);
            StringBuilder names=new StringBuilder(Channels.key(c.name()));
            for(Catalog.Item feed:c.feeds)if(!feed.name.equalsIgnoreCase(c.name()))names.append('\n').append(Channels.key(feed.name));
            searchable.put(c,names.toString());
        }
        Collections.sort(markets,(a,b)->a.key.isEmpty()?(b.key.isEmpty()?0:1):b.key.isEmpty()?-1:a.label.compareToIgnoreCase(b.label));
    }
    List<Channel> search(List<Channel> base,String query){
        if(query.trim().isEmpty())return base;
        String[] parts=Channels.key(query).split(" ");List<Channel> result=new ArrayList<>();
        for(Channel c:base){
            String haystack=searchable.get(c);boolean match=true;
            for(String part:parts)if(!haystack.contains(part)){match=false;break;}
            if(match)result.add(c);
        }
        return result;
    }
}
