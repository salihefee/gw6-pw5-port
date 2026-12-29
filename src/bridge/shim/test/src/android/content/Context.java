package android.content;
public class Context {
    public <T> T getSystemService(Class<T> c) {
        return c.cast(android.hardware.SensorManager.one);
    }
    public ContentResolver getContentResolver() {
        return null;
    }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f) {
        return null;
    }
    public Intent registerReceiver(
            BroadcastReceiver r, IntentFilter f, String p, android.os.Handler h) {
        return null;
    }
}
