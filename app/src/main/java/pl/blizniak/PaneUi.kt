package pl.blizniak

import android.os.FileObserver
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.io.File

// ───────────────────────── gesty: stuknięcie / przytrzymanie / przeciąganie ─────────────────────────

/**
 * Jeden detektor dla wiersza: stuknięcie, przytrzymanie (zaznaczenie) i przeciąganie po przytrzymaniu.
 * Zwykłe przewijanie listy działa jak zawsze – przeciąganie zaczyna się dopiero po przytrzymaniu.
 */
fun Modifier.fileGestures(
    key: Any,
    coords: () -> LayoutCoordinates?,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        val res = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var r = 0
            while (true) {
                val ev = awaitPointerEvent()
                val c = ev.changes.firstOrNull { it.id == down.id }
                if (c == null) { r = 2; break }
                if (c.changedToUp()) { r = if (c.isConsumed) 2 else 1; break }
                if (c.isConsumed || (c.position - down.position).getDistance() > slop) { r = 2; break }
            }
            r
        }
        if (res == 1) { onTap(); return@awaitEachGesture }
        if (res == 2) return@awaitEachGesture
        onLongPress()
        var dragging = false
        try {
            while (true) {
                val ev = awaitPointerEvent()
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (c.changedToUp()) { c.consume(); break }
                c.consume()
                val root = coords()?.takeIf { it.isAttached }?.localToRoot(c.position) ?: continue
                if (!dragging && (c.position - down.position).getDistance() > slop * 1.5f) {
                    dragging = true; onDragStart(root)
                }
                if (dragging) onDrag(root)
            }
            if (dragging) onDragEnd()
        } catch (e: CancellationException) {
            if (dragging) onDragCancel()
            throw e
        }
    }
}

@Composable
private fun Modifier.entryInteractions(vm: ExplorerVm, p: Pane, e: Entry): Modifier {
    val drag = vm.drag
    val haptic = LocalHapticFeedback.current
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val entry by rememberUpdatedState(e)
    val key = "f:${p.index}:${e.path}"
    DisposableEffect(key) { onDispose { drag.targets.remove(key) } }
    return this
        .onGloballyPositioned {
            holder[0] = it
            if (entry.isDir) drag.targets[key] = DropTarget(key, TargetType.FOLDER, p.index, entry.path, it.boundsInRoot())
        }
        .fileGestures(
            key = e.path,
            coords = { holder[0] },
            onTap = { vm.onTap(p, entry) },
            onLongPress = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.onLongPress(p, entry)
            },
            onDragStart = { at ->
                val items = if (p.selected.containsKey(entry.path)) vm.selection(p) else listOf(entry)
                drag.start(items, p.index, p.loc?.sourceId ?: "", at)
            },
            onDrag = { drag.update(it) },
            onDragEnd = { vm.onDrop() },
            onDragCancel = { drag.reset() },
        )
}

