package pl.blizniak

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.Options
import com.jcraft.jsch.JSch
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        // Android nie ma EdDSA/X25519 w JCE – używamy implementacji z Bouncy Castle
        runCatching {
            JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
            JSch.setConfig("keypairgen_fromprivate.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
            JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
            JSch.setConfig("ssh-ed448", "com.jcraft.jsch.bc.SignatureEd448")
            JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
        }
        Servers.init(this)
        Bookmarks.init(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Transfery plików", NotificationManager.IMPORTANCE_LOW)
        )
        Transfers.scope.launch { runCatching { RemoteCache.trim() } }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(RemoteImageFetcher.Factory())
            add(RemoteImageKeyer())
        }
        .crossfade(true)
        .build()

    companion object {
        lateinit var ctx: App
        const val CHANNEL = "transfers"
    }
}

fun storageGranted(ctx: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

// ───────────────────── Miniatury zdjęć z komputera (Coil) ─────────────────────

data class RemoteImage(val sourceId: String, val path: String, val size: Long, val mtime: Long)

class RemoteImageFetcher(private val data: RemoteImage) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val src = Sources.get(data.sourceId) ?: error("Brak źródła")
        val f = RemoteCache.download(src, Entry(data.path.substringAfterLast('/'), data.path, false, data.size, data.mtime))
        return SourceResult(
            source = ImageSource(f.toOkioPath(), FileSystem.SYSTEM),
            mimeType = mimeOf(data.path),
            dataSource = DataSource.DISK,
        )
    }

    class Factory : Fetcher.Factory<RemoteImage> {
        override fun create(data: RemoteImage, options: Options, imageLoader: ImageLoader) = RemoteImageFetcher(data)
    }
}

class RemoteImageKeyer : Keyer<RemoteImage> {
    override fun key(data: RemoteImage, options: Options) = "${data.sourceId}:${data.path}:${data.mtime}:${data.size}"
}

fun imageModel(sourceId: String, e: Entry): Any =
    if (sourceId == LocalSource.id) File(e.path) else RemoteImage(sourceId, e.path, e.size, e.mtime)

// ───────────────────────────── Typy plików ─────────────────────────────

enum class Kind(val color: Color, val icon: ImageVector) {
    FOLDER(Color(0xFF5B9BFF), Icons.Rounded.Folder),
    IMAGE(Color(0xFFB57BFF), Icons.Rounded.Image),
    VIDEO(Color(0xFFFF6B6B), Icons.Rounded.Movie),
    AUDIO(Color(0xFFFF9F43), Icons.Rounded.MusicNote),
    ARCHIVE(Color(0xFFC9A26B), Icons.Rounded.FolderZip),
    DOC(Color(0xFF4D8DFF), Icons.Rounded.Description),
    SHEET(Color(0xFF2FA36B), Icons.Rounded.TableChart),
    SLIDES(Color(0xFFF08C2E), Icons.Rounded.Slideshow),
    PDF(Color(0xFFE5534B), Icons.Rounded.PictureAsPdf),
    APK(Color(0xFF3DDC84), Icons.Rounded.Android),
    CODE(Color(0xFF2EC4B6), Icons.Rounded.Code),
    TEXT(Color(0xFF8E9AAF), Icons.Rounded.TextSnippet),
    OTHER(Color(0xFF7F8C99), Icons.Rounded.InsertDriveFile),
}

private val EXT = buildMap {
    fun put(k: Kind, vararg e: String) = e.forEach { put(it, k) }
    put(Kind.IMAGE, "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")
    put(Kind.VIDEO, "mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "ts", "wmv", "flv")
    put(Kind.AUDIO, "mp3", "flac", "ogg", "opus", "m4a", "aac", "wav", "wma")
    put(Kind.ARCHIVE, "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst")
    put(Kind.DOC, "doc", "docx", "odt", "rtf", "epub")
    put(Kind.SHEET, "xls", "xlsx", "ods", "csv")
    put(Kind.SLIDES, "ppt", "pptx", "odp")
    put(Kind.PDF, "pdf")
    put(Kind.APK, "apk")
    put(Kind.CODE, "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "c", "h", "cpp", "hpp", "rs", "go", "sh", "bash", "zsh",
        "fish", "lua", "rb", "php", "html", "css", "scss", "json", "xml", "yml", "yaml", "toml", "gradle", "sql", "swift", "dart", "nix")
    put(Kind.TEXT, "txt", "md", "log", "ini", "conf", "cfg", "properties", "env", "srt", "gitignore")
}

fun kindOf(e: Entry): Kind = if (e.isDir) Kind.FOLDER else EXT[e.ext] ?: if (e.name.startsWith(".") && !e.name.drop(1).contains('.')) Kind.TEXT else Kind.OTHER
fun isTextual(e: Entry) = kindOf(e).let { it == Kind.TEXT || it == Kind.CODE || (it == Kind.SHEET && e.ext == "csv") }

fun mimeOf(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        ?: when (EXT[ext]) {
            Kind.TEXT, Kind.CODE -> "text/plain"
            Kind.IMAGE -> "image/*"
            Kind.VIDEO -> "video/*"
            Kind.AUDIO -> "audio/*"
            else -> "*/*"
        }
}

fun fmtSize(b: Long): String {
    if (b < 1024) return "$b B"
    val u = listOf("KB", "MB", "GB", "TB")
    var v = b / 1024.0
    var i = 0
    while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
    return if (v >= 100) "%.0f %s".format(Locale("pl"), v, u[i]) else "%.1f %s".format(Locale("pl"), v, u[i])
}

private val dayFmt = SimpleDateFormat("d MMM yyyy", Locale("pl"))
private val timeFmt = SimpleDateFormat("HH:mm", Locale("pl"))
private val fullFmt = SimpleDateFormat("d MMMM yyyy, HH:mm:ss", Locale("pl"))

fun fmtDate(ms: Long): String {
    if (ms <= 0) return ""
    val now = Calendar.getInstance()
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val d = Date(ms)
    return when {
        now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR) -> "dziś, " + timeFmt.format(d)
        now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR) == 1 -> "wczoraj, " + timeFmt.format(d)
        else -> dayFmt.format(d)
    }
}

fun fmtDateFull(ms: Long): String = if (ms <= 0) "—" else fullFmt.format(Date(ms))

fun plural(n: Int, one: String, few: String, many: String): String {
    val m10 = n % 10
    val m100 = n % 100
    return "$n " + when {
        n == 1 -> one
        m10 in 2..4 && m100 !in 12..14 -> few
        else -> many
    }
}

fun itemsLabel(n: Int) = plural(n, "element", "elementy", "elementów")
