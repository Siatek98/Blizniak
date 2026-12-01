package pl.blizniak

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
fun ImageViewer(vm: ExplorerVm, v: Viewer.Images) {
    BackHandler { vm.viewer = null }
    val pager = rememberPagerState(initialPage = v.start) { v.items.size }
    var chrome by remember { mutableStateOf(true) }
    val src = Sources.get(v.sourceId)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { v.items[it].path }) { i ->
            ZoomImage(imageModel(v.sourceId, v.items[i])) { chrome = !chrome }
        }
        if (chrome) Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .55f)).statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val e = v.items.getOrNull(pager.currentPage)
            IconButton(onClick = { vm.viewer = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zamknij", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(e?.name ?: "", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${pager.currentPage + 1} / ${v.items.size}" + (e?.let { " · " + fmtSize(it.size) } ?: ""), color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
            }
            if (e != null && src != null) {
                IconButton(onClick = { vm.share(v.sourceId, listOf(e)) }) { Icon(Icons.Rounded.Share, "Udostępnij", tint = Color.White) }
                IconButton(onClick = { vm.openExternal(src, e, chooser = true) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Otwórz za pomocą", tint = Color.White) }
            }
        }
    }
}

@Composable
private fun ZoomImage(model: Any, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var loading by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            onSuccess = { loading = false },
            onError = { loading = false },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onTap() },
                        onDoubleTap = { if (scale > 1.05f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f }
                    )
                }
                .pointerInput(Unit) {
                    // szczypanie i przesuwanie powiększonego zdjęcia; bez powiększenia przesunięcie przewija galerię
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val ev = awaitPointerEvent()
                            val multi = ev.changes.count { it.pressed } > 1
                            if (multi || scale > 1.01f) {
                                scale = (scale * ev.calculateZoom()).coerceIn(1f, 8f)
                                offset = if (scale <= 1.01f) Offset.Zero else offset + ev.calculatePan()
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                    }
                }
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offset.x; translationY = offset.y
                }
        )
        if (loading) CircularProgressIndicator(color = Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextViewer(vm: ExplorerVm, v: Viewer.Text) {
    var text by remember { mutableStateOf<String?>(null) }
    var orig by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var wrap by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var askClose by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dirty = text != null && text != orig

    LaunchedEffect(v) {
        try {
            val t = vm.readText(v); text = t; orig = t
        } catch (e: Exception) { err = friendlyMsg(e) }
    }
    fun save(then: () -> Unit = {}) {
        val t = text ?: return
        saving = true
        scope.launch {
            try { vm.writeText(v, t); orig = t; vm.msg("Zapisano „${v.e.name}”"); then() } catch (e: Exception) { vm.msg("Nie zapisano: ${friendlyMsg(e)}") }
            saving = false
        }
    }
    BackHandler { if (dirty) askClose = true else vm.viewer = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(v.e.name + if (dirty) " •" else "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Sources.title(v.sourceId) + " · " + parentPath(v.e.path), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = { if (dirty) askClose = true else vm.viewer = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zamknij") } },
                actions = {
                    IconButton(onClick = { wrap = !wrap }) { Icon(Icons.AutoMirrored.Rounded.WrapText, "Zawijanie", tint = if (wrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (saving) CircularProgressIndicator(Modifier.padding(12.dp).padding(2.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = { save() }, enabled = dirty) { Icon(Icons.Rounded.Save, "Zapisz") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val t = text
            when {
                err != null -> Text(err!!, Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
                t == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> {
                    val h = rememberScrollState()
                    BasicTextField(
                        value = t,
                        onValueChange = { text = it },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .then(if (wrap) Modifier else Modifier.horizontalScroll(h))
                            .padding(14.dp)
                    )
                }
            }
        }
    }

    if (askClose) AlertDialog(
        onDismissRequest = { askClose = false },
        title = { Text("Zapisać zmiany?") },
        text = { Text("Plik „${v.e.name}” został zmieniony.") },
        confirmButton = { Button(onClick = { askClose = false; save { vm.viewer = null } }) { Text("Zapisz") } },
        dismissButton = {
            Row {
                TextButton(onClick = { askClose = false; vm.viewer = null }) { Text("Odrzuć") }
                TextButton(onClick = { askClose = false }) { Text("Anuluj") }
            }
        },
    )
}
