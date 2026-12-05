package tv.relay.transit;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class UpdateActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private ReleaseUpdates channel;
    private ReleaseUpdates.Asset asset;
    private String installed;
    private TextView message;
    private Button action;
    private ProgressBar bar;
    private File ready;
    private boolean launched;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        channel=new ReleaseUpdates(getPackageName());
        try { installed=getPackageManager().getPackageInfo(getPackageName(),0).versionName.split("-",2)[0]; }
        catch(PackageManager.NameNotFoundException e){finish();return;}
        LinearLayout panel=new LinearLayout(this);
        panel.setBackgroundColor(0xff101b20);panel.setGravity(Gravity.CENTER);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView title=new TextView(this);title.setText("עדכון גרסה");title.setTextSize(28);panel.addView(title);
        message=new TextView(this);message.setTextSize(19);message.setGravity(Gravity.CENTER);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);message.setPadding(pad,pad,pad,pad);panel.addView(message);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);
        panel.addView(bar,new LinearLayout.LayoutParams(18*pad,pad/2));bar.setVisibility(View.GONE);
        action=new Button(this);panel.addView(action);
        Button back=new Button(this);back.setText("חזרה");back.setOnClickListener(v->finish());panel.addView(back);tv.relay.player.Navigation.install(this,panel);
        if(saved!=null) {
            String name=saved.getString("apk"),version=saved.getString("version");
            if(name!=null&&version!=null&&name.matches("relay-[0-9a-f-]{36}\\.apk")) {
                File candidate=new File(UpdateApkProvider.directory(this),name);
                if(candidate.isFile()){ready=candidate;asset=new ReleaseUpdates.Asset(version,0,0,"");installButton();return;}
            }
        }
        check();
    }
    private void post(Runnable work){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())work.run();});}
    private void button(String text,Runnable task){action.setText(text);action.setVisibility(View.VISIBLE);action.setOnClickListener(v->task.run());action.requestFocus();}
    private String credential() throws IOException {
        if(!channel.personal)return "";
        try(InputStream input=getAssets().open("updates/reader")){return ReleaseUpdates.read(input,1024).trim();}
        catch(IOException e){throw new IOException("הרשאת הקריאה לעדכונים חסרה במהדורה האישית.");}
    }
    private void check(){
        action.setVisibility(View.GONE);bar.setVisibility(View.GONE);message.setText("בודק ב־GitHub…\nהגרסה המותקנת: "+installed);
        worker.execute(()->{
            try {
                ReleaseUpdates.Asset result=channel.latest(credential(),installed);
                post(()->{
                    asset=result;
                    if(result==null){message.setText("הגרסה המותקנת עדכנית · "+installed);button("בדיקה חוזרת",this::check);}
                    else {message.setText("זמינה גרסה "+result.version+"\nהגרסה המותקנת: "+installed);button("הורדת העדכון",this::download);}
                });
            }catch(Exception e){failure(e,this::check);}
        });
    }
    private void failure(Exception e,Runnable retry){
        String detail=e.getMessage();
        String safe=detail!=null&&detail.matches("[א-תa-zA-Z0-9 .־()…]+")&&detail.matches(".*[א-ת].*")?detail:"לא ניתן להשלים את הפעולה. בדוק את חיבור האינטרנט ונסה שוב.";
        post(()->{bar.setVisibility(View.GONE);message.setText(safe);button("נסה שוב",retry);});
    }
    private void download(){
        action.setVisibility(View.GONE);message.setText("מוריד את גרסה "+asset.version+"…");bar.setProgress(0);bar.setVisibility(View.VISIBLE);
        worker.execute(()->{
            File target=null;
            try {
                File directory=UpdateApkProvider.directory(this);
                if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("לא ניתן לשמור את העדכון.");
                File[] previous=directory.listFiles();
                if(previous!=null)for(File f:previous)if(f.lastModified()<System.currentTimeMillis()-86400000L)f.delete();
                if(directory.getUsableSpace()<asset.size)throw new IOException("אין די מקום פנוי להורדת העדכון.");
                target=new File(directory,"relay-"+UUID.randomUUID()+".apk");final int[] last={-1};
                channel.download(credential(),asset,target,bytes->{int percent=(int)(100L*bytes/asset.size);
                    if(last[0]!=percent){last[0]=percent;post(()->bar.setProgress(percent));}});
                verify(target,asset.version);
                File complete=target;target=null;
                post(()->{ready=complete;bar.setVisibility(View.GONE);install();});
            }catch(Exception e){failure(e,this::download);}
            finally{if(target!=null)target.delete();}
        });
    }
    @SuppressWarnings("deprecation") private void verify(File file,String expected) throws Exception {
        PackageManager manager=getPackageManager();
        PackageInfo apk=manager.getPackageArchiveInfo(file.getPath(),PackageManager.GET_SIGNATURES);
        PackageInfo self=manager.getPackageInfo(getPackageName(),PackageManager.GET_SIGNATURES);
        if(apk==null||!getPackageName().equals(apk.packageName)||apk.versionName==null
                ||!expected.equals(apk.versionName.split("-",2)[0])||apk.versionCode<=self.versionCode
                ||self.signatures==null||self.signatures.length==0||!Arrays.equals(self.signatures,apk.signatures))
            throw new IOException("הקובץ אינו עדכון חתום מתאים למהדורה המותקנת.");
    }
    private void installButton(){message.setText("גרסה "+asset.version+" מוכנה להתקנה.");button("התקנת העדכון",this::install);}
    private void install(){
        installButton();
        if(Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
            message.setText("יש לאפשר ל־Relay TV להתקין עדכונים בהגדרות המכשיר.");
            button("פתיחת הרשאת התקנה",()->{
                try {startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())),44);}
                catch(ActivityNotFoundException|SecurityException e){message.setText("פתח את הגדרות האבטחה בטלוויזיה ואפשר התקנת אפליקציות ממקור זה.");}
            });return;
        }
        if(launched)return;
        Uri uri=new Uri.Builder().scheme("content").authority(getPackageName()+".updateapk").appendPath(ready.getName()).build();
        Intent installer=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,UpdateApkProvider.TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        installer.setClipData(ClipData.newRawUri("Relay TV",uri));
        try {launched=true;startActivityForResult(installer,45);}
        catch(ActivityNotFoundException|SecurityException e){launched=false;message.setText("מתקין החבילות של Android אינו זמין במכשיר.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==44&&ready!=null)install();
        if(request==45){launched=false;if(ready!=null)installButton();}
    }
    @Override public void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if(ready!=null&&asset!=null){out.putString("apk",ready.getName());out.putString("version",asset.version);}
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
