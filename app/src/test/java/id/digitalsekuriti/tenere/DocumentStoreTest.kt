package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.OutputStream

class DocumentStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = File(folder.root, "documents")
    private fun text(s: String): (OutputStream) -> Unit = { it.write(s.toByteArray()) }

    @Test fun saveListRenameDelete() {
        val store = DocumentStore(root)
        assertTrue(store.list().isEmpty())
        store.save("Old", 1000, text("pdf1"), listOf(text("a")))
        store.save("New", 2000, text("pdf2"), (1..12).map { text("p$it") })
        val docs = store.list()
        assertEquals(listOf("New", "Old"), docs.map { it.name })
        assertEquals((1..12).map { "p$it" }, docs[0].pages.map { it.readText() })

        assertTrue(store.rename(docs[1], "Kontrak: 1/2"))
        val renamed = store.list()[1]
        assertEquals("Kontrak 1 2", renamed.name)
        assertEquals("pdf1", renamed.pdf.readText())
        assertTrue(store.rename(renamed, renamed.name))

        assertTrue(store.delete(renamed))
        assertEquals(listOf("New"), store.list().map { it.name })
    }

    @Test fun failedSaveLeavesNothing() {
        val store = DocumentStore(root)
        assertThrows(IllegalStateException::class.java) {
            store.save("x", 1, text("pdf"), listOf({ _ -> error("disk full") }))
        }
        assertTrue(store.list().isEmpty())
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun unsafeNamesStayInsideFolder() {
        assertEquals("etc passwd", safeName("../../etc/passwd"))
        assertEquals("Document", safeName(" .. "))
        assertEquals(60, safeName("a".repeat(200)).length)
    }
}
