package tv.relay.player;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Recycled poster and still cards shared by both catalogues. */
final class MediaGrid extends GridView {
    static final class Entry {
        final String name,detail,image,prefix;
        final Runnable open;
        String year="",genres="",summary="",alternate="",backupImage="";
        Entry(String name,String detail,String image,Runnable open){this(name,detail,image,"",open);}
        Entry(String name,String detail,String image,String prefix,Runnable open){
            this.name=name;this.detail=detail;this.image=image;this.prefix=prefix;this.open=open;
        }
    }
    private final ChannelLogos images;
    private final HebrewText hebrew;
    private final boolean wide;
    private final List<Entry> entries;
    private Tile selectedTile;
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    MediaGrid(Context context,List<Entry> items,boolean wide,ChannelLogos images,HebrewText hebrew){
        super(context);this.images=images;this.hebrew=hebrew;this.entries=items;this.wide=wide;
        setLayoutDirection(LAYOUT_DIRECTION_RTL);setNumColumns(AUTO_FIT);setColumnWidth(dp(wide?205:140));
        setHorizontalSpacing(dp(12));setVerticalSpacing(dp(9));setPadding(dp(6),dp(7),dp(6),dp(7));
        setClipToPadding(false);setClipChildren(false);setStretchMode(STRETCH_COLUMN_WIDTH);
        setSelector(new ColorDrawable(Color.TRANSPARENT));setVerticalScrollBarEnabled(false);
        setAdapter(new BaseAdapter(){
            public int getCount(){return entries.size();}
            public Entry getItem(int i){return entries.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                Tile tile=old==null?new Tile(): (Tile)old;tile.bind(getItem(i));tile.highlight(hasFocus()&&getSelectedItemPosition()==i,false);return tile;
            }
        });
        setOnItemClickListener((parent,v,i,id)->entries.get(i).open.run());
        setOnItemSelectedListener(new OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> parent){mark(null);}
            public void onItemSelected(AdapterView<?> parent,View v,int i,long id){mark((Tile)v);}
        });
        setOnFocusChangeListener((v,focus)->mark(focus?(Tile)getSelectedView():null));
    }
    private void mark(Tile next){
        if(selectedTile!=null&&next!=selectedTile)selectedTile.highlight(false,true);
        selectedTile=next;if(next!=null)next.highlight(hasFocus(),true);
    }
    private TextView label(int size,int color){
        TextView v=new TextView(getContext());v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        v.setTextDirection(TEXT_DIRECTION_FIRST_STRONG_RTL);v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);return v;
    }
    private final class Tile extends LinearLayout {
        final FrameLayout art;final ImageView image;final TextView fallback,name,sub;
        final GradientDrawable edge=new GradientDrawable();
        Tile(){
            super(MediaGrid.this.getContext());setOrientation(VERTICAL);setPadding(dp(3),dp(3),dp(3),dp(3));
            art=new FrameLayout(getContext());addView(art,new LinearLayout.LayoutParams(-1,1));art.setClipToOutline(true);
            fallback=label(wide?20:22,0xffd5deeb);fallback.setGravity(Gravity.CENTER);fallback.setMaxLines(3);fallback.setSingleLine(false);
            fallback.setPadding(dp(8),0,dp(8),0);art.addView(fallback,new FrameLayout.LayoutParams(-1,-1));
            image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(image,new FrameLayout.LayoutParams(-1,-1));
            edge.setColor(Color.TRANSPARENT);edge.setCornerRadius(dp(9));art.setForeground(edge);
            name=label(15,0xfff4f6fb);name.setTypeface(Typeface.DEFAULT,Typeface.BOLD);name.setPadding(0,dp(4),0,0);addView(name);
            sub=label(12,0xffadbbc9);addView(sub);
        }
        protected void onMeasure(int ws,int hs){
            int w=MeasureSpec.getSize(ws)-getPaddingLeft()-getPaddingRight();art.getLayoutParams().height=wide?w*9/16:w*4/3;
            super.onMeasure(ws,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        }
        void bind(Entry e){
            int[] tones={0xff354b61,0xff543e59,0xff305751,0xff534a39};
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{tones[(e.name+e.prefix).hashCode() & 3],0xff15222d});
            bg.setCornerRadius(dp(9));art.setBackground(bg);
            String face=e.prefix.isEmpty()?e.name:e.prefix;
            fallback.setText(HebrewText.needs(face)&&!e.prefix.isEmpty()?e.prefix:face);
            images.bind(image,e.image,e.backupImage);
            hebrew.bind(name,e.name,e.prefix,e.name);
            hebrew.bind(sub,e.detail,"",!e.alternate.isEmpty()?e.alternate:e.detail.isEmpty()?"":"התרגום לעברית אינו זמין כרגע");
            sub.setVisibility(e.detail.isEmpty()?GONE:VISIBLE);
        }
        void highlight(boolean on,boolean animate){
            edge.setStroke(on?dp(2):0,on?0xffd6f7ed:Color.TRANSPARENT);
            float scale=on?1.026f:1f;animate().cancel();if(animate)animate().scaleX(scale).scaleY(scale).setDuration(125).start();
            else{setScaleX(scale);setScaleY(scale);}
        }
    }
}
