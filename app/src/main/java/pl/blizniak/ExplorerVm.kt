package pl.blizniak

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class SortBy(val label: String) { NAME("Nazwa"), DATE("Data"), SIZE("Rozmiar"), TYPE("Typ") }

class Pane(val index: Int) {
    var loc by mutableStateOf<Loc?>(null)
    var entries by mutableStateOf<List<Entry>>(emptyList())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val selected = mutableStateMapOf<String, Entry>()
    var sortBy by mutableStateOf(SortBy.NAME)
    var desc by mutableStateOf(false)
    var showHidden by mutableStateOf(false)
    var grid by mutableStateOf(false)
    var filter by mutableStateOf("")
    var searching by mutableStateOf(false)
    val back = ArrayDeque<Loc>()
    val list = LazyListState()
    val gridState = LazyGridState()
    val scrollMemory = HashMap<String, Int>()
    var pendingScroll by mutableStateOf<Int?>(null)
    var token = 0

    fun visible(): List<Entry> {
        val f = filter.trim().lowercase()
        val base = entries.filter { (showHidden || !it.hidden) && (f.isEmpty() || it.name.lowercase().contains(f)) }
        val cmp: Comparator<Entry> = when (sortBy) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.DATE -> compareBy { it.mtime }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.TYPE -> compareBy<Entry> { it.ext }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val ordered = if (desc) cmp.reversed() else cmp
        return base.sortedWith(compareBy<Entry> { !it.isDir }.then(ordered))
    }
}

data class Clip(val sourceId: String, val items: List<Entry>, val cut: Boolean)

sealed class Dlg {
    data class NewFolder(val pane: Int) : Dlg()
    data class NewFile(val pane: Int) : Dlg()
    data class Rename(val pane: Int, val e: Entry) : Dlg()
    data class Delete(val sourceId: String, val items: List<Entry>) : Dlg()
    data class Props(val sourceId: String, val items: List<Entry>) : Dlg()
    data class Conflicts(val items: List<Entry>, val srcId: String, val dst: Loc, val move: Boolean, val conflicts: List<Entry>) : Dlg()
    data class Drop(val items: List<Entry>, val srcId: String, val dst: Loc, val preferMove: Boolean) : Dlg()
    data class EditServer(val server: Server?) : Dlg()
    data object PhoneKey : Dlg()
    data object Jobs : Dlg()
}

sealed class Viewer {
    data class Images(val sourceId: String, val items: List<Entry>, val start: Int) : Viewer()
    data class Text(val sourceId: String, val e: Entry) : Viewer()
}

enum class TargetType { FOLDER, PANE, TAB }
data class DropTarget(val key: String, val type: TargetType, val pane: Int, val path: String?, val rect: Rect)

/** Przeciąganie plików palcem: z panelu do panelu, do folderu, na zakładkę drugiego panelu. */
class DragState {
    var active by mutableStateOf(false)
        private set
    var pos by mutableStateOf(Offset.Zero)
        private set
    var hover by mutableStateOf<DropTarget?>(null)
        private set
    var items: List<Entry> = emptyList()
        private set
    var srcPane = -1
        private set
    var srcId = ""
        private set
    var visiblePanes: Set<Int> = setOf(0, 1)
    val targets = HashMap<String, DropTarget>()

    fun start(items: List<Entry>, pane: Int, sourceId: String, at: Offset) {
        this.items = items; srcPane = pane; srcId = sourceId
        active = true
        update(at)
    }

    fun update(at: Offset) {
        pos = at
        val t = find(at)
        if (t?.key != hover?.key) hover = t
    }

    private fun find(at: Offset): DropTarget? {
        val dragged = items.mapTo(HashSet()) { it.path }
        val vis = targets.values.filter { it.pane in visiblePanes || it.type == TargetType.TAB }
        return vis.firstOrNull { it.type == TargetType.FOLDER && it.rect.contains(at) && !(it.pane == srcPane && it.path in dragged) }
            ?: vis.firstOrNull { it.type == TargetType.TAB && it.rect.contains(at) }
            ?: vis.firstOrNull { it.type == TargetType.PANE && it.rect.contains(at) }
    }

    fun reset() {
        active = false; hover = null; items = emptyList(); srcPane = -1
    }
}

