package android.os;
public class FileUtils {
    public static String last;
    public static int setPermissions(String p, int m, int u, int g) {
        last = p + " " + Integer.toOctalString(m) + " " + u + " " + g;
        return 0;
    }
}
