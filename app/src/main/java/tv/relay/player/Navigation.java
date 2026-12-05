package tv.relay.player;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared RTL navigation for the app's browsing and settings screens. */
public final class Navigation {
    static final String HOME="בית", DISCOVER="גילוי", SETTINGS="הגדרות", ROUTE="tv.relay.player.route";
    private static final String[] PAGES={HOME,Catalog.LIVE,Catalog.MOVIES,Catalog.SERIES,DISCOVER,SETTINGS};
    private static final int[] ICONS={R.drawable.nav_home,R.drawable.nav_live,R.drawable.nav_movies,
            R.drawable.nav_series,R.drawable.nav_discover,R.drawable.nav_sources};

    private static int dp(Activity a,int value){return Math.round(value*a.getResources().getDisplayMetrics().density);}

    public static void install(Activity a,View content){
        LinearLayout shell=new LinearLayout(a);
        shell.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        shell.setBackgroundColor(0xff0c171d);
        ScrollView scroll=new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        shell.addView(scroll,new LinearLayout.LayoutParams(dp(a,132),-1));
        LinearLayout rail=new LinearLayout(a);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setPadding(dp(a,5),dp(a,24),dp(a,8),dp(a,12));
        scroll.addView(rail);
        TextView brand=new TextView(a);
        brand.setText("Relay TV");brand.setTextSize(21);brand.setTextColor(0xff50dfb1);
        brand.setTypeface(Typeface.DEFAULT,Typeface.BOLD);brand.setGravity(Gravity.CENTER);
        rail.addView(brand,new LinearLayout.LayoutParams(-1,dp(a,47)));
        int[][] states={{android.R.attr.state_focused},{}};
        for(int i=0;i<PAGES.length;i++){
            String route=PAGES[i]; TextView item=new TextView(a);
            item.setText(route);item.setTextSize(15);item.setSingleLine(true);item.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
            item.setPadding(dp(a,3),0,dp(a,6),0);item.setCompoundDrawablePadding(dp(a,6));
            item.setCompoundDrawablesWithIntrinsicBounds(0,0,ICONS[i],0);
            item.setCompoundDrawableTintList(new ColorStateList(states,new int[]{0xff0c171d,0xffa7bbb6}));
            item.setTextColor(new ColorStateList(states,new int[]{0xff0c171d,0xfff1f7f5}));
            GradientDrawable highlight=new GradientDrawable();highlight.setCornerRadius(dp(a,8));highlight.setColor(0xff50dfb1);
            StateListDrawable background=new StateListDrawable();background.addState(states[0],highlight);
            background.addState(states[1],new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            item.setBackground(background);item.setFocusable(true);
            item.setOnClickListener(v->{
                if(a instanceof MainActivity)((MainActivity)a).navigate(route);
                else a.startActivity(new Intent(a,MainActivity.class).putExtra(ROUTE,route)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
            });
            rail.addView(item,new LinearLayout.LayoutParams(-1,dp(a,39)));
        }
        shell.addView(content,new LinearLayout.LayoutParams(0,-1,1));
        a.setContentView(shell);
    }
}
