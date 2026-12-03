package tv.relay.player;
import android.content.*;import android.app.*;
import org.json.*;
import java.util.*;import java.text.*;import java.util.regex.*;
import static tv.relay.player.Catalog.*;
import static tv.relay.player.Channels.Channel;

public final class EpgClock {
    private static Context app;
    private static final Set<String> valid=new HashSet<>(Arrays.asList(TimeZone.getAvailableIDs()));
    private static final Map<String,String> countries=new HashMap<>();
    private static final Map<Channel,String> servers=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Program,Channel> owners=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Context,Channel> screens=Collections.synchronizedMap(new WeakHashMap<>());
    static final ThreadLocal<Channel> parsing=new ThreadLocal<>();
    static final ThreadLocal<Channel> ui=new ThreadLocal<>();
    static final ThreadLocal<TimeZone> detail=new ThreadLocal<>();
    static Calendar calendar(){return Calendar.getInstance(zone(ui.get()));}
    static TimeZone detailZone(){TimeZone z=detail.get();return z==null?UTC:z;}
    static final TimeZone UTC=TimeZone.getTimeZone("UTC");
    public static void initialize(Context c){app=c.getApplicationContext();}
    static {
        for(String pair:"AD=Europe/Andorra AE=Asia/Dubai AF=Asia/Kabul AG=America/Antigua AI=America/Anguilla AL=Europe/Tirane AM=Asia/Yerevan AO=Africa/Luanda AS=Pacific/Pago_Pago AT=Europe/Vienna AW=America/Aruba AX=Europe/Mariehamn AZ=Asia/Baku BA=Europe/Sarajevo BB=America/Barbados BD=Asia/Dhaka BE=Europe/Brussels BF=Africa/Ouagadougou BG=Europe/Sofia BH=Asia/Bahrain BI=Africa/Bujumbura BJ=Africa/Porto-Novo BL=America/St_Barthelemy BM=Atlantic/Bermuda BN=Asia/Brunei BO=America/La_Paz BQ=America/Kralendijk BS=America/Nassau BT=Asia/Thimphu BW=Africa/Gaborone BY=Europe/Minsk BZ=America/Belize CC=Indian/Cocos CF=Africa/Bangui CG=Africa/Brazzaville CH=Europe/Zurich CI=Africa/Abidjan CK=Pacific/Rarotonga CM=Africa/Douala CN=Asia/Shanghai CO=America/Bogota CR=America/Costa_Rica CU=America/Havana CV=Atlantic/Cape_Verde CW=America/Curacao CX=Indian/Christmas CZ=Europe/Prague DE=Europe/Berlin DJ=Africa/Djibouti DK=Europe/Copenhagen DM=America/Dominica DO=America/Santo_Domingo DZ=Africa/Algiers EE=Europe/Tallinn EG=Africa/Cairo EH=Africa/El_Aaiun ER=Africa/Asmara ET=Africa/Addis_Ababa FI=Europe/Helsinki FJ=Pacific/Fiji FK=Atlantic/Stanley FO=Atlantic/Faroe FR=Europe/Paris GA=Africa/Libreville GB=Europe/London GD=America/Grenada GE=Asia/Tbilisi GF=America/Cayenne GG=Europe/Guernsey GH=Africa/Accra GI=Europe/Gibraltar GM=Africa/Banjul GN=Africa/Conakry GP=America/Guadeloupe GQ=Africa/Malabo GR=Europe/Athens GS=Atlantic/South_Georgia GT=America/Guatemala GU=Pacific/Guam GW=Africa/Bissau GY=America/Guyana HK=Asia/Hong_Kong HN=America/Tegucigalpa HR=Europe/Zagreb HT=America/Port-au-Prince HU=Europe/Budapest IE=Europe/Dublin IL=Asia/Jerusalem IM=Europe/Isle_of_Man IN=Asia/Kolkata IO=Indian/Chagos IQ=Asia/Baghdad IR=Asia/Tehran IS=Atlantic/Reykjavik IT=Europe/Rome JE=Europe/Jersey JM=America/Jamaica JO=Asia/Amman JP=Asia/Tokyo KE=Africa/Nairobi KG=Asia/Bishkek KH=Asia/Phnom_Penh KM=Indian/Comoro KN=America/St_Kitts KP=Asia/Pyongyang KR=Asia/Seoul KW=Asia/Kuwait KY=America/Cayman LA=Asia/Vientiane LB=Asia/Beirut LC=America/St_Lucia LI=Europe/Vaduz LK=Asia/Colombo LR=Africa/Monrovia LS=Africa/Maseru LT=Europe/Vilnius LU=Europe/Luxembourg LV=Europe/Riga LY=Africa/Tripoli MA=Africa/Casablanca MC=Europe/Monaco MD=Europe/Chisinau ME=Europe/Podgorica MF=America/Marigot MG=Indian/Antananarivo MK=Europe/Skopje ML=Africa/Bamako MM=Asia/Yangon MO=Asia/Macau MP=Pacific/Saipan MQ=America/Martinique MR=Africa/Nouakchott MS=America/Montserrat MT=Europe/Malta MU=Indian/Mauritius MV=Indian/Maldives MW=Africa/Blantyre MZ=Africa/Maputo NA=Africa/Windhoek NC=Pacific/Noumea NE=Africa/Niamey NF=Pacific/Norfolk NG=Africa/Lagos NI=America/Managua NL=Europe/Amsterdam NO=Europe/Oslo NP=Asia/Kathmandu NR=Pacific/Nauru NU=Pacific/Niue OM=Asia/Muscat PA=America/Panama PE=America/Lima PH=Asia/Manila PK=Asia/Karachi PL=Europe/Warsaw PM=America/Miquelon PN=Pacific/Pitcairn PR=America/Puerto_Rico PW=Pacific/Palau PY=America/Asuncion QA=Asia/Qatar RE=Indian/Reunion RO=Europe/Bucharest RS=Europe/Belgrade RW=Africa/Kigali SA=Asia/Riyadh SB=Pacific/Guadalcanal SC=Indian/Mahe SD=Africa/Khartoum SE=Europe/Stockholm SG=Asia/Singapore SH=Atlantic/St_Helena SI=Europe/Ljubljana SJ=Arctic/Longyearbyen SK=Europe/Bratislava SL=Africa/Freetown SM=Europe/San_Marino SN=Africa/Dakar SO=Africa/Mogadishu SR=America/Paramaribo SS=Africa/Juba ST=Africa/Sao_Tome SV=America/El_Salvador SX=America/Lower_Princes SY=Asia/Damascus SZ=Africa/Mbabane TC=America/Grand_Turk TD=Africa/Ndjamena TF=Indian/Kerguelen TG=Africa/Lome TH=Asia/Bangkok TJ=Asia/Dushanbe TK=Pacific/Fakaofo TL=Asia/Dili TM=Asia/Ashgabat TN=Africa/Tunis TO=Pacific/Tongatapu TR=Europe/Istanbul TT=America/Port_of_Spain TV=Pacific/Funafuti TW=Asia/Taipei TZ=Africa/Dar_es_Salaam UG=Africa/Kampala UY=America/Montevideo VA=Europe/Vatican VC=America/St_Vincent VE=America/Caracas VG=America/Tortola VI=America/St_Thomas VN=Asia/Ho_Chi_Minh VU=Pacific/Efate WF=Pacific/Wallis WS=Pacific/Apia YE=Asia/Aden YT=Indian/Mayotte ZA=Africa/Johannesburg ZM=Africa/Lusaka ZW=Africa/Harare".split(" ")){int i=pair.indexOf('=');countries.put(pair.substring(0,i),pair.substring(i+1));}
    }
    static String prefKey(Channel c){return "zone/"+UUID.nameUUIDFromBytes((c.primary().url+"\n"+c.name()).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    static String override(Channel c){return c==null||app==null?"":app.getSharedPreferences("guide-zones",0).getString(prefKey(c),"");}
    static void set(Channel c,String id){SharedPreferences.Editor ed=app.getSharedPreferences("guide-zones",0).edit();if(id.isEmpty())ed.remove(prefKey(c));else ed.putString(prefKey(c),id);ed.apply();}
    static TimeZone zone(Channel c){
        if(c==null)return UTC;
        String id=override(c);
        if(id.isEmpty())id=countries.get(ChannelIndex.marketKey(c));
        if(id==null||id.isEmpty())id=servers.get(c);
        return id!=null&&valid.contains(id)?TimeZone.getTimeZone(id):UTC;
    }
    static void remember(Channel c,Provider p){if(c!=null&&p!=null&&p.source!=null&&p.source.zone!=null)servers.put(c,p.source.zone);}
    static void screen(Context ctx,Channel c){screens.put(ctx,c);if(LiveSession.current!=null&&LiveSession.current.channels.contains(c))remember(c,LiveSession.current.provider);}
    static TimeZone screenZone(Context ctx){return zone(screens.get(ctx));}
    static TimeZone forProgram(Program p,Context ctx){Channel c=owners.get(p);return c==null?screenZone(ctx):zone(c);}
    static void tag(Iterable<Program> list,Channel c){for(Program p:list)owners.put(p,c);}
    static void restore(Channel c){if(c==null)parsing.remove();else parsing.set(c);}
    private static final Pattern XML=Pattern.compile("^(\\d{12}(?:\\d{2})?)\\s*(Z|[+-]\\d{2}:?\\d{2}|UTC|GMT|[A-Za-z]+/[A-Za-z_/-]+)?$");
    private static final Pattern WALL=Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})[T ](\\d{2}:\\d{2}(?::\\d{2})?)(?:\\.\\d+)?\\s*(Z|[+-]\\d{2}:?\\d{2})?$");
    private static TimeZone offset(String s,TimeZone fallback){
        if(s==null)return fallback;if(s.equals("Z")||s.equals("UTC")||s.equals("GMT"))return UTC;
        if(s.startsWith("+")||s.startsWith("-")){String v=s.replace(":","");if(Integer.parseInt(v.substring(1,3))>23||Integer.parseInt(v.substring(3))>59)return null;return TimeZone.getTimeZone("GMT"+v.substring(0,3)+":"+v.substring(3));}
        return valid.contains(s)?TimeZone.getTimeZone(s):null;
    }
    static long parse(String text,String pattern,TimeZone z){
        if(z==null)return 0;SimpleDateFormat fmt=new SimpleDateFormat(pattern,Locale.ROOT);fmt.setTimeZone(z);fmt.setLenient(false);
        ParsePosition pos=new ParsePosition(0);Date d=fmt.parse(text,pos);return d!=null&&pos.getIndex()==text.length()?d.getTime()/1000:0;
    }
    static long xml(String s,TimeZone naive){
        if(s==null)return 0;Matcher m=XML.matcher(s.trim());if(!m.matches())return 0;String digits=m.group(1);
        return parse(digits,digits.length()==12?"yyyyMMddHHmm":"yyyyMMddHHmmss",offset(m.group(2),naive));
    }
    static long xml(String s,Channel c){String ov=override(c);return xml(s,ov.isEmpty()?UTC:TimeZone.getTimeZone(ov));}
    static long instant(long stamp,String wall,TimeZone z,boolean useWall){
        if(stamp>=100000000000L)stamp/=1000;
        if(stamp>0&&!useWall)return stamp;
        Matcher m=WALL.matcher(wall==null?"":wall.trim());
        if(m.matches()){
            String t=m.group(2);
            long parsed=parse(m.group(1)+" "+t,t.length()==5?"yyyy-MM-dd HH:mm":"yyyy-MM-dd HH:mm:ss",offset(m.group(3),z));
            if(parsed>0)return parsed;
        }
        return stamp>0?stamp:0;
    }
    static void normalize(Object result,Provider p)throws JSONException{
        Channel c=parsing.get();if(c==null||!(result instanceof JSONObject))return;
        JSONArray list=((JSONObject)result).optJSONArray("epg_listings");if(list==null)return;
        String ov=override(c),server=p.source.zone;
        TimeZone broadcast=zone(c),serverZone=valid.contains(server)?TimeZone.getTimeZone(server):broadcast;
        TimeZone z=!ov.isEmpty()?TimeZone.getTimeZone(ov):!"UTC".equals(server)?serverZone:broadcast;
        if(ov.isEmpty()&&!broadcast.getID().equals(serverZone.getID())){
            int localVotes=0,serverVotes=0;
            for(int i=0;i<list.length();i++){JSONObject row=list.optJSONObject(i);if(row==null)continue;
                long epoch=instant(row.optLong("start_timestamp"),"",UTC,false);String wall=row.optString("start");
                if(epoch<=0||wall.isEmpty())continue;
                if(instant(0,wall,broadcast,true)==epoch)localVotes++;
                if(instant(0,wall,serverZone,true)==epoch)serverVotes++;
            }
            if(localVotes!=serverVotes)z=localVotes>serverVotes?broadcast:serverZone;
        }
        for(int i=0;i<list.length();i++){JSONObject r=list.optJSONObject(i);if(r==null)continue;
            r.put("start_timestamp",instant(r.optLong("start_timestamp"),r.optString("start"),z,!ov.isEmpty()));
            long end=r.optLong("stop_timestamp");if(end<=0)end=r.optLong("end_timestamp");
            r.put("stop_timestamp",instant(end,r.optString("end",r.optString("stop")),z,!ov.isEmpty()));
        }
    }
}
