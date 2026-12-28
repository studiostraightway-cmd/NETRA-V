package com.yalda.vpn;

/**
 * Exact Java/JNI surface used by FossilizedProgrammer/yalda-vpn's pinned native-jni crate.
 * Do not rename methods or interfaces without changing the upstream JNI binding contract.
 */
public final class Mobile {
    public static volatile String loadError;

    static {
        try {
            // libcore_jni.so links against libconcord.so; Android resolves both from this ABI dir.
            System.loadLibrary("core_jni");
        } catch (Throwable t) {
            loadError = t.toString();
        }
    }

    private Mobile() {}

    public static native long openSession(FrameReceiver receiver);
    public static native boolean sendFrame(long session, byte[] frame);
    public static native void closeSession(long session);
    public static native void setPlatformHost(PlatformHost host);
    public static native long adoptFd(int fd);
}
