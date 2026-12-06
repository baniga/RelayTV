package tv.relay.player;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

final class TelegramSearch {
    static final int RESULT_LIMIT=30;
    private static final Pattern MARKS=Pattern.compile("[\\p{M}\\p{Cf}]+");
    private static final Pattern BREAKS=Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern EXT=Pattern.compile("(?i)\\.(mp4|mkv|avi|webm|mov|m4v|ts|mpeg|mpg)$");
    private static final Pattern LABEL=Pattern.compile("(?iu)^\\s*(?:title|name|movie|series|שם הסרט|שם הסדרה|שם|כותר)\\s*[:：]\\s*");
    private static final Pattern GROUP_TAG=Pattern.compile("^\\s*\\[[^\\]\\r\\n]{1,42}\\]\\s*(?=\\S)");
    private static final Pattern EPISODE=Pattern.compile(
            "(?iu)(?<![0-9])(?:s(?:eason)?[ ._-]*([0-9]{1,3})[ ._–-]*e(?:p(?:isode)?)?[ ._-]*([0-9]{1,4})|"
            +"([0-9]{1,3})\\s*[x×]\\s*([0-9]{1,4})|(?:עונה|season)[ ._:-]*([0-9]{1,3})[ ._,·–:-]*(?:פרק|episode)[ ._:-]*([0-9]{1,4}))(?![0-9])");
    private static final Pattern SUFFIX=Pattern.compile("(?iu)^(?:19[0-9]{2}|20[0-9]{2}|[0-9]{3,4}p|4k|uhd|hdr[0-9]*|"
            +"web|webrip|webdl|bluray|bdrip|brrip|hdtv|dvdrip|remux|x26[45]|h26[45]|av1|hevc|aac|"
            +"s[0-9]{1,3}e[0-9]{1,4}|s[0-9]{1,3}|[0-9]{1,3} *x *[0-9]{1,4}|season|episode|"
            +"עונה|פרק|תרגום|מדובב|כתוביות)(?: |$)");

    static String normalize(String value) {
        if(value==null) return "";
        String clean=MARKS.matcher(Normalizer.normalize(value.replace('×','x'),Normalizer.Form.NFKD)).replaceAll("");
        return BREAKS.matcher(clean.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }
    static List<String> queries(Collection<String> terms) {
        Map<String,String> queries=new LinkedHashMap<>();
        for(String term:terms){
            if(term==null)continue;
            String key=normalize(term);
            if(key.isEmpty()||queries.containsKey(key))continue;
            String cleaned=term.trim().replaceAll("[._]+"," ").replaceAll("\\s+"," ");
            queries.put(key,cleaned);
            if(queries.size()==3)break;
        }
        return new ArrayList<>(queries.values());
    }
    static List<String> episodeQueries(List<String> terms,int season,int episode) {
        if(season<0||episode<1)return Collections.emptyList();
        List<String> out=new ArrayList<>();
        for(String term:terms){
            out.add(term+String.format(Locale.ROOT," S%02dE%02d",season,episode));
            if(term.matches(".*[א-ת].*"))out.add(term+" עונה "+season+" פרק "+episode);
            else out.add(term+" "+season+"x"+String.format(Locale.ROOT,"%02d",episode));
        }
        return out;
    }
    // A title must identify a file or a caption header; mentions in descriptions are not identity.
    static int titleScore(String text,Collection<String> aliases) {
        String raw=text==null?"":text;
        int score=0;
        for(String candidate:Arrays.asList(normalize(raw),normalize(GROUP_TAG.matcher(raw).replaceFirst("")))){
            for(String alias:aliases){
                String key=normalize(alias);
                if(key.isEmpty())continue;
                if(candidate.equals(key))score=Math.max(score,4);
                else if(candidate.startsWith(key+" ")){
                    String rest=candidate.substring(key.length()+1);
                    if(SUFFIX.matcher(rest).find()&&!rest.matches(".*(?:^| )(?:trailer|teaser|sample)(?: |$).*"))
                        score=Math.max(score,3);
                }
            }
        }
        return score;
    }
    private static int episodeEvidence(String value,int season,int episode) {
        Matcher m=EPISODE.matcher(value==null?"":value);
        boolean seen=false;
        while(m.find()){
            seen=true;
            int k=m.group(1)!=null?1:m.group(3)!=null?3:5;
            if(Integer.parseInt(m.group(k))==season&&Integer.parseInt(m.group(k+1))==episode)return 1;
        }
        return seen?-1:0;
    }
    static int score(String file,String caption,Collection<String> aliases,int season,int episode) {
        String stem=EXT.matcher(file==null?"":file.trim()).replaceFirst("");
        String[] lines=(caption==null?"":caption).split("\\r?\\n");
        int filename=titleScore(stem,aliases), header=0;
        StringBuilder headers=new StringBuilder();
        for(int i=0,seen=0;i<lines.length&&seen<3;i++){
            if(normalize(lines[i]).isEmpty())continue;
            seen++;
            headers.append(lines[i]).append('\n');
            header=Math.max(header,titleScore(LABEL.matcher(lines[i]).replaceFirst(""),aliases));
        }
        if(filename==0&&header==0)return 0;
        int local=episodeEvidence(stem,season,episode);
        if(season>=0) {
            if(local<0||(local==0&&episodeEvidence(headers.toString(),season,episode)!=1))return 0;
        } else if(local!=0||episodeEvidence(headers.toString(),season,episode)!=0) return 0;
        return filename*10+header;
    }
    private TelegramSearch(){}
}
