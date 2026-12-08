package com.nejuni.lsd

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Access to folders that plain java.io.File cannot reach.
 *
 * Termux keeps its files in /data/data/com.termux/files, which belongs to Termux's own Linux user, so no other
 * app can open them with normal file calls. Termux does publish them through Android's document picker
 * (authority com.termux.documents), and the document id of every entry there is simply its real path.
 * The user connects that folder once (see MainActivity.requestTermuxAccess); lsd keeps the permission, and
 * every path below the connected folder is then served by [SafFile], a java.io.File that talks to the
 * document provider. Because it IS a File, both panes, selection, copy / cut, delete, rename and the
 * editor work on it without knowing the difference.
 */
object Vfs {
    const val TERMUX_PACKAGE = "com.termux"
    const val TERMUX_AUTHORITY = "com.termux.documents"
    const val TERMUX_FILES = "/data/data/com.termux/files"
    const val TERMUX_HOME = "/data/data/com.termux/files/home"

    private const val PREFS = "lsd"
    private const val KEY_TREE = "termuxTree"

    @Volatile private var appCtx: Context? = null
    @Volatile private var tree: Uri? = null

    /** Real path of the connected Termux folder (also its document id), or null when not connected. */
    @Volatile var rootId: String? = null
        private set

    /** Safe to call any number of times, from any entry point (activity, service). */
    fun init(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        RootManager.init(app)
        if (tree != null) return
        val saved = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TREE, null) ?: return
        val uri = Uri.parse(saved)
        if (uri.authority != TERMUX_AUTHORITY) return
        val held = try {
            app.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }
        } catch (_: Throwable) {
            false
        }
        if (!held) return
        val id = try {
            DocumentsContract.getTreeDocumentId(uri)
        } catch (_: Throwable) {
            return
        }
        if (!id.startsWith("/")) return
        tree = uri
        rootId = id.trimEnd('/')
    }

    fun isGranted(): Boolean = tree != null && rootId != null

    /** Remember the folder the user picked for Termux. */
    fun grant(ctx: Context, uri: Uri): Boolean {
        val app = ctx.applicationContext
        appCtx = app
        if (uri.authority != TERMUX_AUTHORITY) return false
        val id = try {
            DocumentsContract.getTreeDocumentId(uri)
        } catch (_: Throwable) {
            return false
        }
        if (!id.startsWith("/") || id.trimEnd('/').isEmpty()) return false
        tree = uri
        rootId = id.trimEnd('/')
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TREE, uri.toString()).apply()
        return true
    }

    /** True when [path] lies inside the connected Termux folder. */
    fun isSaf(path: String): Boolean {
        val root = rootId ?: return false
        return path == root || path.startsWith("$root/")
    }

    /** Turn a stored path string back into the right kind of File. */
    fun file(path: String): File {
        val norm = if (path == "/") "/" else path.trimEnd('/').ifEmpty { "/" }
        if (isSaf(norm) && !(RootManager.strategyState == RootStrategy.ALWAYS && RootManager.isConnected())) {
            return SafFile(norm)
        }
        return if (RootManager.shouldUsePrivileged(norm)) PrivilegedFile(norm) else File(norm)
    }

    /** Like File(parent, name) but preserves Termux SAF and Root/Shizuku privileged routing. */
    fun child(parent: File, name: String): File {
        val base = parent.path.trimEnd('/')
        val full = if (base.isEmpty()) "/$name" else "$base/$name"
        return when {
            parent is SafFile -> SafFile(full)
            parent is PrivilegedFile -> PrivilegedFile(full)
            else -> file(full)
        }
    }

    fun openIn(f: File): InputStream {
        if (f is SafFile) {
            return resolver().openInputStream(docUri(f.path)) ?: throw IOException("Can't open " + f.name)
        }
        if (f is PrivilegedFile) {
            return try {
                val pfd = RootManager.getService().openRead(f.path)
                    ?: throw IOException("Can't open " + f.name)
                ParcelFileDescriptor.AutoCloseInputStream(pfd)
            } catch (t: Throwable) {
                if (RootManager.strategyState == RootStrategy.AUTOMATIC && f.canReadFallback()) {
                    FileInputStream(File(f.path))
                } else {
                    throw (t as? IOException) ?: IOException("Can't open ${f.name}: ${t.message}", t)
                }
            }
        }
        return FileInputStream(f)
    }

    /** Opens [f] for writing (truncating). Missing Termux or privileged files are created automatically. */
    fun openOut(f: File): OutputStream {
        if (f is SafFile) {
            if (!f.exists() && !f.createNewFile()) throw IOException("Can't create " + f.name)
            return resolver().openOutputStream(docUri(f.path), "wt") ?: throw IOException("Can't write " + f.name)
        }
        if (f is PrivilegedFile) {
            val pfd = RootManager.getService().openWrite(f.path, false)
                ?: throw IOException("Can't write " + f.name)
            return ParcelFileDescriptor.AutoCloseOutputStream(pfd)
        }
        return FileOutputStream(f)
    }

    fun lstat(f: File): PosixStat? {
        if (f is SafFile) return null
        if (f is PrivilegedFile) {
            val remote = f.fetchStat()
            if (remote != null) return remote
        }
        val path = f.path
        val st = runCatching { Os.lstat(path) }.getOrNull() ?: return null
        val link = OsConstants.S_ISLNK(st.st_mode)
        val raw = File(path)
        return PosixStat(
            exists = true,
            isDir = raw.isDirectory,
            isFile = raw.isFile,
            isSymlink = link,
            size = if (raw.isFile) raw.length() else st.st_size,
            modified = raw.lastModified(),
            atime = st.st_atime * 1000L,
            ctime = st.st_ctime * 1000L,
            mode = st.st_mode,
            uid = st.st_uid,
            gid = st.st_gid,
            ino = st.st_ino,
            nlink = st.st_nlink,
            canRead = raw.canRead(),
            canWrite = raw.canWrite(),
            canExecute = raw.canExecute(),
            linkTarget = if (link) runCatching { Os.readlink(path) }.getOrNull() else null,
            realPath = runCatching { raw.canonicalPath }.getOrNull(),
        )
    }

    fun isSymlink(f: File): Boolean = when (f) {
        is SafFile -> false
        is PrivilegedFile -> f.isSymlink()
        else -> runCatching { java.nio.file.Files.isSymbolicLink(f.toPath()) }.getOrDefault(false)
    }

    fun chmod(f: File, mode: Int): Boolean {
        if (f is SafFile) return false
        if (f is PrivilegedFile) {
            return runCatching {
                RootManager.getService().chmod(f.path, mode and 0x0FFF)
            }.getOrDefault(false)
        }
        return runCatching {
            Os.chmod(f.path, mode and 0x0FFF)
            true
        }.getOrDefault(false)
    }

    fun listPrivilegedDir(dir: PrivilegedFile, showHidden: Boolean): List<Entry>? {
        val pfd = try {
            RootManager.getService().listDirPipe(dir.path, showHidden)
        } catch (_: Throwable) {
            return null
        } ?: return null
        val entries = ArrayList<Entry>()
        try {
            DataInputStream(BufferedInputStream(ParcelFileDescriptor.AutoCloseInputStream(pfd), 64 * 1024)).use { ins ->
                while (true) {
                    val hasNext = try {
                        ins.readBoolean()
                    } catch (_: EOFException) {
                        false
                    }
                    if (!hasNext) break
                    val childPath = ins.readUTF()
                    val childName = ins.readUTF()
                    val isDir = ins.readBoolean()
                    val isLink = ins.readBoolean()
                    val size = ins.readLong()
                    val modified = ins.readLong()
                    val file = PrivilegedFile(
                        childPath,
                        PrivMeta(exists = true, isDir = isDir, isFile = !isDir, isSymlink = isLink, size = size, modified = modified)
                    )
                    entries.add(Entry(file, isDir, false, modified, size, childName))
                }
            }
        } catch (_: Throwable) {
            return if (entries.isEmpty()) null else entries
        }
        return entries
    }

    fun searchPrivileged(
        root: PrivilegedFile,
        query: String,
        inFiles: Boolean,
        showHidden: Boolean,
        cancelled: () -> Boolean,
    ): List<Entry> {
        val entries = ArrayList<Entry>()
        val pfd = try {
            RootManager.getService().searchPipe(root.path, query, inFiles, showHidden)
        } catch (_: Throwable) {
            return entries
        } ?: return entries
        try {
            DataInputStream(BufferedInputStream(ParcelFileDescriptor.AutoCloseInputStream(pfd), 64 * 1024)).use { ins ->
                while (!cancelled()) {
                    val hasNext = try {
                        ins.readBoolean()
                    } catch (_: EOFException) {
                        false
                    }
                    if (!hasNext) break
                    val childPath = ins.readUTF()
                    val displayName = ins.readUTF()
                    val isDir = ins.readBoolean()
                    val isLink = ins.readBoolean()
                    val size = ins.readLong()
                    val modified = ins.readLong()
                    val file = PrivilegedFile(
                        childPath,
                        PrivMeta(exists = true, isDir = isDir, isFile = !isDir, isSymlink = isLink, size = size, modified = modified)
                    )
                    entries.add(Entry(file, isDir, false, modified, size, displayName))
                }
            }
        } catch (_: Throwable) {
        }
        return entries
    }

    fun statsPrivileged(f: PrivilegedFile): FileOps.Stats? {
        return try {
            val b = RootManager.getService().stats(f.path)
            FileOps.Stats(b.getLong("bytes", 0L), b.getInt("files", 0), b.getInt("folders", 0))
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Returns [f] directly when readable unprivileged, or copies it into a private staging cache
     * when it lives on SAF or Root/Shizuku protected storage.
     */
    fun stageReadableFile(ctx: Context, f: File): File {
        if (f !is SafFile && f !is PrivilegedFile && f.canRead()) return f
        val stageDir = File(ctx.cacheDir, "priv_stage").apply { mkdirs() }
        pruneOldStagedFiles(stageDir)
        val digest = MessageDigest.getInstance("SHA-1").digest((f.path + "|" + f.lastModified()).toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }.take(12)
        val safeName = f.name.ifBlank { "file" }.replace('/', '_')
        val staged = File(stageDir, "${hex}_$safeName")
        if (staged.isFile && staged.length() == f.length() && f.length() > 0L) return staged
        openIn(f).use { input ->
            FileOutputStream(staged).use { output ->
                input.copyTo(output, 256 * 1024)
            }
        }
        return staged
    }

    private fun pruneOldStagedFiles(stageDir: File) {
        val files = stageDir.listFiles() ?: return
        if (files.size <= 16) return
        files.sortBy { it.lastModified() }
        for (i in 0 until files.size - 12) runCatching { files[i].delete() }
    }

    // ---------- document provider calls (used by SafFile) ----------

    private fun resolver() = (appCtx ?: throw IOException("lsd is not initialised")).contentResolver

    private fun docUri(id: String): Uri {
        val t = tree ?: throw IOException("Termux folder is not connected")
        return DocumentsContract.buildDocumentUriUsingTree(t, id)
    }

    fun queryMeta(id: String): SafMeta {
        try {
            val c = resolver().query(
                docUri(id),
                arrayOf(Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED),
                null, null, null,
            )
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        val mime = if (c.isNull(0)) "" else c.getString(0)
                        val size = if (c.isNull(1)) 0L else c.getLong(1)
                        val modified = if (c.isNull(2)) 0L else c.getLong(2)
                        return SafMeta(true, mime == Document.MIME_TYPE_DIR, size, modified)
                    }
                } finally {
                    c.close()
                }
            }
        } catch (_: Throwable) {
        }
        return SafMeta(false, false, 0L, 0L)
    }

    fun listChildren(id: String): Array<File>? {
        val result = ArrayList<File>()
        try {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree ?: return null, id)
            val cursor = resolver().query(
                uri,
                arrayOf(
                    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE,
                    Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
                ),
                null, null, null,
            ) ?: return null
            cursor.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0) ?: continue
                    val mime = if (c.isNull(1)) "" else c.getString(1)
                    val size = if (c.isNull(2)) 0L else c.getLong(2)
                    val modified = if (c.isNull(3)) 0L else c.getLong(3)
                    result.add(SafFile(docId, SafMeta(true, mime == Document.MIME_TYPE_DIR, size, modified)))
                }
            }
        } catch (_: Throwable) {
            return null
        }
        return result.toTypedArray()
    }

    fun create(parentId: String, name: String, dir: Boolean): Boolean = try {
        val mime = if (dir) Document.MIME_TYPE_DIR else mimeFor(name)
        DocumentsContract.createDocument(resolver(), docUri(parentId), mime, name) != null
    } catch (_: Throwable) {
        false
    }

    fun delete(id: String): Boolean = try {
        DocumentsContract.deleteDocument(resolver(), docUri(id))
    } catch (_: Throwable) {
        false
    }

    fun rename(id: String, newName: String): Boolean = try {
        DocumentsContract.renameDocument(resolver(), docUri(id), newName) != null
    } catch (_: Throwable) {
        false
    }

    private fun mimeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}

