package pl.blizniak

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The engine runs against real files; only the Android storage and SFTP layers are replaced. */
private class DirSource(override val id: String, val root: File) : FileSource {
    override val title = id
    override val remote = false
    var failWrites = false
    private fun entry(f: File) = Entry(f.name, f.path, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
    override suspend fun home() = root.path
    override suspend fun list(path: String) = File(path).listFiles()!!.map(::entry)
    override suspend fun stat(path: String) = File(path).takeIf { it.exists() }?.let(::entry)
    override suspend fun mkdir(path: String) { check(File(path).mkdir()) }
    override suspend fun createFile(path: String) { File(path).createNewFile() }
    override suspend fun rename(from: String, to: String) { if (!File(from).renameTo(File(to))) throw IOException("rename") }
    override suspend fun deleteOne(e: Entry) { File(e.path).delete() }
    override suspend fun deleteTree(e: Entry) { File(e.path).deleteRecursively() }
    override fun openRead(path: String): InputStream = File(path).inputStream()
    override fun openWrite(path: String): OutputStream {
        val out = File(path).outputStream()
        return if (!failWrites) out else object : OutputStream() {
            override fun write(b: Int) = throw IOException("disk full")
            override fun close() = out.close()
        }
    }
    override suspend fun setMtime(path: String, ms: Long) { File(path).setLastModified(ms) }
}

class EngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val phone by lazy { DirSource("phone", tmp.newFolder("phone")) }
    private val pc by lazy { DirSource("pc", tmp.newFolder("pc")) }

    private fun DirSource.put(path: String, text: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun DirSource.text(path: String) = File(root, path).readText()
    private fun DirSource.has(path: String) = File(root, path).exists()

    private fun run(src: DirSource, dst: DirSource, names: List<String>, policy: Conflict = Conflict.OVERWRITE,
                    move: Boolean = false, dir: String = dst.root.path) = runBlocking {
        val items = names.map { src.stat(File(src.root, it).path)!! }
        Engine(Tracker(1, "test"), src, dst, policy, mutableListOf()).run(items, dir, move)
    }

    @Test
    fun copiesTreeWithTimestamps() {
        phone.put("d/sub/a.txt", "A").setLastModified(1_600_000_000_000)
        run(phone, pc, listOf("d"))
        assertEquals("A", pc.text("d/sub/a.txt"))
        assertEquals(1_600_000_000_000, File(pc.root, "d/sub/a.txt").lastModified())
        assertTrue(phone.has("d/sub/a.txt"))
    }

    @Test
    fun moveRemovesTheOriginal() {
        phone.put("d/a.txt", "A")
        run(phone, pc, listOf("d"), move = true)
        assertEquals("A", pc.text("d/a.txt"))
        assertFalse(phone.has("d"))
    }

    @Test
    fun conflictPolicies() {
        phone.put("a.tar.gz", "new"); pc.put("a.tar.gz", "old")
        run(phone, pc, listOf("a.tar.gz"), Conflict.SKIP)
        assertEquals("old", pc.text("a.tar.gz"))
        run(phone, pc, listOf("a.tar.gz"), Conflict.KEEP_BOTH)
        run(phone, pc, listOf("a.tar.gz"), Conflict.KEEP_BOTH)
        assertEquals(listOf("old", "new", "new"), listOf("a.tar.gz", "a.tar (2).gz", "a.tar (3).gz").map { pc.text(it) })
        run(phone, pc, listOf("a.tar.gz"), Conflict.OVERWRITE)
        assertEquals("new", pc.text("a.tar.gz"))
    }

    @Test
    fun skippedItemIsNotDeletedByMove() {
        phone.put("a.txt", "new"); pc.put("a.txt", "old")
        run(phone, pc, listOf("a.txt"), Conflict.SKIP, move = true)
        assertEquals("new", phone.text("a.txt"))
        assertEquals("old", pc.text("a.txt"))
    }

    @Test
    fun overwriteMergesFolders() {
        phone.put("d/a.txt", "new"); pc.put("d/a.txt", "old"); pc.put("d/keep.txt", "keep")
        run(phone, pc, listOf("d"))
        assertEquals("new", pc.text("d/a.txt"))
        assertEquals("keep", pc.text("d/keep.txt"))
    }

    @Test
    fun copyingIntoTheSameFolderMakesACopy() {
        pc.put("a.txt", "A")
        run(pc, pc, listOf("a.txt"))
        assertEquals("A", pc.text("a (2).txt"))
    }

    @Test
    fun folderCannotGoIntoItself() {
        pc.put("d/sub/a.txt", "A")
        for (move in listOf(false, true)) assertThrows(IOException::class.java) {
            run(pc, pc, listOf("d"), move = move, dir = File(pc.root, "d/sub").path)
        }
        assertEquals("A", pc.text("d/sub/a.txt"))
    }

    @Test
    fun similarlyNamedFolderIsNotTreatedAsChild() {
        pc.put("d/a.txt", "A"); File(pc.root, "d2").mkdir()
        run(pc, pc, listOf("d"), dir = File(pc.root, "d2").path)
        assertEquals("A", pc.text("d2/d/a.txt"))
    }

    @Test
    fun failedWriteLeavesNoPartialFileAndKeepsTheOriginal() {
        phone.put("a.txt", "A"); pc.failWrites = true
        assertThrows(IOException::class.java) { run(phone, pc, listOf("a.txt"), move = true) }
        assertFalse(pc.has("a.txt"))
        assertEquals("A", phone.text("a.txt"))
    }
}
