package pl.blizniak

import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

fun joinPath(dir: String, name: String) = if (dir.endsWith("/")) dir + name else "$dir/$name"
fun parentPath(p: String): String = p.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

/** Wspólny interfejs: pamięć telefonu, komputer przez SFTP, pliki udostępnione z innych aplikacji. */
interface FileSource {
    val id: String
    val title: String
    val remote: Boolean
    suspend fun home(): String
    suspend fun list(path: String): List<Entry>
    suspend fun stat(path: String): Entry?
    suspend fun mkdir(path: String)
    suspend fun createFile(path: String)
    suspend fun rename(from: String, to: String)
    suspend fun deleteOne(e: Entry)
    suspend fun deleteTree(e: Entry)
    /** Blokujące – wywoływać na Dispatchers.IO. */
    fun openRead(path: String): InputStream
    fun openWrite(path: String): OutputStream
    /** Szybka kopia w obrębie tego samego źródła (np. `cp -a` na komputerze). false = nieobsługiwane. */
    suspend fun fastCopy(src: String, dst: String, merge: Boolean): Boolean = false
    suspend fun setMtime(path: String, ms: Long) {}
    fun isRoot(path: String) = path == "/"
}

object Sources {
    private val remote = ConcurrentHashMap<String, SftpSource>()

    fun get(id: String): FileSource? = when {
        id == LocalSource.id -> LocalSource
        id == UriSource.id -> UriSource
        id.startsWith("srv:") -> {
            val sid = id.removePrefix("srv:")
            if (Servers.get(sid) == null) null else remote.getOrPut(sid) { SftpSource(sid) }
        }
        else -> null
    }

    fun reset(serverId: String) {
        remote.remove(serverId)?.conn?.close()
    }

    fun title(id: String) = get(id)?.title ?: "?"
}

// ───────────────────────────── Telefon ─────────────────────────────

object LocalSource : FileSource {
    override val id = "local"
    override val title = "Telefon"
    override val remote = false

    val root: String get() = Environment.getExternalStorageDirectory().absolutePath

    /** (etykieta, ścieżka) – pamięć wewnętrzna + karty SD / pendrive'y. */
    fun volumes(): List<Pair<String, String>> {
        val primary = root
        val out = mutableListOf("Pamięć wewnętrzna" to primary)
        runCatching {
            App.ctx.getExternalFilesDirs(null).filterNotNull()
                .map { it.absolutePath.substringBefore("/Android/data") }
                .filter { it != primary && File(it).exists() }
                .distinct()
                .forEach { out += "Karta SD" to it }
        }
        return out
    }

    override fun isRoot(path: String) = path == "/" || volumes().any { it.second == path }

    private fun File.toEntry() = Entry(
        name = name,
        path = absolutePath,
        isDir = isDirectory,
        size = if (isDirectory) 0 else length(),
        mtime = lastModified(),
        isLink = runCatching { canonicalPath != absolutePath }.getOrDefault(false),
    )

    override suspend fun home() = root

    override suspend fun list(path: String) = withContext(Dispatchers.IO) {
        val f = File(path)
        val arr = f.listFiles() ?: throw IOException(
            if (!f.exists()) "Folder nie istnieje" else if (!storageGranted(App.ctx)) "Brak uprawnień do plików" else "Brak dostępu do tego folderu"
        )
        arr.map { it.toEntry() }
    }

    override suspend fun stat(path: String) = withContext(Dispatchers.IO) {
        File(path).takeIf { it.exists() }?.toEntry()
    }

    override suspend fun mkdir(path: String) = withContext(Dispatchers.IO) {
        val f = File(path)
        if (!f.isDirectory && !f.mkdirs()) throw IOException("Nie mogę utworzyć folderu ${f.name}")
    }

    override suspend fun createFile(path: String) = withContext(Dispatchers.IO) {
        if (!File(path).createNewFile()) throw IOException("Nie mogę utworzyć pliku")
    }

    override suspend fun rename(from: String, to: String) = withContext(Dispatchers.IO) {
        if (!File(from).renameTo(File(to))) throw IOException("Nie udało się zmienić nazwy / przenieść")
    }

    override suspend fun deleteOne(e: Entry) = withContext(Dispatchers.IO) {
        if (!File(e.path).delete()) throw IOException("Nie mogę usunąć ${e.name}")
    }

    override suspend fun deleteTree(e: Entry) = withContext(Dispatchers.IO) {
        File(e.path).walkBottomUp().forEach {
            if (!it.delete() && it.exists()) throw IOException("Nie mogę usunąć ${it.name}")
        }
    }

