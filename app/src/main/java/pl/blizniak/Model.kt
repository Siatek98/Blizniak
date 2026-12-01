package pl.blizniak

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Jeden plik albo folder – na telefonie albo na komputerze. */
data class Entry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val mtime: Long,
    val isLink: Boolean = false,
    val perms: String = "",
) {
    val hidden get() = name.startsWith(".")
    val ext get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
}

/** Miejsce w panelu: źródło (telefon / komputer) + ścieżka. Pusta ścieżka = katalog domowy. */
data class Loc(val sourceId: String, val path: String)

enum class Auth { PASSWORD, APP_KEY, OWN_KEY }

data class Server(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String = "Komputer",
    val hosts: List<String> = emptyList(),
    val port: Int = 22,
    val user: String = "",
    val pass: String = "",      // zaszyfrowane kluczem z Android Keystore
    val key: String = "",       // zaszyfrowany klucz prywatny (PEM / OpenSSH)
    val auth: Auth = Auth.PASSWORD,
    val hostKey: String = "",   // odcisk klucza serwera (zapamiętany przy pierwszym połączeniu)
    val lastHost: String = "",  // adres, który ostatnio odpowiedział
    val startPath: String = "",
) {
    val sourceId get() = "srv:$id"

    /** Kolejność prób połączenia: najpierw adres, który ostatnio zadziałał. */
    fun hostOrder() = (listOf(lastHost) + hosts).filter { it.isNotBlank() }.distinct()

    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("hosts", JSONArray(hosts)); put("port", port)
        put("user", user); put("pass", pass); put("key", key); put("auth", auth.name)
        put("hostKey", hostKey); put("lastHost", lastHost); put("startPath", startPath)
    }

    companion object {
        fun fromJson(o: JSONObject) = Server(
            id = o.getString("id"),
            name = o.optString("name", "Komputer"),
            hosts = o.optJSONArray("hosts")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            port = o.optInt("port", 22),
            user = o.optString("user"),
            pass = o.optString("pass"),
            key = o.optString("key"),
            auth = runCatching { Auth.valueOf(o.optString("auth")) }.getOrDefault(Auth.PASSWORD),
            hostKey = o.optString("hostKey"),
            lastHost = o.optString("lastHost"),
            startPath = o.optString("startPath"),
        )

        fun parseHosts(s: String) = s.split(',', ';', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
    }
}

object Servers {
    private lateinit var sp: SharedPreferences
    val list = MutableStateFlow<List<Server>>(emptyList())

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("servers", Context.MODE_PRIVATE)
        list.value = runCatching {
            val a = JSONArray(sp.getString("list", "[]"))
            (0 until a.length()).map { Server.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun get(id: String) = list.value.firstOrNull { it.id == id }

    @Synchronized
    fun upsert(s: Server) {
        val l = list.value.toMutableList()
        val i = l.indexOfFirst { it.id == s.id }
        if (i >= 0) l[i] = s else l += s
        save(l)
    }

    @Synchronized
    fun update(id: String, f: (Server) -> Server) {
        get(id)?.let { upsert(f(it)) }
    }

    @Synchronized
    fun remove(id: String) = save(list.value.filterNot { it.id == id })

    private fun save(l: List<Server>) {
        list.value = l
        sp.edit().putString("list", JSONArray(l.map { it.toJson() }).toString()).apply()
    }
}

data class Bookmark(val label: String, val sourceId: String, val path: String)

object Bookmarks {
    private lateinit var sp: SharedPreferences
    val list = MutableStateFlow<List<Bookmark>>(emptyList())

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("bookmarks", Context.MODE_PRIVATE)
        list.value = runCatching {
            val a = JSONArray(sp.getString("list", "[]"))
            (0 until a.length()).map { a.getJSONObject(it) }
                .map { Bookmark(it.getString("label"), it.getString("src"), it.getString("path")) }
        }.getOrDefault(emptyList())
    }

    fun add(b: Bookmark) = save(list.value.filterNot { it.sourceId == b.sourceId && it.path == b.path } + b)
    fun remove(b: Bookmark) = save(list.value - b)

    private fun save(l: List<Bookmark>) {
        list.value = l
        sp.edit().putString("list", JSONArray(l.map {
            JSONObject().put("label", it.label).put("src", it.sourceId).put("path", it.path)
        }).toString()).apply()
    }
}

/** Własny klucz SSH telefonu – generowany raz; publiczną część dopisujemy na komputerze do authorized_keys. */
object AppKey {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("appkey", Context.MODE_PRIVATE)

    @Synchronized
    fun ensure(ctx: Context): Pair<String, String> {
        val sp = sp(ctx)
        val priv = Secret.dec(sp.getString("priv", "") ?: "")
        val pub = sp.getString("pub", "") ?: ""
        if (priv.isNotEmpty() && pub.isNotEmpty()) return priv to pub
        val j = JSch()
        // ECDSA P-256: obsługiwane przez Android JCE i każdy OpenSSH (Ed25519 nie da się tu zapisać)
        val kp = try {
            KeyPair.genKeyPair(j, KeyPair.ECDSA, 256)
        } catch (e: Throwable) {
            android.util.Log.w("Blizniak", "ECDSA keygen failed, using RSA", e)
            KeyPair.genKeyPair(j, KeyPair.RSA, 3072)
        }
        val p = ByteArrayOutputStream().also { kp.writePrivateKey(it) }.toString()
        val comment = "blizniak@" + Build.MODEL.replace(Regex("\\s+"), "-")
        val q = ByteArrayOutputStream().also { kp.writePublicKey(it, comment) }.toString().trim()
        kp.dispose()
        sp.edit().putString("priv", Secret.enc(p)).putString("pub", q).apply()
        return p to q
    }

    fun privateKey(ctx: Context) = ensure(ctx).first
    fun publicKey(ctx: Context) = ensure(ctx).second
}

object Secret {
    private const val ALIAS = "blizniak_secret"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return g.generateKey()
    }

    fun enc(plain: String): String {
        if (plain.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    fun dec(s: String): String {
        if (s.isEmpty()) return ""
        return try {
            val b = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
            String(c.doFinal(b, 12, b.size - 12))
        } catch (e: Exception) {
            ""
        }
    }
}
