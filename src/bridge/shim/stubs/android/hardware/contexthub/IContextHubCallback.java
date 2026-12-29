package android.hardware.contexthub;
public interface IContextHubCallback {
    void handleContextHubMessage(ContextHubMessage m, String[] p) throws android.os.RemoteException;
    void handleNanoappInfo(NanoappInfo[] a) throws android.os.RemoteException;
}
