package android.app;
public class ActivityThread {
    static ActivityThread t = new ActivityThread();
    public static ActivityThread currentActivityThread() {
        return t;
    }
    public android.content.Context getSystemContext() {
        return android.content.Context.one;
    }
}
