package pl.blizniak

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val vm: ExplorerVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        setContent { BlizniakTheme { MainScreen(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.checkStorage()
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        vm.checkStorage()
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        val uris = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) vm.incoming(uris)
        i.action = null
    }
}

fun requestStorage(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 30) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        } catch (e: Exception) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    } else if (ctx is Activity) {
        ActivityCompat.requestPermissions(
            ctx, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1
        )
    }
}

// ───────────────────────────────── motyw ─────────────────────────────────

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB4FF),
    onPrimary = Color(0xFF002A62),
    primaryContainer = Color(0xFF23406E),
    onPrimaryContainer = Color(0xFFD8E2FF),
    secondary = Color(0xFF7FD8C6),
    secondaryContainer = Color(0xFF1F4A43),
    onSecondaryContainer = Color(0xFFCDEFE7),
    background = Color(0xFF101215),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF14171B),
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF242930),
    onSurfaceVariant = Color(0xFFA6ADB8),
    surfaceContainerLowest = Color(0xFF0C0E10),
    surfaceContainerLow = Color(0xFF15181C),
    surfaceContainer = Color(0xFF191C21),
    surfaceContainerHigh = Color(0xFF20242A),
    surfaceContainerHighest = Color(0xFF282D34),
    outlineVariant = Color(0xFF2E333B),
    error = Color(0xFFFF8A80),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E5BCC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4FF),
    onPrimaryContainer = Color(0xFF0B1D4D),
    secondary = Color(0xFF1C7D6D),
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F4F7),
    surfaceContainer = Color(0xFFEEF0F4),
    surfaceContainerHigh = Color(0xFFE8EAEF),
    surfaceContainerHighest = Color(0xFFE1E4EA),
    onSurfaceVariant = Color(0xFF5A616C),
)

@Composable
fun BlizniakTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}

// ───────────────────────────────── ekran główny ─────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: ExplorerVm) {
    val conf = LocalConfiguration.current
    // poziomo (tablet lub telefon) → dwa panele obok siebie; pionowo → jeden panel + zakładki
    val wide = conf.orientation == Configuration.ORIENTATION_LANDSCAPE && conf.screenWidthDp >= 560
    SideEffect { wideLayout = wide }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackHost = remember { SnackbarHostState() }
    val p = vm.panes[vm.active]

    LaunchedEffect(Unit) { vm.snack.collect { snackHost.currentSnackbarData?.dismiss(); snackHost.showSnackbar(it) } }
    vm.drag.visiblePanes = if (wide) setOf(0, 1) else setOf(vm.active)

    BackHandler(enabled = vm.viewer == null && (drawer.isOpen || p.selected.isNotEmpty() || p.searching || vm.canGoBack(p))) {
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            p.selected.isNotEmpty() -> vm.clearSelection(p)
            p.searching -> { p.searching = false; p.filter = "" }
            else -> vm.goBack(p)
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = !vm.drag.active,
            drawerContent = { DrawerContent(vm) { scope.launch { drawer.close() } } }
        ) {
            Scaffold(
                topBar = {
                    Column {
                        if (p.selected.isNotEmpty()) SelectionBar(vm, p)
                        else TopAppBar(
                            title = { Text("Bliźniak", fontWeight = FontWeight.SemiBold) },
                            navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Rounded.Menu, "Menu") } },
                            actions = { TopActions(vm) },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        )
                        if (!wide) PaneTabs(vm)
                    }
                },
                bottomBar = { BottomArea(vm) },
                snackbarHost = { SnackbarHost(snackHost) },
                floatingActionButton = { if (p.selected.isEmpty() && vm.clip == null) Fab(vm) },
                containerColor = MaterialTheme.colorScheme.background,
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    if (wide) Row(Modifier.fillMaxSize()) {
                        PaneView(vm, vm.panes[0], highlight = vm.active == 0, visible = true, modifier = Modifier.weight(1f).fillMaxHeight())
                        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                        PaneView(vm, vm.panes[1], highlight = vm.active == 1, visible = true, modifier = Modifier.weight(1f).fillMaxHeight())
                    } else BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                        val w = constraints.maxWidth.toFloat()
                        val shift by animateFloatAsState(vm.active.toFloat(), label = "pane")
                        vm.panes.forEach { pane ->
                            // oba panele zostają w pamięci (przeciąganie między nimi działa także pionowo)
                            PaneView(
                                vm, pane, highlight = false, visible = vm.active == pane.index,
                                modifier = Modifier.fillMaxSize().graphicsLayer { translationX = (pane.index - shift) * w }
                            )
                        }
                    }
                }
            }
        }
        DragGhost(vm)
        Dialogs(vm)
        when (val v = vm.viewer) {
            is Viewer.Images -> ImageViewer(vm, v)
            is Viewer.Text -> TextViewer(vm, v)
            null -> {}
        }
    }
}