class SafMeta(val exists: Boolean, val isDir: Boolean, val size: Long, val modified: Long)

/**
 * A file or folder inside the connected Termux folder. Its path is the real Termux path
 * (e.g. /data/data/com.termux/files/home/script.sh); every call is answered by the document provider.
 * Metadata is looked up once per instance, so a listing needs a single query.
 */
class SafFile(path: String, known: SafMeta? = null) : File(path) {

    @Volatile private var cached: SafMeta? = known

    private fun meta(): SafMeta {
        val c = cached
        if (c != null) return c
        val m = Vfs.queryMeta(path)
        cached = m
        return m
    }

    override fun exists(): Boolean = meta().exists
    override fun isDirectory(): Boolean = meta().let { it.exists && it.isDir }
    override fun isFile(): Boolean = meta().let { it.exists && !it.isDir }
    override fun length(): Long = meta().size
    override fun lastModified(): Long = meta().modified
    override fun canRead(): Boolean = meta().exists
    override fun canWrite(): Boolean = meta().exists
    override fun canExecute(): Boolean = false
    override fun setLastModified(time: Long): Boolean = false

    override fun getAbsolutePath(): String = path
    override fun getAbsoluteFile(): File = this
    override fun getCanonicalPath(): String = path
    override fun getCanonicalFile(): File = this

