package tv.relay.player;

import org.junit.Test;
import org.json.JSONArray;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;
import static tv.relay.player.Catalog.*;

public class ChannelsTest {
    private static Item feed(String title,String guide,String group,String id,int days){
        Item f=new Item();f.name=title;f.tvg=guide;f.group=group;f.id=id;f.days=days;f.url="https://example.test/live/u/p/"+id+".ts";return f;
    }
    @Test public void qualityCopiesAcrossCategoriesShareArchiveButKeepEditions(){
        Item epg=feed("IL | כאן 11 HD","kan11.il","News","1",0);
        Item archive=feed("[IL] כאן 11 FHD","null","Replay","2",7);
        Item shifted=feed("IL: כאן 11 +1","kan11.il","News","3",3);
        List<Channels.Channel> groups=Channels.build(Arrays.asList(archive,shifted,epg));
        assertEquals(2,groups.size());
        Channels.Channel c=groups.get(0);assertSame(archive,c.primary());assertEquals(2,c.feeds.size());
        assertTrue(c.feeds.contains(epg));assertTrue(c.covers(archive,1000,2000));assertFalse(c.covers(epg,1000,2000));
    }
    @Test public void ambiguousIdentifierlessCopyCannotBridgeConflictingIdentifiers(){
        List<Item> input=Arrays.asList(feed("Metro HD","east.id","News","1",1),feed("Metro SD","","Other","2",0),
                feed("Metro 4K","west.id","News","3",3),feed("Metro UHD","","Archive","4",1));
        for(int i=0;i<8;i++){Collections.shuffle(input,new Random(i));assertEquals(3,Channels.build(input).size());}
    }
    @Test public void countriesAndRegionsSurviveReusedScheduleIds(){
        Item east=feed("Station HD","one","US East","4",1),west=feed("Station SD","one","US West","5",1);
        Item abroad=feed("Station HD","one","CA East","6",0);
        Item region=feed("Station London","one","UK","7",0);
        assertEquals(4,Channels.build(Arrays.asList(east,west,abroad,region)).size());
    }
    @Test public void relatedNamesWithOneGuideIdCanUseAnAbbreviation(){
        assertEquals(1,Channels.build(Arrays.asList(feed("ABC","net.id","US","1",0),
                feed("Alpha Broadcasting Corporation HD","net.id","US","2",2))).size());
    }
    @Test public void translatedLabelsShareAnIdentifierAndCountryFlagsStayDistinct(){
        Item a=feed("🇮🇱 כאן 11 HD","kan11","News","1",0),b=feed("IL | Kan 11 SD","kan11","Archive","2",3);
        Item foreign=feed("🇨🇦 Kan 11 HD","kan11","News","3",0);
        assertEquals(2,Channels.build(Arrays.asList(a,b,foreign)).size());
    }
    @Test public void identicalStreamsCanUseUnrelatedNamesButHeadersMaySelectAnotherFeed(){
        Item a=feed("Newsroom","","News","1",0),b=feed("Daily bulletin","","Local","2",0),c=feed("Third station","","Local","3",0);
        b.url=a.url;c.url=a.url;c.headers.put("Referer","https://other.example.test");
        assertEquals(2,Channels.build(Arrays.asList(a,b,c)).size());
    }
    @Test public void israelGuideAndArchiveMatchAcrossCarrierLabels(){
        Item archive=feed("IL: YES 12 ᴴᴰ ◉","TS","IL| HEBREW","1",3);
        Item donor=feed("TV: YES 12 KESHET ᴿᴬᵂ","12keshet.il","IL| HEBREW","2",0);
        Item event=feed("IL: KESHET 12 (EVENT)","12keshet.il","IL| HEBREW","3",0);
        List<Channels.Channel> channels=Channels.build(Arrays.asList(archive,donor,event));
        assertEquals(2,channels.size());
        for(Channels.Channel c:channels)if(c.name().equals("קשת 12")){assertEquals(2,c.feeds.size());assertSame(archive,c.primary());return;}
        fail("unified public channel missing");
    }
    @Test public void slotDoesNotClaimTimeCoveredByNamedShow(){
        TreeMap<Long,Program> merged=new TreeMap<>();
        Provider.addProgram(merged,new Program("TimeShift 17",100,200,null));
        Provider.addProgram(merged,new Program("News",110,150,null));
        assertEquals(1,merged.size());assertEquals("News",merged.firstEntry().getValue().title);
    }
    @Test public void borrowedGuideReplaysAccordingToTargetArchiveClock(){
        Item target=feed("Channel","TS","news","abc",3);
        Program slot=new Program("TimeShift 1",3600,7200,"1970-01-01 01:00:00");
        java.text.SimpleDateFormat utc=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));Catalog.observeArchiveClock(target,slot,utc);
        Program donor=new Program("News",3660,5400,"1970-01-01 02:01:00");donor.donor="xyz";
        assertEquals("1970-01-01 01:01:00",Catalog.replayStamp(target,donor));
    }
    @Test public void manualJoinPersistsAndCanBeReversedWithoutModifyingAutoMatches()throws Exception{
        List<Channels.Channel> base=Channels.build(Arrays.asList(feed("ערוץ מקומי","a","News","55",0),feed("Local","b","Replay","19",3)));
        Source s=new Source();s.joins.put(new JSONArray().put("xc/55").put("xc/19"));
        List<Channels.Channel> merged=Channels.joined(base,Source.restore(s.json()).joins);
        assertEquals(1,merged.size());assertEquals("ערוץ מקומי",merged.get(0).name());assertEquals("19",merged.get(0).primary().id);
        assertEquals(2,merged.get(0).manualKeys.size());assertEquals(2,Channels.joined(base,new JSONArray()).size());
    }
    @Test public void guideDisplayNameIsUsedOnlyWhenUnambiguous()throws Exception{
        String a="<channel id='x'><display-name>Local TV</display-name></channel>";
        String b="<channel id='y'><display-name>Local TV</display-name></channel>";
        String ep="<programme channel='x' start='20261201120000 +0000' stop='20261201130000 +0000'><title>Show</title></programme>";
        for(boolean ambiguous:new boolean[]{false,true}){
            String xml="<tv>"+a+(ambiguous?b:"")+ep+"</tv>";List<Program> out=new ArrayList<>();
            Provider.xmltv(new ByteArrayInputStream(xml.getBytes("UTF-8")),Collections.emptySet(),Collections.singleton("local tv"),0,2000000000,out);
            assertEquals(ambiguous?0:1,out.size());
        }
    }
    @Test public void unionDoesNotShowTwiceAnOverlappingListing(){
        TreeMap<Long,Program> merged=new TreeMap<>();Provider.addProgram(merged,new Program("A",100,200,null));
        Provider.addProgram(merged,new Program("Alternative title",102,202,null));Provider.addProgram(merged,new Program("Next",200,300,null));
        assertEquals(2,merged.size());assertEquals("A",merged.get(100L).title);
    }
    @Test public void xcTaggedPlaylistCanUseItsOwnArchive(){
        Item i=feed("Local","","Live","42",2);i.id="";i.mode="xc";
        assertTrue(hasArchive(i));
        try{assertEquals("https://example.test/timeshift/u/p/60/1970-01-01:00-00/42.ts",archive(new Source(),i,new Program("",0,3600,null),4000));}
        catch(IOException e){throw new AssertionError(e);}
    }
    @Test public void fiftyThousandFeedsBecomeTenThousandChannels(){
        List<Item> in=new ArrayList<>();
        for(int n=0;n<10000;n++)for(int k=0;k<5;k++)in.add(feed("Station "+n+(k%2==0?" HD":" FHD"),
                k==0?"guide."+n:"","Package "+k,n+"-"+k,k==3?7:0));
        List<Channels.Channel> out=Channels.build(in);assertEquals(10000,out.size());
        for(Channels.Channel c:out){assertEquals(5,c.feeds.size());assertEquals(7,c.primary().days);}
    }
}
