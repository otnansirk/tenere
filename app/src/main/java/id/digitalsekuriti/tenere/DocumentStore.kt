package id.digitalsekuriti.tenere

import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** One document = one folder holding "<name>.pdf" and page_001.jpg, page_002.jpg, and so on. */
data class ScanDocument(val dir: File, val pdf: File, val pages: List<File>, val time: Long) {
    val name: String get() = pdf.nameWithoutExtension
}

class DocumentStore(private val root: File) {
    fun list(): List<ScanDocument> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(TMP) }
        .mapNotNull(::read)
        .sortedByDescending { it.time }

    /** Written to a temporary folder first, so half-finished documents never appear in the list. */
    fun save(name: String, time: Long, pdf: (OutputStream) -> Unit, pages: List<(OutputStream) -> Unit>) {
        root.mkdirs()
        root.listFiles().orEmpty().filter { it.name.startsWith(TMP) }.forEach { it.deleteRecursively() }
        val tmp = File(root, "$TMP$time")
        try {
            check(tmp.mkdirs()) { "Cannot create folder" }
            File(tmp, "${safeName(name)}.pdf").outputStream().use(pdf)
            pages.forEachIndexed { i, page ->
                File(tmp, "page_%03d.jpg".format(java.util.Locale.ROOT, i + 1)).outputStream().use(page)
            }
            check(tmp.renameTo(File(root, time.toString()))) { "Cannot finish saving" }
        } finally {
            tmp.deleteRecursively()
        }
    }

    fun rename(doc: ScanDocument, name: String): Boolean {
        val target = File(doc.dir, "${safeName(name)}.pdf")
        return target == doc.pdf || doc.pdf.renameTo(target)
    }

    fun delete(doc: ScanDocument): Boolean = doc.dir.deleteRecursively()

    private fun read(dir: File): ScanDocument? {
        val files = dir.listFiles().orEmpty()
        val pdf = files.firstOrNull { it.extension == "pdf" } ?: return null
        val pages = files.filter { it.extension == "jpg" }.sortedBy { it.name }
        return ScanDocument(dir, pdf, pages, dir.name.toLongOrNull() ?: pdf.lastModified())
    }

    private companion object { const val TMP = "tmp_" }
}

/** A name that is safe to use as a file name on any system. */
fun safeName(name: String): String =
    name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("\\s+"), " ")
        .trim(' ', '.').take(60).trim().ifEmpty { "Document" }

fun InputStream.copyAndClose(out: OutputStream) = use { it.copyTo(out); Unit }