    /** The folder above. The top of the connected Termux folder leads back to shared storage. */
    override fun getParentFile(): File? {
        val root = Vfs.rootId
        if (root != null && path == root) return Environment.getExternalStorageDirectory()
        val i = path.lastIndexOf('/')
        if (i <= 0) return null
        return SafFile(path.substring(0, i))
    }

    override fun getParent(): String? = getParentFile()?.path

    override fun listFiles(): Array<File>? = Vfs.listChildren(path)

    override fun list(): Array<String>? = listFiles()?.map { it.name }?.toTypedArray()

    override fun createNewFile(): Boolean {
        val parent = getParentFile()
        if (parent !is SafFile || exists()) return false
        val ok = Vfs.create(parent.path, name, false)
        cached = null
        return ok
    }

    override fun mkdir(): Boolean {
        val parent = getParentFile()
        if (parent !is SafFile) return false
        val ok = Vfs.create(parent.path, name, true)
        cached = null
        return ok
    }

    override fun mkdirs(): Boolean {
        if (isDirectory()) return false
        val parent = getParentFile()
        if (parent is SafFile && !parent.isDirectory() && !parent.mkdirs()) return false
        return mkdir()
    }

    override fun delete(): Boolean {
        val ok = Vfs.delete(path)
        cached = null
        return ok
    }

