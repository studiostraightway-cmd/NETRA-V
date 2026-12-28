package com.yalda.vpn;

/** Android platform callbacks consumed by Concord's embedded core. */
public interface PlatformHost {
    boolean protect(int fd);
    int resolveUid(int protocol, String source, String target);
    String resolvePackage(int uid);
}