    override fun openRead(path: String): InputStream = FileInputStream(path)
    override fun openWrite(path: String): OutputStream {
        File(path).parentFile?.mkdirs()
        return FileOutputStream(path)
    }

    override suspend fun setMtime(path: String, ms: Long) {
        withContext(Dispatchers.IO) { File(path).setLastModified(ms) }
    }
}

// ─────────────────── Pliki udostępnione z innych aplikacji ───────────────────

object UriSource : FileSource {
    override val id = "uri"
    override val title = "Udostępnione"
    override val remote = false

    fun entry(uri: Uri): Entry {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "plik"
        var size = 0L
        runCatching {
            App.ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it)?.let { n -> name = n } }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
        }
        return Entry(name, uri.toString(), false, size, 0)
    }

    private fun no(): Nothing = throw IOException("Nieobsługiwane")
    override suspend fun home() = "/"
    override suspend fun list(path: String): List<Entry> = no()
    override suspend fun stat(path: String) = entry(Uri.parse(path))
    override suspend fun mkdir(path: String) = no()
    override suspend fun createFile(path: String) = no()
    override suspend fun rename(from: String, to: String) = no()
    override suspend fun deleteOne(e: Entry) = no()
    override suspend fun deleteTree(e: Entry) = no()
    override fun openRead(path: String): InputStream =
        App.ctx.contentResolver.openInputStream(Uri.parse(path)) ?: throw IOException("Nie mogę odczytać pliku")
    override fun openWrite(path: String): OutputStream = no()
}

// ───────────────────────────── Komputer (SFTP) ─────────────────────────────

class SftpSource(val serverId: String) : FileSource {
    override val id = "srv:$serverId"
    override val title get() = Servers.get(serverId)?.name ?: "Komputer"
    override val remote = true
    val conn = SshConn(serverId)
    @Volatile var homeCache: String? = null

    override suspend fun home(): String =
        homeCache ?: conn.browse { ch -> ch.home }.also { homeCache = it }

    private fun attrsEntry(name: String, path: String, a: SftpATTRS, dir: Boolean = a.isDir) = Entry(
        name = name,
        path = path,
        isDir = dir,
        size = if (dir) 0 else a.size,
        mtime = (a.mTime.toLong() and 0xffffffffL) * 1000L,
        isLink = a.isLink,
        perms = a.permissionsString ?: "",
    )

    override suspend fun list(path: String): List<Entry> = conn.browse { ch ->
        ch.ls(path).mapNotNull { le ->
            val n = le.filename
            if (n == "." || n == "..") return@mapNotNull null
            val p = joinPath(path, n)
            var a = le.attrs
            if (a.isLink) a = runCatching { ch.stat(p) }.getOrDefault(a)
            attrsEntry(n, p, a).copy(isLink = le.attrs.isLink)
        }
    }

    override suspend fun stat(path: String): Entry? = conn.browse { ch ->
        try {
            attrsEntry(path.substringAfterLast('/'), path, ch.stat(path))
        } catch (e: SftpException) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw e
        }
    }

    override suspend fun mkdir(path: String) = conn.browse { it.mkdir(path) }
    override suspend fun createFile(path: String) = conn.browse { it.put(ByteArrayInputStream(ByteArray(0)), path) }
    override suspend fun rename(from: String, to: String) = conn.browse { it.rename(from, to) }
    override suspend fun deleteOne(e: Entry) = conn.browse { if (e.isDir) it.rmdir(e.path) else it.rm(e.path) }

    override suspend fun deleteTree(e: Entry) {
        if (!e.isDir) return deleteOne(e)
        val code = withContext(Dispatchers.IO) { conn.exec("rm -rf -- ${shq(e.path)}") }
        if (code != 0) deleteRecursive(e)
    }

    private suspend fun deleteRecursive(e: Entry) {
        if (e.isDir) for (c in list(e.path)) deleteRecursive(c)
        deleteOne(e)
    }

    override fun openRead(path: String): InputStream {
        val ch = conn.newChannel()
        return try {
            val s = ch.get(path)
            object : FilterInputStream(s) {
                override fun close() = try { super.close() } finally { ch.disconnect() }
            }
        } catch (e: Exception) {
            ch.disconnect(); throw e
        }
    }

    override fun openWrite(path: String): OutputStream {
        val ch = conn.newChannel()
        return try {
            val s = ch.put(path, ChannelSftp.OVERWRITE)
            object : FilterOutputStream(s) {
                override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
                override fun close() = try { super.close() } finally { ch.disconnect() }
            }
        } catch (e: Exception) {
            ch.disconnect(); throw e
        }
    }

    override suspend fun fastCopy(src: String, dst: String, merge: Boolean): Boolean = withContext(Dispatchers.IO) {
        val cmd = if (merge) "cp -a -- ${shq(src)}/. ${shq(dst)}/" else "cp -a -- ${shq(src)} ${shq(dst)}"
        runCatching { conn.exec(cmd) == 0 }.getOrDefault(false)
    }

    override suspend fun setMtime(path: String, ms: Long) {
        conn.browse { it.setMtime(path, (ms / 1000).toInt()) }
    }

    /** Dopisuje klucz publiczny telefonu do ~/.ssh/authorized_keys na komputerze. */
    suspend fun installKey(pub: String) = withContext(Dispatchers.IO) {
        val k = shq(pub.trim())
        val code = conn.exec(
            "umask 077; mkdir -p ~/.ssh && touch ~/.ssh/authorized_keys && " +
                "(grep -qxF $k ~/.ssh/authorized_keys || printf '%s\\n' $k >> ~/.ssh/authorized_keys)"
        )
        if (code != 0) throw IOException("Nie udało się zapisać klucza na komputerze (kod $code)")
    }
}

