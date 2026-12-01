package pl.blizniak

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class JobState { RUNNING, DONE, FAILED, CANCELLED }
enum class Conflict { OVERWRITE, SKIP, KEEP_BOTH }

data class JobInfo(
    val id: Long,
    val title: String,
    val state: JobState = JobState.RUNNING,
    val bytes: Long = 0,
    val total: Long = 0,
    val files: Int = 0,
    val totalFiles: Int = 0,
    val current: String = "",
    val speed: Long = 0,
    val phase: String = "",
    val error: String? = null,
) {
    val progress: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else if (totalFiles > 0) files.toFloat() / totalFiles else 0f
    val indeterminate get() = total <= 0 && totalFiles <= 0
}

suspend fun checkCancel() = currentCoroutineContext().ensureActive()

fun friendlyMsg(e: Throwable): String = when {
    e is IOException && e.message != null -> e.message!!
    e is SecurityException -> "Brak uprawnień"
    else -> e.message ?: e.javaClass.simpleName
}

class Tracker(id: Long, title: String) {
    @Volatile var info = JobInfo(id, title)
    private var lastPush = 0L
    private var speedT = SystemClock.elapsedRealtime()
    private var speedB = 0L

    fun push(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPush < 150) return
        lastPush = now
        if (now - speedT >= 1000) {
            val sp = (info.bytes - speedB) * 1000 / (now - speedT)
            speedB = info.bytes; speedT = now
            info = info.copy(speed = sp.coerceAtLeast(0))
        }
        Transfers.publish(info)
    }

    fun phase(s: String) { info = info.copy(phase = s); push(true) }
    fun total(bytes: Long, files: Int) { info = info.copy(total = bytes, totalFiles = files, phase = ""); push(true) }
    fun add(n: Long) { info = info.copy(bytes = info.bytes + n); push() }
    fun current(name: String) { info = info.copy(current = name); push() }
    fun fileDone(n: Int = 1) { info = info.copy(files = info.files + n); push() }
}

object Transfers {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _jobs = MutableStateFlow<List<JobInfo>>(emptyList())
    val jobs = _jobs.asStateFlow()
    /** id źródła, w którym coś się zmieniło – panele odświeżają się same. */
    val changed = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    private val handles = ConcurrentHashMap<Long, Job>()
    private val ids = AtomicLong(1)

    internal fun publish(i: JobInfo) = _jobs.update { l -> l.map { if (it.id == i.id) i else it } }

    private fun start(title: String, block: suspend Tracker.() -> Unit): Long {
        val t = Tracker(ids.getAndIncrement(), title)
        _jobs.update { it + t.info }
        TransferService.ensure(App.ctx)
        handles[t.info.id] = scope.launch {
            try {
                t.block()
                t.info = t.info.copy(state = JobState.DONE, phase = "", speed = 0)
            } catch (e: CancellationException) {
                t.info = t.info.copy(state = JobState.CANCELLED, speed = 0)
            } catch (e: Throwable) {
                t.info = t.info.copy(state = JobState.FAILED, error = friendlyMsg(e), speed = 0)
                messages.tryEmit("${t.info.title}: ${friendlyMsg(e)}")
            } finally {
                t.push(true)
                handles.remove(t.info.id)
                val id = t.info.id
                if (t.info.state == JobState.DONE) scope.launch {
                    delay(5000)
                    _jobs.update { l -> l.filterNot { it.id == id && it.state == JobState.DONE } }
                }
            }
        }
        return t.info.id
    }

    fun cancel(id: Long) { handles[id]?.cancel() }
    fun clearFinished() = _jobs.update { l -> l.filter { it.state == JobState.RUNNING } }

    fun describe(items: List<Entry>) = if (items.size == 1) "„${items[0].name}”" else "${items.size} elementów"

    fun copy(items: List<Entry>, src: FileSource, dst: FileSource, dstDir: String, move: Boolean, policy: Conflict): Long =
        start((if (move) "Przenoszenie " else "Kopiowanie ") + describe(items) + " → " + dst.title) {
            val scanned = ArrayList<String>()
            try {
                Engine(this, src, dst, policy, scanned).run(items, dstDir, move)
            } finally {
                changed.tryEmit(dst.id)
                if (move) changed.tryEmit(src.id)
                if (dst is LocalSource && scanned.isNotEmpty())
                    MediaScannerConnection.scanFile(App.ctx, scanned.take(2000).toTypedArray(), null, null)
            }
        }

    fun delete(items: List<Entry>, src: FileSource): Long =
        start("Usuwanie " + describe(items)) {
            total(0, items.size)
            try {
                for (e in items) {
                    checkCancel()
                    current(e.name)
                    src.deleteTree(e)
                    fileDone()
                }
            } finally {
                changed.tryEmit(src.id)
                if (src is LocalSource) MediaScannerConnection.scanFile(App.ctx, items.filter { !it.isDir }.map { it.path }.toTypedArray(), null, null)
            }
        }

