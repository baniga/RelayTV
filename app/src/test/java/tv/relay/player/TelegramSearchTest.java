package tv.relay.player;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class TelegramSearchTest {
    private static List<String> names(String... aliases){return Arrays.asList(aliases);}
    @Test public void movieMustIdentifyTheTitle(){
        assertTrue(TelegramSearch.score("Dune.2021.1080p.mkv","",names("חולית","Dune"),-1,-1)>0);
        assertTrue(TelegramSearch.score("[Dune] 2021.mkv","",names("Dune"),-1,-1)>0);
        assertEquals(0,TelegramSearch.score("Dune.Messiah.2026.mkv","",names("Dune"),-1,-1));
        assertEquals(0,TelegramSearch.score("Another.Movie.2021.mkv","We also recommend Dune",names("Dune"),-1,-1));
        assertEquals(0,TelegramSearch.score("Dune.2021.1080p.Trailer.mkv","",names("Dune"),-1,-1));
        assertEquals(0,TelegramSearch.score("Dune.S01E02.1080p.mkv","",names("Dune"),-1,-1));
    }
    @Test public void sameEpisodeNumberDoesNotMakeItTheSameShow(){
        List<String> aliases=names("המשרד","The Office");
        assertEquals(0,TelegramSearch.score("Another.Show.S02E03.mkv","",aliases,2,3));
        assertEquals(0,TelegramSearch.score("The.Office.S02E30.mkv","",aliases,2,3));
        assertEquals(0,TelegramSearch.score("The.Office.S02E04.mkv","The Office S02E03",aliases,2,3));
        assertTrue(TelegramSearch.score("[Group] The.Office.S02.E03.1080p.mkv","",aliases,2,3)>0);
        assertTrue(TelegramSearch.score("VID123.mp4","🎬\nשם הסדרה: הַמִּשְׂרָד\nעונה 2 · פרק 3",aliases,2,3)>0);
        assertTrue(TelegramSearch.score("The_Office.2×03.mkv","",aliases,2,3)>0);
    }
    @Test public void filenameMatchRanksAboveCaptionOnly(){
        List<String> aliases=names("The Office");
        assertTrue(TelegramSearch.score("The.Office.S02E03.mp4","",aliases,2,3)>
                TelegramSearch.score("clip.mp4","Title: The Office S02E03",aliases,2,3));
    }
    @Test public void normalizedDuplicatesAndTargetedEpisodeVariants(){
        List<String> terms=TelegramSearch.queries(names("The.Office"," The Office ","המשרד"));
        assertEquals(names("The Office","המשרד"),terms);
        assertEquals(names("The Office S02E03","The Office 2x03","המשרד S02E03","המשרד עונה 2 פרק 3"),
                TelegramSearch.episodeQueries(terms,2,3));
        assertTrue(TelegramSearch.episodeQueries(terms,-1,-1).isEmpty());
    }
}