class ExplorerVm(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val panes = listOf(Pane(0), Pane(1))
    var active by mutableIntStateOf(0)
    var clip by mutableStateOf<Clip?>(null)
    var dialog by mutableStateOf<Dlg?>(null)
    var viewer by mutableStateOf<Viewer?>(null)
    var storageOk by mutableStateOf(storageGranted(app))
    val snack = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val drag = DragState()

    init {
        navigate(panes[0], Loc(LocalSource.id, LocalSource.root), push = false)
        val first = Servers.list.value.firstOrNull()
        if (first != null) navigate(panes[1], Loc(first.sourceId, first.startPath), push = false)
        else navigate(panes[1], Loc(LocalSource.id, joinPath(LocalSource.root, "Download")), push = false)
        viewModelScope.launch {
            Transfers.changed.collect { id -> panes.filter { it.loc?.sourceId == id }.forEach { load(it, silent = true) } }
        }
        viewModelScope.launch { Transfers.messages.collect { snack.emit(it) } }
    }

    fun msg(s: String) { snack.tryEmit(s) }
    fun other(p: Pane) = panes[1 - p.index]
    fun src(p: Pane) = p.loc?.let { Sources.get(it.sourceId) }

    fun checkStorage() {
        val ok = storageGranted(ctx)
        if (ok != storageOk) {
            storageOk = ok
            panes.filter { it.loc?.sourceId == LocalSource.id }.forEach { load(it) }
        }
    }

    // ───────────── nawigacja ─────────────

    fun navigate(p: Pane, loc: Loc, push: Boolean = true, restore: Boolean = false) {
        p.loc?.let { old ->
            p.scrollMemory[old.sourceId + old.path] = if (p.grid) p.gridState.firstVisibleItemIndex else p.list.firstVisibleItemIndex
            if (push && old != loc) {
                p.back.addLast(old)
                while (p.back.size > 60) p.back.removeFirst()
            }
        }
        p.pendingScroll = if (restore) p.scrollMemory[loc.sourceId + loc.path] ?: 0 else 0
        p.loc = loc
        p.selected.clear()
        p.filter = ""; p.searching = false
        p.entries = emptyList()
        p.error = null
        load(p)
    }

    fun go(loc: Loc) = navigate(panes[active], loc)

    fun openSource(p: Pane, sourceId: String) {
        val path = if (sourceId == LocalSource.id) LocalSource.root else Servers.get(sourceId.removePrefix("srv:"))?.startPath ?: ""
        navigate(p, Loc(sourceId, path))
    }

    fun load(p: Pane, silent: Boolean = false) {
        val loc = p.loc ?: return
        if (silent && (p.loading || drag.active)) return
        val token = ++p.token
        if (!silent) p.loading = true
        viewModelScope.launch {
            try {
                val src = Sources.get(loc.sourceId) ?: throw IOException("To połączenie zostało usunięte")
                val path = loc.path.ifEmpty { src.home() }
                if (token != p.token) return@launch
                if (path != loc.path) p.loc = loc.copy(path = path)
                val list = src.list(path)
                if (token != p.token) return@launch
                if (list != p.entries || p.error != null) {
                    p.entries = list
                    p.error = null
                }
                if (p.selected.isNotEmpty()) {
                    val present = list.mapTo(HashSet()) { it.path }
                    p.selected.keys.filter { it !in present }.forEach { p.selected.remove(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == p.token && !silent) {
                    p.error = friendlyMsg(e)
                    p.entries = emptyList()
                }
            } finally {
                if (token == p.token) p.loading = false
            }
        }
    }

    fun isRoot(p: Pane): Boolean {
        val loc = p.loc ?: return true
        if (loc.path.isEmpty()) return true
        return Sources.get(loc.sourceId)?.isRoot(loc.path) ?: true
    }

    fun canGoBack(p: Pane) = p.back.isNotEmpty() || !isRoot(p)

    fun up(p: Pane) {
        val loc = p.loc ?: return
        if (isRoot(p)) return
        navigate(p, loc.copy(path = parentPath(loc.path)), restore = true)
    }

    fun goBack(p: Pane): Boolean {
        val prev = p.back.removeLastOrNull()
        if (prev != null) { navigate(p, prev, push = false, restore = true); return true }
        if (!isRoot(p)) {
            val loc = p.loc!!
            navigate(p, loc.copy(path = parentPath(loc.path)), push = false, restore = true)
            return true
        }
        return false
    }

    // ───────────── zaznaczanie ─────────────

    fun onTap(p: Pane, e: Entry) {
        active = p.index
        if (p.selected.isNotEmpty()) toggle(p, e) else open(p, e)
    }

    fun onLongPress(p: Pane, e: Entry) {
        active = p.index
        if (!p.selected.containsKey(e.path)) p.selected[e.path] = e
    }

    fun toggle(p: Pane, e: Entry) {
        if (p.selected.remove(e.path) == null) p.selected[e.path] = e
    }

    fun selectAll(p: Pane) = p.visible().forEach { p.selected[it.path] = it }
    fun invertSelection(p: Pane) = p.visible().forEach { toggle(p, it) }
    fun clearSelection(p: Pane) = p.selected.clear()
    fun selection(p: Pane): List<Entry> = p.visible().filter { p.selected.containsKey(it.path) }

    // ───────────── otwieranie ─────────────

    fun open(p: Pane, e: Entry) {
        val loc = p.loc ?: return
        if (e.isDir) { navigate(p, Loc(loc.sourceId, e.path)); return }
        val src = Sources.get(loc.sourceId) ?: return
        when {
            kindOf(e) == Kind.IMAGE -> {
                val imgs = p.visible().filter { kindOf(it) == Kind.IMAGE }
                viewer = Viewer.Images(src.id, imgs, imgs.indexOfFirst { it.path == e.path }.coerceAtLeast(0))
            }
            isTextual(e) && e.size <= 2 * 1024 * 1024 -> viewer = Viewer.Text(src.id, e)
            else -> openExternal(src, e, chooser = false)
        }
    }

    fun openExternal(src: FileSource, e: Entry, chooser: Boolean) {
        if (!src.remote) { launchFile(File(e.path), e.name, chooser); return }
        Transfers.fetch(src, listOf(e)) { files -> launchFile(files[0], e.name, chooser) }
    }

    private fun uriFor(f: File): Uri = FileProvider.getUriForFile(ctx, "pl.blizniak.files", f)

    private fun launchFile(f: File, name: String, chooser: Boolean) {
        try {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(f), mimeOf(name))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            val launch = if (chooser) Intent.createChooser(i, "Otwórz za pomocą") else i
            ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            msg("Brak aplikacji, która otworzy „$name”")
        } catch (e: Exception) {
            msg("Nie mogę otworzyć: ${friendlyMsg(e)}")
        }
    }

    fun share(sourceId: String, items: List<Entry>) {
        val files = items.filter { !it.isDir }
        if (files.isEmpty()) { msg("Foldery nie mogą być udostępnione – zaznacz pliki"); return }
        if (files.size < items.size) msg("Pomijam foldery – udostępniam tylko pliki")
        val src = Sources.get(sourceId) ?: return
        val go = { list: List<File> ->
            try {
                val uris = ArrayList(list.map { uriFor(it) })
                val mimes = files.map { mimeOf(it.name) }.distinct()
                val type = if (mimes.size == 1) mimes[0] else "*/*"
                val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
                else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                i.type = type
                i.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(Intent.createChooser(i, "Udostępnij").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                msg("Nie mogę udostępnić: ${friendlyMsg(e)}")
            }
        }
        if (!src.remote) go(files.map { File(it.path) }) else Transfers.fetch(src, files) { go(it) }
    }

    suspend fun readText(v: Viewer.Text): String = withContext(Dispatchers.IO) {
        val src = Sources.get(v.sourceId) ?: throw IOException("Brak źródła")
        src.openRead(v.e.path).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    suspend fun writeText(v: Viewer.Text, text: String) = withContext(Dispatchers.IO) {
        val src = Sources.get(v.sourceId) ?: throw IOException("Brak źródła")
        src.openWrite(v.e.path).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        Transfers.changed.tryEmit(src.id)
    }

    // ───────────── schowek i transfery ─────────────

    fun copyToClip(p: Pane, items: List<Entry>, cut: Boolean) {
        val loc = p.loc ?: return
        if (items.isEmpty()) return
        clip = Clip(loc.sourceId, items, cut)
        p.selected.clear()
        msg((if (cut) "Wycięto " else "Skopiowano ") + itemsLabel(items.size) + " – przejdź do folderu i wybierz „Wklej”")
    }

    fun paste(p: Pane) {
        val c = clip ?: return
        val loc = p.loc ?: return
        transfer(c.items, c.sourceId, loc, c.cut)
        if (c.cut) clip = null
    }

    fun incoming(uris: List<Uri>) {
        if (uris.isEmpty()) return
        clip = Clip(UriSource.id, uris.map { UriSource.entry(it) }, cut = false)
        msg("Wybierz folder (np. na komputerze) i naciśnij „Wklej tutaj”")
    }

    fun toOther(p: Pane, items: List<Entry>, move: Boolean) {
        val loc = p.loc ?: return
        val dst = other(p).loc ?: return
        transfer(items, loc.sourceId, dst, move)
        p.selected.clear()
    }

    fun transfer(items: List<Entry>, srcId: String, dst: Loc, move: Boolean) {
        viewModelScope.launch {
            val src = Sources.get(srcId) ?: return@launch
            val d = Sources.get(dst.sourceId) ?: return@launch
            val dir = dst.path
            val same = srcId == dst.sourceId
            val list = if (move && same) items.filter { parentPath(it.path) != dir } else items
            if (list.isEmpty()) { msg("Te elementy już są w tym folderze"); return@launch }
            if (same && list.any { it.isDir && (dir == it.path || dir.startsWith(it.path + "/")) }) {
                msg("Nie można umieścić folderu w nim samym"); return@launch
            }
            val conflicts = try {
                list.filter { !(same && parentPath(it.path) == dir) && d.stat(joinPath(dir, it.name)) != null }
            } catch (e: Exception) {
                msg(friendlyMsg(e)); return@launch
            }
            if (conflicts.isEmpty()) Transfers.copy(list, src, d, dir, move, Conflict.KEEP_BOTH)
            else dialog = Dlg.Conflicts(list, srcId, dst, move, conflicts)
        }
    }

    fun resolveConflicts(c: Dlg.Conflicts, policy: Conflict) {
        dialog = null
        val src = Sources.get(c.srcId) ?: return
        val d = Sources.get(c.dst.sourceId) ?: return
        Transfers.copy(c.items, src, d, c.dst.path, c.move, policy)
    }

    fun onDrop() {
        val items = drag.items
        val srcId = drag.srcId
        val srcPane = drag.srcPane
        val target = drag.hover
        drag.reset()
        if (target == null || items.isEmpty()) return
        val pane = panes[target.pane]
        val loc = pane.loc ?: return
        val dir = target.path ?: loc.path
        if (srcId == loc.sourceId && items.all { parentPath(it.path) == dir }) return
        if (srcId == loc.sourceId && items.any { it.path == dir }) return
        if (srcPane >= 0) panes[srcPane].selected.clear()
        dialog = Dlg.Drop(items, srcId, Loc(loc.sourceId, dir), preferMove = srcId == loc.sourceId)
    }

    // ───────────── operacje na plikach ─────────────

    fun askDelete(p: Pane, items: List<Entry>) {
        val loc = p.loc ?: return
        if (items.isNotEmpty()) dialog = Dlg.Delete(loc.sourceId, items)
    }

    fun delete(d: Dlg.Delete) {
        dialog = null
        val src = Sources.get(d.sourceId) ?: return
        panes.forEach { p -> d.items.forEach { p.selected.remove(it.path) } }
        Transfers.delete(d.items, src)
    }

    private fun validName(n: String): String? {
        val s = n.trim()
        return when {
            s.isEmpty() -> { msg("Nazwa nie może być pusta"); null }
            s.contains('/') || s == "." || s == ".." -> { msg("Nazwa nie może zawierać „/”"); null }
            else -> s
        }
    }

    fun rename(p: Pane, e: Entry, newName: String) {
        dialog = null
        val n = validName(newName) ?: return
        if (n == e.name) return
        val src = src(p) ?: return
        viewModelScope.launch {
            try {
                val to = joinPath(parentPath(e.path), n)
                if (src.stat(to) != null) { msg("„$n” już istnieje"); return@launch }
                src.rename(e.path, to)
                p.selected.clear()
                Transfers.changed.tryEmit(src.id)
            } catch (x: Exception) { msg(friendlyMsg(x)) }
        }
    }

    fun create(p: Pane, name: String, folder: Boolean) {
        dialog = null
        val n = validName(name) ?: return
        val src = src(p) ?: return
        val dir = p.loc?.path ?: return
        viewModelScope.launch {
            try {
                val path = joinPath(dir, n)
                if (src.stat(path) != null) { msg("„$n” już istnieje"); return@launch }
                if (folder) src.mkdir(path) else src.createFile(path)
                Transfers.changed.tryEmit(src.id)
            } catch (x: Exception) { msg(friendlyMsg(x)) }
        }
    }

    fun bookmark(p: Pane) {
        val loc = p.loc ?: return
        val label = loc.path.substringAfterLast('/').ifEmpty { "/" }
        Bookmarks.add(Bookmark(label, loc.sourceId, loc.path))
        msg("Dodano „$label” do zakładek")
    }

    /** Rozmiar i liczba plików (rekurencyjnie). */
    suspend fun measure(sourceId: String, items: List<Entry>): Pair<Long, Int> {
        val src = Sources.get(sourceId) ?: return 0L to 0
        suspend fun walk(e: Entry): Pair<Long, Int> {
            if (!e.isDir) return e.size to 1
            var b = 0L
            var f = 0
            for (c in src.list(e.path)) { val (x, y) = walk(c); b += x; f += y }
            return b to f
        }
        var b = 0L
        var f = 0
        for (e in items) { val (x, y) = walk(e); b += x; f += y }
        return b to f
    }

    // ───────────── komputery ─────────────

    fun saveServer(s: Server) {
        val old = Servers.get(s.id)
        Servers.upsert(s)
        Sources.reset(s.id)
        panes.filter { it.loc?.sourceId == s.sourceId }.forEach { load(it) }
        if (old == null) {
            // nowy komputer → od razu otwórz go w drugim panelu
            val target = panes.firstOrNull { it.loc?.sourceId?.startsWith("srv:") != true && it.index != active } ?: other(panes[active])
            navigate(target, Loc(s.sourceId, s.startPath))
        }
    }

    fun deleteServer(s: Server) {
        Sources.reset(s.id)
        Servers.remove(s.id)
        panes.filter { it.loc?.sourceId == s.sourceId }.forEach { navigate(it, Loc(LocalSource.id, LocalSource.root), push = false) }
    }

    fun forgetHostKey(s: Server) {
        Servers.update(s.id) { it.copy(hostKey = "") }
        Sources.reset(s.id)
        msg("Klucz serwera zapomniany – zostanie zapamiętany przy najbliższym połączeniu")
    }

    fun testServer(s: Server, done: (String?) -> Unit) {
        viewModelScope.launch {
            val r = try {
                val src = Sources.get(s.sourceId) as? SftpSource ?: throw IOException("Najpierw zapisz połączenie")
                val home = src.home()
                src.list(home)
                null
            } catch (e: Exception) { friendlyMsg(e) }
            done(r)
        }
    }

    /** Loguje się (np. hasłem), dopisuje klucz telefonu na komputerze i przechodzi na logowanie kluczem. */
    fun installPhoneKey(s: Server, done: (String?) -> Unit) {
        viewModelScope.launch {
            val r = try {
                val src = Sources.get(s.sourceId) as? SftpSource ?: throw IOException("Najpierw zapisz połączenie")
                val pub = withContext(Dispatchers.Default) { AppKey.publicKey(ctx) }
                src.installKey(pub)
                val before = Servers.get(s.id) ?: throw IOException("Brak połączenia")
                Servers.upsert(before.copy(auth = Auth.APP_KEY, pass = ""))
                Sources.reset(s.id)
                // sprawdzenie, czy logowanie kluczem działa – jeśli nie, wracamy do hasła
                try {
                    (Sources.get(s.sourceId) as SftpSource).home()
                } catch (e: Exception) {
                    Servers.upsert(before)
                    Sources.reset(s.id)
                    throw IOException("Klucz zapisany, ale komputer go nie przyjął – zostaję przy haśle. (${friendlyMsg(e)})")
                }
                null
            } catch (e: Exception) { friendlyMsg(e) }
            done(r)
        }
    }

    fun connState(sourceId: String): SshConn? = (Sources.get(sourceId) as? SftpSource)?.conn
}
