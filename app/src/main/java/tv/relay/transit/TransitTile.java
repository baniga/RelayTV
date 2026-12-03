package tv.relay.transit;

import android.content.*;
import android.graphics.*;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.*;
import android.widget.*;
import java.util.*;
import static tv.relay.transit.TransitData.*;

final class TransitTile extends View {
    static final int[] TEXT={0xfff6f7fa,0xff85f4ce,0xffffda8b,0xff111722};
    static final int[] BG={0xf2141d2b,0xf21a3546,0xf2f1f3f5,0xbf111823};
    static final int[] GRAVITY={Gravity.TOP|Gravity.RIGHT,Gravity.TOP|Gravity.LEFT,Gravity.BOTTOM|Gravity.RIGHT,Gravity.BOTTOM|Gravity.LEFT};
    static final int[] EDGE={0,Gravity.TOP,Gravity.BOTTOM,Gravity.LEFT,Gravity.RIGHT};
    static final int[] PALETTE={0xff95bedb,0xffc7a6df,0xff79d4b1,0xffffba85,0xffeb9fae,0xff98cce0};
    final SharedPreferences p;
    final TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    List<Board> data=Collections.emptyList();String message="",area="";int page;
    TransitTile(Context c){super(c);p=prefs(c);setFocusable(false);setClickable(false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    static int[] box(int w,int h,int size){
        double scale=new double[]{.79,.9,1.0}[size];
        int width=Math.max(1,(int)(w*.249*scale));
        int height=Math.max(1,(int)Math.min(h*.143*scale,(long)w*h/(28L*width)));
        return new int[]{width,height};
    }
    void position(FrameLayout host){
        int w=host.getWidth(),h=host.getHeight();if(w<28||h<28)return;
        int mode=p.getInt("layout",0),size=p.getInt("size",1);
        int[] s=box(w,h,size);int margin=Math.max(2,h/60);
        FrameLayout.LayoutParams lp;
        if(mode==0){
            lp=new FrameLayout.LayoutParams(s[0],s[1],GRAVITY[p.getInt("corner",0)]);lp.setMargins(margin,margin,margin,margin);
        }else{
            float scale=new float[]{.80f,.92f,1f}[size];boolean horizontal=mode<3;
            lp=new FrameLayout.LayoutParams(horizontal?w:Math.max(1,(int)(w*scale/28)),horizontal?Math.max(1,(int)(h*scale/28)):h,EDGE[mode]);
        }
        setLayoutParams(lp);invalidate();
    }
    void sample(){
        long t=System.currentTimeMillis();List<Board> rows=new ArrayList<>();
        String[][] fixtures={{"Stephansplatz","U1","Leopoldau","U3","Ottakring"},{"Graben","1A","Schottentor","2A","Schwedenplatz"},{"Stubentor","U3","Simmering","2","Dornbach"}};
        for(String[] r:fixtures){Board b=new Board(new Place(r[0],"Wien",0,0,""));b.stop.meters=120+rows.size()*135;
            for(int i=1;i<4;i+=2)b.trips.add(new Trip(r[i],r[i+1],t+(i+rows.size())*60000,true,viennaColor(r[i],"ptBusCity")));rows.add(b);}
        set(rows,"");
    }
    void set(List<Board> rows,String msg){data=rows;message=msg;invalidate();}
    void rotate(){if(p.getInt("layout",0)==0)page=(page+1)&0x3fffffff;invalidate();}
    private void font(float size,boolean bold){paint.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);paint.setTextSize(size);paint.setTextAlign(Paint.Align.LEFT);}
    private void label(Canvas c,String s,float x,float mid,float max,float size,int ink,boolean bold,boolean center){
        if(max<1||s.isEmpty())return;
        font(size,bold);paint.setColor(ink);
        String clipped=TextUtils.ellipsize(s,paint,max,TextUtils.TruncateAt.END).toString();
        c.drawText(clipped,x+(center?(max-paint.measureText(clipped))/2:0),mid-(paint.ascent()+paint.descent())*.5f,paint);
    }
    private int color(Trip t){return t.badge!=0?t.badge:PALETTE[(t.line.hashCode()&0x7fffffff)%PALETTE.length];}
    private static double linear(int c){double v=c/255.;return v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4);}
    private static boolean light(int c){return .2126*linear(Color.red(c))+.7152*linear(Color.green(c))+.0722*linear(Color.blue(c))>.179;}
    private void badge(Canvas c,Trip t,float x,float mid,float w,float h){
        int color=color(t);paint.setColor(color);float radius=Math.min(w*.26f,h*.31f);
        c.drawRoundRect(x,mid-h/2,x+w,mid+h/2,radius,radius,paint);
        font(h*.74f,true);float width=paint.measureText(t.line);
        float size=h*.74f*Math.min(1,(w*.86f)/Math.max(1,width));
        label(c,t.line,x,mid,w,Math.max(h*.47f,size),light(color)?0xff101521:Color.WHITE,true,true);
    }
    static String eta(Trip t,long now){long min=Math.max(0,(t.when-now+59999)/60000);return (t.live?"":"≈")+(min==0?"כעת":min+"′");}
    protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();int mode=p.getInt("layout",0),fg=TEXT[p.getInt("fg",0)],bg=BG[p.getInt("bg",0)];
        if(light(fg)==light(bg))fg=light(bg)?0xff182332:0xfff5f7f9;
        paint.setColor(bg);float radius=mode==0?h*.13f:0;c.drawRoundRect(0,0,w,h,radius,radius,paint);
        List<Board> valid=new ArrayList<>();long now=System.currentTimeMillis();
        for(Board b:data){Board live=new Board(b.stop);for(Trip t:b.trips)if(t.when>=now-15000)live.trips.add(t);if(!live.trips.isEmpty())valid.add(live);}
        float scale=new float[]{.88f,1,1.12f}[p.getInt("font",1)];
        if(valid.isEmpty()){
            if(mode>=3){c.rotate(-90);c.translate(-h,0);float v=h;h=w;w=v;}
            label(c,message.isEmpty()?"אין יציאות קרובות":message,1,h*.5f,w-2,Math.min(h*.53f,w*.07f)*scale,fg,true,true);return;
        }
        if(mode==0){corner(c,valid,now,w,h,fg,scale);return;}
        boolean horizontal=mode<3;
        float slot=(horizontal?w:h)/valid.size();
        for(int i=0;i<valid.size();i++){
            Board b=valid.get(i);c.save();
            if(horizontal){c.translate(i*slot,0);c.clipRect(0,0,slot,h);row(c,b,now,slot,h,fg,scale);}
            else{c.translate(0,i*slot);c.clipRect(0,0,w,slot);column(c,b,now,w,slot,fg,scale);}
            if(i!=0){paint.setColor((fg&0x00ffffff)|0x55000000);if(horizontal)c.drawRect(0,h*.2f,1,h*.8f,paint);else c.drawRect(w*.12f,0,w*.88f,1,paint);}
            c.restore();
        }
    }
    String station(Board b){return area.isEmpty()?b.stop.name:"≈ "+b.stop.name;}
    private void row(Canvas c,Board b,long now,float w,float h,int fg,float scale){
        Trip t=b.trips.get(0);float pad=Math.min(h*.3f,w*.025f),s=Math.min(h*.55f,w*.082f)*scale;
        float chip=Math.min(w*.18f,Math.max(s*2.15f,h)),et=Math.min(w*.17f,s*3.1f),usable=w-2*pad-et-chip;
        float name=usable*.48f,x=pad;
        label(c,station(b),x,h*.5f,name-pad,s,fg,true,false);x+=name;
        badge(c,t,x,h*.5f,chip,Math.min(h*.78f,s*1.48f));x+=chip+pad;
        label(c,t.dest,x,h*.5f,w-et-x-pad,s*.9f,fg,false,false);
        label(c,eta(t,now),w-et-pad,h*.5f,et,s,fg,true,true);
    }
    private void column(Canvas c,Board b,long now,float w,float h,int fg,float scale){
        Trip t=b.trips.get(0);float s=Math.min(w*.25f,h*.105f)*scale,mid=h/2;
        String name=station(b);float pad=w*.07f,usable=w-2*pad;
        font(s,true);int split=paint.breakText(name,true,usable,null);
        if(split<name.length()&&split>0){int space=name.lastIndexOf(' ',split);if(space>0)split=space;
            label(c,name.substring(0,split),pad,mid-2.85f*s,usable,s,fg,true,true);
            label(c,name.substring(split).trim(),pad,mid-1.68f*s,usable,s,fg,true,true);}
        else label(c,name,pad,mid-2*s,usable,s,fg,true,true);
        badge(c,t,pad,mid+.05f*s,usable,1.58f*s);
        label(c,eta(t,now),pad,mid+1.85f*s,usable,1.12f*s,fg,true,true);
        label(c,t.dest,pad,mid+3.3f*s,usable,.82f*s,fg,false,true);
    }
    private void corner(Canvas c,List<Board> boards,long now,float w,float h,int fg,float scale){
        float pad=w*.045f,font=h*.202f*scale;
        Board b=boards.get(page%boards.size());
        label(c,station(b),pad,h*.18f,w*.66f,font*.9f,fg,true,false);
        String distance=area.isEmpty()?Math.round(b.stop.meters)+" מ׳":"אזור משוער";
        label(c,distance,w*.71f,h*.18f,w*.26f,font*.72f,fg,false,true);
        int start=(page/boards.size()%((Math.min(8,b.trips.size())+1)/2))*2;
        for(int i=0;i<2&&start+i<b.trips.size();i++){
            Trip t=b.trips.get(start+i);float y=h*(.51f+i*.32f);
            badge(c,t,pad,y,w*.18f,h*.25f);
            label(c,t.dest,w*.25f,y,w*.52f,font*.89f,fg,false,false);
            label(c,eta(t,now),w*.78f,y,w*.19f,font,fg,true,true);
        }
    }
}
