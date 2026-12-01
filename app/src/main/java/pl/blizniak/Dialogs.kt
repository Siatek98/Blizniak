package pl.blizniak

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Dialogs(vm: ExplorerVm) {
    val close = { vm.dialog = null }
    when (val d = vm.dialog) {
        null -> {}
        is Dlg.NewFolder -> NameDialog("Nowy folder", "", "Utwórz", close) { vm.create(vm.panes[d.pane], it, folder = true) }
        is Dlg.NewFile -> NameDialog("Nowy plik", "nowy.txt", "Utwórz", close) { vm.create(vm.panes[d.pane], it, folder = false) }
        is Dlg.Rename -> NameDialog("Zmień nazwę", d.e.name, "Zmień", close, selectBase = !d.e.isDir) { vm.rename(vm.panes[d.pane], d.e, it) }
        is Dlg.Delete -> DeleteDialog(vm, d)
        is Dlg.Props -> PropsDialog(vm, d)
        is Dlg.Conflicts -> ConflictDialog(vm, d)
        is Dlg.Drop -> DropDialog(vm, d)
        is Dlg.EditServer -> ServerDialog(vm, d.server)
        Dlg.PhoneKey -> PhoneKeyDialog(vm)
        Dlg.Jobs -> JobsSheet(vm)
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    selectBase: Boolean = false,
    onOk: (String) -> Unit,
) {
    val end = if (selectBase && initial.lastIndexOf('.') > 0) initial.lastIndexOf('.') else initial.length
    var v by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, end))) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = v, onValueChange = { v = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(fr)
            )
        },
        confirmButton = { Button(onClick = { onOk(v.text) }, enabled = v.text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } },
    )
}