    /**
     * Rename inside the same Termux folder. Moving between folders returns false, so callers fall back to
     * copy + delete (which is what FileOps.transfer does).
     */
    override fun renameTo(dest: File): Boolean {
        if (dest !is SafFile) return false
        val mine = getParentFile()?.path
        val theirs = dest.getParentFile()?.path
        if (mine == null || mine != theirs) return false
        if (Vfs.rename(path, dest.name)) {
            cached = null
            return true
        }
        // some providers have no rename: copy under the new name, then remove the original
        val p = FileOps.Progress()
        FileOps.copyTree(this, dest, p) { }
        cached = null
        if (p.errors == 0) return FileOps.deleteTree(this)
        FileOps.deleteTree(dest)
        return false
    }
}

class PrivMeta(
    val exists: Boolean,
    val isDir: Boolean,
    val isFile: Boolean,
    val isSymlink: Boolean,
    val size: Long,
    val modified: Long,
    val canRead: Boolean = exists,
    val canWrite: Boolean = false,
    val canExec: Boolean = false,
    val canonical: String? = null,
)

/**
 * File proxy backed by Root (libsu mount-master) or Shizuku UserService via [RootManager].
 * Pre-populated [known] metadata avoids extra binder calls during UI rendering and scrolling.
 */
class PrivilegedFile(path: String, known: PrivMeta? = null) : File(path) {
    @Volatile private var cached: PrivMeta? = known

