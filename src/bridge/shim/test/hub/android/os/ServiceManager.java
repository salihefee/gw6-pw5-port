package android.os;
public class ServiceManager {
    public static String name;
    public static IBinder b;
    public static boolean refuse;
    public static void addService(String n, IBinder x) {
        if (refuse)
            throw new SecurityException(n);
        name = n;
        b = x;
    }
}
