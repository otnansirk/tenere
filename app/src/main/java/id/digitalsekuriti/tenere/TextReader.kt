package id.digitalsekuriti.tenere

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.compose.ui.geometry.Offset
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Satu analyzer untuk kedua mode. Mengganti analyzer di CameraX memulai ulang kamera,
 * jadi yang diganti hanya tujuannya.
 */
class ScanAnalyzer(
    private val code: ImageAnalysis.Analyzer,
    private val text: TextReader,
    private val textMode: () -> Boolean,
) : ImageAnalysis.Analyzer {
    override fun analyze(image: ImageProxy) = if (textMode()) text.analyze(image) else code.analyze(image)
    override fun getDefaultTargetResolution(): Size? = code.defaultTargetResolution
    override fun getTargetCoordinateSystem(): Int = ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED
    override fun updateTransform(matrix: Matrix?) {
        code.updateTransform(matrix)
        text.sensorToView = matrix?.let { Matrix(it) }
    }
}

/**
 * Membaca teks hanya di dalam bingkai: bagian itu dipotong dan ditegakkan dulu, sehingga
 * jauh lebih ringan daripada membaca seluruh gambar kamera. Pembacaan berjalan di luar main thread.
 */
class TextReader(
    private val main: Executor,
    private val log: Boolean,
    private val area: () -> List<Offset>?,
    private val onRead: (List<Pair<SeenCode, Finding>>) -> Unit,
) {
    var sensorToView: Matrix? = null
    private val worker = Executors.newSingleThreadExecutor()
    private var recognizer: TextRecognizer? = null // hanya disentuh oleh worker
    @Volatile private var closed = false

    /** Dipanggil di main thread. [image] ditutup setelah selesai, jadi frame berikutnya menunggu. */
    fun analyze(image: ImageProxy) {
        val toView = sensorToView?.let { Matrix(it) }
        val frame = area()
        if (closed || toView == null || frame == null) return image.close()
        worker.execute {
            val found = try {
                image.use { read(it, toView, frame) }
            } catch (e: Exception) {
                if (log) Log.w(TAG, "read failed", e)
                null
            }
            if (found != null) main.execute { if (!closed) onRead(found) }
        }
    }

    fun close() {
        closed = true
        worker.execute { recognizer?.close() }
        worker.shutdown()
    }

    private fun read(image: ImageProxy, sensorToView: Matrix, frame: List<Offset>): List<Pair<SeenCode, Finding>>? {
        val start = SystemClock.elapsedRealtime()
        val bufferToView = Matrix()
        if (!image.imageInfo.sensorToBufferTransformMatrix.invert(bufferToView)) return null
        bufferToView.postConcat(sensorToView)

        // Sedikit lebih lebar dari bingkai, supaya teks yang terpotong di tepi bisa dikenali lalu dibuang.
        val margin = (frame[2].y - frame[0].y) * 0.15f
        val left = frame[0].x - margin
        val top = frame[0].y - margin
        val scale = 1f / bufferToView.mapRadius(1f) // satu piksel hasil = satu piksel kamera
        val width = ((frame[2].x + margin - left) * scale).roundToInt()
        val height = ((frame[2].y + margin - top) * scale).roundToInt()
        if (width < 32 || height < 32) return null
        val crop = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val source = image.toBitmap()
        Canvas(crop).run {
            drawColor(Color.GRAY)
            bufferToView.postTranslate(-left, -top)
            bufferToView.postScale(scale, scale)
            drawBitmap(source, bufferToView, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        source.recycle()

        val prepared = SystemClock.elapsedRealtime()
        val reader = recognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { recognizer = it }
        val text = Tasks.await(reader.process(InputImage.fromBitmap(crop, 0)))
        val found = locate(text, frame) { x, y -> Offset(x / scale + left, y / scale + top) }
        if (log) {
            val now = SystemClock.elapsedRealtime()
            Log.i(TAG, "crop=${width}x$height prepare=${prepared - start}ms ocr=${now - prepared}ms " +
                "lines=${text.textBlocks.sumOf { it.lines.size }} found=${found.size}")
        }
        return found
    }

    /** Temuan yang seluruhnya terbaca dan titik tengahnya di dalam [frame], beserta letaknya di layar. */
    private fun locate(text: Text, frame: List<Offset>, toView: (Float, Float) -> Offset): List<Pair<SeenCode, Finding>> {
        fun corners(points: Array<android.graphics.Point>?) =
            points?.takeIf { it.size == 4 }?.map { toView(it.x.toFloat(), it.y.toFloat()) }

        val source = text.textBlocks.flatMap { it.lines }.mapNotNull { line -> corners(line.cornerPoints)?.let { line to it } }
        val lines = source.map { (line, corners) -> TextLine(line.text, corners) }
        val margin = (frame[2].y - frame[0].y) * 0.13f
        return findAll(lines).mapNotNull { (index, range, finding) ->
            // Ambil hanya kata yang memuat temuan, bukan seluruh baris.
            var from = 0
            val words = source[index].first.elements.filter { word ->
                val at = lines[index].text.indexOf(word.text, from)
                if (at < 0) return@filter false
                from = at + word.text.length
                at <= range.last && from > range.first
            }.mapNotNull { corners(it.cornerPoints) }
            val box = if (words.isEmpty()) lines[index].corners
            else listOf(words.first()[0], words.last()[1], words.last()[2], words.first()[3])
            val middle = (box[0] + box[2]) / 2f
            val inside = middle.x in frame[0].x..frame[2].x && middle.y in frame[0].y..frame[2].y
            // Menempel di tepi potongan berarti kemungkinan besar ada huruf yang tidak ikut terbaca.
            val whole = box.all { it.x > frame[0].x - margin && it.x < frame[2].x + margin }
            if (inside && whole) SeenCode(finding.value.lowercase(), finding.kind.name, box) to finding else null
        }
    }

    private companion object {
        const val TAG = "TenereText"
    }
}
