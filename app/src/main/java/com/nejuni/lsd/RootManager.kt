package com.nejuni.lsd

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import androidx.annotation.Keep
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.EnumSet
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess

enum class RootStrategy(val key: String, val label: String) {
    AUTOMATIC("auto", "Automatic"),
    ALWAYS("always", "Always"),
    NEVER("never", "Off");

    companion object {
        fun fromKey(k: String?): RootStrategy = entries.firstOrNull { it.key == k } ?: AUTOMATIC
    }
}

enum class PrivilegeBackend(val key: String, val label: String) {
    AUTO_ROOT_FIRST("root_first", "Auto (Root first)"),
    ROOT_ONLY("root_only", "Root only"),
    SHIZUKU_ONLY("shizuku_only", "Shizuku only");

    companion object {
        fun fromKey(k: String?): PrivilegeBackend = entries.firstOrNull { it.key == k } ?: AUTO_ROOT_FIRST
    }
}

enum class ActiveBackend(val label: String) {
    NONE("Not connected"),
    ROOT("Root (su)"),
    SHIZUKU("Shizuku");
}

class PosixStat(
    val exists: Boolean,
    val isDir: Boolean,
    val isFile: Boolean,
    val isSymlink: Boolean,
    val size: Long,
    val modified: Long,
    val atime: Long,
    val ctime: Long,
    val mode: Int,
    val uid: Int,
    val gid: Int,
    val ino: Long,
    val nlink: Long,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canExecute: Boolean,
    val linkTarget: String?,
    val realPath: String?,
)

class LibSuShellInitializer : Shell.Initializer() {
    override fun onInit(context: Context, shell: Shell): Boolean = shell.isRoot
}

@Keep
class LibSuFsService : RootService() {
    override fun onBind(intent: Intent): IBinder = RootFsBinder()
}

@Keep
class ShizukuFsService : RootFsBinder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (super.onTransact(code, data, reply, flags)) return true
        return if (code == TRANSACTION_destroy) {
            exitProcess(0)
        } else {
            false
        }
    }

    companion object {
        @Suppress("ConstPropertyName")
        @SuppressLint("RestrictedApi")
        private const val TRANSACTION_destroy = ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy
    }
}

/**
 * In-process AIDL file server running inside either the libsu Root daemon (UID 0) or the Shizuku
 * UserService (UID 2000 shell / UID 0 root). Based on MaterialFiles Remote/Linux design.
 */
@Keep
open class RootFsBinder : IRootFs.Stub() {
    private val pipePool = Executors.newCachedThreadPool()

    override fun getUid(): Int = android.os.Process.myUid()
    override fun getPid(): Int = android.os.Process.myPid()

    override fun stat(path: String): Bundle = Bundle().apply {
        val f = File(path)
        val lst = runCatching { Os.lstat(path) }.getOrNull()
        val isLink = lst != null && OsConstants.S_ISLNK(lst.st_mode)
        val resolvedDir = f.isDirectory
        val resolvedFile = f.isFile
        val exists = lst != null || f.exists()
        val size = if (resolvedFile) f.length() else (lst?.st_size ?: 0L)
        val mtime = if (exists) f.lastModified().takeIf { it > 0L } ?: ((lst?.st_mtime ?: 0L) * 1000L) else 0L
        val target = if (isLink) runCatching { Os.readlink(path) }.getOrNull() else null
        val canon = runCatching { f.canonicalPath }.getOrNull()

        putBoolean("exists", exists)
        putBoolean("isDir", resolvedDir)
        putBoolean("isFile", resolvedFile)
        putBoolean("isSymlink", isLink)
        putLong("size", if (resolvedDir) 0L else size)
        putLong("modified", mtime)
        putLong("atime", (lst?.st_atime ?: 0L) * 1000L)
        putLong("ctime", (lst?.st_ctime ?: 0L) * 1000L)
        putInt("mode", lst?.st_mode ?: 0)
        putInt("uid", lst?.st_uid ?: -1)
        putInt("gid", lst?.st_gid ?: -1)
        putLong("ino", lst?.st_ino ?: 0L)
        putLong("nlink", lst?.st_nlink ?: 0L)
        putBoolean("canRead", exists && runCatching { Os.access(path, OsConstants.R_OK) }.getOrDefault(f.canRead()))
        putBoolean("canWrite", exists && runCatching { Os.access(path, OsConstants.W_OK) }.getOrDefault(f.canWrite()))
        putBoolean("canExecute", exists && runCatching { Os.access(path, OsConstants.X_OK) }.getOrDefault(f.canExecute()))
        putString("linkTarget", target)
        putString("realPath", canon)
    }

