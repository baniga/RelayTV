package tv.relay.player;

import android.app.Activity;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.drinkless.tdlib.TdApi;
import static tv.relay.player.Catalog.*;

/** Session-local source handles keep URLs, passwords and the private catalogue on the TV. */
public final class PhoneCatalog {
    private final MainActivity host;
    private final IdentityHashMap<Source,String> ids=new IdentityHashMap<>();
    public PhoneCatalog(Activity activity){host=(MainActivity)activity;}
    static void clearCache(ExecutorService worker,CatalogueStore store){
        worker.submit(()->{synchronized(CatalogueStore.class){CatalogueStore.remove(store.dir);}});
    }
    private String id(Source s){if(!ids.containsKey(s))ids.put(s,UUID.randomUUID().toString());return ids.get(s);}
    private int index(String key){
        List<Source> all=host.phoneSources();
        for(int i=0;i<all.size();i++)if(id(all.get(i)).equals(key))return i;
        throw new IllegalArgumentException();
    }
    public JSONArray sources()throws Exception{
        JSONArray list=new JSONArray();List<Source> all=host.phoneSources();
        for(int i=0;i<all.size();i++){
            Source s=all.get(i);
            list.put(new JSONObject().put("id",id(s)).put("name",s.name).put("type",s.xc()?"Xtream":s.local.isEmpty()?"M3U":"קובץ")
                    .put("active",i==host.phoneSelected()));
        }return list;
    }
    public boolean hasTmdb(){return !new DiscoveryKeys(host).get("tmdb").isEmpty();}
    public void change(String op,JSONObject b)throws Exception{
        switch(op){
            case "sourceAdd":{
                String type=b.getString("type"),name=b.optString("name").trim(),address=b.getString("address").trim();
                if(type.equals("xtream"))host.phoneAppend(Collections.singletonList(account(address,b.getString("user").trim(),b.getString("pass"),name)));
                else if(type.equals("link")||type.equals("m3u")){
                    List<Source> items=links(address,name);
                    if(type.equals("m3u"))for(Source s:items){s.base="";s.user="";s.pass="";}host.phoneAppend(items);
                }else if(type.equals("file")){
                    if(address.startsWith("{")){host.phoneAppend(links(address,name));break;}
                    if(!address.startsWith("#EXTM3U"))throw new IllegalArgumentException();
                    Source s=new Source();s.name=name.isEmpty()?"רשימה מקומית":name;
                    File f=File.createTempFile("playlist-",".m3u",host.getFilesDir());boolean saved=false;
                    try{
                        try(Writer w=new OutputStreamWriter(new FileOutputStream(f),"UTF-8")){w.write(address);}
                        s.local=f.getName();host.phoneAppend(Collections.singletonList(s));saved=true;
                    }finally{if(!saved)f.delete();}
                }else throw new IllegalArgumentException();
                break;
            }
            case "sourceSelect":host.phoneActivate(index(b.getString("id")));break;
            case "sourceRefresh":host.phoneRefresh(index(b.getString("id")));break;
            case "sourceRemove":host.removeSource(index(b.getString("id")));break;
            case "sourceRename":{
                String name=b.getString("name").trim();if(name.isEmpty()||name.length()>200)throw new IllegalArgumentException();
                host.phoneSources().get(index(b.getString("id"))).name=name;host.phoneSave();break;
            }
            case "tmdb":{
                DiscoveryKeys keys=new DiscoveryKeys(host);
                if(b.optBoolean("clear"))keys.remove("tmdb");
                else {String key=b.getString("key").trim();if(key.isEmpty()||key.length()>4096)throw new IllegalArgumentException();keys.put("tmdb",key);}break;
            }
            case "prioritySave":{
                Provider p=PriorityGuide.provider(host);if(p==null||!id(p.source).equals(b.getString("id")))throw new IllegalArgumentException();
                JSONArray a=b.getJSONArray("rules");if(a.length()>3)throw new IllegalArgumentException();
                List<String> rules=new ArrayList<>();for(int i=0;i<a.length();i++){String v=a.getString(i);
                    if(!(v.startsWith("m:")||v.startsWith("g:"))||v.length()>512||rules.contains(v))throw new IllegalArgumentException();rules.add(v);}
                PriorityGuide.save(p,rules);break;
            }
            default:throw new IllegalArgumentException();
        }
    }
    public Callable<JSONObject> priority()throws Exception {
        Provider p=PriorityGuide.provider(host);if(p==null)throw new IllegalArgumentException();
        String key=id(p.source);Set<String> favorites=new HashSet<>(p.source.favorites);
        return ()->{
            ChannelIndex index=p.channelIndex(favorites);JSONObject choices=new JSONObject();
            for(ChannelIndex.Market m:index.markets){
                if(!m.key.isEmpty())choices.put("m:"+m.key,m.label);
                for(String group:m.groups.keySet())choices.put("g:"+group,group);
            }
            return new JSONObject().put("id",key).put("choices",choices).put("rules",new JSONArray(PriorityGuide.rules(p)));
        };
    }
    public JSONObject telegram(String op)throws Exception{
        TelegramAccount t=TelegramAccount.get(host);TdApi.AuthorizationState s=t.state;
        if(op.equals("telegramLink") && s instanceof TdApi.AuthorizationStateWaitPhoneNumber)t.auth(new TdApi.RequestQrCodeAuthentication(new long[0]));
        if(op.equals("telegramLogout")&&t.ready())t.auth(new TdApi.LogOut());
        JSONObject result=new JSONObject().put("connected",t.ready()).put("readyForLink",s instanceof TdApi.AuthorizationStateWaitPhoneNumber);
        if(s instanceof TdApi.AuthorizationStateWaitOtherDeviceConfirmation)result.put("link",((TdApi.AuthorizationStateWaitOtherDeviceConfirmation)s).link);
        return result;
    }
}
