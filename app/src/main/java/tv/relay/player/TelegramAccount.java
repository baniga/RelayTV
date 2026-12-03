package tv.relay.player;

import android.content.Context;
import android.os.Build;
import org.drinkless.tdlib.Client;
import org.drinkless.tdlib.TdApi;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

final class TelegramAccount {
    private static TelegramAccount instance;
    final Context app;
    interface Requests { void send(TdApi.Function<?> request,Client.ResultHandler reply); }
    private Requests requests;
    volatile boolean sending;
    volatile long stateSince;
    private long revision;
    boolean hasCredentials(){return !credentials().isEmpty();}
    private String credentials(){
        if (!BuildConfig.TELEGRAM_APP.isEmpty()) return BuildConfig.TELEGRAM_APP;
        return new DiscoveryKeys(app).get("telegram");
    }
    volatile TdApi.AuthorizationState state;
    volatile String problem = "";
    volatile Runnable listener;

    static synchronized TelegramAccount get(Context context) throws IOException {
        if (Build.VERSION.SDK_INT < 26) throw new IOException("חיבור Telegram דורש Android 8 ומעלה.");
        if (instance == null) {
            TelegramAccount account = new TelegramAccount(context.getApplicationContext());
            try { account.start(); }
            catch (LinkageError e) { throw new IOException("רכיב Telegram אינו נתמך במכשיר הזה."); }
            instance = account;
        }
        return instance;
    }
    private TelegramAccount(Context context) { app=context; }

    private synchronized void start() {
        Client client=Client.create(update -> {
            if(update instanceof TdApi.UpdateAuthorizationState)
                updateState(((TdApi.UpdateAuthorizationState)update).authorizationState);
        },null,null);
        requests=client::send;
    }

    private void updateState(TdApi.AuthorizationState next){
        synchronized(this){
            revision++;
            state=next;
            stateSince=android.os.SystemClock.elapsedRealtime();
            sending=false;
            problem="";
            notifyAll();
        }
        if(next instanceof TdApi.AuthorizationStateWaitTdlibParameters)configure();
        if(next instanceof TdApi.AuthorizationStateClosed){
            synchronized(TelegramAccount.class){if(instance==this)instance=null;}
        }
        changed();
    }

    synchronized void configure() {
        if (!(state instanceof TdApi.AuthorizationStateWaitTdlibParameters)) return;
        String[] parts=credentials().split(":",2);
        if (parts.length!=2) { changed(); return; }
        TdApi.SetTdlibParameters p=new TdApi.SetTdlibParameters();
        p.apiId=Integer.parseInt(parts[0]);
        p.apiHash=parts[1];
        p.databaseDirectory=new File(app.getNoBackupFilesDir(),"telegram").getPath();
        p.filesDirectory=new File(app.getCacheDir(),"telegram-media").getPath();
        p.databaseEncryptionKey=new byte[0];
        p.useFileDatabase=true;
        p.useChatInfoDatabase=true;
        p.useMessageDatabase=true;
        p.systemLanguageCode="he"; p.deviceModel=Build.MODEL;
        p.systemVersion=Build.VERSION.RELEASE; p.applicationVersion=BuildConfig.VERSION_NAME;
        auth(p);
    }
    void changed() { Runnable r=listener; if (r!=null) r.run(); }
    synchronized void auth(TdApi.Function<?> request) {
        if(sending)return;
        long ticket=++revision;
        sending=true;
        problem="";
        requests.send(request,result->{
            synchronized(this){
                if(ticket!=revision)return;
                sending=false;
                if(result instanceof TdApi.Error)problem=error((TdApi.Error)result).getMessage();
            }
            changed();
        });
        changed();
    }
    boolean ready() { return state instanceof TdApi.AuthorizationStateReady; }