    override fun stats(path: String): Bundle = Bundle().apply {
        var bytes = 0L
        var files = 0
        var folders = 0
        val stack = ArrayList<File>()
        stack.add(File(path))
        while (stack.isNotEmpty()) {
            val d = stack.removeAt(stack.size - 1)
            val kids = runCatching { d.listFiles() }.getOrNull() ?: continue
            for (k in kids) {
                val link = isSymlinkInternal(k.path)
                if (k.isDirectory && !link) {
                    folders++
                    stack.add(k)
                } else {
                    files++
                    bytes += if (!link) k.length() else 0L
                }
            }
        }
        putLong("bytes", bytes)
        putInt("files", files)
        putInt("folders", folders)
    }

    override fun listDirPipe(path: String, showHidden: Boolean): ParcelFileDescriptor? {
        val dir = File(path)
        val kids = runCatching { dir.listFiles() }.getOrNull() ?: return null
        val pipe = ParcelFileDescriptor.createReliablePipe()
        val readFd = pipe[0]
        val writeFd = pipe[1]
        pipePool.execute {
            try {
                DataOutputStream(BufferedOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(writeFd), 64 * 1024)).use { out ->
                    for (f in kids) {
                        val name = f.name
                        if (!showHidden && name.startsWith(".")) continue
                        val link = isSymlinkInternal(f.path)
                        val isDir = f.isDirectory
                        val size = if (isDir || link) 0L else f.length()
                        val mod = f.lastModified()
                        out.writeBoolean(true)
                        out.writeUTF(f.path)
                        out.writeUTF(name)
                        out.writeBoolean(isDir)
                        out.writeBoolean(link)
                        out.writeLong(size)
                        out.writeLong(mod)
                    }
                    out.writeBoolean(false)
                    out.flush()
                }
            } catch (_: Throwable) {
                runCatching { writeFd.close() }
            }
        }
        return readFd
    }

    override fun searchPipe(rootPath: String, query: String, inFiles: Boolean, showHidden: Boolean): ParcelFileDescriptor? {
        if (query.isEmpty()) return null
        val pipe = ParcelFileDescriptor.createReliablePipe()
        val readFd = pipe[0]
        val writeFd = pipe[1]
        pipePool.execute {
            try {
                DataOutputStream(BufferedOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(writeFd), 64 * 1024)).use { out ->
                    val root = File(rootPath).toPath()
                    if (!inFiles) {
                        var count = 0
                        Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption::class.java), 64, object : SimpleFileVisitor<Path>() {
                            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                                if (count >= 3000) return FileVisitResult.TERMINATE
                                if (dir != root) {
                                    val name = dir.fileName?.toString() ?: ""
                                    if (!showHidden && name.startsWith(".")) return FileVisitResult.SKIP_SUBTREE
                                    if (name.contains(query, ignoreCase = true)) {
                                        writeSearchHit(out, dir.toFile(), name, true, attrs.isSymbolicLink, 0L, attrs.lastModifiedTime().toMillis())
                                        count++
                                    }
                                }
                                return FileVisitResult.CONTINUE
                            }

                            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                                if (count >= 3000) return FileVisitResult.TERMINATE
                                val name = file.fileName?.toString() ?: return FileVisitResult.CONTINUE
                                if (!showHidden && name.startsWith(".")) return FileVisitResult.CONTINUE
                                if (name.contains(query, ignoreCase = true)) {
                                    val f = file.toFile()
                                    val isDir = attrs.isDirectory || (attrs.isSymbolicLink && f.isDirectory)
                                    writeSearchHit(out, f, name, isDir, attrs.isSymbolicLink, if (isDir) 0L else attrs.size(), attrs.lastModifiedTime().toMillis())
                                    count++
                                }
                                return FileVisitResult.CONTINUE
                            }

                            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
                        })
                    } else {
                        val needle = query.toByteArray(Charsets.UTF_8).also { for (i in it.indices) it[i] = lowerByte(it[i]) }
                        val pool = Executors.newFixedThreadPool(3)
                        val permits = Semaphore(24)
                        val buffers = ThreadLocal.withInitial { ByteArray(256 * 1024 + needle.size) }
                        var count = 0
                        val lock = Any()
                        Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption::class.java), 64, object : SimpleFileVisitor<Path>() {
                            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                                synchronized(lock) { if (count >= 3000) return FileVisitResult.TERMINATE }
                                if (dir != root && !showHidden && (dir.fileName?.toString() ?: "").startsWith(".")) return FileVisitResult.SKIP_SUBTREE
                                return FileVisitResult.CONTINUE
                            }

                            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                                synchronized(lock) { if (count >= 3000) return FileVisitResult.TERMINATE }
                                if (!attrs.isRegularFile || attrs.size() == 0L || attrs.size() > 8L * 1024 * 1024) return FileVisitResult.CONTINUE
                                val name = file.fileName?.toString() ?: return FileVisitResult.CONTINUE
                                if (!showHidden && name.startsWith(".")) return FileVisitResult.CONTINUE
                                if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in BINARY_EXT) return FileVisitResult.CONTINUE
                                permits.acquire()
                                pool.execute {
                                    try {
                                        val f = file.toFile()
                                        val line = runCatching { firstLineWith(f, needle, buffers.get()!!) }.getOrDefault(-1)
                                        if (line > 0) {
                                            synchronized(lock) {
                                                if (count < 3000) {
                                                    writeSearchHit(out, f, "${f.name}  ·  line $line", false, false, attrs.size(), attrs.lastModifiedTime().toMillis())
                                                    count++
                                                }
                                            }
                                        }
                                    } finally {
                                        permits.release()
                                    }
                                }
                                return FileVisitResult.CONTINUE
                            }

                            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
                        })
                        runCatching { permits.acquire(24) }
                        pool.shutdown()
                    }
                    out.writeBoolean(false)
                    out.flush()
                }
            } catch (_: Throwable) {
                runCatching { writeFd.close() }
            }
        }
        return readFd
    }

    override fun openRead(path: String): ParcelFileDescriptor? {
        val f = File(path)
        runCatching {
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        return runCatching {
            val pipe = ParcelFileDescriptor.createReliablePipe()
            pipePool.execute {
                try {
                    FileInputStream(f).use { input ->
                        ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { output ->
                            input.copyTo(output, 128 * 1024)
                        }
                    }
                } catch (_: Throwable) {
                    runCatching { pipe[1].close() }
                }
            }
            pipe[0]
        }.getOrNull()
    }

    override fun openWrite(path: String, append: Boolean): ParcelFileDescriptor? {
        val f = File(path)
        f.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val flags = ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or
            if (append) ParcelFileDescriptor.MODE_APPEND else ParcelFileDescriptor.MODE_TRUNCATE
        runCatching {
            return ParcelFileDescriptor.open(f, flags)
        }
        return runCatching {
            val pipe = ParcelFileDescriptor.createReliablePipe()
            pipePool.execute {
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(pipe[0]).use { input ->
                        FileOutputStream(f, append).use { output ->
                            input.copyTo(output, 128 * 1024)
                        }
                    }
                } catch (_: Throwable) {
                    runCatching { pipe[0].close() }
                }
            }
            pipe[1]
        }.getOrNull()
    }

    override fun createFile(path: String): Boolean = runCatching {
        val f = File(path)
        f.parentFile?.let { if (!it.exists()) it.mkdirs() }
        f.createNewFile()
    }.getOrDefault(false)

    override fun mkdir(path: String): Boolean = runCatching { File(path).mkdir() }.getOrDefault(false)
    override fun mkdirs(path: String): Boolean = runCatching { File(path).mkdirs() }.getOrDefault(false)
    override fun delete(path: String): Boolean = runCatching { File(path).delete() }.getOrDefault(false)

    override fun deleteTree(path: String): Boolean = deleteRec(File(path))

    private fun deleteRec(f: File): Boolean {
        var ok = true
        if (f.isDirectory && !isSymlinkInternal(f.path)) {
            val kids = f.listFiles()
            if (kids == null) ok = false else for (k in kids) if (!deleteRec(k)) ok = false
        }
        return f.delete() && ok
    }

    override fun rename(src: String, dst: String): Boolean = runCatching { File(src).renameTo(File(dst)) }.getOrDefault(false)
    override fun setLastModified(path: String, timeMs: Long): Boolean = runCatching { File(path).setLastModified(timeMs) }.getOrDefault(false)

    override fun chmod(path: String, mode: Int): Boolean = runCatching {
        Os.chmod(path, mode and 0x0FFF)
        true
    }.getOrDefault(false)

    override fun chown(path: String, uid: Int, gid: Int): Boolean = runCatching {
        Os.lchown(path, uid, gid)
        true
    }.getOrDefault(false)

    override fun createSymlink(linkPath: String, targetPath: String): Boolean = runCatching {
        Os.symlink(targetPath, linkPath)
        true
    }.getOrDefault(false)

    override fun copyFile(src: String, dst: String): Boolean = runCatching {
        val s = File(src)
        val d = File(dst)
        d.parentFile?.let { if (!it.exists()) it.mkdirs() }
        FileInputStream(s).channel.use { inCh ->
            FileOutputStream(d).channel.use { outCh ->
                val size = inCh.size()
                var pos = 0L
                while (pos < size) {
                    val n = inCh.transferTo(pos, minOf(8L * 1024 * 1024, size - pos), outCh)
                    if (n <= 0) break
                    pos += n
                }
                if (pos < size) {
                    inCh.position(pos)
                    val buf = ByteBuffer.allocateDirect(512 * 1024)
                    while (inCh.read(buf) >= 0) {
                        buf.flip()
                        while (buf.hasRemaining()) outCh.write(buf)
                        buf.clear()
                    }
                }
            }
        }
        d.setLastModified(s.lastModified())
        true
    }.getOrDefault(false)

    private fun isSymlinkInternal(path: String): Boolean = runCatching {
        OsConstants.S_ISLNK(Os.lstat(path).st_mode)
    }.getOrDefault(false)

    private fun writeSearchHit(
        out: DataOutputStream,
        file: File,
        displayName: String,
        isDir: Boolean,
        isSymlink: Boolean,
        size: Long,
        modified: Long,
    ) {
        out.writeBoolean(true)
        out.writeUTF(file.path)
        out.writeUTF(displayName)
        out.writeBoolean(isDir)
        out.writeBoolean(isSymlink)
        out.writeLong(size)
        out.writeLong(modified)
    }

    private fun lowerByte(b: Byte): Byte = if (b in 65..90) (b + 32).toByte() else b

    private fun firstLineWith(file: File, needle: ByteArray, buf: ByteArray): Int {
        val chunk = 256 * 1024
        FileInputStream(file).use { ins ->
            var carry = 0
            var lines = 0
            var first = true
            val n0 = needle[0]
            while (true) {
                val n = ins.read(buf, carry, chunk)
                if (n < 0) return -1
                val len = carry + n
                if (first) {
                    first = false
                    for (i in 0 until minOf(len, 4096)) if (buf[i].toInt() == 0) return -1
                }
                var i = 0
                val last = len - needle.size
                while (i <= last) {
                    if (lowerByte(buf[i]) == n0) {
                        var j = 1
                        while (j < needle.size && lowerByte(buf[i + j]) == needle[j]) j++
                        if (j == needle.size) {
                            var l = lines + 1
                            for (k in 0 until i) if (buf[k].toInt() == 10) l++
                            return l
                        }
                    }
                    i++
                }
                val keep = minOf(needle.size - 1, len)
                val drop = len - keep
                for (k in 0 until drop) if (buf[k].toInt() == 10) lines++
                System.arraycopy(buf, drop, buf, 0, keep)
                carry = keep
            }
        }
    }

    companion object {
        private val BINARY_EXT = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "ico", "heic", "heif", "avif", "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus",
            "mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "zip", "tar", "gz", "xz", "bz2", "7z", "rar", "apk", "apks", "xapk",
            "jar", "dex", "so", "bin", "iso", "img", "pdf", "ttf", "otf", "woff", "woff2", "class", "o", "a", "db", "sqlite", "odex", "vdex",
            "art", "oat", "ogv", "mpg", "mpeg", "wmv", "flv", "wma", "mka", "doc", "xls", "ppt", "docx", "xlsx", "pptx",
        )
    }
}

