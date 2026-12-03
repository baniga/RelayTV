package tv.relay.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.MediaSource;
import java.text.SimpleDateFormat;
import java.util.*;

/** Decode just the visible, timestamped video frames with a single muted decoder. */
final class SeekFilmstrip extends FrameLayout {
    interface Source {
        Bundle at(long seconds);
        MediaSource media(Bundle option);
        ExoPlayer episodePlayer();
        void commit();
    }
    MinutePreviews minutes;
    private final Source source;
    private final Handler ui=new Handler();
    private final FrameLayout decoderHost;
    private final TextView heading;
    private final ImageView[] images=new ImageView[5];
    private final TextView[] times=new TextView[5];
    private final long[] points=new long[5];
    private final Set<Long> attempted=new HashSet<>();
    private final LruCache<Long,Bitmap> cache=new LruCache<>(45);
    private final SimpleDateFormat clock=new SimpleDateFormat("HH:mm:ss",Locale.ROOT);
    private ExoPlayer decoder;
    private TextureView texture;
    private Surface output;
    private long loading=-1,selected=-1;
    private boolean released,centerReady,wall,borrowed;
    private final Runnable load=this::next, timeout=()->finishFrame(null),commit=this::commitSelection;
    private void commitSelection(){if(isOpen()&&released)source.commit();}
    SeekFilmstrip(Context c,Source src){
        super(c);source=src;setVisibility(GONE);setLayoutDirection(LAYOUT_DIRECTION_LTR);
        decoderHost=new FrameLayout(c);addView(decoderHost,new LayoutParams(dp(160),dp(90),Gravity.CENTER));
        LinearLayout panel=new LinearLayout(c);panel.setOrientation(1);panel.setPadding(dp(32),dp(20),dp(32),dp(14));
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff18232b,0xff0a121a}));addView(panel);
        heading=label(19,0xffffffff);heading.setGravity(Gravity.RIGHT);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);panel.addView(heading);
        LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER);panel.addView(row,new LinearLayout.LayoutParams(-1,dp(100)));
        for(int i=0;i<5;i++){
            boolean center=i==2;FrameLayout cell=new FrameLayout(c);GradientDrawable fill=new GradientDrawable();fill.setColor(center?0xff344450:0xff252f39);fill.setCornerRadius(dp(5));cell.setBackground(fill);cell.setClipToOutline(true);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(center?90:72),center?1.18f:1f);lp.setMargins(dp(3),0,dp(3),0);row.addView(cell,lp);
            ImageView image=new ImageView(c);image.setScaleType(ImageView.ScaleType.CENTER_CROP);cell.addView(image,new LayoutParams(-1,-1));images[i]=image;
            TextView time=label(center?15:13,0xffffffff);time.setGravity(Gravity.CENTER);
            time.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0xd9000000}));
            cell.addView(time,new LayoutParams(-1,dp(28),Gravity.BOTTOM));times[i]=time;
            if(center){View line=new View(c);line.setBackgroundColor(0xff83e7c1);cell.addView(line,new LayoutParams(-1,dp(3),Gravity.BOTTOM));}
        }
        TextView hint=label(13,0xffc7cfce);hint.setGravity(Gravity.CENTER);hint.setText("◀  ▶   בחירת רגע     ·     OK  מעבר מידי     ·     חזרה  ביטול");panel.addView(hint);
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private TextView label(int size,int color){TextView v=new TextView(getContext());v.setTextSize(size);v.setTextColor(color);return v;}
    boolean isOpen(){return selected>=0;}
    void show(long at,long min,long max,long step,boolean clockTime,String title){
        if(clockTime)clock.setTimeZone(EpgClock.screenZone(getContext()));selected=at;wall=clockTime;released=false;setVisibility(VISIBLE);heading.setText(title+"    ·    "+format(at));
        ui.removeCallbacks(commit);ui.removeCallbacks(load);attempted.clear();
        boolean keep=false;
        for(int i=0;i<5;i++){
            long time=at+(i-2)*step;points[i]=time<min||time>max?-1:time;
            if(points[i]>=0&&points[i]==loading)keep=true;
            Bitmap bitmap=points[i]<0?null:cache.get(points[i]);if(bitmap==null&&clockTime&&points[i]>=0&&minutes!=null)bitmap=minutes.get(points[i]);images[i].setImageBitmap(bitmap);
            ((View)images[i].getParent()).setVisibility(points[i]<0?INVISIBLE:VISIBLE);
            times[i].setText(points[i]<0?"":format(time));
        }
        if(!keep)dropRequest();centerReady=cache.get(selected)!=null;ui.postDelayed(load,110);
    }
    private String format(long s){
        if(wall)return clock.format(new Date(s*1000));
        return s>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60):String.format(Locale.ROOT,"%d:%02d",s/60,s%60);
    }
    void releaseKey(){if(!isOpen())return;released=true;scheduleCommit();}
    private void scheduleCommit(){ui.removeCallbacks(commit);if(released)ui.postDelayed(commit,centerReady?2500:8500);}
    private void next(){
        if(!isOpen()||loading>=0)return;
        for(int slot:new int[]{2,1,3,0,4}){
            long time=points[slot];if(time<0||cache.get(time)!=null||!attempted.add(time))continue;
            Bundle option=source.at(time);if(option==null){if(slot==2){centerReady=true;scheduleCommit();}continue;}
            loading=time;
            TextureView view=new TextureView(getContext());texture=view;
            view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
                boolean queued;
                public void onSurfaceTextureAvailable(SurfaceTexture buffer,int w,int h){
                    if(texture!=view)return;
                    try{
                        if(decoder==null){
                            decoder=source.episodePlayer();borrowed=decoder!=null;
                            if(!borrowed){
                                decoder=new ExoPlayer.Builder(getContext()).build();
                                decoder.setTrackSelectionParameters(decoder.getTrackSelectionParameters().buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).setMaxVideoSize(640,360).build());
                                decoder.setVolume(0);decoder.setPlayWhenReady(false);
                                decoder.addListener(new Player.Listener(){@Override public void onPlayerError(PlaybackException ex){if(decoder!=null&&decoder.getPlayerError()==ex)finishFrame(null);}});
                            }
                        }
                        long offset=option.getLong("previewMs");
                        if(borrowed)decoder.seekTo(offset);
                        output=new Surface(buffer);decoder.setVideoSurface(output);
                        if(!borrowed){decoder.setMediaSource(source.media(option),offset);decoder.prepare();}
                    }catch(RuntimeException unsupported){ui.post(()->{if(texture==view)finishFrame(null);});}
                }
                public void onSurfaceTextureSizeChanged(SurfaceTexture b,int w,int h){}
                public boolean onSurfaceTextureDestroyed(SurfaceTexture b){return true;}
                public void onSurfaceTextureUpdated(SurfaceTexture b){
                    if(texture!=view||queued)return;

                    queued=true;
                    // TextureView invokes this callback while drawing; detach it only after that draw returns.
                    ui.post(()->{
                        if(texture!=view)return;
                        Bitmap frame=null;
                        try{frame=view.getBitmap(224,126);}catch(RuntimeException unsupported){}
                        finishFrame(frame);
                    });
                }
            });
            decoderHost.addView(view,new LayoutParams(-1,-1));ui.postDelayed(timeout,4200);return;
        }
    }
    private void finishFrame(Bitmap frame){
        if(loading<0)return;long time=loading;
        if(frame!=null){cache.put(time,frame);for(int i=0;i<5;i++)if(points[i]==time)images[i].setImageBitmap(frame);}
        if(time==selected){centerReady=true;scheduleCommit();}
        dropRequest();ui.post(load);
    }
    private void dropRequest(){
        ui.removeCallbacks(timeout);loading=-1;
        if(texture!=null){
            TextureView old=texture;texture=null;
            if(decoder!=null&&output!=null)decoder.clearVideoSurface(output);
            if(decoder!=null&&!borrowed){decoder.stop();decoder.clearMediaItems();}
            if(output!=null){output.release();output=null;}
            decoderHost.removeView(old);
        }
    }
    void hide(){
        selected=-1;ui.removeCallbacksAndMessages(null);dropRequest();setVisibility(GONE);
        if(decoder!=null&&!borrowed)decoder.release();decoder=null;borrowed=false;
    }
    void clear(){hide();cache.evictAll();}
}
