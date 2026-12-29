package android.os;
import java.util.*;
public class SystemProperties {
    public static List<String> all = new ArrayList<>();
    public static void set(String k, String v) {
        if (!k.equals("debug.r930.state"))
            throw new RuntimeException(k);
        all.add(v);
    }
}
