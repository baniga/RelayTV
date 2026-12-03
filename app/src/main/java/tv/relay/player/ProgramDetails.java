package tv.relay.player;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.TimeZone;
import static tv.relay.player.Catalog.*;

final class ProgramDetails {
    static boolean available(Program p){
        return p!=null&&(!p.summary.isEmpty()||!p.episode.isEmpty());
    }
    static void bind(TextView text,String value){
        text.setText(value);
        text.setVisibility(value.isEmpty()?View.GONE:View.VISIBLE);
    }
    private static int dp(Context ctx,int n){return Math.round(n*ctx.getResources().getDisplayMetrics().density);}
    private static TextView line(LinearLayout box,String value,int size,int color,boolean bold){
        Context ctx=box.getContext();
        TextView t=new TextView(ctx);
        t.setGravity(Gravity.RIGHT);t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setText(value);box.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    static Dialog show(Context ctx,String station,Program p,Runnable replay,Runnable airings){
        return show(ctx,station,p,replay,"בחירת מועד שידור",airings);
    }
    static Dialog show(Context ctx,String station,Program p,Runnable replay,String actionLabel,Runnable action){
        Dialog d=new Dialog(ctx);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box=new LinearLayout(ctx);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx,25),dp(ctx,16),dp(ctx,25),dp(ctx,16));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff20212c);bg.setCornerRadius(dp(ctx,14));box.setBackground(bg);
        TimeZone zone=EpgClock.forProgram(p,ctx);
        line(box,p.start>0?station+"   ·   "+format(p.start,"dd/MM  HH:mm",zone)+" – "+format(p.end,"HH:mm",zone):station,14,0xffebce91,true);
        TextView title=line(box,p.title,26,0xfffcf6ff,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        if(!p.episode.isEmpty()&&!p.episode.equals(p.title))line(box,p.episode,17,0xffd0c4dd,true);
        int height=ctx.getResources().getDisplayMetrics().heightPixels;
        ScrollView scroll=new ScrollView(ctx);scroll.setFocusable(true);
        scroll.setVerticalScrollBarEnabled(true);scroll.setScrollbarFadingEnabled(false);
        LinearLayout body=new LinearLayout(ctx);body.setOrientation(LinearLayout.VERTICAL);
        TextView summary=line(body,p.summary.isEmpty()?"אין תקציר בלוח השידורים לתוכנית הזאת":p.summary,19,0xfff0ecf4,false);summary.setLineSpacing(dp(ctx,3),1f);
        scroll.addView(body);LinearLayout.LayoutParams content=new LinearLayout.LayoutParams(-1,-2);
        content.topMargin=dp(ctx,10);box.addView(scroll,content);
        Button choices=null;
        if(action!=null){
            choices=new Button(ctx);choices.setText(actionLabel);choices.setAllCaps(false);
            box.addView(choices,new LinearLayout.LayoutParams(-2,-2));
            choices.setOnClickListener(v->{d.dismiss();action.run();});
        }
        if(ctx instanceof android.app.Activity && PlaybackSources.available(ctx)){
            Button sources=new Button(ctx);sources.setText("מקורות השידור המתנגן");
            box.addView(sources,new LinearLayout.LayoutParams(-2,-2));
            sources.setOnClickListener(v->{d.dismiss();PlaybackSources.show((android.app.Activity)ctx);});
        }
        String controls=(replay==null?"":"לחיצה ארוכה על OK לצפייה חוזרת   ·   ")+"חזרה לסגירה";
        TextView hint=line(box,controls,13,0xffc7bed0,false);hint.setPadding(0,dp(ctx,9),0,0);
        d.setContentView(box);Window w=d.getWindow();w.setBackgroundDrawable(new ColorDrawable(0x00000000));
        int width=Math.min(dp(ctx,680),Math.round(ctx.getResources().getDisplayMetrics().widthPixels*.86f));
        int available=Math.round(height*.81f);
        box.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.UNSPECIFIED);
        if(box.getMeasuredHeight()>available&&scroll.getVisibility()==View.VISIBLE){
            content.height=Math.max(dp(ctx,42),scroll.getMeasuredHeight()-(box.getMeasuredHeight()-available));
            scroll.setLayoutParams(content);hint.setText("לגלילה לחצו למעלה או למטה   ·   "+controls);
        }
        if(replay!=null){
            final boolean[] pressed={false};
            d.setOnKeyListener((dialog,key,e)->{
                if(key!=KeyEvent.KEYCODE_DPAD_CENTER&&key!=KeyEvent.KEYCODE_ENTER)return false;
                if(e.getAction()==KeyEvent.ACTION_DOWN){pressed[0]=true;return true;}
                if(e.getAction()!=KeyEvent.ACTION_UP||!pressed[0])return false;
                pressed[0]=false;if(e.isCanceled())return true;
                if(e.getEventTime()-e.getDownTime()>=ViewConfiguration.getLongPressTimeout()){d.dismiss();replay.run();}
                else if(d.getCurrentFocus() instanceof Button)d.getCurrentFocus().performClick();
                return true;
            });
        }
        w.setLayout(width,WindowManager.LayoutParams.WRAP_CONTENT);d.show();
        scroll.requestFocus();return d;
    }
    private ProgramDetails(){}
}