// ───────────────────────────────── panel ─────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
fun PaneView(vm: ExplorerVm, p: Pane, highlight: Boolean, visible: Boolean, modifier: Modifier = Modifier) {
    val drag = vm.drag
    val loc = p.loc
    val shown by remember(p) { derivedStateOf { p.visible() } }
    val paneKey = "p:${p.index}"
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lstate by lifecycle.currentStateFlow.collectAsState()
    val resumed = lstate.isAtLeast(Lifecycle.State.RESUMED)
    val isRemote = loc?.sourceId?.startsWith("srv:") == true

    DisposableEffect(paneKey) { onDispose { drag.targets.remove(paneKey) } }

    // ── na żywo: komputer – lekkie odpytywanie, telefon – FileObserver ──
    LaunchedEffect(loc, resumed, visible) {
        if (!isRemote || !resumed || !visible) return@LaunchedEffect
        while (isActive) {
            delay(2500)
            vm.load(p, silent = true)
        }
    }
    if (loc?.sourceId == LocalSource.id && resumed) {
        val path = loc.path
        DisposableEffect(path) {
            val ping = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
            val mask = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or FileObserver.MOVED_TO or
                FileObserver.CLOSE_WRITE or FileObserver.DELETE_SELF or FileObserver.ATTRIB
            @Suppress("DEPRECATION")
            val obs = if (android.os.Build.VERSION.SDK_INT >= 29) object : FileObserver(File(path), mask) {
                override fun onEvent(event: Int, f: String?) { ping.tryEmit(Unit) }
            } else object : FileObserver(path, mask) {
                override fun onEvent(event: Int, f: String?) { ping.tryEmit(Unit) }
            }
            obs.startWatching()
            val job = Transfers.scope.launch(Dispatchers.Main) { ping.debounce(400).collect { vm.load(p, silent = true) } }
            onDispose { obs.stopWatching(); job.cancel() }
        }
    }

    LaunchedEffect(p.entries) {
        val s = p.pendingScroll ?: return@LaunchedEffect
        if (p.entries.isEmpty()) return@LaunchedEffect
        p.pendingScroll = null
        runCatching { if (p.grid) p.gridState.scrollToItem(s) else p.list.scrollToItem(s) }
    }

    // ── przeciąganie: automatyczne przewijanie przy krawędzi i „sprężynowe” otwieranie folderu ──
    LaunchedEffect(drag.active) {
        while (drag.active) {
            val r = drag.targets[paneKey]?.rect
            val pos = drag.pos
            if (r != null && drag.srcPane != p.index && r.contains(pos)) {
                val edge = 90f
                val dy = when {
                    pos.y < r.top + edge -> -18f
                    pos.y > r.bottom - edge -> 18f
                    else -> 0f
                }
                if (dy != 0f) runCatching { if (p.grid) p.gridState.scrollBy(dy) else p.list.scrollBy(dy) }
            }
            delay(16)
        }
    }
    val hoverKey = drag.hover?.key
    LaunchedEffect(hoverKey) {
        val h = drag.hover ?: return@LaunchedEffect
        if (h.type == TargetType.FOLDER && h.pane == p.index && drag.srcPane != p.index && h.path != null) {
            delay(1000)
            if (drag.hover?.key == h.key && drag.active) {
                vm.navigate(p, Loc(p.loc!!.sourceId, h.path))
            }
        }
    }

    val paneHover = drag.active && drag.hover?.pane == p.index && drag.srcPane != p.index
    val borderColor by animateColorAsState(
        when {
            paneHover -> MaterialTheme.colorScheme.primary
            else -> Color.Transparent
        }, label = "b"
    )

    Column(
        modifier
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(p.index) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    vm.active = p.index
                }
            }
    ) {
        PaneHeader(vm, p, highlight)
        if (p.searching) SearchBar(p)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { drag.targets[paneKey] = DropTarget(paneKey, TargetType.PANE, p.index, null, it.boundsInRoot()) }
                .border(2.dp, borderColor, RoundedCornerShape(12.dp))
        ) {
            when {
                loc?.sourceId == LocalSource.id && !vm.storageOk -> PermissionCard()
                p.error != null && p.entries.isEmpty() -> ErrorView(vm, p)
                p.loading && p.entries.isEmpty() -> CenterBox { CircularProgressIndicator() }
                else -> PullToRefreshBox(
                    isRefreshing = p.loading && p.entries.isNotEmpty(),
                    onRefresh = { vm.load(p) },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (shown.isEmpty()) EmptyView(p)
                    else if (p.grid) LazyVerticalGrid(
                        columns = GridCells.Adaptive(108.dp),
                        state = p.gridState,
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(shown, key = { it.path }) { e -> EntryTile(vm, p, e) }
                    }
                    else LazyColumn(
                        state = p.list,
                        contentPadding = PaddingValues(bottom = 96.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(shown, key = { it.path }) { e -> EntryRow(vm, p, e) }
                    }
                }
            }
            if (p.loading && p.entries.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }

@Composable
private fun EmptyView(p: Pane) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f))
        Spacer(Modifier.height(12.dp))
        Text(
            if (p.filter.isNotBlank()) "Nic nie pasuje do „${p.filter}”" else "Pusty folder",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (p.filter.isBlank()) Text(
            "Upuść tu pliki przeciągnięte z drugiego panelu",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ErrorView(vm: ExplorerVm, p: Pane) {
    val remote = p.loc?.sourceId?.startsWith("srv:") == true
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(if (remote) Icons.Rounded.CloudOff else Icons.Rounded.FolderOff, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
        Text(p.error ?: "", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.load(p) }) { Text("Spróbuj ponownie") }
            if (remote) OutlinedButton(onClick = {
                Servers.get(p.loc!!.sourceId.removePrefix("srv:"))?.let { vm.dialog = Dlg.EditServer(it) }
            }) { Text("Ustawienia") }
            else if (vm.canGoBack(p)) OutlinedButton(onClick = { vm.goBack(p) }) { Text("Wstecz") }
        }
    }
}

