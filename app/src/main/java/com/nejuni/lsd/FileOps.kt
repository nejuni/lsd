package com.nejuni.lsd

import java.io.File
import java.nio.file.Files
import java.util.Locale

class Entry(
    val file: File,
    val isDir: Boolean,
    val isParent: Boolean,
    val modified: Long,
    val size: Long,
    val displayName: String = file.name,
    val archiveMember: String? = null,
)

class Listing(val items: List<Entry>, val folders: Int, val files: Int, val truncated: Boolean = false)

object FileOps {

    class Progress {
        @Volatile var total = 0L
        @Volatile var done = 0L
        @Volatile var current = ""
        @Volatile var errors = 0
        @Volatile var okItems = 0
    }

    const val SORT_NAME = 0
    const val SORT_SIZE = 1
    const val SORT_DATE = 2
    const val SORT_TYPE = 3

    /** Folders always come first; [sort] orders each group, [reverse] flips that order. */
    fun comparator(sort: Int, reverse: Boolean): Comparator<Entry> {
        val byName = Comparator<Entry> { a, b ->
            String.CASE_INSENSITIVE_ORDER.compare(a.file.name, b.file.name)
        }
        val base: Comparator<Entry> = when (sort) {
            SORT_SIZE -> Comparator<Entry> { a, b ->
                val c = (if (a.isDir) 0L else a.size).compareTo(if (b.isDir) 0L else b.size)
                if (c != 0) c else byName.compare(a, b)
            }
            SORT_DATE -> Comparator<Entry> { a, b ->
                val c = a.modified.compareTo(b.modified)
                if (c != 0) c else byName.compare(a, b)
            }
            SORT_TYPE -> Comparator<Entry> { a, b ->
                val c = String.CASE_INSENSITIVE_ORDER.compare(
                    if (a.isDir) "" else a.file.extension,
                    if (b.isDir) "" else b.file.extension,
                )
                if (c != 0) c else byName.compare(a, b)
            }
            else -> byName
        }
        val within: Comparator<Entry> = if (reverse) base.reversed() else base
        return Comparator<Entry> { a, b ->
            if (a.isDir != b.isDir) (if (a.isDir) -1 else 1) else within.compare(a, b)
        }
    }

    fun list(dir: File, showHidden: Boolean, sort: Int = SORT_NAME, reverse: Boolean = false): Listing {
        if (dir is PrivilegedFile) {
            val privItems = Vfs.listPrivilegedDir(dir, showHidden)
            if (privItems != null) {
                val sorted = ArrayList(privItems)
                var folders = 0
                var files = 0
                for (e in sorted) if (e.isDir) folders++ else files++
                sorted.sortWith(comparator(sort, reverse))
                dir.parentFile?.let { sorted.add(0, Entry(it, true, true, 0L, 0L)) }
                return Listing(sorted, folders, files)
            }
        }
        val items = ArrayList<Entry>()
        var folders = 0
        var files = 0
        val kids = dir.listFiles()
        if (kids == null && dir !is SafFile && RootManager.strategyState != RootStrategy.NEVER) {
            val privDir = PrivilegedFile(dir.path)
            val privItems = Vfs.listPrivilegedDir(privDir, showHidden)
            if (privItems != null) {
                val sorted = ArrayList(privItems)
                for (e in sorted) if (e.isDir) folders++ else files++
                sorted.sortWith(comparator(sort, reverse))
                privDir.parentFile?.let { sorted.add(0, Entry(it, true, true, 0L, 0L)) }
                return Listing(sorted, folders, files)
            }
        }
        kids?.forEach { raw ->
            if (!showHidden && raw.name.startsWith(".")) return@forEach
            val f = if (raw is SafFile || raw is PrivilegedFile) raw else Vfs.file(raw.path)
            val isDir = f.isDirectory
            items.add(Entry(f, isDir, false, f.lastModified(), if (isDir) 0L else f.length()))
            if (isDir) folders++ else files++
        }
        items.sortWith(comparator(sort, reverse))
        dir.parentFile?.let { items.add(0, Entry(it, true, true, 0L, 0L)) }
        return Listing(items, folders, files)
    }