/**
 * Coordinates Root (libsu RootService with FLAG_MOUNT_MASTER) and Shizuku UserService connections,
 * honoring user strategy (Automatic / Always / Off) and backend priority (Root first by default).
 */
object RootManager {
    private const val TIMEOUT_MS = 12_000L
    private const val PREF_ENABLED = "rootShizukuEnabled"
    private const val PREF_STRATEGY = "rootStrategy"
    private const val PREF_BACKEND = "privilegeBackend"

    @Volatile private var appCtx: Context? = null
    @Volatile private var packageNameCache: String = ""
    @Volatile private var suCheckedAt = 0L
    @Volatile private var cachedSuAvailable = false

    private val connectLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var remoteBinder: IRootFs? = null
    @Volatile private var remoteBackend = ActiveBackend.NONE
    @Volatile private var activeConnection: ServiceConnection? = null
    @Volatile private var activeShizukuArgs: Shizuku.UserServiceArgs? = null

    var enabledState by mutableStateOf(false)
        private set
    var strategyState by mutableStateOf(RootStrategy.AUTOMATIC)
        private set
    var backendPrefState by mutableStateOf(PrivilegeBackend.AUTO_ROOT_FIRST)
        private set
    var activeBackendState by mutableStateOf(ActiveBackend.NONE)
        private set
    var activeUidState by mutableIntStateOf(-1)
        private set
    var shizukuRunningState by mutableStateOf(false)
        private set
    var shizukuGrantedState by mutableStateOf(false)
        private set
    var suAvailableState by mutableStateOf(false)
        private set

