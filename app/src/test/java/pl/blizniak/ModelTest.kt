package pl.blizniak

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    @Test
    fun pathsAreJoinedAndSplit() {
        assertEquals("/a", joinPath("/", "a"))
        assertEquals("/a/b", joinPath("/a", "b"))
        assertEquals("/a", parentPath("/a/b/"))
        assertEquals("/", parentPath("/a"))
        assertEquals("/", parentPath("/"))
    }

    /** The quoted text goes through a real shell, which must print it back unchanged. */
    @Test
    fun shellQuotingIsSafe() {
        for (name in listOf("a b", "it's", "'; touch x; '", "\$(id)", "`id`", "a\nb", "-rf", "\\")) {
            val p = ProcessBuilder("sh", "-c", "printf %s ${shq(name)}").start()
            assertEquals(name, p.inputStream.bufferedReader().readText())
        }
    }

    @Test
    fun lastWorkingHostIsTriedFirstAndOnce() {
        val s = Server(hosts = listOf("192.168.1.10", "10.0.0.1"))
        assertEquals(listOf("192.168.1.10", "10.0.0.1"), s.hostOrder())
        assertEquals(listOf("10.0.0.1", "192.168.1.10"), s.copy(lastHost = "10.0.0.1").hostOrder())
        assertTrue(Server(hosts = listOf("", " ")).hostOrder().isEmpty())
    }

    @Test
    fun hostsAcceptCommonSeparators() {
        assertEquals(listOf("a", "b", "c", "d"), Server.parseHosts(" a, b;c\nd ,"))
    }

    @Test
    fun serverSurvivesSaving() {
        val s = Server("id", "PC", listOf("a", "b"), 2222, "user", "p", "k", Auth.APP_KEY, "fp", "b", "/home")
        assertEquals(s, Server.fromJson(JSONObject(s.toJson().toString())))
    }

    @Test
    fun oldOrUnknownSettingsGetDefaults() {
        val s = Server.fromJson(JSONObject("""{"id":"x","auth":"FUTURE"}"""))
        assertEquals(22, s.port)
        assertEquals(Auth.PASSWORD, s.auth)
        assertTrue(s.hosts.isEmpty())
    }

    @Test
    fun extensionAndHiddenFlag() {
        fun e(name: String, dir: Boolean = false) = Entry(name, "/$name", dir, 0, 0)
        assertEquals("jpg", e("A.JPG").ext)
        assertEquals("", e("folder.d", true).ext)
        assertEquals("", e("README").ext)
        assertTrue(e(".ssh").hidden)
    }
}
