package android.os;
public interface WearModeManagerInternal {
    <T> void addActiveStateChangeListener(
            String id, java.util.concurrent.Executor e, java.util.function.Consumer<T> c);
}