    private fun fallbackMeta(): PrivMeta {
        val raw = File(path)
        val link = runCatching { java.nio.file.Files.isSymbolicLink(raw.toPath()) }.getOrDefault(false)
        val dir = raw.isDirectory
        val file = raw.isFile
        val exists = link || raw.exists()
        return PrivMeta(
            exists = exists,
            isDir = dir,
            isFile = file,
            isSymlink = link,
            size = if (file) raw.length() else 0L,
            modified = if (exists) raw.lastModified() else 0L,
            canRead = raw.canRead(),
            canWrite = raw.canWrite(),
            canExec = raw.canExecute(),
            canonical = runCatching { raw.canonicalPath }.getOrNull(),
        )
    }

    fun fetchStat(): PosixStat? {
        val b = runCatching { RootManager.getService().stat(path) }.getOrNull() ?: return null
        val exists = b.getBoolean("exists", false)
        val isDir = b.getBoolean("isDir", false)
        val isFile = b.getBoolean("isFile", false)
        val isSymlink = b.getBoolean("isSymlink", false)
        val size = b.getLong("size", 0L)
        val modified = b.getLong("modified", 0L)
        val canRead = b.getBoolean("canRead", false)
        val canWrite = b.getBoolean("canWrite", false)
        val canExec = b.getBoolean("canExecute", false)
        val realPath = b.getString("realPath")
        cached = PrivMeta(exists, isDir, isFile, isSymlink, size, modified, canRead, canWrite, canExec, realPath)
        return PosixStat(
            exists = exists,
            isDir = isDir,
            isFile = isFile,
            isSymlink = isSymlink,
            size = size,
            modified = modified,
            atime = b.getLong("atime", 0L),
            ctime = b.getLong("ctime", 0L),
            mode = b.getInt("mode", 0),
            uid = b.getInt("uid", -1),
            gid = b.getInt("gid", -1),
            ino = b.getLong("ino", 0L),
            nlink = b.getLong("nlink", 0L),
            canRead = canRead,
            canWrite = canWrite,
            canExecute = canExec,
            linkTarget = b.getString("linkTarget"),
            realPath = realPath,
        )
    }

