package tv.relay.player;

/** Judge output over a window with fresh decoder input, independently of buffering time. */
final class FrameProgress {
    private long since = -1;
    private int input;
    private int shown;
    private int dropped;

    private long lastOutputAt = -1;
    private long positionAtOutput;
    private long payloadAtOutput;
    private int outputCount;

    void reset() {
        since = -1;
        lastOutputAt = -1;
    }

    /** A wedged decoder can stop accepting buffers after it has filled its input queue. */
    boolean frozen(long now, int rendered, long position, long buffered, long payloadTime) {
        if (lastOutputAt < 0 || rendered != outputCount || position < positionAtOutput) {
            lastOutputAt = now;
            outputCount = rendered;
            positionAtOutput = position;
            payloadAtOutput = payloadTime;
            return false;
        }
        if (now - lastOutputAt < 3500) return false;
        return position - positionAtOutput >= 1800 || buffered >= 1800 ||
                (payloadTime > payloadAtOutput && now - payloadTime < 8000);
    }

    boolean stalled(long now, int queued, int rendered, int lost, float fps) {
        if (since < 0 || queued < input || rendered < shown || lost < dropped) {
            sample(now, queued, rendered, lost);
            return false;
        }
        long elapsed = now - since;
        if (elapsed < 3500) return false;
        int in = queued - input, out = rendered - shown, missed = lost - dropped;
        sample(now, queued, rendered, lost);
        double expected = Math.min(in, elapsed * (fps > 0 ? Math.min(fps, 60f) : 25f) / 1000d);
        return in >= 24 && expected >= 20 &&
                (out <= 2 || (out < expected * 0.5 && (missed >= 12 || in >= out * 3)));
    }

    private void sample(long now, int queued, int rendered, int lost) {
        since = now;
        input = queued;
        shown = rendered;
        dropped = lost;
    }
}
