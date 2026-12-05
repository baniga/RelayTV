package tv.relay.transit;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.location.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import tv.relay.player.PhoneCatalog;

final class PhoneSettings implements LanSettingsServer.Handler, Application.ActivityLifecycleCallbacks {
    private static final String[] KEYS={"layout","corner","size","font","fg","bg"};
    private static final int[] DEFAULTS={0,0,1,1,0,0}, MAX={4,3,2,2,3,3};
    private final Activity host;
    private final PhoneCatalog catalog;
    private final ConnectivityManager network;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final long expires=SystemClock.elapsedRealtime()+15*60_000L;
    private AlertDialog dialog;
    private LanSettingsServer server;
    private Network bound;
    private InetAddress address;
    private int prefix;
    private static final class Endpoint {
        final InetAddress ip;
        final int bits;
        Endpoint(InetAddress ip,int bits){this.ip=ip;this.bits=bits;}
    }
    private volatile boolean closed;
    private PhoneSettings(Activity a){
        host=a;network=(ConnectivityManager)a.getSystemService(Context.CONNECTIVITY_SERVICE);catalog=new PhoneCatalog(a);
    }
    static void open(Activity a){new PhoneSettings(a).show();}
    private LinkProperties lan(Network n){
        if(n==null)return null;
        LinkProperties props=network.getLinkProperties(n);
        if(props==null)return null;
        NetworkCapabilities caps=network.getNetworkCapabilities(n);
        if(caps!=null){
            if(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))return null;
            if(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))return props;
        }
        // Some TV firmware publishes the wired link without its transport flag.
        String iface=props.getInterfaceName();
        return iface!=null&&iface.matches("(eth|wlan|enp|enx|br-lan)[a-zA-Z0-9._-]*")?props:null;
    }
    private boolean selectAddress(){
        Set<Network> networks=new LinkedHashSet<>();
        networks.add(network.getActiveNetwork());
        Collections.addAll(networks,network.getAllNetworks());
        for(Network n:networks){
            LinkProperties props=lan(n);
            if(props==null)continue;
            for(Endpoint ip:addresses(props)){
                if(LanSettingsServer.usable(ip.ip,ip.bits)){
                    bound=n;address=ip.ip;prefix=ip.bits;return true;
                }
            }
        }
        return false;
    }
    private List<Endpoint> addresses(LinkProperties props){
        List<Endpoint> result=new ArrayList<>();
        for(LinkAddress ip:props.getLinkAddresses())result.add(new Endpoint(ip.getAddress(),ip.getPrefixLength()));
        if(props.getInterfaceName()==null)return result;
        try{
            NetworkInterface nic=NetworkInterface.getByName(props.getInterfaceName());
            if(nic!=null&&nic.isUp())for(InterfaceAddress ip:nic.getInterfaceAddresses()){
                if(LanSettingsServer.usable(ip.getAddress(),ip.getNetworkPrefixLength()))
                    result.add(new Endpoint(ip.getAddress(),ip.getNetworkPrefixLength()));
            }
        }catch(SocketException|SecurityException ignored){}
        return result;
    }
    public boolean stillOnLan(){
        if(closed||SystemClock.elapsedRealtime()>=expires)return false;
        try{
            LinkProperties props=lan(bound);
            if(props!=null)for(Endpoint ip:addresses(props))
                if(ip.ip.equals(address)&&ip.bits==prefix)return true;
        }catch(RuntimeException ignored){}
        return false;
    }
    public boolean allowPeer(InetAddress peer){
        LinkProperties props=lan(bound);if(props==null)return false;
        for(RouteInfo route:props.getRoutes())if(peer.equals(route.getGateway()))return false;
        return true;
    }
    private void show(){
        LinearLayout box=new LinearLayout(host);box.setOrientation(1);box.setGravity(Gravity.CENTER);box.setPadding(20,12,20,12);
        ImageView image=new ImageView(host);int side=Math.min(host.getResources().getDisplayMetrics().heightPixels/2,360);
        image.setContentDescription("קוד QR להגדרות");box.addView(image,new LinearLayout.LayoutParams(side,side));
        TextView message=new TextView(host);message.setGravity(Gravity.CENTER);message.setText("מאתר את הרשת הביתית…");box.addView(message);
        dialog=new AlertDialog.Builder(host).setTitle("הגדרות מהטלפון").setView(box).setPositiveButton("נסה שוב",null).setNegativeButton("סיום",null).create();
        dialog.setOnDismissListener(d->close());dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.GONE);host.getApplication().registerActivityLifecycleCallbacks(this);
        new Thread(()->{
            LanSettingsServer candidate=null;
            try{
                if(!selectAddress()){
                    showError(image,message,"לא נמצאה כתובת מקומית ברשת ה־Wi-Fi או הכבל של הטלוויזיה. בדוק את פרטי הרשת ונסה שוב.");return;
                }
                byte[] html;
                try(InputStream in=host.getAssets().open("phone-settings.html");ByteArrayOutputStream data=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];for(int n;(n=in.read(buf))!=-1;)data.write(buf,0,n);html=data.toByteArray();
                }
                candidate=new LanSettingsServer(address,prefix,html,this);
                BitMatrix matrix=new MultiFormatWriter().encode(candidate.link(),BarcodeFormat.QR_CODE,384,384);
                int[] pixels=new int[384*384];for(int y=0;y<384;y++)for(int x=0;x<384;x++)pixels[y*384+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;
                Bitmap bitmap=Bitmap.createBitmap(pixels,384,384,Bitmap.Config.ARGB_8888);
                final LanSettingsServer ready=candidate;
                ui.post(()->{if(!stillOnLan()){ready.close();if(!closed)message.setText("הרשת השתנתה. פתח שוב את הקוד.");return;}
                    server=ready;server.start();image.setImageBitmap(bitmap);
                    message.setText("סרוק במצלמת הטלפון כשהוא מחובר לאותה רשת. השאר מסך זה פתוח.\nהחיבור מקומי (HTTP). השתמש ברשת מהימנה. הגישה נסגרת אחרי 15 דקות או בסיום.");
                    watchNetwork();
                });
            }catch(Exception e){
                if(candidate!=null)candidate.close();
                android.util.Log.w("RelayPairing","Local pairing failed: "+e.getClass().getSimpleName());
                showError(image,message,address==null?"לא ניתן לקרוא את פרטי הרשת של הטלוויזיה.":
                        "נמצאה רשת מקומית, אך פתיחת החיבור או יצירת הקוד נכשלה. נסה שוב.");
            }
        },"RelayTV-settings-pairing").start();
    }
    private void showError(ImageView image,TextView message,String error){
        ui.post(()->{if(!closed){image.setVisibility(View.GONE);message.setText(error);
            android.widget.Button retry=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            retry.setVisibility(View.VISIBLE);retry.setOnClickListener(v->{dialog.dismiss();open(host);});
        }});
    }
    private void watchNetwork(){if(!stillOnLan()){dialog.dismiss();return;}ui.postDelayed(this::watchNetwork,2500);}
    private <T>T onTv(Callable<T> work)throws Exception{
        FutureTask<T> task=new FutureTask<>(()->{if(!stillOnLan()||!dialog.isShowing())throw new IOException();return work.call();});
        ui.post(task);try{return task.get(8,TimeUnit.SECONDS);}finally{task.cancel(false);}
    }
    public String apply(String request)throws Exception{
        JSONObject b=new JSONObject(request);String op=b.getString("op");
        if(op.equals("priority"))return onTv(catalog::priority).call().toString();
        if(op.equals("places")){
            String q=b.getString("query").trim();if(q.length()<2||q.length()>140)throw new IllegalArgumentException();
            JSONArray rows=new JSONArray();for(TransitData.Place p:TransitData.search(host,q))rows.put(p.json());
            if(Geocoder.isPresent())try{
                List<Address> matches=new Geocoder(host,Locale.getDefault()).getFromLocationName(q,7);
                if(matches!=null)for(Address a:matches)if(a.hasLatitude()&&a.hasLongitude())
                    rows.put(new TransitData.Place(a.getAddressLine(0),a.getCountryName()==null?"":a.getCountryName(),a.getLatitude(),a.getLongitude(),null).json());
            }catch(IOException ignored){}
            return new JSONObject().put("places",rows).toString();
        }
        return onTv(()->dispatch(op,b)).toString();
    }
    private JSONObject dispatch(String op,JSONObject b)throws Exception{
        SharedPreferences p=TransitData.prefs(host);
        switch(op){
            case "state":break;
            case "transit":{
                SharedPreferences.Editor e=p.edit().putBoolean("enabled",b.getBoolean("enabled"));
                for(int i=0;i<KEYS.length;i++){int v=b.getInt(KEYS[i]);if(v<0||v>MAX[i])throw new IllegalArgumentException();e.putInt(KEYS[i],v);}
                boolean manual=b.getBoolean("manual");e.putBoolean("manual",manual);
                if(manual){
                    JSONObject place=b.getJSONObject("place");double lat=place.getDouble("y"),lon=place.getDouble("x");
                    String name=place.getString("n").trim();if(Double.isNaN(lat)||Double.isNaN(lon)||Math.abs(lat)>90||Math.abs(lon)>180||name.isEmpty()||name.length()>256)throw new IllegalArgumentException();
                    e.putString("place",new TransitData.Place(name,place.optString("d"),lat,lon,place.isNull("i")?null:place.optString("i")).json().toString());
                }
                e.apply();break;
            }
            case "telegramStatus":case "telegramLink":case "telegramLogout":return catalog.telegram(op);
            case "terms":return new JSONObject().put("text",AppSettings.document(host,"LICENSE.txt")+"\n\n"+AppSettings.document(host,"PRIVACY.md")+"\n\n"+AppSettings.document(host,"THIRD_PARTY_NOTICES.md"));
            case "update":case "home":case "connections":case "locationPermission":{
                ui.postDelayed(()->{if(closed)return;dialog.dismiss();
                    switch(op){
                        case "update":host.startActivity(new Intent(host,UpdateActivity.class));break;
                        case "home":TvHome.open(host);break;
                        case "connections":host.startActivity(new Intent().setClassName(host,"tv.relay.player.DiscoveryActivity").putExtra("connectionSettings",true));break;
                        default:host.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+host.getPackageName())));
                    }
                },250);return new JSONObject().put("tv",true);
            }
            default:catalog.change(op,b);
        }
        JSONObject transit=new JSONObject().put("enabled",p.getBoolean("enabled",true)).put("manual",p.getBoolean("manual",false));
        for(int i=0;i<KEYS.length;i++)transit.put(KEYS[i],p.getInt(KEYS[i],DEFAULTS[i]));
        TransitData.Place place=TransitData.chosen(host);if(place!=null)transit.put("place",place.json());
        return new JSONObject().put("sources",catalog.sources()).put("transit",transit).put("tmdb",catalog.hasTmdb());
    }
    private void close(){if(closed)return;closed=true;ui.removeCallbacksAndMessages(null);if(server!=null)server.close();host.getApplication().unregisterActivityLifecycleCallbacks(this);}
    public void onActivityStopped(Activity a){if(a==host)dialog.dismiss();}
    public void onActivityDestroyed(Activity a){if(a==host)close();}
    public void onActivityCreated(Activity a,Bundle b){} public void onActivityStarted(Activity a){}
    public void onActivityResumed(Activity a){} public void onActivityPaused(Activity a){} public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