class HostKeyChanged(msg: String) : IOException(msg)

/**
 * Sesja SSH do jednego komputera. Próbuje kolejnych adresów (np. sieć domowa, potem WireGuard),
 * zapamiętuje odcisk klucza serwera przy pierwszym połączeniu i sprawdza go przy każdym kolejnym
 * – zanim wyśle hasło. Kanał „browse” służy do listowania; transfery dostają własne kanały.
 */
class SshConn(private val serverId: String) {
    private var session: Session? = null
    private var browseCh: ChannelSftp? = null
    private val lock = Mutex()
    var connected by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set

    private fun server() = Servers.get(serverId) ?: throw IOException("Ten komputer został usunięty")

    @Synchronized
    fun session(): Session {
        session?.let { if (it.isConnected) return it }
        runCatching { session?.disconnect() }
        browseCh = null
        val s = try {
            connect()
        } catch (e: IOException) {
            connected = false; lastError = e.message; throw e
        }
        session = s
        connected = true; lastError = null
        return s
    }

    private fun connect(): Session {
        val srv = server()
        val hosts = srv.hostOrder()
        if (hosts.isEmpty()) throw IOException("Brak adresu komputera – uzupełnij go w ustawieniach połączenia")
        if (srv.user.isBlank()) throw IOException("Brak nazwy użytkownika w ustawieniach połączenia")
        var last: Exception? = null
        for (h in hosts) {
            try {
                val s = connectTo(srv, h, if (hosts.size > 1) 4_000 else 10_000)
                if (h != srv.lastHost) Servers.update(serverId) { it.copy(lastHost = h) }
                return s
            } catch (e: HostKeyChanged) {
                throw e
            } catch (e: JSchException) {
                if (e.message?.contains("Auth", true) == true) throw IOException("Komputer odrzucił logowanie – sprawdź użytkownika, hasło lub klucz.", e)
                last = e
            } catch (e: Exception) {
                last = e
            }
        }
        throw IOException(
            "Nie mogę połączyć się z ${hosts.joinToString(" ani ")}. " +
                "Sprawdź, czy komputer jest włączony i czy działa Wi‑Fi albo WireGuard. (${last?.message ?: ""})", last
        )
    }

    private fun connectTo(srv: Server, host: String, timeout: Int): Session {
        val j = JSch()
        var seen: String? = null
        j.hostKeyRepository = object : HostKeyRepository {
            override fun check(host: String?, key: ByteArray?): Int {
                val fp = android.util.Base64.encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(key ?: ByteArray(0)), android.util.Base64.NO_WRAP
                )
                seen = fp
                return if (srv.hostKey.isEmpty() || srv.hostKey == fp) HostKeyRepository.OK else HostKeyRepository.CHANGED
            }
            override fun add(hostkey: HostKey?, ui: UserInfo?) {}
            override fun remove(host: String?, type: String?) {}
            override fun remove(host: String?, type: String?, key: ByteArray?) {}
            override fun getKnownHostsRepositoryID() = "blizniak"
            override fun getHostKey(): Array<HostKey> = emptyArray()
            override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
        }
        val key = when (srv.auth) {
            Auth.APP_KEY -> AppKey.privateKey(App.ctx)
            Auth.OWN_KEY -> Secret.dec(srv.key)
            Auth.PASSWORD -> ""
        }.trim()
        if (key.isNotEmpty()) j.addIdentity("blizniak", (key + "\n").toByteArray(), null, null)