    /** Pobiera pliki z komputera do pamięci podręcznej (do otwarcia / udostępnienia). */
    fun fetch(src: FileSource, items: List<Entry>, then: (List<File>) -> Unit): Long =
        start("Pobieranie " + describe(items)) {
            total(items.sumOf { it.size }, items.size)
            val out = items.map { e ->
                current(e.name)
                RemoteCache.download(src, e) { add(it) }.also { fileDone() }
            }
            withContext(Dispatchers.Main) { then(out) }
        }
}

/** Silnik kopiowania/przenoszenia między dowolnymi źródłami. */
internal class Engine(
    val t: Tracker,
    val src: FileSource,
    val dst: FileSource,
    val policy: Conflict,
    val scanned: MutableList<String>,
) {
    val same = src.id == dst.id

    suspend fun run(items: List<Entry>, dstDir: String, move: Boolean) {
        for (e in items) if (e.isDir && same && (dstDir == e.path || dstDir.startsWith(e.path + "/")))
            throw IOException("Nie można umieścić folderu „${e.name}” w nim samym")

        if (move && same) {
            // ten sam dysk/komputer → zwykła zmiana nazwy, natychmiastowa
            t.total(0, items.size)
            val rest = ArrayList<Entry>()
            for (e in items) {
                checkCancel()
                if (parentPath(e.path) == dstDir) { t.fileDone(); continue }
                val target = target(dstDir, e) ?: run { t.fileDone(); null } ?: continue
                t.current(e.name)
                val ex = dst.stat(target)
                if (ex != null && ex.isDir && e.isDir) { rest += e; continue } // scalanie folderów
                try {
                    if (ex != null) dst.deleteTree(ex)
                    src.rename(e.path, target)
                    t.fileDone()
                } catch (x: Exception) {
                    rest += e // np. inna partycja / karta SD – kopiuj i usuń
                }
            }
            if (rest.isNotEmpty()) copyAll(rest, dstDir, true)
            return
        }
        copyAll(items, dstDir, move)
    }

    private suspend fun copyAll(items: List<Entry>, dstDir: String, move: Boolean) {
        t.phase("Liczenie plików…")
        var bytes = 0L
        var files = 0
        val sizes = items.map { e -> count(e).also { bytes += it.first; files += it.second }.first }
        t.total(bytes, files)
        items.forEachIndexed { i, e ->
            checkCancel()
            val target = target(dstDir, e)
            if (target == null) { t.add(sizes[i]); return@forEachIndexed }
            val existing = dst.stat(target)
            if (same && src.remote && src.fastCopy(e.path, target, merge = existing?.isDir == true && e.isDir)) {
                t.add(sizes[i]); t.fileDone(count(e).second)
            } else {
                copyTree(e, target, existing)
            }
            if (move) { t.phase("Usuwanie oryginału…"); src.deleteTree(e); t.phase("") }
        }
    }

    private suspend fun count(e: Entry): Pair<Long, Int> {
        if (!e.isDir) return e.size to 1
        var b = 0L
        var f = 0
        for (c in src.list(e.path)) {
            checkCancel()
            val (cb, cf) = count(c)
            b += cb; f += cf
        }
        return b to f
    }

    /** Docelowa ścieżka wg zasady konfliktu; null = pomiń. */
    private suspend fun target(dir: String, e: Entry): String? {
        val p = joinPath(dir, e.name)
        val ex = dst.stat(p) ?: return p
        if (same && ex.path == e.path) return if (policy == Conflict.SKIP) null else unique(dir, e.name, e.isDir)
        return when (policy) {
            Conflict.SKIP -> null
            Conflict.KEEP_BOTH -> unique(dir, e.name, e.isDir)
            Conflict.OVERWRITE -> { if (ex.isDir != e.isDir) dst.deleteTree(ex); p }
        }
    }

    private suspend fun unique(dir: String, name: String, isDir: Boolean): String {
        val dot = name.lastIndexOf('.')
        val (base, ext) = if (!isDir && dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        var i = 2
        while (true) {
            val cand = joinPath(dir, "$base ($i)$ext")
            if (dst.stat(cand) == null) return cand
            i++
        }
    }

    private suspend fun copyTree(e: Entry, target: String, existing: Entry?) {
        checkCancel()
        if (e.isDir) {
            if (existing == null) dst.mkdir(target)
            val have = if (existing != null) dst.list(target).associateBy { it.name } else emptyMap()
            for (c in src.list(e.path)) {
                checkCancel()
                val ex = have[c.name]
                var ct = joinPath(target, c.name)
                var cex: Entry? = ex
                if (ex != null && !(ex.isDir && c.isDir)) {
                    when (policy) {
                        Conflict.SKIP -> { val (b, f) = count(c); t.add(b); t.fileDone(f); continue }
                        Conflict.KEEP_BOTH -> { ct = unique(target, c.name, c.isDir); cex = null }
                        Conflict.OVERWRITE -> { if (ex.isDir != c.isDir) { dst.deleteTree(ex); cex = null } }
                    }
                }
                copyTree(c, ct, cex)
            }
            if (e.mtime > 0) runCatching { dst.setMtime(target, e.mtime) }
            return
        }
        t.current(e.name)
        var ok = false
        try {
            withContext(Dispatchers.IO) {
                src.openRead(e.path).use { ins ->
                    dst.openWrite(target).use { out ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            ensureActive()
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            t.add(n.toLong())
                        }
                    }
                }
            }
            ok = true
        } finally {
            if (!ok) withContext(NonCancellable) {
                runCatching { dst.deleteOne(Entry(e.name, target, false, 0, 0)) }
            }
        }
        if (e.mtime > 0) runCatching { dst.setMtime(target, e.mtime) }
        if (dst is LocalSource) scanned += target
        t.fileDone()
    }
}

