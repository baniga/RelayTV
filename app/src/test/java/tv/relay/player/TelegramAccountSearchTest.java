package tv.relay.player;

import android.content.Context;
import java.lang.reflect.*;
import java.util.*;
import org.drinkless.tdlib.TdApi;
import org.junit.Test;
import static org.junit.Assert.*;

public class TelegramAccountSearchTest {
    private static TelegramAccount account(TelegramAccount.Requests requests)throws Exception {
        Constructor<TelegramAccount> ctor=TelegramAccount.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        TelegramAccount instance=ctor.newInstance((Context)null);
        Field field=TelegramAccount.class.getDeclaredField("requests");
        field.setAccessible(true);
        field.set(instance,requests);
        instance.state=new TdApi.AuthorizationStateReady();
        return instance;
    }
    private static TdApi.Message file(long chatId,long id,String name,String text){
        TdApi.Message msg=new TdApi.Message();
        msg.chatId=chatId;msg.id=id;
        TdApi.MessageDocument content=new TdApi.MessageDocument();
        content.document=new TdApi.Document();
        content.document.document=new TdApi.File();
        content.document.fileName=name; content.document.mimeType="video/mp4";
        content.caption=new TdApi.FormattedText(text,new TdApi.TextEntity[0]);
        msg.content=content;
        return msg;
    }
    private static TdApi.FoundMessages found(String next,TdApi.Message... messages){
        TdApi.FoundMessages result=new TdApi.FoundMessages();
        result.messages=messages; result.nextOffset=next; return result;
    }
    private static TdApi.Chat chat(){
        TdApi.Chat result=new TdApi.Chat();result.title="Test sources";return result;
    }

    @Test public void searchReadsSecondPageDespiteThirtyPlayableFalsePositives()throws Exception{
        List<String> calls=new ArrayList<>();
        TelegramAccount api=account((req,reply)->{
            if(req instanceof TdApi.GetChat){reply.onResult(chat());return;}
            TdApi.SearchMessages s=(TdApi.SearchMessages)req;
            calls.add(s.query+":"+s.offset);
            if(!(s.filter instanceof TdApi.SearchMessagesFilterDocument)||!s.query.equals("North Bay")){
                reply.onResult(found(""));return;
            }
            if(s.offset.isEmpty()){
                TdApi.Message[] irrelevant=new TdApi.Message[30];
                for(int i=0;i<30;i++)irrelevant[i]=file(-100,i+20,"Other.Show.S02E03.1080p.mp4","");
                reply.onResult(found("page2",irrelevant));
            }else{
                TdApi.Message correct=file(-100,9,"North.Bay.S02E03.mp4","");
                reply.onResult(found("",correct,correct,file(123,10,"North.Bay.S02E03.mp4","")));
            }
        });
        List<String> titles=Arrays.asList("North Bay","המפרץ הצפוני");
        List<TelegramAccount.Hit> hits=api.search(titles,titles,2,3);
        assertEquals(1,hits.size());
        assertEquals(9,hits.get(0).messageId);
        assertEquals("Test sources",hits.get(0).chat);
        assertTrue(calls.contains("North Bay:page2"));
    }
    @Test public void manualQueryDoesNotBecomeTheSelectedTitle()throws Exception{
        TelegramAccount api=account((req,reply)->{
            if(req instanceof TdApi.GetChat){reply.onResult(chat());return;}
            TdApi.SearchMessages s=(TdApi.SearchMessages)req;
            assertEquals("1080p",s.query);
            reply.onResult(s.filter==null?found("",file(-99,11,"North.Bay.2022.1080p.mp4",""),
                    file(-99,12,"1080p.mp4",""),file(-99,13,"Other.Film.2022.1080p.mp4","")):found(""));
        });
        List<TelegramAccount.Hit> hits=api.search(Collections.singleton("1080p"),Collections.singleton("North Bay"),-1,-1);
        assertEquals(1,hits.size());
        assertEquals(11,hits.get(0).messageId);
    }
    @Test public void matchesEpisodeQueryAndRanksFilenameFirst()throws Exception{
        TelegramAccount api=account((req,reply)->{
            if(req instanceof TdApi.GetChat){reply.onResult(chat());return;}
            TdApi.SearchMessages s=(TdApi.SearchMessages)req;
            reply.onResult(s.query.contains("S02E03")?found("",
                    file(-99,1,"raw.mp4","North Bay S02E03"),file(-99,2,"North.Bay.S02E03.mp4","")):found(""));
        });
        List<String> titles=Collections.singletonList("North Bay");
        List<TelegramAccount.Hit> hits=api.search(titles,titles,2,3);
        assertEquals(2,hits.size());
        assertEquals(2,hits.get(0).messageId);
    }
}