    init {
        runCatching {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setInitializers(LibSuShellInitializer::class.java)
                    .setFlags(Shell.FLAG_MOUNT_MASTER or Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(TimeUnit.MILLISECONDS.toSeconds(TIMEOUT_MS))
            )
        }
    }

    private val binderListener = Shizuku.OnBinderReceivedListener { updateShizukuStates() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        if (remoteBackend == ActiveBackend.SHIZUKU) invalidateBinder()
        updateShizukuStates()
    }
    @Volatile private var listenersRegistered = false

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        packageNameCache = app.packageName
        val prefs = app.getSharedPreferences("lsd", Context.MODE_PRIVATE)
        enabledState = prefs.getBoolean(PREF_ENABLED, false)
        strategyState = RootStrategy.fromKey(prefs.getString(PREF_STRATEGY, RootStrategy.AUTOMATIC.key))
        backendPrefState = PrivilegeBackend.fromKey(prefs.getString(PREF_BACKEND, PrivilegeBackend.AUTO_ROOT_FIRST.key))
        if (!listenersRegistered) {
            listenersRegistered = true
            runCatching {
                Shizuku.addBinderReceivedListenerSticky(binderListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
            }
        }
        updateShizukuStates()
    }

    fun setEnabled(ctx: Context, enabled: Boolean) {
        enabledState = enabled
        ctx.getSharedPreferences("lsd", Context.MODE_PRIVATE).edit().putBoolean(PREF_ENABLED, enabled).apply()
        if (!enabled) disconnect()
    }

