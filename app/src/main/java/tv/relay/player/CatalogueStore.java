package tv.relay.player;

import android.system.Os;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.*;

/** Private on-disk catalogue. The format version belongs to the data, independent of APK versions. */
final class CatalogueStore {
    private static final int MAGIC=0x524c5931, END=0x454e4431;
    final File dir,file;
    CatalogueStore(File files,Source source){
        Item key=new Item();key.url=source.base+"\n"+source.user+"\n"+source.pass+"\n"+source.url+"\n"+source.local;
        dir=new File(files,"catalogues/"+anchor(key).substring(2));file=new File(dir,"index");
    }
    static final class Snapshot {
        String generation,joins,zone,output,guide;
        boolean api;
        List<String> guides=new ArrayList<>();
        List<Item> playlist;
        List<Channel> automatic,channels;
        ChannelIndex index;
    }
    interface Writer {void write(DataOutputStream out)throws IOException;}
    static void atomic(File file,Writer writer)throws IOException{
        File dir=file.getParentFile();
        if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())throw new IOException("לא ניתן לשמור את האינדקס במכשיר.");
        File tmp=File.createTempFile("pending-",".tmp",dir);
        try(FileOutputStream stream=new FileOutputStream(tmp)){
            GZIPOutputStream gzip=new GZIPOutputStream(new BufferedOutputStream(stream,65536),32768);
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(gzip,65536))){
                writer.write(out);out.flush();gzip.finish();gzip.flush();stream.getFD().sync();
            }
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            try{Os.rename(tmp.getPath(),file.getPath());}catch(android.system.ErrnoException e){throw new IOException(e);}
        }finally{tmp.delete();}
    }
    static DataInputStream input(File f)throws IOException{
        FileInputStream stream=new FileInputStream(f);
        try{return new DataInputStream(new BufferedInputStream(new GZIPInputStream(new BufferedInputStream(stream,65536),32768),65536));}
        catch(IOException e){stream.close();throw e;}
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    static int count(DataInputStream in)throws IOException{
        int n=in.readInt();if(n<0||n>2000000)throw new IOException("Invalid catalogue length");return n;
    }
    static void string(DataOutputStream out,String s)throws IOException{
        if(s==null){out.writeInt(-1);return;}
        if(s.isEmpty()){out.writeInt(0);return;}
        byte[] bytes=s.getBytes("UTF-8");out.writeInt(bytes.length);out.write(bytes);
    }
    static String string(DataInputStream in)throws IOException{
        int n=in.readInt();if(n==-1)return null;if(n==0)return "";
        if(n<0||n>64*1024*1024)throw new IOException("Invalid string");
        byte[] bytes=new byte[n];in.readFully(bytes);return new String(bytes,"UTF-8");
    }
    private static void strings(DataOutputStream out,Collection<String> values)throws IOException{
        out.writeInt(values.size());for(String s:values)string(out,s);
    }
    private static void strings(DataInputStream in,Collection<String> values)throws IOException{
        for(int n=count(in);n>0;n--)values.add(string(in));
    }
    static void item(DataOutputStream d,Item i)throws IOException{
        for(String s:new String[]{i.name,i.url,i.group,i.kind,i.id,i.tvg,i.guideName,i.country,i.language,i.shift,i.logo,i.show,i.season,i.mode,i.template})string(d,s);
        string(d,i.id.isEmpty()&&LIVE.equals(i.kind)?anchor(i):null);
        d.writeInt(i.days);d.writeInt(i.headers.size());
        for(Map.Entry<String,String> h:i.headers.entrySet()){string(d,h.getKey());string(d,h.getValue());}
    }
    static Item item(DataInputStream d)throws IOException{
        Item i=new Item();i.name=string(d);i.url=string(d);i.group=string(d);i.kind=string(d);i.id=string(d);i.tvg=string(d);
        i.guideName=string(d);i.country=string(d);i.language=string(d);i.shift=string(d);i.logo=string(d);
        i.show=string(d);i.season=string(d);i.mode=string(d);i.template=string(d);i.anchorKey=string(d);if(i.anchorKey!=null)i.anchorUrl=i.url;i.days=d.readInt();
        for(int n=count(d);n>0;n--)i.headers.put(string(d),string(d));return i;
    }
    private static void channel(DataOutputStream d,Channel c,Map<Item,Integer> ids)throws IOException{
        Identity a=c.identity;
        for(String s:new String[]{a.display,a.name,a.guide,a.market,a.country,a.lang,a.edition,a.shift,a.alias,c.guide,c.country,c.lang,c.groupEdition})string(d,s);
        d.writeInt(c.days);strings(d,c.manualKeys);d.writeInt(c.feeds.size());for(Item i:c.feeds)d.writeInt(ids.get(i));
    }
    private static Channel channel(DataInputStream d,List<Item> items)throws IOException{
        Channel c=new Channel(new Identity(string(d),string(d),string(d),string(d),string(d),string(d),string(d),string(d),string(d)));
        c.guide=string(d);c.country=string(d);c.lang=string(d);c.groupEdition=string(d);c.days=d.readInt();strings(d,c.manualKeys);
        for(int n=count(d);n>0;n--)c.feeds.add(items.get(d.readInt()));
        if(c.feeds.isEmpty())throw new IOException("Empty channel");return c;
    }
    void save(Snapshot s)throws IOException{atomic(file,d->{
        d.writeInt(MAGIC);string(d,s.generation);string(d,s.joins);d.writeBoolean(s.api);
        string(d,s.zone);string(d,s.output);string(d,s.guide);strings(d,s.guides);
        List<Item> items=s.api?new ArrayList<>():s.playlist;
        if(s.api)for(Channel c:s.automatic)items.addAll(c.feeds);
        Map<Item,Integer> feeds=new IdentityHashMap<>();d.writeInt(items.size());
        for(int i=0;i<items.size();i++){check();Item feed=items.get(i);feeds.put(feed,i);item(d,feed);}
        Map<Channel,Integer> automatic=new IdentityHashMap<>();d.writeInt(s.automatic.size());
        for(int i=0;i<s.automatic.size();i++){check();Channel c=s.automatic.get(i);automatic.put(c,i);channel(d,c,feeds);}
        Map<Channel,Integer> ids=new IdentityHashMap<>();d.writeInt(s.channels.size());
        for(int i=0;i<s.channels.size();i++){
            Channel c=s.channels.get(i);ids.put(c,i);Integer base=automatic.get(c);d.writeInt(base==null?-1:base);if(base==null)channel(d,c,feeds);
        }
        d.writeInt(s.index.all.size());for(Channel c:s.index.all){check();d.writeInt(ids.get(c));string(d,s.index.searchable.get(c));}
        d.writeInt(s.index.markets.size());
        for(ChannelIndex.Market m:s.index.markets){
            string(d,m.key);string(d,m.label);d.writeInt(m.channels.size());
            for(Channel c:m.channels)d.writeInt(ids.get(c));
            d.writeInt(m.groups.size());
            for(Map.Entry<String,List<Channel>> g:m.groups.entrySet()){
                string(d,g.getKey());d.writeInt(g.getValue().size());for(Channel c:g.getValue())d.writeInt(ids.get(c));
            }
        }
        d.writeInt(END);
        int extras=0;for(Item i:items)if(hasMedia(i))extras++;
        d.writeInt(extras);
        for(int n=0;n<items.size();n++){Item i=items.get(n);if(hasMedia(i)){
            d.writeInt(n);string(d,i.genre);string(d,i.release);string(d,i.plot);d.writeInt(i.episode);
        }}
    });}
    private static boolean hasMedia(Item i){return !i.genre.isEmpty()||!i.release.isEmpty()||!i.plot.isEmpty()||i.episode>0;}
    Snapshot load(Set<String> favorites)throws IOException{
        try(DataInputStream d=input(file)){
            if(d.readInt()!=MAGIC)throw new IOException("Unknown catalogue format");
            Snapshot s=new Snapshot();s.generation=string(d);s.joins=string(d);s.api=d.readBoolean();
            s.zone=string(d);s.output=string(d);s.guide=string(d);strings(d,s.guides);
            int size=count(d);List<Item> items=new ArrayList<>(size);
            for(int i=0;i<size;i++){check();items.add(item(d));}if(!s.api)s.playlist=items;
            size=count(d);s.automatic=new ArrayList<>(size);
            for(int i=0;i<size;i++){check();s.automatic.add(channel(d,items));}
            size=count(d);s.channels=new ArrayList<>(size);
            for(int i=0;i<size;i++){int base=d.readInt();s.channels.add(base<0?channel(d,items):s.automatic.get(base));}
            size=count(d);s.index=new ChannelIndex(size);
            for(int i=0;i<size;i++){
                check();Channel c=s.channels.get(d.readInt());s.index.all.add(c);s.index.searchable.put(c,string(d));
                if(!favorites.isEmpty())for(Item f:c.feeds)if(favorites.contains(anchor(f))){s.index.stars.add(c);break;}
            }
            for(int n=count(d);n>0;n--){
                ChannelIndex.Market m=new ChannelIndex.Market(string(d),string(d));s.index.markets.add(m);
                for(int k=count(d);k>0;k--)m.channels.add(s.channels.get(d.readInt()));
                for(int k=count(d);k>0;k--){String group=string(d);int len=count(d);List<Channel> rows=new ArrayList<>(len);
                    for(int j=0;j<len;j++)rows.add(s.channels.get(d.readInt()));m.groups.put(group,rows);}
            }
            if(d.readInt()!=END)throw new IOException("Incomplete catalogue");
            d.mark(1);if(d.read()==-1)return s;d.reset();
            for(int n=count(d);n>0;n--){Item i=items.get(d.readInt());i.genre=string(d);i.release=string(d);i.plot=string(d);i.episode=d.readInt();}
            if(d.read()!=-1)throw new IOException("Invalid catalogue trailer");return s;
        }catch(IndexOutOfBoundsException|NullPointerException e){throw new IOException("Invalid catalogue",e);}
    }
    String generation(){
        try(DataInputStream d=input(file)){return d.readInt()==MAGIC?string(d):null;}catch(IOException e){return null;}
    }
    File queryFile(String generation,String action,String parameter){
        Item key=new Item();key.url=action+"\n"+parameter;
        return new File(new File(dir,"queries-"+generation),anchor(key).substring(2));
    }
    static void remove(File f){
        File[] children=f.listFiles();if(children!=null)for(File c:children)remove(c);f.delete();
    }
}
