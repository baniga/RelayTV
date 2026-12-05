package tv.relay.transit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.Locale;
import java.util.regex.*;

final class ReleaseUpdates {
    static final String COMMUNITY = "tv.relay.player.community", PERSONAL = "tv.relay.player.transitlab";
    static final int LIMIT = 512 * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("v?(0|[1-9][0-9]{0,6})\\.(0|[1-9][0-9]{0,6})\\.(0|[1-9][0-9]{0,6})");
    final String repository, prefix;
    final boolean personal;
    private final String[] supportedAbis;

    ReleaseUpdates(String pkg) {
        this(pkg, android.os.Build.SUPPORTED_ABIS);
    }
    ReleaseUpdates(String pkg, String... abis) {
        supportedAbis = abis == null ? new String[0] : abis.clone();
        personal = PERSONAL.equals(pkg);
        if (!personal && !COMMUNITY.equals(pkg)) throw new IllegalArgumentException("Unknown update channel");
        repository = personal ? "baniga/RelayTV-Private" : "baniga/RelayTV";
        prefix = personal ? "RelayTV-Transit-Lab-" : "RelayTV-Community-";
    }

    static int compare(String a, String b) throws IOException {
        Matcher x = VERSION.matcher(a), y = VERSION.matcher(b);
        if (!x.matches() || !y.matches()) throw new IOException("מספר הגרסה אינו תקין.");
        for (int i=1;i<=3;i++) {
            int diff = Integer.compare(Integer.parseInt(x.group(i)),Integer.parseInt(y.group(i)));
            if (diff != 0) return diff;
        }
        return 0;
    }

    static final class Asset {
        final String version, digest;
        final long id, size;
        Asset(String version, long id, long size, String digest) {
            this.version=version; this.id=id; this.size=size; this.digest=digest;
        }
    }

    Asset select(JSONObject release, String installed) throws JSONException, IOException {
        if (release.getBoolean("draft") || release.getBoolean("prerelease")) throw new IOException("הריליס אינו גרסה יציבה.");
        String tag=release.getString("tag_name");
        if (compare(tag,installed)<=0) return null;
        String version=tag.startsWith("v")?tag.substring(1):tag;
        JSONArray assets=release.getJSONArray("assets");
        for(String abi:supportedAbis){
            if(!"arm64-v8a".equals(abi) && !"armeabi-v7a".equals(abi))break;
            Asset match=find(assets,version,prefix+version+"-"+abi+".apk");
            if(match!=null)return match;
        }
        Asset universal=find(assets,version,prefix+version+".apk");
        if(universal!=null)return universal;
        throw new IOException("הגרסה פורסמה אך קובץ ההתקנה למהדורה זו עדיין אינו זמין.");
    }

    private Asset find(JSONArray assets,String version,String filename) throws JSONException,IOException {
        for (int i=0;i<assets.length();i++) {
            JSONObject item=assets.getJSONObject(i);
            if (!filename.equals(item.getString("name")) || !"uploaded".equals(item.optString("state"))) continue;
            long id=item.getLong("id"), size=item.getLong("size");
            String digest=item.isNull("digest")?"":item.getString("digest");
            if (id<=0 || size<=0 || size>LIMIT || (!digest.isEmpty()&&!digest.matches("sha256:[0-9a-f]{64}")))
                throw new IOException("פרטי קובץ העדכון אינם תקינים.");
            return new Asset(version,id,size,digest);
        }
        return null;
    }

    static String read(InputStream source,int limit) throws IOException {
        try(InputStream in=source; ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buf=new byte[4096]; int n;
            while((n=in.read(buf))!=-1) {
                if(out.size()+n>limit)throw new IOException("תגובה גדולה מהצפוי.");
                out.write(buf,0,n);
            }
            return out.toString("UTF-8");
        }
    }

    static boolean trusted(URL u) {
        if (!"https".equals(u.getProtocol()) || u.getUserInfo()!=null || (u.getPort()!=-1 && u.getPort()!=443)) return false;
        String host=u.getHost().toLowerCase(Locale.ROOT);
        return host.equals("api.github.com") || host.equals("github.com") || host.equals("release-assets.githubusercontent.com") ||
                host.equals("objects.githubusercontent.com") || host.equals("github-releases.githubusercontent.com");
    }

    HttpURLConnection request(String path,String token,boolean binary) throws IOException {
        URL url=new URL("https://api.github.com/repos/"+repository+"/releases/"+path);
        for(int hops=0;hops<6;hops++) {
            if(!trusted(url))throw new IOException("הפניה לשרת הורדה לא מוכר.");
            HttpURLConnection c=(HttpURLConnection)url.openConnection();
            boolean handedOff=false;
            try {
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setUseCaches(false);
                c.setRequestProperty("Accept",binary?"application/octet-stream":"application/vnd.github+json");
                c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("User-Agent","RelayTV-Android");
                if(hops==0) {
                    c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
                    if(personal && !token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
                }
                int status=c.getResponseCode();
                if(status==200){handedOff=true;return c;}
                if(status==301||status==302||status==303||status==307||status==308){
                    String location=c.getHeaderField("Location");
                    if(location==null)throw new IOException("כתובת ההורדה חסרה.");
                    url=new URL(url,location);continue;
                }
                if(personal && (status==401||status==403||status==404))
                    throw new IOException("בדוק שהריליס הפרטי פורסם ושהרשאת הקריאה בתוקף (GitHub "+status+").");
                throw new IOException(status==404?"לא נמצא ריליס זמין ב־GitHub.":"GitHub החזיר שגיאה "+status+".");
            } finally { if(!handedOff)c.disconnect(); }
        }
        throw new IOException("יותר מדי הפניות בהורדה.");
    }

    Asset latest(String token,String installed) throws IOException,JSONException {
        HttpURLConnection c=request("latest",token,false);
        try{return select(new JSONObject(read(c.getInputStream(),2*1024*1024)),installed);}
        finally{c.disconnect();}
    }

    interface Progress { void bytes(long bytes); }
    void download(String token,Asset asset,File dest,Progress progress) throws Exception {
        HttpURLConnection c=request("assets/"+asset.id,token,true);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(dest)) {
            long count=0;byte[] b=new byte[65536];int n;
            while((n=in.read(b))!=-1) {
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                count+=n;if(count>asset.size)throw new IOException("גודל הקובץ חורג מהגודל שפורסם.");
                sha.update(b,0,n);out.write(b,0,n);progress.bytes(count);
            }
            if(count!=asset.size)throw new IOException("ההורדה לא הושלמה. נסה שוב.");
            if(!asset.digest.isEmpty()) {
                StringBuilder hex=new StringBuilder("sha256:");
                for(byte value:sha.digest())hex.append(String.format(Locale.ROOT,"%02x",value&255));
                if(!hex.toString().equals(asset.digest))throw new IOException("בדיקת השלמות של העדכון נכשלה.");
            }
        }finally{c.disconnect();}
    }
}
