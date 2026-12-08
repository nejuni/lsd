package com.nejuni.lsd

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Reactive dual-pane state controller: holds directory, archive preview state,
 * history stacks, selection, sort order, recursive search state, and Compose scroll state.
 */
class Pane(
    private val act: MainActivity,
    start: File,
) {
    private data class LocationState(val dir: File, val archive: ArchiveLocation?)

    var dir by mutableStateOf(start)
        private set
    private var archiveLocation by mutableStateOf<ArchiveLocation?>(null)
    val isArchivePreview: Boolean get() = archiveLocation != null
    val displayPath: String get() = archiveLocation?.displayPath ?: dir.path

    var entries by mutableStateOf<List<Entry>>(emptyList())
        private set
    var folders by mutableIntStateOf(0)
        private set
    var files by mutableIntStateOf(0)
        private set
    var archiveTruncated by mutableStateOf(false)
        private set

    val selected = LinkedHashSet<String>()
    var selectionRevision by mutableIntStateOf(0)
        private set

    /** Sort order for this pane (see FileOps.SORT_*). */
    var sortKey by mutableIntStateOf(FileOps.SORT_NAME)
        private set
    var sortReverse by mutableStateOf(false)
        private set

    /** Non-null while the pane shows recursive search results for [dir]. */
    var searchQuery by mutableStateOf<String?>(null)
        private set
    val searching: Boolean get() = searchQuery != null

    /** true = search inside files, false = file names */
    var searchContent by mutableStateOf(false)
        private set

    /** True while a recursive search is still walking folders. */
    var searchBusy by mutableStateOf(false)
        private set

    val listState = LazyListState()

    private val back = ArrayList<LocationState>()
    private val fwd = ArrayList<LocationState>()
    private var gen = 0

    fun load(resetScroll: Boolean = false) {
        val d = dir
        val g = ++gen
        val hidden = act.showHidden
        val sk = sortKey
        val sr = sortReverse
        val q = searchQuery
        val inFiles = searchContent
        val archive = archiveLocation
        val executor = if (archive != null) Bg.archiveIo else Bg.io
        searchBusy = archive == null && q != null
        executor.execute {
            val l = try {
                if (archive != null) ArchiveOps.list(
                    archive, hidden, sk, sr, q,
                    cancelled = { g != gen },
                    onPartial = { partial ->
                        Bg.main.post {
                            if (g == gen) applyListing(partial, false)
                        }
                    },
                )
                else if (q == null) FileOps.list(d, hidden, sk, sr)
                else if (inFiles) FileOps.searchContent(d, q, hidden, sk, sr, { g != gen }) { partial ->
                    Bg.main.post { if (g == gen) applyListing(partial, false) }
                }
                else FileOps.search(d, q, hidden, sk, sr, { g != gen }) { partial ->
                    Bg.main.post { if (g == gen) applyListing(partial, false) }
                }
            } catch (e: Throwable) {
                if (archive != null) Bg.main.post { if (g == gen) act.showArchiveError(e.message) }
                Listing(emptyList(), 0, 0)
            }
            Bg.main.post {
                if (g != gen) return@post
                searchBusy = false
                applyListing(l, resetScroll)
            }
        }
    }

    private fun applyListing(listing: Listing, resetScroll: Boolean) {
        entries = listing.items
        folders = listing.folders
        files = listing.files
        archiveTruncated = isArchivePreview && listing.truncated
        val present = listing.items.map { it.file.path }.toSet()
        if (selected.retainAll(present)) {
            selectionRevision++
        }
        if (resetScroll) listState.requestScrollToItem(0)
        act.onPaneChanged(this)
    }

    // ---------- sort / search ----------

    fun refreshPrivilege() {
        dir = Vfs.file(dir.path)
        archiveLocation?.let { archiveLocation = it.copy(archive = Vfs.file(it.archive.path)) }
        load()
    }

    fun setSort(key: Int, reverse: Boolean) {
        sortKey = key.coerceIn(FileOps.SORT_NAME, FileOps.SORT_TYPE)
        sortReverse = reverse
        load(resetScroll = true)
        act.onSortChanged(this)
    }

    fun restoreSort(key: Int, reverse: Boolean) {
        sortKey = key.coerceIn(FileOps.SORT_NAME, FileOps.SORT_TYPE)
        sortReverse = reverse
    }

    fun startSearch(query: String, inFiles: Boolean = false) {
        searchContent = inFiles
        searchQuery = query
        if (selected.isNotEmpty()) {
            selected.clear()
            selectionRevision++
        }
        load(true)
        act.onSelectionChanged()
    }

    fun clearSearch() {
        if (searchQuery == null) return
        searchQuery = null
        if (selected.isNotEmpty()) {
            selected.clear()
            selectionRevision++
        }
        load(true)
        act.onSelectionChanged()
    }

    // ---------- navigation ----------

    fun showSearchOf(src: Pane) {
        val q = src.searchQuery ?: return
        if (archiveLocation != null || src.dir.path != dir.path) {
            back.add(locationState())
            fwd.clear()
            dir = src.dir
            archiveLocation = null
        }
        if (selected.isNotEmpty()) {
            selected.clear()
            selectionRevision++
        }
        searchContent = src.searchContent
        searchQuery = q
        load(true)
        act.onSelectionChanged()
        act.onDirectoryVisited(this)
    }

    fun navigate(target: File) {
        val next = if (target is SafFile || target is PrivilegedFile) target else Vfs.file(target.path)
        searchQuery = null
        if (archiveLocation != null || next.path != dir.path) {
            back.add(locationState())
            fwd.clear()
            dir = next
            archiveLocation = null
            if (selected.isNotEmpty()) {
                selected.clear()
                selectionRevision++
            }
        }
        load(true)
        act.onSelectionChanged()
        act.onDirectoryVisited(this)
    }

    fun openArchive(archive: File) {
        back.add(locationState())
        fwd.clear()
        archiveLocation = ArchiveLocation(archive)
        searchQuery = null
        if (selected.isNotEmpty()) {
            selected.clear()
            selectionRevision++
        }
        entries = emptyList()
        folders = 0
        files = 0
        archiveTruncated = false
        listState.requestScrollToItem(0)
        load(true)
        act.onSelectionChanged()
        act.onDirectoryVisited(this)
    }

    private fun navigateArchive(member: String) {
        val current = archiveLocation ?: return
        val target = ArchiveOps.childLocation(current, member)
        if (target.prefix != current.prefix) {
            back.add(locationState())
            fwd.clear()
            archiveLocation = target
            searchQuery = null
            if (selected.isNotEmpty()) {
                selected.clear()
                selectionRevision++
            }
            entries = emptyList()
            folders = 0
            files = 0
            archiveTruncated = false
            listState.requestScrollToItem(0)
        }
        load(true)
        act.onSelectionChanged()
        act.onDirectoryVisited(this)
    }

    private fun locationState() = LocationState(dir, archiveLocation)

    private fun restore(state: LocationState) {
        dir = state.dir
        archiveLocation = state.archive
    }

    fun goBack() {
        if (searching) {
            clearSearch()
            return
        }
        if (back.isEmpty()) return
        fwd.add(locationState())
        restore(back.removeAt(back.size - 1))
        if (selected.isNotEmpty()) {
            selected.clear()
            selectionRevision++
        }
        load(true)
        act.onSelectionChanged()
        act.onDirectoryVisited(this)
    }

    fun goForward() {
        if (fwd.isEmpty()) return
        back.add(locationState())
        restore(fwd.removeAt(fwd.size - 1))
        searchQuery = null
        if (selected.isNotEmpty()) {
            selected.clear()
            selectionRevision++
        }
        load(true)
        act.onSelectionChanged()
        act.onDirectoryVisited(this)
    }

    fun goUp(): Boolean {
        if (searching) {
            clearSearch()
            return true
        }
        val archive = archiveLocation
        if (archive != null) {
            if (archive.prefix.isEmpty()) {
                back.add(locationState())
                fwd.clear()
                archiveLocation = null
                if (selected.isNotEmpty()) {
                    selected.clear()
                    selectionRevision++
                }
                load(true)
                act.onSelectionChanged()
            } else {
                val parent = archive.prefix.trimEnd('/').substringBeforeLast('/', "")
                navigateArchive(if (parent.isEmpty()) "" else "$parent/")
            }
            return true
        }
        val p = dir.parentFile ?: return false
        navigate(p)
        return true
    }

    // ---------- selection ----------

    fun isSelected(e: Entry): Boolean {
        selectionRevision
        return selected.contains(e.file.path)
    }

    fun onClick(e: Entry) {
        act.setActive(this)
        if (archiveLocation != null) {
            when {
                e.isParent -> goUp()
                e.isDir -> e.archiveMember?.let { navigateArchive(it) }
            }
            return
        }
        when {
            e.isParent -> navigate(e.file)
            selected.isNotEmpty() -> toggle(e)
            e.isDir -> navigate(e.file)
            else -> act.openFile(e.file)
        }
    }

    fun onIconClick(e: Entry) {
        if (selected.isEmpty() || archiveLocation != null || e.isParent || e.isDir) {
            onClick(e)
            return
        }
        act.setActive(this)
        val ext = e.file.extension.lowercase()
        if (ext == ArchiveOps.ZIP || ext == ArchiveOps.TAR) toggle(e) else act.openFile(e.file)
    }

    fun onLongClick(e: Entry) {
        act.setActive(this)
        if (!isArchivePreview && !e.isParent) toggle(e)
    }

    private fun toggle(e: Entry) {
        if (!selected.remove(e.file.path)) {
            act.onSelectionStarting(this)
            selected.add(e.file.path)
        }
        selectionRevision++
        act.onSelectionChanged()
    }

    fun selectAll() {
        if (isArchivePreview) return
        act.onSelectionStarting(this)
        entries.filter { !it.isParent }.forEach { selected.add(it.file.path) }
        selectionRevision++
        act.onSelectionChanged()
    }

    fun clearSelection() {
        if (selected.isEmpty()) return
        selected.clear()
        selectionRevision++
        act.onSelectionChanged()
    }

    fun selectedFiles(): List<File> = selected.map { Vfs.file(it) }
}
