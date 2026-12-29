package android.hardware.contexthub;
public class ContextHubInfo {
    public String name, vendor, toolchain;
    public String[] supportedPermissions;
    public int id, maxSupportedMessageLengthBytes;
    public byte chreApiMajorVersion, chreApiMinorVersion;
}
