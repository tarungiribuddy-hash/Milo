package com.example.integrations.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import com.example.domain.model.ParsedCandidate
import com.example.domain.model.TransactionSource
import com.example.domain.parser.TransactionParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrResult(
    val fileName: String,
    val rawText: String,
    val candidate: ParsedCandidate,
    val pageCount: Int = 1
)

object OcrService {
    private const val MAX_PDF_PAGES = 3

    suspend fun extractFromImage(context: Context, uri: Uri): OcrResult = withContext(Dispatchers.IO) {
        val label = resolveName(context, uri) ?: "Receipt Image"
        val input = InputImage.fromFilePath(context, uri)
        val extracted = processWithMlKit(input)
        val parsed = TransactionParser.parseReceiptOcr(extracted, TransactionSource.OCR_IMAGE)
        OcrResult(label, extracted, parsed, 1)
    }

    suspend fun extractFromPdf(context: Context, uri: Uri): OcrResult = withContext(Dispatchers.IO) {
        val label = resolveName(context, uri) ?: "Receipt PDF"
        val buffer = StringBuilder()
        var pagesDone = 0

        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("Could not open selected PDF.")

        descriptor.use { fd ->
            PdfRenderer(fd).use { pdf ->
                val limit = pdf.pageCount.coerceAtMost(MAX_PDF_PAGES)
                for (pageIndex in 0 until limit) {
                    pdf.openPage(pageIndex).use { page ->
                        val w = (page.width * 2).coerceIn(600, 1600)
                        val h = (page.height * 2).coerceIn(800, 2200)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val pageText = processWithMlKit(InputImage.fromBitmap(bmp, 0))
                            if (pageText.isNotBlank()) {
                                if (buffer.isNotEmpty()) buffer.append('\n')
                                buffer.append(pageText)
                            }
                            pagesDone++
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
        }

        val text = buffer.toString()
        val parsed = TransactionParser.parseReceiptOcr(text, TransactionSource.OCR_PDF)
        OcrResult(label, text, parsed, pagesDone)
    }

    private suspend fun processWithMlKit(image: InputImage): String =
        suspendCancellableCoroutine { continuation ->
            val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            client.process(image)
                .addOnSuccessListener { visionText ->
                    client.close()
                    if (continuation.isActive) {
                        continuation.resume(visionText.text)
                    }
                }
                .addOnFailureListener { exc ->
                    client.close()
                    if (continuation.isActive) {
                        continuation.resumeWithException(exc)
                    }
                }
            continuation.invokeOnCancellation { client.close() }
        }

    private fun resolveName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
        }.getOrNull()
    }
}
