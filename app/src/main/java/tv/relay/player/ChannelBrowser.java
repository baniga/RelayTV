package tv.relay.player;

import android.app.*;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.relay.player.Channels.Channel;
import static tv.relay.player.ChannelIndex.Market;

final class ChannelBrowser extends LinearLayout {
    interface Actions {
        void play(Channel c);
        void tools(Channel c);
        void recordings();
        void favoriteChanged();
        void scopeChanged(String market,String category,boolean favorites);
        void home();
    }
    private static final int LIGHT=0xfff0f8f6,MUTED=0xffa4bbb9,GREEN=0xff70ead1,BG=0xff0c171d;
    private static final int[] TONES={0xff244759,0xff35435e,0xff294e46,0xff494054,0xff484934,0xff3d3f61};
    final ChannelIndex index;
    final Actions actions;
    final GridView grid;
    final ListView rail;
    final LinearLayout toolbar;
    final TextView heading,empty,context,count;
    final ChannelLogos logos=new ChannelLogos();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Set<String> saved;
    private final Set<Channel> stars;
    private final List<Choice> choices=new ArrayList<>();
    private final Handler timer=new Handler();
    private int revision;
    Market market,previousMarket;
    String previousGroup="";boolean previousFavorites;
    String category="",query="";
    boolean favorites;
    private boolean mostWatched=true, previousMostWatched;
    List<Channel> visible;
    private final BaseAdapter tiles,sections;
    private static final class Choice{
        final String label;final Runnable action;final boolean selected;
        Choice(String label,Runnable action,boolean selected){this.label=label;this.action=action;this.selected=selected;}
    }
    ChannelBrowser(Context ctx,ChannelIndex index,Set<String> saved,Actions actions,Set<Channel> initialStars){
        super(ctx);this.index=index;this.saved=saved;this.actions=actions;stars=initialStars;visible=index.all;
        setOrientation(VERTICAL);setLayoutDirection(View.LAYOUT_DIRECTION_LTR);setBackgroundColor(BG);
        toolbar=new LinearLayout(ctx);toolbar.setGravity(Gravity.CENTER_VERTICAL);addView(toolbar,new LayoutParams(-1,dp(45)));
        button(toolbar,"בית",actions::home);button(toolbar,"צפייה חוזרת",actions::recordings);button(toolbar,"חיפוש ערוץ",this::searchChannels);
        heading=text(25,LIGHT,true);toolbar.addView(heading,new LayoutParams(0,-1,1));
        LinearLayout body=new LinearLayout(ctx);body.setPadding(0,dp(11),0,0);addView(body,new LayoutParams(-1,0,1));
        LinearLayout left=new LinearLayout(ctx);left.setOrientation(VERTICAL);body.addView(left,new LayoutParams(0,-1,1));
        count=text(13,MUTED,false);left.addView(count,new LayoutParams(-1,dp(24)));
        FrameLayout shelf=new FrameLayout(ctx);left.addView(shelf,new LayoutParams(-1,0,1));
        grid=new GridView(ctx);grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);grid.setId(View.generateViewId());grid.setNumColumns(GridView.AUTO_FIT);grid.setColumnWidth(dp(145));grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(7));grid.setVerticalSpacing(dp(7));grid.setPadding(dp(2),dp(2),dp(2),dp(4));grid.setClipToPadding(false);
        grid.setSelector(android.R.color.transparent);shelf.addView(grid);empty=text(18,MUTED,false);empty.setGravity(Gravity.CENTER);empty.setSingleLine(false);shelf.addView(empty);grid.setEmptyView(empty);
        LinearLayout side=new LinearLayout(ctx);side.setOrientation(VERTICAL);side.setPadding(dp(9),dp(7),dp(9),dp(9));side.setBackground(shape(0xff14252d,11,0));
        LayoutParams sideParams=new LayoutParams(dp(185),-1);sideParams.leftMargin=dp(12);body.addView(side,sideParams);
        context=text(16,GREEN,true);side.addView(context,new LayoutParams(-1,dp(29)));button(side,"חיפוש קטגוריה",this::findCategory);
        rail=new ListView(ctx);rail.setId(View.generateViewId());rail.setDividerHeight(dp(2));rail.setSelector(android.R.color.transparent);side.addView(rail,new LayoutParams(-1,0,1));
        sections=new BaseAdapter(){public int getCount(){return choices.size();}public Choice getItem(int i){return choices.get(i);}public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                TextView v=old==null?text(15,LIGHT,false):(TextView)old;Choice entry=getItem(i);
                v.setPadding(dp(8),0,dp(10),0);v.setHeight(dp(37));v.setText(entry.label);
                v.setTextColor(entry.selected?GREEN:LIGHT);v.setBackground(itemBackground(entry.selected?0xff243f44:0xff14252d,rail.hasFocus()));return v;
            }};
        tiles=new BaseAdapter(){public int getCount(){return visible.size();}public Channel getItem(int i){return visible.get(i);}public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){Card v=old==null?new Card():(Card)old;v.bind(getItem(i));return v;}};
        grid.setAdapter(tiles);rail.setAdapter(sections);grid.setOnItemClickListener((p,v,i,id)->actions.play(visible.get(i)));
        grid.setOnItemLongClickListener((p,v,i,id)->{options(visible.get(i));return true;});
        rail.setOnItemClickListener((p,v,i,id)->choices.get(i).action.run());
        rail.setOnFocusChangeListener((v,f)->rail.invalidateViews());grid.setOnFocusChangeListener((v,f)->grid.invalidateViews());
        grid.setOnKeyListener((v,k,e)->{
            if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;
            if(k==KeyEvent.KEYCODE_MENU&&grid.getSelectedItemPosition()>=0){options(visible.get(grid.getSelectedItemPosition()));return true;}
            if(k==KeyEvent.KEYCODE_DPAD_RIGHT&&grid.getSelectedItemPosition()>=0&&grid.getSelectedItemPosition()%Math.max(1,grid.getNumColumns())==0){
                rail.requestFocus();return true;
            }
            return false;});
        rail.setOnKeyListener((v,k,e)->{if(e.getAction()==0&&k==KeyEvent.KEYCODE_DPAD_LEFT&&!visible.isEmpty()){grid.requestFocus();return true;}return false;});
        rebuildRail();filter();
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius,int border){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));if(border!=0)b.setStroke(dp(2),border);return b;}
    private StateListDrawable itemBackground(int color,boolean focused){
        StateListDrawable d=new StateListDrawable();
        if(focused)d.addState(new int[]{android.R.attr.state_selected},shape(0xff234846,9,GREEN));
        d.addState(new int[]{android.R.attr.state_focused},shape(0xff234846,9,GREEN));d.addState(new int[]{},shape(color,9,0));return d;
    }
    private TextView text(int size,int color,boolean bold){
        TextView t=new TextView(getContext());t.setTextColor(color);t.setTextSize(size);t.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private void button(LinearLayout row,String label,Runnable run){
        TextView t=text(15,LIGHT,true);t.setText(label);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),0,dp(10),0);t.setFocusable(true);
        t.setBackground(itemBackground(0xff20323b,true));t.setOnClickListener(v->run.run());
        LayoutParams lp=new LayoutParams(row.getOrientation()==VERTICAL?-1:-2,dp(33));lp.rightMargin=dp(4);row.addView(t,lp);
    }
    private final class Card extends LinearLayout{
        final TextView initials,name,star;final ImageView logo;
        Card(){super(ChannelBrowser.this.getContext());setOrientation(VERTICAL);setPadding(dp(8),dp(7),dp(8),dp(6));
            setLayoutParams(new AbsListView.LayoutParams(-1,dp(90)));
            FrameLayout art=new FrameLayout(getContext());addView(art,new LayoutParams(-1,0,1));
            initials=text(22,LIGHT,true);initials.setGravity(Gravity.CENTER);art.addView(initials);
            logo=new ImageView(getContext());logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setPadding(dp(5),dp(2),dp(5),dp(2));art.addView(logo);
            star=text(15,GREEN,true);star.setText("★");art.addView(star,new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.TOP|Gravity.RIGHT));
            name=text(15,LIGHT,true);addView(name,new LayoutParams(-1,dp(24)));
        }
        void bind(Channel c){
            String label=c.name();String[] words=label.trim().split("\\s+",3);
            String first=words[0].isEmpty()?"":new String(Character.toChars(words[0].codePointAt(0)));
            String second=words.length>1&&!words[1].isEmpty()?new String(Character.toChars(words[1].codePointAt(0))):"";
            initials.setText((first+second).toUpperCase(Locale.ROOT));int tone=TONES[(label.hashCode()&Integer.MAX_VALUE)%TONES.length];
            initials.setBackground(shape(tone,6,0));logo.setBackground(shape(tone,6,0));
            name.setText(label);star.setVisibility(stars.contains(c)?VISIBLE:GONE);setBackground(itemBackground(0xff192b34,grid.hasFocus()));
            String url="";for(Catalog.Item f:c.feeds)if(f.logo.startsWith("http://")||f.logo.startsWith("https://")){url=f.logo;break;}
            logos.bind(logo,url);setContentDescription(label);
        }
    }
    private void options(Channel channel){
        boolean starred=stars.contains(channel);
        new AlertDialog.Builder(getContext()).setTitle(channel.name()).setItems(new String[]{starred?"הסרה מהמועדפים":"הוספה למועדפים","אפשרויות ערוץ"},(d,i)->{
            if(i==1){actions.tools(channel);return;}
            for(Catalog.Item feed:channel.feeds){String key=Channels.anchor(feed);if(starred)saved.remove(key);else saved.add(key);}
            if(starred)stars.remove(channel);else stars.add(channel);actions.favoriteChanged();
            if(favorites)filter();else tiles.notifyDataSetChanged();
        }).show();
    }
    void choose(Market m,String group,boolean fav){
        mostWatched=false;market=m;category=group;favorites=fav;query="";rebuildRail();filter();
        actions.scopeChanged(m==null?null:m.key,group,fav);
        if(!visible.isEmpty())grid.requestFocus();else rail.requestFocus();
    }
    void restoreScope(String key,String group,boolean fav){
        // Older edition hosts restore a saved category here when opening live TV.
        showMostWatched();
    }
    private void showMostWatched(){
        mostWatched=true;market=null;category="";favorites=false;query="";
        rebuildRail();filter();restoreGridFocus(0);
    }
    private void rebuildRail(){
        choices.clear();context.setText(market==null?"קטגוריות":market.label);
        if(market==null){
            choices.add(new Choice(ChannelViews.TITLE,this::showMostWatched,mostWatched));
            choices.add(new Choice("כל הערוצים",()->choose(null,"",false),!favorites&&!mostWatched&&query.isEmpty()));
            choices.add(new Choice("★  מועדפים",()->choose(null,"",true),favorites));
            for(Market m:index.markets)choices.add(new Choice(m.label,()->choose(m,"",false),false));
        }else{
            choices.add(new Choice("כל הקטגוריות  ›",()->choose(null,"",false),false));
            choices.add(new Choice("הכול · "+market.label,()->choose(market,"",false),category.isEmpty()));
            for(String g:market.groups.keySet())choices.add(new Choice(market.shortLabel(g),()->choose(market,g,false),g.equals(category)));
        }
        sections.notifyDataSetChanged();rail.setSelection(0);
    }
    private void filter(){
        final int request=++revision;List<Channel> base;
        if(mostWatched){base=ChannelViews.top(getContext(),index.all);}
        else if(favorites){base=new ArrayList<>(stars);Collections.sort(base,(a,b)->a.name().compareToIgnoreCase(b.name()));}
        else base=market==null?index.all:category.isEmpty()?market.channels:market.groups.get(category);
        if(query.isEmpty()){display(base);return;}
        String term=query;worker.execute(()->{List<Channel> result=index.search(base,term);timer.post(()->{if(request==revision)display(result);});});
    }
    private void display(List<Channel> result){
        visible=result;heading.setText(query.isEmpty()?(mostWatched?ChannelViews.TITLE:favorites?"מועדפים":!category.isEmpty()?market.shortLabel(category):market!=null?market.label:"שידורים חיים"):"חיפוש · "+query);
        count.setText(result.size()==1?"ערוץ אחד":java.text.NumberFormat.getIntegerInstance().format(result.size())+" ערוצים");
        empty.setText(mostWatched?"כאן יופיעו עד 16 ערוצים לפי מספר הצפיות. לבחירת ערוץ, פתח את כל הערוצים.":favorites?"לחיצה ארוכה על ערוץ מוסיפה אותו למועדפים":"לא נמצאו ערוצים");
        tiles.notifyDataSetChanged();grid.setSelection(0);
    }
    private void searchChannels(){
        EditText edit=new EditText(getContext());edit.setSingleLine();edit.setHint("שם הערוץ");edit.setText(query);edit.selectAll();
        AlertDialog d=new AlertDialog.Builder(getContext()).setTitle("חיפוש בכל הערוצים").setView(edit)
                .setNegativeButton("ביטול",null).setPositiveButton("חיפוש",(dlg,i)->{
                    ((android.view.inputmethod.InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(edit.getWindowToken(),0);
                    if(query.isEmpty()){previousMarket=market;previousGroup=category;previousFavorites=favorites;previousMostWatched=mostWatched;}
                    mostWatched=false;market=null;category="";favorites=false;query=edit.getText().toString().trim();rebuildRail();filter();grid.requestFocus();
                }).create();edit.setOnEditorActionListener((v,id,event)->{if(d.isShowing()){d.getButton(-1).performClick();return true;}return false;});d.show();
    }
    private void findCategory(){
        List<String> names=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(Market m:index.markets){names.add(m.label);actions.add(()->choose(m,"",false));
            for(String g:m.groups.keySet()){names.add(m.label+"   /   "+m.shortLabel(g));actions.add(()->choose(m,g,false));}}
        CategoryPicker.show(getContext(),names,i->actions.get(i).run());
    }
    List<Channel> archiveChannels(){return mostWatched?index.all:visible;}
    void restoreFocus(int position){
        if(mostWatched){
            Channel selected=position>=0 && position<visible.size()?visible.get(position):null;
            filter();
            if(selected!=null)position=visible.indexOf(selected);
        }
        restoreGridFocus(position);
    }
    private void restoreGridFocus(int position){if(!visible.isEmpty()){grid.requestFocus();grid.setSelection(Math.min(Math.max(0,position),visible.size()-1));}else rail.requestFocus();}
    boolean back(){
        if(!query.isEmpty()){if(previousMostWatched)showMostWatched();else choose(previousMarket,previousGroup,previousFavorites);return true;}
        if(favorites||market!=null){if(market!=null&&!category.isEmpty())choose(market,"",false);else choose(null,"",false);return true;}
        return false;
    }
    void close(){revision++;timer.removeCallbacksAndMessages(null);worker.shutdownNow();logos.close();}
}
