package android.hardware.contexthub;
import android.os.RemoteException;
import java.util.List;
/** Signatures of framework.jar (Pixel Watch 5, Android 17). */
public interface IContextHub {
    String DESCRIPTOR = "android.hardware.contexthub.IContextHub",
           HASH = "4a4662588b9e38b5e93c37e46353efac231f7a98";
    int VERSION = 5;
    void disableNanoapp(int i, long j, int i2) throws RemoteException;
    void enableNanoapp(int i, long j, int i2) throws RemoteException;
    List<ContextHubInfo> getContextHubs() throws RemoteException;
    List<EndpointInfo> getEndpoints() throws RemoteException;
    List<HubInfo> getHubs() throws RemoteException;
    String getInterfaceHash() throws RemoteException;
    int getInterfaceVersion() throws RemoteException;
    long[] getPreloadedNanoappIds(int i) throws RemoteException;
    void loadNanoapp(int i, NanoappBinary nanoappBinary, int i2) throws RemoteException;
    void onHostEndpointConnected(HostEndpointInfo hostEndpointInfo) throws RemoteException;
    void onHostEndpointDisconnected(char c) throws RemoteException;
    void onNanSessionStateChanged(NanSessionStateUpdate nanSessionStateUpdate)
            throws RemoteException;
    void onSettingChanged(byte b, boolean z) throws RemoteException;
    void queryNanoapps(int i) throws RemoteException;
    void registerCallback(int i, IContextHubCallback iContextHubCallback) throws RemoteException;
    IEndpointCommunication registerEndpointHub(IEndpointCallback iEndpointCallback, HubInfo hubInfo)
            throws RemoteException;
    void sendMessageDeliveryStatusToHub(int i, MessageDeliveryStatus messageDeliveryStatus)
            throws RemoteException;
    void sendMessageToHub(int i, ContextHubMessage contextHubMessage) throws RemoteException;
    void setTestMode(boolean z) throws RemoteException;
    void unloadNanoapp(int i, long j, int i2) throws RemoteException;
    abstract class Stub extends android.os.Binder implements IContextHub {}
}