@Composable
private fun PermissionCard() {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("Dostęp do plików telefonu", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "Bliźniak potrzebuje uprawnienia „Dostęp do wszystkich plików”, żeby przeglądać, kopiować i usuwać pliki na telefonie.",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = { requestStorage(ctx) }) { Text("Nadaj dostęp") }
    }
}

@Composable
private fun SearchBar(p: Pane) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    TextField(
        value = p.filter,
        onValueChange = { p.filter = it },
        placeholder = { Text("Filtruj w tym folderze…") },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { IconButton(onClick = { p.filter = ""; p.searching = false }) { Icon(Icons.Rounded.Close, "Zamknij") } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).focusRequester(fr)
    )
}

// ───────────────────────────── nagłówek panelu ─────────────────────────────

fun sourceIcon(sourceId: String?): ImageVector = if (sourceId?.startsWith("srv:") == true) Icons.Rounded.Computer else Icons.Rounded.PhoneAndroid

fun crumbs(loc: Loc): List<Pair<String, String>> {
    val path = loc.path
    val out = mutableListOf<Pair<String, String>>()
    var base = "/"
    if (loc.sourceId == LocalSource.id) {
        LocalSource.volumes().firstOrNull { path == it.second || path.startsWith(it.second + "/") }?.let {
            base = it.second
            out += (if (it.first.startsWith("Pamięć")) "Pamięć" else it.first) to it.second
        }
    } else {
        val home = (Sources.get(loc.sourceId) as? SftpSource)?.homeCache
        if (home != null && (path == home || path.startsWith("$home/"))) { base = home; out += "~" to home }
    }
    if (out.isEmpty()) out += "/" to "/"
    val rest = path.removePrefix(base).trim('/')
    var cur = base
    if (rest.isNotEmpty()) for (seg in rest.split('/')) { cur = joinPath(cur, seg); out += seg to cur }
    return out
}

@Composable
private fun PaneHeader(vm: ExplorerVm, p: Pane, highlight: Boolean) {
    val loc = p.loc
    val bg by animateColorAsState(
        if (highlight) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f) else MaterialTheme.colorScheme.surfaceContainer,
        label = "h"
    )
    Row(
        Modifier.fillMaxWidth().height(52.dp).background(bg).padding(start = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { vm.goBack(p) }, enabled = vm.canGoBack(p)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Wstecz")
        }
        SourceChip(vm, p)
        if (loc != null) Breadcrumbs(vm, p, loc, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        IconButton(onClick = { p.searching = !p.searching; if (!p.searching) p.filter = "" }) { Icon(Icons.Rounded.Search, "Szukaj") }
        PaneMenu(vm, p)
    }
}

@Composable
private fun SourceChip(vm: ExplorerVm, p: Pane) {
    var open by remember { mutableStateOf(false) }
    val servers by Servers.list.collectAsState()
    val loc = p.loc
    val conn = loc?.let { vm.connState(it.sourceId) }
    Box {
        Surface(
            onClick = { open = true },
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.padding(end = 4.dp)
        ) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Icon(sourceIcon(loc?.sourceId), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    if (conn != null) Box(
                        Modifier.align(Alignment.BottomEnd).size(8.dp).clip(CircleShape)
                            .background(if (conn.connected && p.error == null) Color(0xFF3DDC84) else MaterialTheme.colorScheme.error)
                    )
                }
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Text("Pokaż w tym panelu", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            LocalSource.volumes().forEach { (label, path) ->
                DropdownMenuItem(
                    text = { Text(if (label.startsWith("Pamięć")) "Telefon" else label) },
                    leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, null) },
                    onClick = { open = false; vm.navigate(p, Loc(LocalSource.id, path)) })
            }
            servers.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.name) },
                    leadingIcon = { Icon(Icons.Rounded.Computer, null) },
                    onClick = { open = false; vm.openSource(p, s.sourceId) })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Dodaj komputer…") }, leadingIcon = { Icon(Icons.Rounded.Link, null) },
                onClick = { open = false; vm.dialog = Dlg.EditServer(null) })
        }
    }
}

