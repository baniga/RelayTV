package tv.relay.player;

final class ReplayTime {
    static long target(long base,int direction,int repeats,int archiveDays,long now){
        long step=repeats<3?60:repeats<10?300:900;
        long first=now-Math.max(0,archiveDays)*86400L;
        return Math.max(first,Math.min(now,base+direction*step));
    }
    static boolean liveEdge(long target,long now){return target>=now-10;}
    static long windowEnd(long start,long now){return Math.min(now,start+7200);}
}
