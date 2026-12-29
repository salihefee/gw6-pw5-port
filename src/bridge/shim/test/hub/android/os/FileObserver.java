package android.os;
public abstract class FileObserver {
    public static final int MOVED_TO = 128;
    public static FileObserver last;
    public final String path;
    public boolean on;
    public FileObserver(String p, int m) {
        if (m != MOVED_TO)
            throw new RuntimeException();
        path = p;
        last = this;
    }
    public void startWatching() {
        on = true;
    }
    public abstract void onEvent(int e, String n);
}
