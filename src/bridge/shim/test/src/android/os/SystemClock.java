package android.os;
public class SystemClock {
    public static long ms = 1000;
    public static long uptimeMillis() {
        return ms;
    }
    public static long elapsedRealtimeNanos() {
        return 777L;
    }
    public static long elapsedRealtime() {
        return ms;
    }
}