@Composable
private fun Breadcrumbs(vm: ExplorerVm, p: Pane, loc: Loc, modifier: Modifier) {
    val cs = remember(loc, (Sources.get(loc.sourceId) as? SftpSource)?.homeCache) { crumbs(loc) }
    val st = rememberLazyListState()
    LaunchedEffect(cs) { st.scrollToItem((cs.size - 1).coerceAtLeast(0)) }
    LazyRow(state = st, modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(cs) { i, (label, path) ->
            val last = i == cs.size - 1
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (i > 0) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
                Text(
                    label,
                    maxLines = 1,
                    fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !last) { vm.navigate(p, Loc(loc.sourceId, path)) }
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun PaneMenu(vm: ExplorerVm, p: Pane) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Więcej") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            fun close() { open = false }
            DropdownMenuItem(text = { Text("Nowy folder") }, leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                onClick = { close(); vm.dialog = Dlg.NewFolder(p.index) })
            DropdownMenuItem(text = { Text("Nowy plik") }, leadingIcon = { Icon(Icons.Rounded.NoteAdd, null) },
                onClick = { close(); vm.dialog = Dlg.NewFile(p.index) })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(if (p.grid) "Widok listy" else "Widok siatki") },
                leadingIcon = { Icon(if (p.grid) Icons.Rounded.ViewList else Icons.Rounded.GridView, null) },
                onClick = { close(); p.grid = !p.grid })
            SortBy.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text("Sortuj: ${s.label}" + if (p.sortBy == s) (if (p.desc) " ↓" else " ↑") else "") },
                    leadingIcon = { Icon(if (p.sortBy == s) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.Sort, null) },
                    onClick = { if (p.sortBy == s) p.desc = !p.desc else { p.sortBy = s; p.desc = s == SortBy.DATE || s == SortBy.SIZE } }
                )
            }
            DropdownMenuItem(text = { Text(if (p.showHidden) "Ukryj ukryte pliki" else "Pokaż ukryte pliki") },
                leadingIcon = { Icon(if (p.showHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) },
                onClick = { close(); p.showHidden = !p.showHidden })
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Zaznacz wszystko") }, leadingIcon = { Icon(Icons.Rounded.SelectAll, null) },
                onClick = { close(); vm.selectAll(p) })
            DropdownMenuItem(text = { Text("Otwórz ten folder w drugim panelu") }, leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) },
                onClick = { close(); p.loc?.let { vm.navigate(vm.other(p), it) } })
            DropdownMenuItem(text = { Text("Dodaj do zakładek") }, leadingIcon = { Icon(Icons.Rounded.BookmarkAdd, null) },
                onClick = { close(); vm.bookmark(p) })
            DropdownMenuItem(text = { Text("Odśwież") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                onClick = { close(); vm.load(p) })
        }
    }
}

// ───────────────────────────── wiersz i kafelek ─────────────────────────────

@Composable
fun EntryIcon(sourceId: String, e: Entry, selected: Boolean, size: Int = 42) {
    val k = kindOf(e)
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        when {
            k == Kind.IMAGE && (sourceId == LocalSource.id || e.size <= RemoteCache.THUMB_LIMIT) -> {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(k.color.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                    Icon(k.icon, null, tint = k.color, modifier = Modifier.size((size * .5f).dp))
                    AsyncImage(
                        model = imageModel(sourceId, e),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            k == Kind.FOLDER -> Icon(k.icon, null, tint = k.color, modifier = Modifier.size((size * .86f).dp))
            else -> Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(k.color.copy(alpha = .16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(k.icon, null, tint = k.color, modifier = Modifier.size((size * .55f).dp))
            }
        }
        if (selected) Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary) }
    }
}

private fun subtitle(e: Entry): String = buildString {
    if (e.isDir) append("Folder") else append(fmtSize(e.size))
    val d = fmtDate(e.mtime)
    if (d.isNotEmpty()) append(" · ").append(d)
    if (e.isLink) append(" · skrót")
}

@Composable
private fun rowBg(vm: ExplorerVm, p: Pane, e: Entry, selected: Boolean): Color {
    val hover = vm.drag.active && vm.drag.hover?.key == "f:${p.index}:${e.path}"
    val c = when {
        hover -> MaterialTheme.colorScheme.primary.copy(alpha = .28f)
        selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = .7f)
        else -> Color.Transparent
    }
    return animateColorAsState(c, label = "row").value
}