    fun setStrategy(ctx: Context, next: RootStrategy) {
        strategyState = next
        ctx.getSharedPreferences("lsd", Context.MODE_PRIVATE).edit().putString(PREF_STRATEGY, next.key).apply()
        if (next == RootStrategy.NEVER) disconnect()
    }

    fun setBackendPref(ctx: Context, next: PrivilegeBackend) {
        backendPrefState = next
        ctx.getSharedPreferences("lsd", Context.MODE_PRIVATE).edit().putString(PREF_BACKEND, next.key).apply()
        disconnect()
    }

    fun isShizukuRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isShizukuGranted(): Boolean =
        isShizukuRunning() && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun isSuBinaryPresent(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - suCheckedAt < 10_000L && suCheckedAt > 0L) return cachedSuAvailable
        val found = try {
            val p = Runtime.getRuntime().exec("su --version")
            runCatching { p.destroy() }
            true
        } catch (_: IOException) {
            false
        }
        cachedSuAvailable = found
        suCheckedAt = now
        suAvailableState = found
        return found
    }

    fun refreshStatusAsync() {
        updateShizukuStates()
        Bg.io.execute {
            val su = isSuBinaryPresent()
            val shRunning = isShizukuRunning()
            val shGranted = isShizukuGranted()
            mainHandler.post {
                suAvailableState = su
                shizukuRunningState = shRunning
                shizukuGrantedState = shGranted
            }
        }
    }

    private fun updateShizukuStates() {
        val running = isShizukuRunning()
        val granted = isShizukuGranted()
        shizukuRunningState = running
        shizukuGrantedState = granted
    }

    fun requestShizukuPermission(onResult: (Boolean) -> Unit = {}) {
        if (!isShizukuRunning()) {
            onResult(false)
            return
        }
        if (isShizukuGranted()) {
            shizukuGrantedState = true
            onResult(true)
            return
        }
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                Shizuku.removeRequestPermissionResultListener(this)
                val ok = grantResult == PackageManager.PERMISSION_GRANTED
                mainHandler.post {
                    shizukuGrantedState = ok
                    onResult(ok)
                }
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        runCatching { Shizuku.requestPermission(listener.hashCode() and 0x7FFF) }.onFailure {
            Shizuku.removeRequestPermissionResultListener(listener)
            onResult(false)
        }
    }

    fun isConnected(): Boolean = synchronized(connectLock) { remoteBinder?.asBinder()?.isBinderAlive == true }

    fun disconnect() {
        synchronized(connectLock) {
            val conn = activeConnection
            val args = activeShizukuArgs
            val prev = remoteBackend
            invalidateBinderLocked()
            if (conn != null) {
                if (prev == ActiveBackend.ROOT) {
                    mainHandler.post { runCatching { RootService.unbind(conn) } }
                } else if (prev == ActiveBackend.SHIZUKU && args != null) {
                    runCatching { Shizuku.unbindUserService(args, conn, true) }
                }
            }
        }
    }

    /**
     * Checks whether [path] requires elevated access under current [strategyState].
     * Mirrors MaterialFiles LinuxPath.isRootRequired for Android 11+ scoped storage and OS paths.
     */
    fun shouldUsePrivileged(path: String): Boolean {
        if (!enabledState) return false
        val strategy = strategyState
        if (strategy == RootStrategy.NEVER) return false
        if (strategy == RootStrategy.ALWAYS) return true
        val norm = normalizePath(path)
        val pkg = packageNameCache
        if (pkg.isNotEmpty() && (norm.startsWith("/data/data/$pkg") || norm.startsWith("/data/user/0/$pkg"))) {
            return false
        }
        val extRoot = Environment.getExternalStorageDirectory().path.trimEnd('/')
        val primaryPrefixes = listOf(extRoot, "/sdcard", "/mnt/sdcard").distinct()
        for (vol in primaryPrefixes) {
            if (norm == vol || norm.startsWith("$vol/")) {
                return isRestrictedInsideVolume(norm, vol, pkg)
            }
        }
        if (norm.startsWith("/storage/")) {
            val rest = norm.removePrefix("/storage/")
            val volName = rest.substringBefore('/')
            if (volName.isEmpty() || volName == "emulated" || volName == "self") return true
            val volRoot = "/storage/$volName"
            return isRestrictedInsideVolume(norm, volRoot, pkg)
        }
        return true
    }

    private fun isRestrictedInsideVolume(norm: String, volRoot: String, pkg: String): Boolean {
        val dataDir = "$volRoot/Android/data"
        if (norm == dataDir || norm.startsWith("$dataDir/")) {
            if (pkg.isNotEmpty() && (norm == "$dataDir/$pkg" || norm.startsWith("$dataDir/$pkg/"))) return false
            return true
        }
        val obbDir = "$volRoot/Android/obb"
        if (norm == obbDir || norm.startsWith("$obbDir/")) {
            if (pkg.isNotEmpty() && (norm == "$obbDir/$pkg" || norm.startsWith("$obbDir/$pkg/"))) return false
            return true
        }
        return false
    }

    private fun normalizePath(path: String): String {
        val p = path.trimEnd('/')
        return if (p.isEmpty()) "/" else p
    }

    @Throws(IOException::class)
    fun getService(): IRootFs {
        if (Looper.getMainLooper().isCurrentThread) {
            throw IOException("Privileged file call attempted on main thread")
        }
        synchronized(connectLock) {
            val cur = remoteBinder
            if (cur != null && cur.asBinder().isBinderAlive) return cur
            invalidateBinderLocked()

            val order = when (backendPrefState) {
                PrivilegeBackend.AUTO_ROOT_FIRST -> listOf(ActiveBackend.ROOT, ActiveBackend.SHIZUKU)
                PrivilegeBackend.ROOT_ONLY -> listOf(ActiveBackend.ROOT)
                PrivilegeBackend.SHIZUKU_ONLY -> listOf(ActiveBackend.SHIZUKU)
            }
            var lastErr: Throwable? = null
            for (candidate in order) {
                try {
                    val binder = when (candidate) {
                        ActiveBackend.ROOT -> bindLibSu()
                        ActiveBackend.SHIZUKU -> bindShizuku()
                        ActiveBackend.NONE -> null
                    }
                    if (binder != null && binder.asBinder().isBinderAlive) {
                        val uid = runCatching { binder.uid }.getOrDefault(-1)
                        runCatching {
                            binder.asBinder().linkToDeath({ invalidateBinder() }, 0)
                        }
                        remoteBinder = binder
                        remoteBackend = candidate
                        mainHandler.post {
                            activeBackendState = candidate
                            activeUidState = uid
                        }
                        return binder
                    }
                } catch (t: Throwable) {
                    lastErr = t
                }
            }
            throw IOException(lastErr?.message ?: "Neither Root nor Shizuku is available")
        }
    }

    fun testOrConnect(): Pair<ActiveBackend, Int> {
        return try {
            val svc = getService()
            remoteBackend to runCatching { svc.uid }.getOrDefault(-1)
        } catch (_: Throwable) {
            ActiveBackend.NONE to -1
        }
    }

    private fun invalidateBinder() {
        synchronized(connectLock) {
            invalidateBinderLocked()
        }
    }

    private fun invalidateBinderLocked() {
        remoteBinder = null
        remoteBackend = ActiveBackend.NONE
        activeConnection = null
        activeShizukuArgs = null
        mainHandler.post {
            activeBackendState = ActiveBackend.NONE
            activeUidState = -1
        }
    }

    private fun bindLibSu(): IRootFs {
        val ctx = appCtx ?: throw IOException("lsd not initialized")
        if (!isSuBinaryPresent()) throw IOException("Root binary not found")
        try {
            val shell = Shell.getShell()
            if (!shell.isRoot) throw IOException("Root access denied")
        } catch (e: NoShellException) {
            throw IOException("Root shell unavailable", e)
        }
        val latch = CountDownLatch(1)
        val ref = AtomicReference<IRootFs?>()
        val err = AtomicReference<Throwable?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                ref.set(IRootFs.Stub.asInterface(service))
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName) { invalidateBinder() }
            override fun onBindingDied(name: ComponentName) {
                err.compareAndSet(null, IOException("libsu binding died"))
                latch.countDown()
            }
            override fun onNullBinding(name: ComponentName) {
                err.compareAndSet(null, IOException("libsu null binding"))
                latch.countDown()
            }
        }
        mainHandler.post {
            runCatching { RootService.bind(Intent(ctx, LibSuFsService::class.java), conn) }
                .onFailure { t -> err.compareAndSet(null, t); latch.countDown() }
        }
        if (!latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            mainHandler.post { runCatching { RootService.unbind(conn) } }
            throw IOException("Root service timed out")
        }
        err.get()?.let { throw IOException(it.message, it) }
        activeConnection = conn
        activeShizukuArgs = null
        return ref.get() ?: throw IOException("Root service failed to bind")
    }

    private fun bindShizuku(): IRootFs {
        val ctx = appCtx ?: throw IOException("lsd not initialized")
        if (!isShizukuRunning()) throw IOException("Shizuku isn't running")
        if (!isShizukuGranted()) {
            val permLatch = CountDownLatch(1)
            val grantedRef = AtomicReference(false)
            val permListener = object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                    Shizuku.removeRequestPermissionResultListener(this)
                    grantedRef.set(grantResult == PackageManager.PERMISSION_GRANTED)
                    permLatch.countDown()
                }
            }
            Shizuku.addRequestPermissionResultListener(permListener)
            runCatching { Shizuku.requestPermission(permListener.hashCode() and 0x7FFF) }.onFailure {
                Shizuku.removeRequestPermissionResultListener(permListener)
                throw IOException("Shizuku permission request failed", it)
            }
            if (!permLatch.await(20_000L, TimeUnit.MILLISECONDS) || !grantedRef.get()) {
                Shizuku.removeRequestPermissionResultListener(permListener)
                throw IOException("Shizuku permission wasn't granted")
            }
            mainHandler.post { shizukuGrantedState = true }
        }

        val args = Shizuku.UserServiceArgs(ComponentName(ctx, ShizukuFsService::class.java))
            .debuggable(BuildConfig.DEBUG)
            .daemon(false)
            .processNameSuffix("shizuku")
            .version(BuildConfig.VERSION_CODE)

        val latch = CountDownLatch(1)
        val ref = AtomicReference<IRootFs?>()
        val err = AtomicReference<Throwable?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                ref.set(IRootFs.Stub.asInterface(service))
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName) { invalidateBinder() }
            override fun onBindingDied(name: ComponentName) {
                err.compareAndSet(null, IOException("Shizuku binding died"))
                latch.countDown()
            }
            override fun onNullBinding(name: ComponentName) {
                err.compareAndSet(null, IOException("Shizuku null binding"))
                latch.countDown()
            }
        }
        Shizuku.bindUserService(args, conn)
        if (!latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            runCatching { Shizuku.unbindUserService(args, conn, true) }
            throw IOException("Shizuku service timed out")
        }
        err.get()?.let { throw IOException(it.message, it) }
        activeConnection = conn
        activeShizukuArgs = args
        return ref.get() ?: throw IOException("Shizuku service failed to bind")
    }
}