    synchronized void awaitReady() throws IOException {
        long end=android.os.SystemClock.elapsedRealtime()+15000;
        while(!ready() && (state==null || state instanceof TdApi.AuthorizationStateWaitTdlibParameters)) {
            long remaining=end-android.os.SystemClock.elapsedRealtime();
            if(remaining<=0) break;
            try { wait(remaining); }
            catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new InterruptedIOException();}
        }
        if(!ready()) throw new IOException("פתח את חיבור Telegram במסך גילוי.");
    }

    private static IOException error(TdApi.Error e) {
        String m=e.message==null?"":e.message;
        if(m.contains("API_ID")) return new IOException("חיבור Telegram אינו זמין בגרסה הזו.");
        if(m.contains("CODE_INVALID")||m.contains("CODE_EMPTY")) return new IOException("קוד האימות שגוי.");
        if(m.contains("EXPIRED")) return new IOException("תוקף הקוד פג. בקש קוד חדש.");
        if(m.contains("PASSWORD_HASH_INVALID")) return new IOException("סיסמת האימות הדו־שלבי שגויה.");
        if(m.contains("PHONE_NUMBER")) return new IOException("בדוק את מספר הטלפון ואת קידומת המדינה.");
        if(e.code==429) return new IOException("Telegram הגביל זמנית את מספר הבקשות. נסה שוב מאוחר יותר.");
        return new IOException("Telegram לא השלים את הבקשה ("+e.code+").");
    }

    <T extends TdApi.Object> T call(TdApi.Function<T> request) throws IOException {
        ArrayBlockingQueue<TdApi.Object> reply=new ArrayBlockingQueue<>(1);
        requests.send(request,reply::offer);
        try {
            TdApi.Object result=reply.poll(30,TimeUnit.SECONDS);
            if(result==null) throw new IOException("החיבור ל־Telegram התעכב. נסה שוב.");
            if(result instanceof TdApi.Error) throw error((TdApi.Error)result);
            @SuppressWarnings("unchecked") T value=(T)result;
            return value;
        } catch(InterruptedException e) { Thread.currentThread().interrupt();throw new InterruptedIOException(); }
    }

    static final class Hit {
        final long chatId,messageId;
        final String label,caption;
        String chat="";
        Hit(TdApi.Message msg,String label,TdApi.FormattedText text) {
            chatId=msg.chatId; messageId=msg.id;
            this.label=label==null?"":label;
            caption=text==null||text.text==null?"":text.text;
        }
    }
    static TdApi.File media(TdApi.Message msg) {
        if(msg.content instanceof TdApi.MessageVideo) return ((TdApi.MessageVideo)msg.content).video.video;
        if(msg.content instanceof TdApi.MessageDocument) {
            TdApi.Document d=((TdApi.MessageDocument)msg.content).document;
            if ((d.mimeType!=null && d.mimeType.startsWith("video/")) ||
                    (d.fileName!=null && d.fileName.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|mkv|avi|webm|mov|m4v|ts|mpeg|mpg)"))) return d.document;
        }
        return null;
    }
    List<Hit> search(Collection<String> terms,int season,int episode) throws IOException {
        if(!ready()) throw new IOException("התחבר ל־Telegram כדי לחפש מקורות.");
        Map<String,Hit> hits=new LinkedHashMap<>();
        Map<Long,String> chats=new HashMap<>();
        for(String term:terms) {
            if(term.trim().isEmpty()) continue;
            for(TdApi.SearchMessagesFilter filter:new TdApi.SearchMessagesFilter[]{new TdApi.SearchMessagesFilterVideo(),new TdApi.SearchMessagesFilterDocument()}) {
                String offset="";
                for(int page=0;page<3;page++) {
                    if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    TdApi.FoundMessages found=call(new TdApi.SearchMessages(null,term,offset,60,filter,null,0,0));
                    for(TdApi.Message msg:found.messages) {
                        if(msg.chatId>=0 || media(msg)==null) continue;
                        Hit hit;
                        if(msg.content instanceof TdApi.MessageVideo) {
                            TdApi.MessageVideo v=(TdApi.MessageVideo)msg.content; hit=new Hit(msg,v.video.fileName,v.caption);
                        } else {
                            TdApi.MessageDocument v=(TdApi.MessageDocument)msg.content; hit=new Hit(msg,v.document.fileName,v.caption);
                        }
                        if(DiscoveryCatalog.episodeMatches(hit.label+" "+hit.caption,season,episode))
                            hits.put(msg.chatId+":"+msg.id,hit);
                    }
                    if(found.nextOffset==null||found.nextOffset.isEmpty()||found.nextOffset.equals(offset)||hits.size()>=30) break;
                    offset=found.nextOffset;
                }
            }
        }
        for(Hit hit:hits.values()) {
            if(!chats.containsKey(hit.chatId)) {
                if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                try { chats.put(hit.chatId,call(new TdApi.GetChat(hit.chatId)).title); }
                catch(InterruptedIOException stopped){throw stopped;}
                catch(IOException unavailable){chats.put(hit.chatId,"Telegram");}
            }
            hit.chat=chats.get(hit.chatId);
        }
        return new ArrayList<>(hits.values());
    }
}
