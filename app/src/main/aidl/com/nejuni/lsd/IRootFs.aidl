package com.nejuni.lsd;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

interface IRootFs {
    int getUid();
    int getPid();
    Bundle stat(String path);
    Bundle stats(String path);
    ParcelFileDescriptor listDirPipe(String path, boolean showHidden);
    ParcelFileDescriptor searchPipe(String rootPath, String query, boolean inFiles, boolean showHidden);
    ParcelFileDescriptor openRead(String path);
    ParcelFileDescriptor openWrite(String path, boolean append);
    boolean createFile(String path);
    boolean mkdir(String path);
    boolean mkdirs(String path);
    boolean delete(String path);
    boolean deleteTree(String path);
    boolean rename(String src, String dst);
    boolean setLastModified(String path, long timeMs);
    boolean chmod(String path, int mode);
    boolean chown(String path, int uid, int gid);
    boolean createSymlink(String linkPath, String targetPath);
    boolean copyFile(String src, String dst);
}
