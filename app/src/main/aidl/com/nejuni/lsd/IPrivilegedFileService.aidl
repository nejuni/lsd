package com.nejuni.lsd;

import android.os.ParcelFileDescriptor;

interface IPrivilegedFileService {
    int flags(String path);
    long[] metadata(String path);
    String canonicalPath(String path);
    String[] list(String path);
    boolean mkdir(String path);
    boolean createFile(String path);
    boolean delete(String path);
    boolean rename(String source, String destination);
    boolean setLastModified(String path, long time);
    ParcelFileDescriptor openRead(String path);
    ParcelFileDescriptor openWrite(String path);
}