@Composable
fun EntryRow(vm: ExplorerVm, p: Pane, e: Entry) {
    val selected = p.selected.containsKey(e.path)
    val sid = p.loc?.sourceId ?: ""
    val dragged = vm.drag.active && vm.drag.srcPane == p.index && vm.drag.items.any { it.path == e.path }
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg(vm, p, e, selected))
            .entryInteractions(vm, p, e)
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.alpha(if (dragged) .35f else 1f)) { EntryIcon(sid, e, selected) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                e.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (e.hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp, fontWeight = FontWeight.Medium
            )
            Text(subtitle(e), maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ItemMenuButton(vm, p, e)
    }
}

@Composable
fun EntryTile(vm: ExplorerVm, p: Pane, e: Entry) {
    val selected = p.selected.containsKey(e.path)
    val sid = p.loc?.sourceId ?: ""
    Column(
        Modifier
            .padding(4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg(vm, p, e, selected))
            .entryInteractions(vm, p, e)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            EntryIcon(sid, e, selected, size = 92)
            Box(Modifier.align(Alignment.TopEnd)) { ItemMenuButton(vm, p, e, small = true) }
        }
        Spacer(Modifier.height(4.dp))
        Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 15.sp)
    }
}

/** Trzy kropki przy każdym elemencie – wszystkie operacje na jednym pliku. */
@Composable
private fun ItemMenuButton(vm: ExplorerVm, p: Pane, e: Entry, small: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val other = vm.other(p)
    val otherName = other.loc?.let { Sources.title(it.sourceId) + " · " + it.path.substringAfterLast('/').ifEmpty { "/" } } ?: "drugi panel"
    Box {
        IconButton(onClick = { open = true }, modifier = if (small) Modifier.size(32.dp) else Modifier) {
            Icon(Icons.Rounded.MoreVert, "Opcje", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            fun act(f: () -> Unit) { open = false; f() }
            val sid = p.loc?.sourceId ?: return@DropdownMenu
            val src = Sources.get(sid) ?: return@DropdownMenu
            Text(e.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).width(220.dp))
            HorizontalDivider()
            if (e.isDir) {
                DropdownMenuItem(text = { Text("Otwórz") }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) }, onClick = { act { vm.open(p, e) } })
                DropdownMenuItem(text = { Text("Otwórz w drugim panelu") }, leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) },
                    onClick = { act { vm.navigate(other, Loc(sid, e.path)); if (!isWide(vm)) vm.active = other.index } })
            } else {
                DropdownMenuItem(text = { Text("Otwórz") }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) }, onClick = { act { vm.open(p, e) } })
                DropdownMenuItem(text = { Text("Otwórz za pomocą…") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                    onClick = { act { vm.openExternal(src, e, chooser = true) } })
                if (isTextual(e)) DropdownMenuItem(text = { Text("Edytuj jako tekst") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                    onClick = { act { vm.viewer = Viewer.Text(sid, e) } })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Kopiuj do: $otherName", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = { act { vm.toOther(p, listOf(e), move = false) } })
            DropdownMenuItem(text = { Text("Przenieś do: $otherName", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) }, onClick = { act { vm.toOther(p, listOf(e), move = true) } })
            DropdownMenuItem(text = { Text("Kopiuj") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = { act { vm.copyToClip(p, listOf(e), cut = false) } })
            DropdownMenuItem(text = { Text("Wytnij") }, leadingIcon = { Icon(Icons.Rounded.ContentCut, null) }, onClick = { act { vm.copyToClip(p, listOf(e), cut = true) } })
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Zmień nazwę") }, leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) }, onClick = { act { vm.dialog = Dlg.Rename(p.index, e) } })
            if (!e.isDir) DropdownMenuItem(text = { Text("Udostępnij") }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { act { vm.share(sid, listOf(e)) } })
            DropdownMenuItem(text = { Text("Zaznacz") }, leadingIcon = { Icon(Icons.Rounded.Check, null) }, onClick = { act { vm.toggle(p, e) } })
            DropdownMenuItem(text = { Text("Właściwości") }, leadingIcon = { Icon(Icons.Rounded.Info, null) }, onClick = { act { vm.dialog = Dlg.Props(sid, listOf(e)) } })
            DropdownMenuItem(
                text = { Text("Usuń", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { act { vm.askDelete(p, listOf(e)) } })
        }
    }
}

var wideLayout by mutableStateOf(false)
fun isWide(@Suppress("UNUSED_PARAMETER") vm: ExplorerVm) = wideLayout