@Composable
private fun DeleteDialog(vm: ExplorerVm, d: Dlg.Delete) {
    val remote = d.sourceId.startsWith("srv:")
    AlertDialog(
        onDismissRequest = { vm.dialog = null },
        title = { Text("Usunąć " + if (d.items.size == 1) "„${d.items[0].name}”?" else itemsLabel(d.items.size) + "?") },
        text = {
            Column {
                if (d.items.size > 1) d.items.take(6).forEach {
                    Text("• " + it.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                }
                if (d.items.size > 6) Text("… i ${d.items.size - 6} więcej", fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    (if (remote) "Pliki zostaną usunięte z komputera „${Sources.title(d.sourceId)}”" else "Pliki zostaną usunięte z telefonu") +
                        " na stałe – bez kosza. Tej operacji nie można cofnąć.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { vm.delete(d) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
            ) { Text("Usuń") }
        },
        dismissButton = { TextButton(onClick = { vm.dialog = null }) { Text("Anuluj") } },
    )
}

@Composable
private fun PropsDialog(vm: ExplorerVm, d: Dlg.Props) {
    var measured by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val one = d.items.singleOrNull()
    LaunchedEffect(d) {
        try { measured = vm.measure(d.sourceId, d.items) } catch (e: Exception) { err = friendlyMsg(e) }
    }
    AlertDialog(
        onDismissRequest = { vm.dialog = null },
        title = { Text(one?.name ?: itemsLabel(d.items.size), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Prop("Miejsce", Sources.title(d.sourceId) + " · " + parentPath(d.items.first().path))
                    if (one != null) {
                        Prop("Typ", if (one.isDir) "Folder" else (mimeOf(one.name).takeIf { it != "*/*" } ?: one.ext.uppercase().ifEmpty { "Plik" }))
                        Prop("Zmieniono", fmtDateFull(one.mtime))
                        if (one.perms.isNotEmpty()) Prop("Uprawnienia", one.perms)
                        if (one.isLink) Prop("Skrót", "tak (dowiązanie symboliczne)")
                    }
                    val m = measured
                    Prop(
                        "Rozmiar",
                        when {
                            err != null -> err!!
                            m == null -> "liczę…"
                            else -> "${fmtSize(m.first)} (${"%,d".format(m.first).replace(',', ' ')} B) · ${plural(m.second, "plik", "pliki", "plików")}"
                        }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.dialog = null }) { Text("Zamknij") } },
    )
}

@Composable
private fun Prop(k: String, v: String) {
    Column {
        Text(k, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, fontSize = 14.sp)
    }
}

@Composable
private fun ConflictDialog(vm: ExplorerVm, d: Dlg.Conflicts) {
    AlertDialog(
        onDismissRequest = { vm.dialog = null },
        title = { Text(if (d.conflicts.size == 1) "„${d.conflicts[0].name}” już istnieje" else "${itemsLabel(d.conflicts.size)} już istnieje") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("W folderze docelowym są elementy o tych samych nazwach. Co zrobić?", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Button(onClick = { vm.resolveConflicts(d, Conflict.KEEP_BOTH) }, Modifier.fillMaxWidth()) { Text("Zachowaj oba (dodaj numer)") }
                OutlinedButton(onClick = { vm.resolveConflicts(d, Conflict.OVERWRITE) }, Modifier.fillMaxWidth()) { Text("Zastąp (foldery zostaną scalone)") }
                OutlinedButton(onClick = { vm.resolveConflicts(d, Conflict.SKIP) }, Modifier.fillMaxWidth()) { Text("Pomiń istniejące") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { vm.dialog = null }) { Text("Anuluj") } },
    )
}

@Composable
private fun DropDialog(vm: ExplorerVm, d: Dlg.Drop) {
    val what = if (d.items.size == 1) "„${d.items[0].name}”" else itemsLabel(d.items.size)
    val where = Sources.title(d.dst.sourceId) + " · " + d.dst.path.substringAfterLast('/').ifEmpty { "/" }
    fun go(move: Boolean) { vm.dialog = null; vm.transfer(d.items, d.srcId, d.dst, move) }
    AlertDialog(
        onDismissRequest = { vm.dialog = null },
        title = { Text(what, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Upuszczono w: $where", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                val copy: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Kopiuj tutaj") }
                }
                val move: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Przenieś tutaj") }
                }
                if (d.preferMove) {
                    Button(onClick = { go(true) }, Modifier.fillMaxWidth()) { move() }
                    OutlinedButton(onClick = { go(false) }, Modifier.fillMaxWidth()) { copy() }
                } else {
                    Button(onClick = { go(false) }, Modifier.fillMaxWidth()) { copy() }
                    OutlinedButton(onClick = { go(true) }, Modifier.fillMaxWidth()) { move() }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { vm.dialog = null }) { Text("Anuluj") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JobsSheet(vm: ExplorerVm) {
    val jobs by Transfers.jobs.collectAsState()
    ModalBottomSheet(onDismissRequest = { vm.dialog = null }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Transfery", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (jobs.any { it.state != JobState.RUNNING }) TextButton(onClick = { Transfers.clearFinished() }) { Text("Wyczyść zakończone") }
        }
        if (jobs.isEmpty()) Text(
            "Brak transferów. Kopiowanie i przenoszenie działa w tle – możesz wyjść z aplikacji.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)
        )
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            items(jobs.reversed(), key = { it.id }) { j -> JobRow(j, compact = false, onCancel = { Transfers.cancel(j.id) }) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PhoneKeyDialog(vm: ExplorerVm) {
    var pub by remember { mutableStateOf<String?>(null) }
    val cb = LocalClipboardManager.current
    LaunchedEffect(Unit) { pub = withContext(Dispatchers.Default) { runCatching { AppKey.publicKey(App.ctx) }.getOrElse { android.util.Log.e("Blizniak", "keygen", it); "Błąd: ${friendlyMsg(it)}" } } }
    AlertDialog(
        onDismissRequest = { vm.dialog = null },
        title = { Text("Klucz SSH telefonu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Najprościej: w ustawieniach komputera wybierz „Zainstaluj klucz telefonu” – aplikacja zaloguje się raz hasłem i dopisze klucz sama. " +
                        "Możesz też ręcznie dopisać tę linię do ~/.ssh/authorized_keys na komputerze.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(10.dp)) {
                    SelectionContainer {
                        Text(pub ?: "Generuję…", fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { pub?.let { cb.setText(AnnotatedString(it)); vm.msg("Skopiowano klucz publiczny") } }, enabled = pub != null) { Text("Kopiuj") }
        },
        dismissButton = { TextButton(onClick = { vm.dialog = null }) { Text("Zamknij") } },
    )
}

@Composable
private fun ServerDialog(vm: ExplorerVm, existing: Server?) {
    val isNew = existing == null
    val base = existing ?: Server(
        hosts = Server.parseHosts(BuildConfig.DEFAULT_HOSTS),
        user = BuildConfig.DEFAULT_USER,
    )
    var name by remember { mutableStateOf(base.name) }
    var hosts by remember { mutableStateOf(base.hosts.joinToString(", ")) }
    var port by remember { mutableStateOf(base.port.toString()) }
    var user by remember { mutableStateOf(base.user) }
    var auth by remember { mutableStateOf(base.auth) }
    var pass by remember { mutableStateOf(Secret.dec(base.pass)) }
    var showPass by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf(Secret.dec(base.key)) }
    var startPath by remember { mutableStateOf(base.startPath) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var saved by remember { mutableStateOf(!isNew) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun build() = (Servers.get(base.id) ?: base).copy(
        name = name.trim().ifEmpty { "Komputer" },
        hosts = Server.parseHosts(hosts),
        port = port.toIntOrNull() ?: 22,
        user = user.trim(),
        auth = auth,
        pass = if (auth == Auth.PASSWORD || pass.isNotEmpty()) Secret.enc(pass) else "",
        key = if (auth == Auth.OWN_KEY) Secret.enc(key) else "",
        startPath = startPath.trim(),
    )

    fun saveQuiet(): Server {
        val s = build()
        Servers.upsert(s); Sources.reset(s.id); saved = true
        return s
    }

    Dialog(onDismissRequest = { vm.dialog = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(16.dp).widthIn(max = 600.dp).heightIn(max = 720.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isNew) "Dodaj komputer" else "Połączenie: ${base.name}", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Bliźniak łączy się przez SFTP (serwer SSH na komputerze). Podaj kilka adresów oddzielonych przecinkami – " +
                        "np. adres w sieci domowej i adres WireGuard. Aplikacja użyje tego, który odpowie, więc działa w domu i poza nim.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(name, { name = it }, label = { Text("Nazwa") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(hosts, { hosts = it }, label = { Text("Adresy (Wi‑Fi, WireGuard…)") }, placeholder = { Text("192.168.1.10, 10.0.0.1") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(user, { user = it }, label = { Text("Użytkownik") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, modifier = Modifier.width(96.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Text("Logowanie", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(auth == Auth.PASSWORD, { auth = Auth.PASSWORD }, label = { Text("Hasło") })
                    FilterChip(auth == Auth.APP_KEY, { auth = Auth.APP_KEY }, label = { Text("Klucz telefonu") })
                    FilterChip(auth == Auth.OWN_KEY, { auth = Auth.OWN_KEY }, label = { Text("Własny klucz") })
                }
                if (auth == Auth.PASSWORD) OutlinedTextField(
                    pass, { pass = it }, label = { Text("Hasło") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPass = !showPass }) { Icon(if (showPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) }
                    }
                )
                if (auth == Auth.APP_KEY) Text(
                    "Telefon loguje się własnym kluczem (bez hasła). Klucz musi być dopisany na komputerze – użyj przycisku „Zainstaluj klucz telefonu” przy logowaniu hasłem albo skopiuj go z menu → Klucz SSH telefonu.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (auth == Auth.OWN_KEY) OutlinedTextField(
                    key, { key = it }, label = { Text("Klucz prywatny (cały plik, z liniami BEGIN/END)") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
                OutlinedTextField(startPath, { startPath = it }, label = { Text("Folder startowy (puste = katalog domowy)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                result?.let { (ok, m) ->
                    Surface(
                        color = if (ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(m, Modifier.padding(12.dp), fontSize = 13.sp, color = if (ok) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer) }
                }
                busy?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(it, fontSize = 13.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(enabled = busy == null, onClick = {
                        val s = saveQuiet()
                        busy = "Łączę…"; result = null
                        vm.testServer(s) { err ->
                            busy = null
                            result = if (err == null) true to "Połączenie działa ✓ (${Servers.get(s.id)?.lastHost})" else false to err
                        }
                    }) { Text("Testuj") }
                    if (auth == Auth.PASSWORD && pass.isNotEmpty()) OutlinedButton(enabled = busy == null, onClick = {
                        val s = saveQuiet()
                        busy = "Instaluję klucz telefonu na komputerze…"; result = null
                        vm.installPhoneKey(s) { err ->
                            busy = null
                            if (err == null) {
                                auth = Auth.APP_KEY; pass = ""
                                result = true to "Gotowe ✓ Telefon loguje się teraz kluczem – hasło zostało usunięte z telefonu."
                            } else result = false to err
                        }
                    }) { Text("Zainstaluj klucz telefonu", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (!isNew) {
                        TextButton(onClick = { confirmDelete = true }) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { vm.forgetHostKey(base) }) { Text("Zapomnij klucz serwera", fontSize = 12.sp) }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        if (isNew && saved) Servers.get(base.id)?.let { vm.deleteServer(it) }
                        vm.dialog = null
                    }) { Text("Anuluj") }
                    Button(onClick = {
                        val s = build()
                        if (s.hosts.isEmpty() || s.user.isEmpty()) { result = false to "Podaj adres i użytkownika"; return@Button }
                        vm.dialog = null
                        if (isNew) Servers.remove(s.id) // saveServer rozpozna nowe połączenie i otworzy je w panelu
                        vm.saveServer(s)
                    }) { Text("Zapisz") }
                }
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Usunąć połączenie „${base.name}”?") },
        text = { Text("Pliki na komputerze zostają nietknięte – usuwam tylko ustawienia połączenia z telefonu.") },
        confirmButton = { Button(onClick = { confirmDelete = false; vm.dialog = null; vm.deleteServer(base) }) { Text("Usuń") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Anuluj") } },
    )
}

