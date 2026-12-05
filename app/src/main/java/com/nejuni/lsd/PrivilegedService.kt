package com.nejuni.lsd

import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import android.system.Os
import android.system.OsConstants
import com.topjohnwu.superuser.ipc.RootService
import java.io.File

/** File operations executed under the UID supplied by Shizuku or su. */
private object PrivilegedFileOperations : IPrivilegedFileService.Stub() {
    private fun isLink(path: String): Boolean = try { OsConstants.S_ISLNK(Os.lstat(path).st_mode) } catch (_: Throwable) { false }
    override fun flags(path: String): Int {
        val f = File(path)
        var result = 0
        if (f.exists() || isLink(path)) result = result or 1
        if (f.isDirectory) result = result or 2
        if (f.isFile) result = result or 4
        if (f.canRead()) result = result or 8
        if (f.canWrite()) result = result or 16
        if (f.canExecute()) result = result or 32
        if (isLink(path)) result = result or 64
        return result
    }

    override fun metadata(path: String): LongArray {
        val f = File(path)
        return longArrayOf(flags(path).toLong(), if (f.isFile) f.length() else 0L, f.lastModified())
    }
    override fun canonicalPath(path: String): String = File(path).canonicalPath

    override fun list(path: String): Array<String> = File(path).list()?.map { File(path, it).absolutePath }?.toTypedArray() ?: emptyArray()
    override fun mkdir(path: String): Boolean = File(path).mkdir()
    override fun createFile(path: String): Boolean = File(path).createNewFile()
    override fun delete(path: String): Boolean = File(path).delete()
    override fun rename(source: String, destination: String): Boolean = File(source).renameTo(File(destination))
    override fun setLastModified(path: String, time: Long): Boolean = File(path).setLastModified(time)
    override fun openRead(path: String): ParcelFileDescriptor = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun openWrite(path: String): ParcelFileDescriptor = ParcelFileDescriptor.open(
        File(path), ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY,
    )
}

/** Shizuku starts this Binder in its shell/root user-service process. */
@Keep
class ShizukuFileService : IPrivilegedFileService.Stub() {
    override fun flags(path: String) = PrivilegedFileOperations.flags(path)
    override fun metadata(path: String) = PrivilegedFileOperations.metadata(path)
    override fun canonicalPath(path: String) = PrivilegedFileOperations.canonicalPath(path)
    override fun list(path: String) = PrivilegedFileOperations.list(path)
    override fun mkdir(path: String) = PrivilegedFileOperations.mkdir(path)
    override fun createFile(path: String) = PrivilegedFileOperations.createFile(path)
    override fun delete(path: String) = PrivilegedFileOperations.delete(path)
    override fun rename(source: String, destination: String) = PrivilegedFileOperations.rename(source, destination)
    override fun setLastModified(path: String, time: Long) = PrivilegedFileOperations.setLastModified(path, time)
    override fun openRead(path: String) = PrivilegedFileOperations.openRead(path)
    override fun openWrite(path: String) = PrivilegedFileOperations.openWrite(path)
}

/** libsu starts this Android service as root and returns the same narrow file-service contract. */
class RootFileService : RootService() {
    override fun onBind(intent: Intent): IBinder = PrivilegedFileOperations
}