@Composable
private fun TopActions(vm: ExplorerVm) {
    val jobs by Transfers.jobs.collectAsState()
    val running = jobs.count { it.state == JobState.RUNNING }
    IconButton(onClick = {
        val a = vm.panes[0].loc
        val b = vm.panes[1].loc
        if (a != null && b != null) {
            vm.navigate(vm.panes[0], b); vm.navigate(vm.panes[1], a)
        }
    }) { Icon(if (wideLayout) Icons.Rounded.SwapHoriz else Icons.Rounded.SwapVert, "Zamień panele") }
    IconButton(onClick = { vm.dialog = Dlg.Jobs }) {
        BadgedBox(badge = { if (running > 0) Badge { Text("$running") } }) {
            Icon(Icons.Rounded.Download, "Transfery")
        }
    }
}

@Composable
private fun PaneTabs(vm: ExplorerVm) {
    val drag = vm.drag
    TabRow(
        selectedTabIndex = vm.active,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        vm.panes.forEach { pane ->
            val key = "t:${pane.index}"
            val hovering = drag.active && drag.hover?.key == key
            LaunchedEffect(hovering) {
                // przeciąganie na zakładkę drugiego panelu → przełącz panel, upuść w nim
                if (hovering) { delay(450); if (drag.hover?.key == key) vm.active = pane.index }
            }
            val loc = pane.loc
            Tab(
                selected = vm.active == pane.index,
                onClick = { vm.active = pane.index },
                modifier = Modifier
                    .onGloballyPositioned { drag.targets[key] = DropTarget(key, TargetType.TAB, pane.index, null, it.boundsInRoot()) }
                    .background(if (hovering) MaterialTheme.colorScheme.primary.copy(alpha = .25f) else Color.Transparent),
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(sourceIcon(loc?.sourceId), null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            (loc?.let { Sources.title(it.sourceId) } ?: "—") + " · " +
                                (loc?.let { crumbs(it).last().first } ?: ""),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(vm: ExplorerVm, p: Pane) {
    val sel = vm.selection(p)
    val sid = p.loc?.sourceId ?: ""
    var more by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text("${sel.size} zaznaczone", fontWeight = FontWeight.SemiBold) },
        navigationIcon = { IconButton(onClick = { vm.clearSelection(p) }) { Icon(Icons.Rounded.Close, "Anuluj") } },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        actions = {
            IconButton(onClick = { vm.copyToClip(p, sel, cut = false) }) { Icon(Icons.Rounded.ContentCopy, "Kopiuj") }
            IconButton(onClick = { vm.copyToClip(p, sel, cut = true) }) { Icon(Icons.Rounded.ContentCut, "Wytnij") }
            IconButton(onClick = { vm.share(sid, sel) }) { Icon(Icons.Rounded.Share, "Udostępnij") }
            IconButton(onClick = { vm.askDelete(p, sel) }) { Icon(Icons.Rounded.Delete, "Usuń") }
            Box {
                IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, "Więcej") }
                DropdownMenu(more, onDismissRequest = { more = false }) {
                    fun act(f: () -> Unit) { more = false; f() }
                    DropdownMenuItem(text = { Text("Kopiuj do drugiego panelu") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                        onClick = { act { vm.toOther(p, sel, move = false) } })
                    DropdownMenuItem(text = { Text("Przenieś do drugiego panelu") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) },
                        onClick = { act { vm.toOther(p, sel, move = true) } })
                    if (sel.size == 1) DropdownMenuItem(text = { Text("Zmień nazwę") }, leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                        onClick = { act { vm.dialog = Dlg.Rename(p.index, sel[0]) } })
                    DropdownMenuItem(text = { Text("Zaznacz wszystko") }, leadingIcon = { Icon(Icons.Rounded.SelectAll, null) },
                        onClick = { act { vm.selectAll(p) } })
                    DropdownMenuItem(text = { Text("Odwróć zaznaczenie") }, leadingIcon = { Icon(Icons.Rounded.SwapVert, null) },
                        onClick = { act { vm.invertSelection(p) } })
                    DropdownMenuItem(text = { Text("Właściwości") }, leadingIcon = { Icon(Icons.Rounded.Info, null) },
                        onClick = { act { vm.dialog = Dlg.Props(sid, sel) } })
                }
            }
        }
    )
}

@Composable
private fun Fab(vm: ExplorerVm) {
    var open by remember { mutableStateOf(false) }
    Box {
        FloatingActionButton(onClick = { open = true }, containerColor = MaterialTheme.colorScheme.primaryContainer) {
            Icon(Icons.Rounded.Add, "Nowy")
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Nowy folder") }, leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                onClick = { open = false; vm.dialog = Dlg.NewFolder(vm.active) })
            DropdownMenuItem(text = { Text("Nowy plik") }, leadingIcon = { Icon(Icons.Rounded.NoteAdd, null) },
                onClick = { open = false; vm.dialog = Dlg.NewFile(vm.active) })
        }
    }
}

// ───────────────────────── dolny pasek: schowek i transfery ─────────────────────────

@Composable
private fun BottomArea(vm: ExplorerVm) {
    val jobs by Transfers.jobs.collectAsState()
    val running = jobs.filter { it.state == JobState.RUNNING }
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding()) {
        AnimatedVisibility(running.isNotEmpty(), enter = expandVertically(), exit = shrinkVertically()) {
            Column {
                running.take(2).forEach { JobRow(it, compact = true) { vm.dialog = Dlg.Jobs } }
                if (running.size > 2) Text(
                    "+${running.size - 2} w kolejce", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
                )
            }
        }
        val c = vm.clip
        AnimatedVisibility(c != null, enter = expandVertically(), exit = shrinkVertically()) {
            if (c != null) Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (c.cut) Icons.Rounded.ContentCut else Icons.Rounded.ContentCopy, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (c.cut) "Wycięte: " else "Skopiowane: ") + if (c.items.size == 1) c.items[0].name else itemsLabel(c.items.size),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium
                    )
                    val dst = vm.panes[vm.active].loc
                    Text(
                        "z: ${Sources.title(c.sourceId)} → do: " + (dst?.let { Sources.title(it.sourceId) + " · " + it.path.substringAfterLast('/').ifEmpty { "/" } } ?: ""),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { vm.clip = null }) { Text("Anuluj") }
                FilledTonalButton(onClick = { vm.paste(vm.panes[vm.active]) }) {
                    Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Wklej tutaj")
                }
            }
        }
    }
}

