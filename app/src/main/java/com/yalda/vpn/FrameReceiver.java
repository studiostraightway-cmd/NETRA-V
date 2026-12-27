package com.yalda.vpn;

/** Callback interface expected by the pinned upstream Concord JNI bridge. */
public interface FrameReceiver {
    boolean onFrame(byte[] frame);
    void onClosed();
}