        val s = j.getSession(srv.user, host, srv.port)
        val pw = Secret.dec(srv.pass)
        if (pw.isNotEmpty()) s.setPassword(pw)
        s.setConfig("StrictHostKeyChecking", "yes")
        s.setConfig("PreferredAuthentications", "publickey,keyboard-interactive,password")
        // szybkie szyfry z akceleracją sprzętową AES – lepsza prędkość transferu
        val ciphers = "aes128-gcm@openssh.com,aes256-gcm@openssh.com,aes128-ctr,aes256-ctr,chacha20-poly1305@openssh.com"
        s.setConfig("cipher.s2c", ciphers)
        s.setConfig("cipher.c2s", ciphers)
        s.serverAliveInterval = 15_000
        s.serverAliveCountMax = 3
        try {
            s.connect(timeout)
        } catch (e: JSchException) {
            if (e.message?.contains("HostKey has been changed", true) == true || e.message?.contains("reject HostKey", true) == true)
                throw HostKeyChanged(
                    "Klucz komputera „${srv.name}” się zmienił! Ktoś może podszywać się pod komputer. " +
                        "Jeśli system był przeinstalowany – w ustawieniach połączenia użyj „Zapomnij klucz serwera”."
                )
            throw e
        }
        if (srv.hostKey.isEmpty() && seen != null) Servers.update(serverId) { it.copy(hostKey = seen!!) }
        return s
    }

    private fun browseChannel(): ChannelSftp {
        browseCh?.let { if (it.isConnected) return it }
        val ch = session().openChannel("sftp") as ChannelSftp
        ch.connect(10_000)
        browseCh = ch
        return ch
    }

    /** Operacje „lekkie” (listowanie, stat, mkdir…) – jeden kanał, kolejno; po zerwaniu łączy ponownie. */
    suspend fun <T> browse(block: (ChannelSftp) -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                block(browseChannel())
            } catch (e: Exception) {
                val dead = session?.isConnected != true || browseCh?.isConnected != true ||
                    (e is SftpException && (e.id == ChannelSftp.SSH_FX_CONNECTION_LOST || e.id == ChannelSftp.SSH_FX_NO_CONNECTION))
                if (!dead || e is HostKeyChanged) throw friendly(e)
                reset()
                try { block(browseChannel()) } catch (e2: Exception) { throw friendly(e2) }
            }
        }
    }

    /** Nowy kanał na jeden transfer – wywołujący zamyka. */
    fun newChannel(): ChannelSftp {
        val ch = try {
            session().openChannel("sftp") as ChannelSftp
        } catch (e: JSchException) {
            reset(); session().openChannel("sftp") as ChannelSftp
        }
        ch.connect(10_000)
        runCatching { ch.setBulkRequests(64) }
        return ch
    }

    fun exec(cmd: String, timeoutMs: Long = 30 * 60_000L): Int {
        val ch = session().openChannel("exec") as ChannelExec
        ch.setCommand(cmd)
        ch.setInputStream(null)
        val err = ByteArrayOutputStream()
        ch.setErrStream(err)
        val out = ch.inputStream
        ch.connect(10_000)
        val buf = ByteArray(8192)
        val t0 = System.currentTimeMillis()
        while (true) {
            while (out.available() > 0) if (out.read(buf) < 0) break
            if (ch.isClosed) break
            if (System.currentTimeMillis() - t0 > timeoutMs) break
            Thread.sleep(30)
        }
        val st = ch.exitStatus
        ch.disconnect()
        return st
    }

    @Synchronized
    fun reset() {
        runCatching { browseCh?.disconnect() }
        runCatching { session?.disconnect() }
        browseCh = null; session = null
        connected = false
    }

    fun close() = reset()

    private fun friendly(e: Exception): Exception = when (e) {
        is IOException -> e
        is SftpException -> IOException(
            when (e.id) {
                ChannelSftp.SSH_FX_NO_SUCH_FILE -> "Nie ma takiego pliku lub folderu"
                ChannelSftp.SSH_FX_PERMISSION_DENIED -> "Brak uprawnień na komputerze"
                ChannelSftp.SSH_FX_FAILURE -> "Komputer odmówił wykonania operacji (może element już istnieje lub folder nie jest pusty)"
                else -> e.message ?: "Błąd SFTP"
            }, e
        )
        is JSchException -> IOException(e.message ?: "Błąd połączenia", e)
        else -> e
    }
}