/** Pamięć podręczna plików z komputera (miniatury, podgląd, otwieranie w innych aplikacjach). */
object RemoteCache {
    private val sem = Semaphore(3)
    private val locks = ConcurrentHashMap<String, Mutex>()
    const val THUMB_LIMIT = 30L * 1024 * 1024

    fun fileFor(sourceId: String, path: String) =
        File(App.ctx.cacheDir, "remote/" + sourceId.replace(':', '_') + "/" + path.trimStart('/'))

    private fun valid(f: File, e: Entry) =
        f.exists() && f.length() == e.size && (e.mtime == 0L || f.lastModified() / 1000 == e.mtime / 1000)

    suspend fun download(src: FileSource, e: Entry, progress: (Long) -> Unit = {}): File {
        if (!src.remote) return File(e.path)
        val f = fileFor(src.id, e.path)
        val m = locks.getOrPut(f.path) { Mutex() }
        return m.withLock {
            if (valid(f, e)) { progress(e.size); return@withLock f }
            sem.withPermit {
                withContext(Dispatchers.IO) {
                    f.parentFile?.mkdirs()
                    val tmp = File(f.path + ".part")
                    try {
                        src.openRead(e.path).use { ins ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(256 * 1024)
                                while (true) {
                                    ensureActive()
                                    val n = ins.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    progress(n.toLong())
                                }
                            }
                        }
                        f.delete()
                        if (!tmp.renameTo(f)) throw IOException("Nie mogę zapisać pliku w pamięci podręcznej")
                        if (e.mtime > 0) f.setLastModified(e.mtime)
                    } finally {
                        tmp.delete()
                    }
                }
            }
            f
        }
    }

    /** Usuwa najstarsze pliki, gdy pamięć podręczna przekroczy ~800 MB. */
    fun trim() {
        val dir = File(App.ctx.cacheDir, "remote")
        val all = dir.walkTopDown().filter { it.isFile }.sortedBy { it.lastModified() }.toMutableList()
        var size = all.sumOf { it.length() }
        val limit = 800L * 1024 * 1024
        while (size > limit && all.isNotEmpty()) {
            val f = all.removeAt(0)
            size -= f.length(); f.delete()
        }
    }
}

/** Usługa pierwszoplanowa – dzięki niej duże transfery nie zatrzymują się po wyjściu z aplikacji. */
class TransferService : Service() {
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIF_ID, build(Transfers.jobs.value), type)
        if (watcher == null) watcher = Transfers.scope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            while (true) {
                delay(700)
                val l = Transfers.jobs.value
                if (l.none { it.state == JobState.RUNNING }) {
                    withContext(Dispatchers.Main) {
                        ServiceCompat.stopForeground(this@TransferService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    break
                }
                nm.notify(NOTIF_ID, build(l))
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        watcher?.cancel(); watcher = null
        super.onDestroy()
    }

    private fun build(l: List<JobInfo>): Notification {
        val run = l.filter { it.state == JobState.RUNNING }
        val j = run.firstOrNull()
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = NotificationCompat.Builder(this, App.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .setContentTitle(j?.title ?: "Bliźniak")
        if (j != null) {
            val txt = if (j.total > 0) "${fmtSize(j.bytes)} z ${fmtSize(j.total)} · ${fmtSize(j.speed)}/s" else j.phase.ifEmpty { j.current }
            b.setContentText(if (run.size > 1) "$txt · +${run.size - 1} w kolejce" else txt)
            b.setProgress(1000, (j.progress * 1000).toInt(), j.indeterminate)
        }
        return b.build()
    }

    companion object {
        const val NOTIF_ID = 7

        fun ensure(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, TransferService::class.java)) }
        }
    }
}
