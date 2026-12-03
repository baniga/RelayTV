package tv.relay.player;

import java.io.StringReader;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.relay.player.Catalog.*;

public class PlaylistRulesTest {
    private static final String[] STATIONS={"Redwood","Juniper","Silverlake","Stargazer"};

    private static String row(String title,String id,String category,String guide,boolean archive){
        return "#EXTINF:-1 tvg-country=\"GB\" group-title=\""+category+"\" tvg-id=\""+guide+"\""+
                (archive?" catchup=\"shift\" catchup-days=\"4\"":"")+","+title+"\nhttps://example.test/"+id+".ts\n";
    }

    private static List<Item> importList(String rows)throws Exception{
        return Catalog.m3u(new StringReader("#EXTM3U\n"+rows),new Source(),"");
    }
    private static String bouquet(String a,String b,boolean suffix,int sharedGuides){
        StringBuilder rows=new StringBuilder();
        for(int i=0;i<STATIONS.length;i++){
            String station=STATIONS[i];
            rows.append(row(suffix?station+" "+a:a+" "+station,"a"+i,"All stations",i<sharedGuides?"guide"+i:"",i==3));
            rows.append(row(suffix?station+" "+b:b+" "+station,"b"+i,"All stations",i<sharedGuides?"guide"+i:"named."+i,false));
        }
        return rows.toString();
    }

    @Test public void newProvidersTeachBothKindsOfAffixAndJoinAnUnseenArchiveToItsGuide()throws Exception{
        for(boolean suffix:new boolean[]{false,true}){
            List<Item> feeds=importList(bouquet(suffix?"Lichen":"Aurora",suffix?"Garnet":"Nimbus",suffix,3));
            for(int i=0;i<4;i++){
                Collections.shuffle(feeds,new Random(i));
                List<Channels.Channel> channels=Channels.build(feeds);
                assertEquals(4,channels.size());
                Channels.Channel last=channels.stream().filter(c->"Stargazer".equals(c.name())).findFirst().get();
                assertEquals(2,last.feeds.size());assertEquals(4,last.primary().days);assertEquals("named.3",last.guide);
            }
        }
    }

    @Test public void aNewPlaylistCannotInheritAnotherProvidersRules()throws Exception{
        assertEquals(4,Channels.build(importList(bouquet("Aurora","Nimbus",false,3))).size());
        String rows=bouquet("Aurora","Nimbus",false,2);
        List<Channels.Channel> next=Channels.build(importList(rows));
        assertTrue(next.stream().anyMatch(c->c.name().equals("Aurora Stargazer")));
        assertTrue(next.stream().anyMatch(c->c.name().equals("Nimbus Stargazer")));
    }

    @Test public void recurringCategoryLabelsCanTeachTheRuleWithoutAnyGuide()throws Exception{
        StringBuilder rows=new StringBuilder();
        for(String station:STATIONS)for(String label:Arrays.asList("AlphaPack","BetaPack")){
            rows.append(row(label+" | "+station,label+station,label,"",false));
        }
        List<Channels.Channel> channels=Channels.build(importList(rows.toString()));
        assertEquals(4,channels.size());
        for(Channels.Channel c:channels){assertEquals(2,c.feeds.size());assertTrue(Arrays.asList(STATIONS).contains(c.name()));}
    }

    @Test public void repeatedCountryScopedGuideAliasNeedsUniqueStationOwners()throws Exception{
        String rows=row("Horizon 7","one","National","horizon.gb",false)+row("Horizon 7","two","National","Horizon7.gb",false)
                +row("Horizon 7 HD","three","National","",true)+row("Horizon 7 +1","four","National","horizon7.gb",false);
        // Sharing a guide with a time-delayed station prevents the numbered alias inference.
        assertEquals(4,Channels.build(importList(rows)).size());
        String clear=rows.substring(0,rows.lastIndexOf("#EXTINF"));
        List<Channels.Channel> matched=Channels.build(importList(clear));
        assertEquals(1,matched.size());assertEquals(3,matched.get(0).feeds.size());assertEquals(4,matched.get(0).primary().days);
        assertEquals(4,Channels.build(importList(clear+row("Horizon 9","nine","National","horizon.gb",false))).size());
    }

    @Test public void languagesAndUnmarkedRegionalSuffixesRemainDistinctEvenWithSharedGuides()throws Exception{
        StringBuilder rows=new StringBuilder();
        for(String station:STATIONS){
            for(String language:Arrays.asList("Tamil","Telugu"))rows.append(row(language+": "+station,language+station,"Channels",station,false));
            rows.append(row(station,station,"Regions",station,false));
            rows.append(row(station+" Fenlands",station+"fen","Regions",station,false));
        }
        assertEquals(16,Channels.build(importList(rows.toString())).size());
    }

    @Test public void reusedSingleGuideAndRegionalEditionsCannotTeachDistributionAffixes()throws Exception{
        StringBuilder repeated=new StringBuilder(),regional=new StringBuilder();
        for(String station:STATIONS){
            for(String p:Arrays.asList("Lichen","Garnet"))repeated.append(row(p+" "+station,p+station,"Channels","same",false));
            for(String p:Arrays.asList("East","West"))regional.append(row(p+" "+station,p+station,"Channels",station,false));
        }
        assertEquals(8,Channels.build(importList(repeated.toString())).size());
        assertEquals(8,Channels.build(importList(regional.toString())).size());
    }
}