    private fun meta(): PrivMeta {
        cached?.let { return it }
        if (android.os.Looper.getMainLooper().isCurrentThread) return fallbackMeta()
        val remote = runCatching {
            val b = RootManager.getService().stat(path)
            PrivMeta(
                exists = b.getBoolean("exists", false),
                isDir = b.getBoolean("isDir", false),
                isFile = b.getBoolean("isFile", false),
                isSymlink = b.getBoolean("isSymlink", false),
                size = b.getLong("size", 0L),
                modified = b.getLong("modified", 0L),
                canRead = b.getBoolean("canRead", false),
                canWrite = b.getBoolean("canWrite", false),
                canExec = b.getBoolean("canExecute", false),
                canonical = b.getString("realPath"),
            )
        }.getOrNull()
        val m = remote ?: if (RootManager.strategyState == RootStrategy.AUTOMATIC) fallbackMeta() else PrivMeta(false, false, false, false, 0L, 0L)
        cached = m
        return m
    }

    fun isSymlink(): Boolean = meta().isSymlink
    fun canReadFallback(): Boolean = File(path).canRead()

    override fun exists(): Boolean = meta().exists
    override fun isDirectory(): Boolean = meta().let { it.exists && it.isDir }
    override fun isFile(): Boolean = meta().let { it.exists && it.isFile }
    override fun length(): Long = meta().size
    override fun lastModified(): Long = meta().modified
    override fun canRead(): Boolean = meta().canRead
    override fun canWrite(): Boolean = meta().canWrite
    override fun canExecute(): Boolean = meta().canExec

    override fun getAbsolutePath(): String = path
    override fun getAbsoluteFile(): File = this
    override fun getCanonicalPath(): String = meta().canonical ?: path
    override fun getCanonicalFile(): File = Vfs.file(canonicalPath)

    override fun getParentFile(): File? {
        val norm = path.trimEnd('/')
        if (norm.isEmpty()) return null
        val i = norm.lastIndexOf('/')
        val parentPath = if (i <= 0) "/" else norm.substring(0, i)
        return Vfs.file(parentPath)
    }

    override fun getParent(): String? = getParentFile()?.path

    override fun listFiles(): Array<File>? {
        val remote = Vfs.listPrivilegedDir(this, true)?.map { it.file }?.toTypedArray()
        if (remote != null) return remote
        return if (RootManager.strategyState == RootStrategy.AUTOMATIC) {
            File(path).listFiles()?.map { Vfs.file(it.path) }?.toTypedArray()
        } else null
    }

    override fun list(): Array<String>? = listFiles()?.map { it.name }?.toTypedArray()

    override fun createNewFile(): Boolean {
        val ok = runCatching { RootManager.getService().createFile(path) }.getOrDefault(false)
        cached = null
        return ok
    }

    override fun mkdir(): Boolean {
        val ok = runCatching { RootManager.getService().mkdir(path) }.getOrDefault(false)
        cached = null
        return ok
    }

    override fun mkdirs(): Boolean {
        val ok = runCatching { RootManager.getService().mkdirs(path) }.getOrDefault(false)
        cached = null
        return ok
    }

    override fun delete(): Boolean {
        val ok = runCatching { RootManager.getService().delete(path) }.getOrDefault(false)
        cached = null
        return ok
    }

    override fun setLastModified(time: Long): Boolean {
        val ok = runCatching { RootManager.getService().setLastModified(path, time) }.getOrDefault(false)
        cached = null
        return ok
    }

    override fun renameTo(dest: File): Boolean {
        if (dest is SafFile) return false
        val ok = runCatching { RootManager.getService().rename(path, dest.path) }.getOrDefault(false)
        if (ok) {
            cached = null
            if (dest is PrivilegedFile) dest.cached = null
            return true
        }
        return false
    }
}
