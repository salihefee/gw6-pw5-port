package android.os;
import java.util.*;
public class SystemProperties {
    public static Map<String, String> m = new HashMap<>();
    public static String get(String k, String d) {
        return m.getOrDefault(k, d);
    }
}
