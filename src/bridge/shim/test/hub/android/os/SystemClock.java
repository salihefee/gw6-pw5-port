package android.os;
public class SystemClock {
    public static long ns = 1;
    public static long elapsedRealtimeNanos() {
        return ns;
    }
}