    /**
     * Recursive, case-insensitive name search below [root]. Symlinked folders are not followed.
     * On normal storage it walks the tree with NIO (file attributes come with the directory read, so there is
     * no extra stat per file) and reports partial results through [onPartial] while it runs.
     */
    fun search(
        root: File,
        query: String,
        showHidden: Boolean,
        sort: Int,
        reverse: Boolean,
        cancelled: () -> Boolean,
        onPartial: ((Listing) -> Unit)? = null,
    ): Listing {
        if (root is SafFile) return searchSaf(root, query, showHidden, sort, reverse, cancelled)
        if (root is PrivilegedFile) {
            val hits = ArrayList(Vfs.searchPrivileged(root, query, false, showHidden, cancelled))
            hits.sortWith(comparator(sort, reverse))
            return Listing(hits, hits.count { it.isDir }, hits.count { !it.isDir })
        }
        val cmp = comparator(sort, reverse)
        val items = ArrayList<Entry>()
        var folders = 0
        var files = 0
        var lastPartial = android.os.SystemClock.elapsedRealtime()
        val rootPath = root.toPath()

        fun hit(file: File, dir: Boolean, attrs: java.nio.file.attribute.BasicFileAttributes) {
            items.add(Entry(file, dir, false, attrs.lastModifiedTime().toMillis(), if (dir) 0L else attrs.size()))
            if (dir) folders++ else files++
            val now = android.os.SystemClock.elapsedRealtime()
            if (onPartial != null && now - lastPartial > 250) {
                lastPartial = now
                val snap = ArrayList(items)
                snap.sortWith(cmp)
                onPartial(Listing(snap, folders, files))
            }
        }

        try {
            Files.walkFileTree(
                rootPath, java.util.EnumSet.noneOf(java.nio.file.FileVisitOption::class.java), MAX_DEPTH,
                object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                    override fun preVisitDirectory(dir: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                        if (cancelled() || items.size >= MAX_HITS) return java.nio.file.FileVisitResult.TERMINATE
                        if (dir != rootPath) {
                            val name = dir.fileName?.toString() ?: ""
                            if (!showHidden && name.startsWith(".")) return java.nio.file.FileVisitResult.SKIP_SUBTREE
                            if (name.contains(query, ignoreCase = true)) hit(dir.toFile(), true, attrs)
                        }
                        return java.nio.file.FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                        if (items.size >= MAX_HITS || cancelled()) return java.nio.file.FileVisitResult.TERMINATE
                        val name = file.fileName?.toString() ?: return java.nio.file.FileVisitResult.CONTINUE
                        if (!showHidden && name.startsWith(".")) return java.nio.file.FileVisitResult.CONTINUE
                        if (name.contains(query, ignoreCase = true)) {
                            val f = file.toFile()
                            hit(f, attrs.isDirectory || (attrs.isSymbolicLink && f.isDirectory), attrs)
                        }
                        return java.nio.file.FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: java.nio.file.Path, exc: java.io.IOException): java.nio.file.FileVisitResult =
                        java.nio.file.FileVisitResult.CONTINUE
                },
            )
        } catch (_: Throwable) {
        }
        items.sortWith(cmp)
        return Listing(items, folders, files)
    }

    private fun searchSaf(root: File, query: String, showHidden: Boolean, sort: Int, reverse: Boolean, cancelled: () -> Boolean): Listing {
        val items = ArrayList<Entry>()
        var folders = 0
        var files = 0
        val stack = ArrayList<File>()
        stack.add(root)
        var visited = 0
        while (stack.isNotEmpty() && items.size < MAX_HITS && !cancelled()) {
            // Termux folders can contain symlink loops that cannot be detected: cap the walk
            if (++visited > MAX_SAF_DIRS) break
            val d = stack.removeAt(stack.size - 1)
            val kids = d.listFiles() ?: continue
            for (f in kids) {
                if (!showHidden && f.name.startsWith(".")) continue
                val isDir = f.isDirectory
                if (f.name.contains(query, ignoreCase = true)) {
                    items.add(Entry(f, isDir, false, f.lastModified(), if (isDir) 0L else f.length()))
                    if (isDir) folders++ else files++
                    if (items.size >= MAX_HITS) break
                }
                if (isDir) stack.add(f)
            }
        }
        items.sortWith(comparator(sort, reverse))
        return Listing(items, folders, files)
    }

    private val BINARY_EXT = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "ico", "heic", "heif", "avif", "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus",
        "mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "zip", "tar", "gz", "xz", "bz2", "7z", "rar", "apk", "apks", "xapk",
        "jar", "dex", "so", "bin", "iso", "img", "pdf", "ttf", "otf", "woff", "woff2", "class", "o", "a", "db", "sqlite", "odex", "vdex",
        "art", "oat", "ogv", "mpg", "mpeg", "wmv", "flv", "wma", "mka", "doc", "xls", "ppt", "docx", "xlsx", "pptx",
    )
    private const val MAX_CONTENT_BYTES = 8L * 1024 * 1024
    private const val CHUNK = 256 * 1024

    private fun lowerByte(b: Byte): Byte = if (b in 65..90) (b + 32).toByte() else b

    /** First line (1-based) of [needle] (ASCII letters match any case) in [file], or -1. Binary files are skipped. */
    private fun firstLineWith(file: File, needle: ByteArray, buf: ByteArray): Int {
        Vfs.openIn(file).use { ins ->
            var carry = 0
            var lines = 0
            var first = true
            val n0 = needle[0]
            while (true) {
                val n = ins.read(buf, carry, CHUNK)
                if (n < 0) return -1
                val len = carry + n
                if (first) {
                    first = false
                    for (i in 0 until minOf(len, 4096)) if (buf[i].toInt() == 0) return -1 // binary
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

    /**
     * "In file" search: finds files whose text contains [query] (like ripgrep: binary and huge files are skipped,
     * several files are read in parallel, results stream in through [onPartial]). The row shows the first matching line.
     */
    fun searchContent(
        root: File,
        query: String,
        showHidden: Boolean,
        sort: Int,
        reverse: Boolean,
        cancelled: () -> Boolean,
        onPartial: ((Listing) -> Unit)? = null,
    ): Listing {
        if (root is SafFile || query.isEmpty()) return Listing(emptyList(), 0, 0)
        if (root is PrivilegedFile) {
            val hits = ArrayList(Vfs.searchPrivileged(root, query, true, showHidden, cancelled))
            hits.sortWith(comparator(sort, reverse))
            return Listing(hits, 0, hits.size)
        }
        val needle = query.toByteArray(Charsets.UTF_8).also { for (i in it.indices) it[i] = lowerByte(it[i]) }
        val cmp = comparator(sort, reverse)
        val items = ArrayList<Entry>()
        var lastPartial = android.os.SystemClock.elapsedRealtime()
        val workers = 3
        val pool = java.util.concurrent.Executors.newFixedThreadPool(workers)
        val permits = java.util.concurrent.Semaphore(workers * 8)
        val buffers = ThreadLocal.withInitial { ByteArray(CHUNK + needle.size) }
        val rootPath = root.toPath()

        fun report(file: File, line: Int, attrs: java.nio.file.attribute.BasicFileAttributes) {
            synchronized(items) {
                if (items.size >= MAX_HITS) return
                items.add(Entry(file, false, false, attrs.lastModifiedTime().toMillis(), attrs.size(), "${file.name}  ·  line $line"))
                val now = android.os.SystemClock.elapsedRealtime()
                if (onPartial != null && now - lastPartial > 250) {
                    lastPartial = now
                    val snap = ArrayList(items)
                    snap.sortWith(cmp)
                    onPartial(Listing(snap, 0, snap.size))
                }
            }
        }

        try {
            Files.walkFileTree(
                rootPath, java.util.EnumSet.noneOf(java.nio.file.FileVisitOption::class.java), MAX_DEPTH,
                object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                    override fun preVisitDirectory(dir: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                        if (cancelled() || items.size >= MAX_HITS) return java.nio.file.FileVisitResult.TERMINATE
                        if (dir != rootPath && !showHidden && (dir.fileName?.toString() ?: "").startsWith(".")) return java.nio.file.FileVisitResult.SKIP_SUBTREE
                        return java.nio.file.FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                        if (items.size >= MAX_HITS || cancelled()) return java.nio.file.FileVisitResult.TERMINATE
                        if (!attrs.isRegularFile || attrs.size() == 0L || attrs.size() > MAX_CONTENT_BYTES) return java.nio.file.FileVisitResult.CONTINUE
                        val name = file.fileName?.toString() ?: return java.nio.file.FileVisitResult.CONTINUE
                        if (!showHidden && name.startsWith(".")) return java.nio.file.FileVisitResult.CONTINUE
                        if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in BINARY_EXT) return java.nio.file.FileVisitResult.CONTINUE
                        permits.acquire()
                        pool.execute {
                            try {
                                if (!cancelled() && items.size < MAX_HITS) {
                                    val f = file.toFile()
                                    val line = try { firstLineWith(f, needle, buffers.get()!!) } catch (_: Throwable) { -1 }
                                    if (line > 0) report(f, line, attrs)
                                }
                            } finally {
                                permits.release()
                            }
                        }
                        return java.nio.file.FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: java.nio.file.Path, exc: java.io.IOException): java.nio.file.FileVisitResult =
                        java.nio.file.FileVisitResult.CONTINUE
                },
            )
        } catch (_: Throwable) {
        }
        try {
            permits.acquire(workers * 8) // wait for the files still being read
        } catch (_: Throwable) {
        }
        pool.shutdown()
        val out = synchronized(items) { ArrayList(items) }
        out.sortWith(cmp)
        return Listing(out, 0, out.size)
    }

    private const val MAX_HITS = 3000
    private const val MAX_SAF_DIRS = 20000
    private const val MAX_DEPTH = 64

    fun isLink(f: File): Boolean = Vfs.isSymlink(f)

    /** Delete a file or folder tree. Symlinks are removed, never followed. Returns true if all gone. */
    fun deleteTree(f: File): Boolean {
        if (f is SafFile) return deleteSaf(f, 0)
        if (f is PrivilegedFile) {
            return runCatching { RootManager.getService().deleteTree(f.path) }.getOrDefault(false)
        }
        var ok = true
        if (f.isDirectory && !isLink(f)) {
            val kids = f.listFiles()
            if (kids == null) ok = false else for (k in kids) if (!deleteTree(k)) ok = false
        }
        return f.delete() && ok
    }

    /**
     * Termux folder delete. The document provider follows symlinks and cannot tell us which entries are links,
     * so every entry is unlinked first: that removes files, empty folders and symlinks (a symlink is removed,
     * its target is never entered). Only a folder that refuses to go is emptied, then removed.
     */
    private fun deleteSaf(f: SafFile, depth: Int): Boolean {
        if (f.delete()) return true
        if (depth > MAX_DEPTH || !f.isDirectory) return false
        val kids = f.listFiles() ?: return false
        var ok = true
        for (k in kids) {
            if (k is SafFile) {
                if (!deleteSaf(k, depth + 1)) ok = false
            } else {
                ok = false
            }
        }
        return f.delete() && ok
    }

    /** Folder stats: total bytes, file count, folder count (the folder itself is not counted). */
    class Stats(val bytes: Long, val files: Int, val folders: Int)

    fun stats(f: File): Stats {
        if (f is PrivilegedFile) {
            Vfs.statsPrivileged(f)?.let { return it }
        }
        var bytes = 0L
        var files = 0
        var folders = 0
        val stack = ArrayList<File>()
        stack.add(f)
        while (stack.isNotEmpty()) {
            val d = stack.removeAt(stack.size - 1)
            val kids: Array<File>? = try {
                d.listFiles()
            } catch (_: Throwable) {
                null
            }
            if (kids == null) continue
            if (f is SafFile && folders + files > MAX_SAF_DIRS * 10) break
            for (k in kids) {
                if (k.isDirectory && !isLink(k)) {
                    folders++
                    stack.add(k)
                } else {
                    files++
                    bytes += k.length()
                }
            }
        }
        return Stats(bytes, files, folders)
    }

    fun sizeOf(f: File): Long = try {
        if (f.isDirectory) sizeTree(f, 0) else f.length()
    } catch (_: Exception) {
        0L
    }

    private fun sizeTree(d: File, depth: Int): Long {
        if (depth > MAX_DEPTH) return 0L
        val kids = d.listFiles() ?: return 0L
        var sum = 0L
        for (k in kids) {
            sum += if (k.isDirectory) (if (isLink(k)) 0L else sizeTree(k, depth + 1)) else k.length()
        }
        return sum
    }

    fun uniqueDest(dir: File, name: String): File {
        var f = Vfs.child(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (true) {
            f = Vfs.child(dir, "$base ($i)$ext")
            if (!f.exists()) return f
            i++
        }
    }

    /** Copy or move [srcs] into [destDir]. Name clashes are auto-renamed "name (1)". */
    fun transfer(srcs: List<File>, destDir: File, cut: Boolean, p: Progress, tick: () -> Unit) {
        if (!destDir.isDirectory) {
            p.errors += srcs.size
            return
        }
        val destCanon = destDir.canonicalPath
        for (src in srcs) {
            p.current = src.name
            tick()
            val srcCanon = src.canonicalPath
            // never copy a folder into itself
            if (src.isDirectory && (destCanon == srcCanon || destCanon.startsWith("$srcCanon/"))) {
                p.errors++
                continue
            }
            // moving into the folder it is already in: nothing to do
            if (cut && src.parentFile?.canonicalPath == destCanon) continue

            val dst = uniqueDest(destDir, src.name)
            if (cut) {
                val size = sizeOf(src)
                if (src.renameTo(dst)) {
                    p.done += size
                    p.okItems++
                    tick()
                    continue
                }
                val before = p.errors
                p.total += sizeOf(src) // rename failed (another storage): this one is a real copy
                copyRec(src, dst, p, tick, 0)
                if (p.errors == before) {
                    if (deleteTree(src)) p.okItems++ else p.errors++
                }
            } else {
                val before = p.errors
                copyRec(src, dst, p, tick, 0)
                if (p.errors == before) p.okItems++
            }
        }
    }

    /** Copy a file or folder tree to exactly [dst] (used for rename fallbacks). */
    fun copyTree(src: File, dst: File, p: Progress, tick: () -> Unit) = copyRec(src, dst, p, tick, 0)

    /** Kernel-side copy (sendfile / copy_file_range): no data passes through the app's memory. */
    private fun fastCopy(src: File, dst: File, p: Progress, tick: () -> Unit) {
        java.io.FileInputStream(src).channel.use { inCh ->
            java.io.FileOutputStream(dst).channel.use { outCh ->
                val size = inCh.size()
                var pos = 0L
                while (pos < size) {
                    val n = inCh.transferTo(pos, minOf(8L * 1024 * 1024, size - pos), outCh)
                    if (n <= 0) break
                    pos += n
                    p.done += n
                    tick()
                }
                if (pos < size) { // odd filesystems: plain buffered copy for the rest
                    inCh.position(pos)
                    val buf = java.nio.ByteBuffer.allocateDirect(1024 * 1024)
                    while (inCh.read(buf) >= 0) {
                        buf.flip()
                        while (buf.hasRemaining()) outCh.write(buf)
                        p.done += buf.limit()
                        buf.clear()
                        tick()
                    }
                }
            }
        }
    }

    private fun copyRec(src: File, dst: File, p: Progress, tick: () -> Unit, depth: Int) {
        if (depth > MAX_DEPTH) {
            p.errors++ // too deep: almost certainly a symlink loop
            return
        }
        try {
            if (isLink(src)) {
                p.errors++ // not copied; also keeps a "cut" from deleting the source
                return
            }
            if (src.isDirectory) {
                if (!dst.mkdirs() && !dst.isDirectory) {
                    p.errors++
                    return
                }
                val kids = src.listFiles()
                if (kids == null) {
                    p.errors++
                    return
                }
                for (k in kids) copyRec(k, Vfs.child(dst, k.name), p, tick, depth + 1)
                dst.setLastModified(src.lastModified())
            } else {
                p.current = src.name
                if (src is PrivilegedFile && dst is PrivilegedFile) {
                    val ok = runCatching { RootManager.getService().copyFile(src.path, dst.path) }.getOrDefault(false)
                    if (!ok) throw java.io.IOException("Privileged copy failed: ${src.name}")
                    p.done += src.length()
                    tick()
                } else if (src !is SafFile && dst !is SafFile && src !is PrivilegedFile && dst !is PrivilegedFile) {
                    fastCopy(src, dst, p, tick)
                } else {
                    Vfs.openIn(src).use { input ->
                        Vfs.openOut(dst).use { output ->
                            val buf = ByteArray(1024 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                p.done += n
                                tick()
                            }
                        }
                    }
                    dst.setLastModified(src.lastModified())
                }
                if (src !is PrivilegedFile || dst !is PrivilegedFile) {
                    dst.setLastModified(src.lastModified())
                }
            }
        } catch (_: Throwable) {
            p.errors++
            try {
                if (dst.isFile) dst.delete()
            } catch (_: Exception) {
            }
        }
    }
}