@Composable
fun JobRow(j: JobInfo, compact: Boolean, onClick: (() -> Unit)? = null, onCancel: (() -> Unit)? = null) {
    Surface(onClick = { onClick?.invoke() }, color = Color.Transparent, enabled = onClick != null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(j.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                val right = when (j.state) {
                    JobState.RUNNING -> if (j.total > 0) "${(j.progress * 100).roundToInt()}%" else ""
                    JobState.DONE -> "Gotowe"
                    JobState.FAILED -> "Błąd"
                    JobState.CANCELLED -> "Anulowano"
                }
                Text(right, fontSize = 12.sp, color = if (j.state == JobState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (onCancel != null && j.state == JobState.RUNNING) IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, "Anuluj", Modifier.size(18.dp))
                }
            }
            if (j.state == JobState.RUNNING) {
                Spacer(Modifier.height(4.dp))
                if (j.indeterminate) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { j.progress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(3.dp))
                val detail = when {
                    j.phase.isNotEmpty() -> j.phase
                    j.total > 0 -> "${fmtSize(j.bytes)} / ${fmtSize(j.total)} · ${fmtSize(j.speed)}/s · ${j.current}"
                    else -> "${j.files}/${j.totalFiles} · ${j.current}"
                }
                Text(detail, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (j.error != null && !compact) {
                Text(j.error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

// ───────────────────────────── duszek przeciąganego pliku ─────────────────────────────

@Composable
private fun DragGhost(vm: ExplorerVm) {
    val drag = vm.drag
    if (!drag.active) return
    val e = drag.items.firstOrNull() ?: return
    val h = drag.hover
    val target = when {
        h == null -> "Upuść na panel albo folder"
        h.type == TargetType.FOLDER -> "do: " + (h.path?.substringAfterLast('/') ?: "")
        h.type == TargetType.TAB -> "przełączam na: " + (vm.panes[h.pane].loc?.let { Sources.title(it.sourceId) } ?: "")
        else -> "do: " + (vm.panes[h.pane].loc?.let { Sources.title(it.sourceId) + " · " + it.path.substringAfterLast('/').ifEmpty { "/" } } ?: "")
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 14.dp,
        tonalElevation = 6.dp,
        modifier = Modifier
            .offset { IntOffset((drag.pos.x - 60.dp.toPx()).roundToInt(), (drag.pos.y - 96.dp.toPx()).roundToInt()) }
            .widthIn(max = 280.dp)
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            EntryIcon(drag.srcId, e, selected = false, size = 38)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(if (drag.items.size == 1) e.name else itemsLabel(drag.items.size), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(target, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                    color = if (h != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ───────────────────────────────── szuflada ─────────────────────────────────

@Composable
private fun DrawerContent(vm: ExplorerVm, close: () -> Unit) {
    val servers by Servers.list.collectAsState()
    val bms by Bookmarks.list.collectAsState()
    fun go(loc: Loc) { vm.go(loc); close() }
    val root = LocalSource.root
    val quick = listOf(
        Triple("Pobrane", Icons.Rounded.Download, "Download"),
        Triple("Aparat", Icons.Rounded.PhotoCamera, "DCIM/Camera"),
        Triple("Obrazy", Icons.Rounded.PhotoLibrary, "Pictures"),
        Triple("Dokumenty", Icons.Rounded.Description, "Documents"),
        Triple("Muzyka", Icons.Rounded.LibraryMusic, "Music"),
        Triple("Filmy", Icons.Rounded.Movie, "Movies"),
    ).filter { File(root, it.third).exists() }

    ModalDrawerSheet(Modifier.width(310.dp), drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(start = 24.dp, top = 24.dp, end = 16.dp, bottom = 8.dp)) {
                    Text("Bliźniak", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Otwierasz w: panel ${vm.active + 1}" + if (wideLayout) (if (vm.active == 0) " (lewy)" else " (prawy)") else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item { Section("Ten telefon") }
            items(LocalSource.volumes()) { (label, path) ->
                val sub = runCatching { StatFs(path).let { "wolne ${fmtSize(it.availableBytes)} z ${fmtSize(it.totalBytes)}" } }.getOrDefault("")
                DrawerRow(if (label.startsWith("Karta")) Icons.Rounded.SdCard else Icons.Rounded.PhoneAndroid, label, sub) { go(Loc(LocalSource.id, path)) }
            }
            items(quick) { (label, icon, rel) -> DrawerRow(icon, label, null) { go(Loc(LocalSource.id, "$root/$rel")) } }
            item { Section("Komputery") }
            items(servers) { s ->
                DrawerRow(
                    Icons.Rounded.Computer, s.name, "${s.user}@${s.lastHost.ifEmpty { s.hosts.firstOrNull() ?: "" }}",
                    trailing = { IconButton(onClick = { close(); vm.dialog = Dlg.EditServer(s) }) { Icon(Icons.Rounded.Settings, "Ustawienia") } }
                ) { go(Loc(s.sourceId, s.startPath)) }
            }
            item { DrawerRow(Icons.Rounded.Add, "Dodaj komputer", "SFTP przez Wi‑Fi lub WireGuard") { close(); vm.dialog = Dlg.EditServer(null) } }
            if (bms.isNotEmpty()) {
                item { Section("Zakładki") }
                items(bms) { b ->
                    DrawerRow(
                        Icons.Rounded.Bookmark, b.label, Sources.title(b.sourceId) + " · " + b.path,
                        trailing = { IconButton(onClick = { Bookmarks.remove(b) }) { Icon(Icons.Rounded.DeleteOutline, "Usuń zakładkę") } }
                    ) { go(Loc(b.sourceId, b.path)) }
                }
            }
            item { Section("Inne") }
            item { DrawerRow(Icons.Rounded.Download, "Transfery", null) { close(); vm.dialog = Dlg.Jobs } }
            item { DrawerRow(Icons.Rounded.Key, "Klucz SSH telefonu", "do logowania bez hasła") { close(); vm.dialog = Dlg.PhoneKey } }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun Section(t: String) {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 28.dp, top = 6.dp, bottom = 4.dp))
}

@Composable
private fun DrawerRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    sub: String?,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    NavigationDrawerItem(
        label = {
            Column {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!sub.isNullOrEmpty()) Text(sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        icon = { Icon(icon, null) },
        badge = trailing,
        selected = false,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 12.dp).height(if (sub.isNullOrEmpty()) 48.dp else 56.dp),
    )
}

