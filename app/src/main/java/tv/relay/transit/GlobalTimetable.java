package tv.relay.transit;

import android.content.Context;
import org.json.*;
import java.util.*;
import java.io.*;
import java.net.*;
import java.util.zip.*;
import static tv.relay.transit.TransitData.*;

final class GlobalTimetable {
    static final class Feed {
        final JSONArray row; final String id,name; final double south,north,west,east;
        Feed(JSONArray a)throws Exception{row=a;id=a.getString(0);name=a.getString(1);south=a.getDouble(3);north=a.getDouble(4);west=a.getDouble(5);east=a.getDouble(6);}
        boolean covers(Place p){return p.lat>=south-.012&&p.lat<=north+.012&&p.lon>=west-.018&&p.lon<=east+.018;}
        double area(){return (north-south)*(east-west);}
    }
    static String read(InputStream in,int max)throws IOException{
        ByteArrayOutputStream o=new ByteArrayOutputStream();copy(in,o,max);return o.toString("UTF-8");
    }
    static void copy(InputStream in,OutputStream out,long max)throws IOException{
        byte[] b=new byte[32768];long sum=0;int n;while((n=in.read(b))!=-1){check();if((sum+=n)>max)throw new IOException("size");out.write(b,0,n);}
    }
    static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    static HttpURLConnection connect(String url)throws IOException{
        HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection();h.setConnectTimeout(6000);h.setReadTimeout(14000);h.setRequestProperty("User-Agent","RelayTV-TransitLab/1.11");return h;
    }
    static List<Feed> candidates(Context c,Place p)throws Exception{
        List<Feed> list=new ArrayList<>();
        try(InputStream in=c.getAssets().open("transit/feeds.json")){
            JSONArray feeds=new JSONArray(read(in,3*1024*1024));
            for(int i=0;i<feeds.length();i++){Feed f=new Feed(feeds.getJSONArray(i));if(f.covers(p)&&f.area()<1400)list.add(f);}
        }
        Collections.sort(list,(a,b)->Double.compare(a.area(),b.area()));return list;
    }
    static File download(File dir,Feed f)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())throw new IOException();
        File z=new File(dir,Integer.toHexString(f.id.hashCode())+".zip");long now=System.currentTimeMillis();
        if(z.isFile()&&now-z.lastModified()<3*86400000L)return z;
        for(int i=7;i<f.row.length();i++){
            check();HttpURLConnection h=connect(f.row.getString(i));
            File tmp=File.createTempFile("feed-",".part",dir);
            try {
                int status=h.getResponseCode();if(status!=200)continue;
                int size=h.getContentLength();long max=Math.min(300*1024*1024L,dir.getUsableSpace()/3);
                if(size>max||max<65536)continue;
                try(InputStream in=h.getInputStream();OutputStream o=new BufferedOutputStream(new FileOutputStream(tmp))){copy(in,o,max);}
                try(ZipFile verify=new ZipFile(tmp)){if(entry(verify,"stops")==null)continue;}
                if(!tmp.renameTo(z))continue;
                File[] files=dir.listFiles((a,n)->n.endsWith(".zip"));
                if(files!=null){
                    Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
                    long used=0;for(File old:files){used+=old.length();if(used>240L*1024*1024&&!old.equals(z))old.delete();}
                }
                return z;
            }catch(InterruptedIOException e){check();}catch(IOException unavailable){}finally{h.disconnect();tmp.delete();}
        }
        if(z.isFile())return z;throw new IOException("download");
    }
    static ZipEntry entry(ZipFile z,String base){
        ZipEntry e=z.getEntry(base+".txt");if(e!=null)return e;
        Enumeration<? extends ZipEntry> rows=z.entries();while(rows.hasMoreElements()){
            e=rows.nextElement();if(!e.getName().startsWith("__MACOSX/")&&e.getName().endsWith("/"+base+".txt"))return e;
        }return null;
    }
    interface Row {void accept(Fields f);}
    static class Fields {
        final HashMap<String,Integer> keys=new HashMap<>(); List<String> values;
        String s(String key){Integer i=keys.get(key);return i==null||i>=values.size()?"":values.get(i);}
        int number(String k,int fallback){try{return Integer.parseInt(s(k));}catch(Exception e){return fallback;}}
    }
    static List<String> csv(String line){
        List<String> values=new ArrayList<>(12);int start=0;boolean quoted=false;
        for(int i=0;i<line.length();i++){
            char ch=line.charAt(i);
            if(ch=='"'){
                if(quoted && i+1<line.length() && line.charAt(i+1)=='"'){i++;continue;}
                if(quoted || i==start)quoted=!quoted;
            }else if(ch==','&&!quoted){values.add(unquote(line.substring(start,i)));start=i+1;}
        }
        if(quoted)return null;
        values.add(unquote(line.substring(start)));return values;
    }
    static String unquote(String v){return v.length()>1&&v.charAt(0)=='"'&&v.charAt(v.length()-1)=='"'?v.substring(1,v.length()-1).replace("\"\"","\""):v;}
    static void rows(ZipFile z,String table,Row handler)throws IOException{
        ZipEntry e=entry(z,table);if(e==null)return;
        if(e.getSize()>1600L*1024*1024)throw new IOException("large feed");
        try(BufferedReader r=new BufferedReader(new InputStreamReader(z.getInputStream(e),"UTF-8"),65536)){
            String l=r.readLine();if(l==null)return;Fields f=new Fields();List<String> head=csv(l.replace("\ufeff",""));for(int i=0;i<head.size();i++)f.keys.put(head.get(i),i);
            int n=0;while((l=r.readLine())!=null){if((++n&511)==0)check();if(l.isEmpty())continue;
                f.values=csv(l);
                while(f.values==null){String extra=r.readLine();if(extra==null||l.length()>500000)throw new IOException("csv");l+="\n"+extra;f.values=csv(l);}
                handler.accept(f);
            }
        }
    }
    static int clock(String s){try{int col=s.indexOf(':'),col2=s.indexOf(':',col+1);return Integer.parseInt(s.substring(0,col))*3600+Integer.parseInt(s.substring(col+1,col2))*60+Integer.parseInt(s.substring(col2+1));}catch(Exception e){return -1;}}
    static final class Call {String stop,trip,dest;int time;Call(String s,String t,String h,int v){stop=s;trip=t;dest=h;time=v;}}
    static final class Service {int mask,start,end;Map<Integer,Integer> exceptions=new HashMap<>();boolean runs(int date,int weekday){
        Integer special=exceptions.get(date);return special!=null?special==1:start<=date&&date<=end&&(mask&(1<<weekday))!=0;}}
    static final class Run {String line,dest,service;int color;Run(String l,String d,String s,int color){this.color=color;line=l;dest=d;service=s;}}
    static final class Frequency {int start,end,step;Frequency(int s,int e,int p){start=s;end=e;step=p;}}
    final Map<String,Place> stops=new HashMap<>();final List<Call> calls=new ArrayList<>();
    final Map<String,Service> services=new HashMap<>();final Map<String,Run> trips=new HashMap<>();
    final Map<String,List<Frequency>> freq=new HashMap<>();final Map<String,Integer> starts=new HashMap<>();
    TimeZone zone; final String operator;
    Service service(String k){Service s=services.get(k);if(s==null){s=new Service();services.put(k,s);}return s;}
    GlobalTimetable(File file,String name,Place p)throws IOException{
        operator=name;
        try(ZipFile z=new ZipFile(file)){
            rows(z,"agency",f->{if(zone==null&&!f.s("agency_timezone").isEmpty())zone=TimeZone.getTimeZone(f.s("agency_timezone"));});
            if(zone==null)throw new IOException("missing timezone");
            List<Place> near=new ArrayList<>();
            rows(z,"stops",f->{try{
                if(f.number("location_type",0)!=0)return;
                double lat=Double.parseDouble(f.s("stop_lat")),lon=Double.parseDouble(f.s("stop_lon"));
                double d=Math.hypot((lat-p.lat)*111195,(lon-p.lon)*111195*Math.cos(Math.toRadians(p.lat)));
                if(d<=1200){Place stop=new Place(f.s("stop_name"),name,lat,lon,f.s("stop_id"));stop.meters=d;near.add(stop);}
            }catch(NumberFormatException ignored){}});
            Collections.sort(near,(a,b)->Double.compare(a.meters,b.meters));
            for(int i=0;i<Math.min(16,near.size());i++)stops.put(near.get(i).id,near.get(i));
            if(stops.isEmpty())return;
            Map<String,String> lines=new HashMap<>();Map<String,Integer> colors=new HashMap<>();Set<String> wanted=new HashSet<>();
            rows(z,"routes",f->{String s=f.s("route_short_name");lines.put(f.s("route_id"),s.isEmpty()?f.s("route_long_name"):s);String hex=f.s("route_color");if(hex.matches("[a-fA-F0-9]{6}"))colors.put(f.s("route_id"),0xff000000|Integer.parseInt(hex,16));});
            rows(z,"frequencies",f->{int s=clock(f.s("start_time")),e=clock(f.s("end_time")),step=f.number("headway_secs",0);
                if(s>=0&&e>s&&step>0){String id=f.s("trip_id");List<Frequency> v=freq.get(id);if(v==null){v=new ArrayList<>();freq.put(id,v);}v.add(new Frequency(s,e,step));}});
            rows(z,"stop_times",f->{String id=f.s("trip_id"),stop=f.s("stop_id");if(!freq.containsKey(id)&&!stops.containsKey(stop))return;
                int t=clock(f.s("departure_time"));if(t<0)t=clock(f.s("arrival_time"));if(t<0)return;
                if(freq.containsKey(id)&&(!starts.containsKey(id)||t<starts.get(id)))starts.put(id,t);
                if(stops.containsKey(stop)&&!f.s("pickup_type").equals("1")){calls.add(new Call(stop,id,f.s("stop_headsign"),t));wanted.add(id);}
            });
            rows(z,"trips",f->{String id=f.s("trip_id");if(wanted.contains(id)){String line=lines.get(f.s("route_id"));if(line!=null)trips.put(id,new Run(line,f.s("trip_headsign"),f.s("service_id"),colors.containsKey(f.s("route_id"))?colors.get(f.s("route_id")):0));}});
            String[] days={"sunday","monday","tuesday","wednesday","thursday","friday","saturday"};
            rows(z,"calendar",f->{Service s=service(f.s("service_id"));s.start=f.number("start_date",0);s.end=f.number("end_date",0);for(int i=0;i<7;i++)s.mask|=(f.number(days[i],0)<<i);});
            rows(z,"calendar_dates",f->{service(f.s("service_id")).exceptions.put(f.number("date",0),f.number("exception_type",0));});
        }
    }
    List<Board> boards(long now){
        Map<String,Board> groups=new HashMap<>();Map<String,Map<String,Trip>> next=new HashMap<>();
        Calendar day=Calendar.getInstance(zone);day.setTimeInMillis(now);
        day.set(Calendar.HOUR_OF_DAY,12);day.set(Calendar.MINUTE,0);day.set(Calendar.SECOND,0);day.set(Calendar.MILLISECOND,0);day.add(Calendar.DATE,-2);
        for(int delta=-2;delta<=1;delta++,day.add(Calendar.DATE,1)){
            long base=day.getTimeInMillis()-43200000L;
            int ymd=day.get(Calendar.YEAR)*10000+(day.get(Calendar.MONTH)+1)*100+day.get(Calendar.DAY_OF_MONTH),wd=day.get(Calendar.DAY_OF_WEEK)-1;
            for(Call c:calls){
                Run r=trips.get(c.trip);if(r==null)continue;Service service=services.get(r.service);if(service==null||!service.runs(ymd,wd))continue;
                long when=base+c.time*1000L;
                if(freq.containsKey(c.trip)){
                    when=Long.MAX_VALUE;int offset=c.time-starts.get(c.trip);
                    for(Frequency fr:freq.get(c.trip)){long first=base+(fr.start+offset)*1000L,step=fr.step*1000L;
                        long t=first+Math.max(0,(now-first+step-1)/step)*step;
                        if(t<base+(fr.end+offset)*1000L)when=Math.min(when,t);}
                }
                if(when<now-10000||when>now+4*3600000L)continue;
                Place s=stops.get(c.stop);String k=s.name;Board b=groups.get(k);
                if(b==null||b.stop.meters>s.meters)groups.put(k,new Board(s));
                String dest=c.dest.isEmpty()?r.dest:c.dest;
                Map<String,Trip> times=next.get(k);if(times==null){times=new HashMap<>();next.put(k,times);}
                String id=r.line+"\n"+dest;Trip old=times.get(id);if(old==null||when<old.when)times.put(id,new Trip(r.line,dest,when,false,r.color));
            }
        }
        List<Board> out=new ArrayList<>(groups.values());for(Board b:out){b.trips.addAll(next.get(b.stop.name).values());Collections.sort(b.trips,(a,z)->Long.compare(a.when,z.when));}
        Collections.sort(out,(a,b)->Double.compare(a.stop.meters,b.stop.meters));return out;
    }
}
