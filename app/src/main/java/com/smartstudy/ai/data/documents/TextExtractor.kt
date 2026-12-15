package com.smartstudy.ai.data.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.domain.extraction.ExtractedPage
import com.smartstudy.ai.domain.extraction.ExtractionException
import com.smartstudy.ai.domain.extraction.OoxmlTextExtractor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PageText(val page: ExtractedPage, val ocrUsed: Boolean)

/** All on the device: PDF text (PdfBox), Word/PowerPoint (OOXML), text files, and ML Kit OCR. */
@Singleton
class TextExtractor @Inject constructor(@ApplicationContext private val context: Context) {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    @Volatile private var pdfBoxReady = false

    suspend fun extract(doc: DocumentEntity): List<PageText> = withContext(Dispatchers.IO) {
        val file = File(doc.localPath)
        if (!file.exists()) throw ExtractionException("The stored file is missing")
        val pages = when {
            doc.mimeType == "application/pdf" -> pdf(file)
            doc.mimeType.endsWith("wordprocessingml.document") -> file.inputStream().use { OoxmlTextExtractor.extractDocx(it) }.map { PageText(it, false) }
            doc.mimeType.endsWith("presentationml.presentation") -> file.inputStream().use { OoxmlTextExtractor.extractPptx(it) }.map { PageText(it, false) }
            doc.mimeType == "text/plain" -> text(file)
            doc.mimeType.startsWith("image/") -> listOf(PageText(ExtractedPage(1, ocr(InputImage.fromFilePath(context, Uri.fromFile(file)))), true))
            else -> throw ExtractionException("Unsupported file type")
        }
        if (pages.none { it.page.text.isNotBlank() }) throw ExtractionException("No readable text was found in this file")
        pages
    }

    private suspend fun pdf(file: File): List<PageText> {
        if (!pdfBoxReady) { PDFBoxResourceLoader.init(context); pdfBoxReady = true }
        val texts = PDDocument.load(file).use { pdf ->
            if (pdf.isEncrypted) throw ExtractionException("This PDF is password-protected")
            val n = pdf.numberOfPages.coerceAtMost(MAX_PAGES)
            val stripper = PDFTextStripper()
            (1..n).map { i -> stripper.startPage = i; stripper.endPage = i; stripper.getText(pdf).trim() }
        }
        // Scanned pages have no text layer: render them and read them with OCR.
        val needOcr = texts.withIndex().filter { it.value.length < MIN_TEXT_CHARS }.map { it.index }
        val ocrTexts = if (needOcr.isEmpty()) emptyMap() else ocrPdfPages(file, needOcr)
        return texts.mapIndexed { i, t ->
            ocrTexts[i]?.let { PageText(ExtractedPage(i + 1, it), true) } ?: PageText(ExtractedPage(i + 1, t), false)
        }
    }

    private suspend fun ocrPdfPages(file: File, indices: List<Int>): Map<Int, String> {
        val out = HashMap<Int, String>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                for (i in indices) {
                    if (i >= renderer.pageCount) continue
                    renderer.openPage(i).use { page ->
                        val scale = (2000f / maxOf(page.width, page.height)).coerceIn(1f, 3f)
                        val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out[i] = ocr(InputImage.fromBitmap(bmp, 0))
                        bmp.recycle()
                    }
                }
            }
        }
        return out
    }

    private fun text(file: File): List<PageText> {
        val all = file.readText(Charsets.UTF_8)
        val pages = mutableListOf<PageText>()
        val sb = StringBuilder()
        for (line in all.lines()) {
            if (sb.length + line.length > OoxmlTextExtractor.WORD_SECTION_CHARS && sb.isNotEmpty()) {
                pages += PageText(ExtractedPage(pages.size + 1, sb.toString().trim()), false); sb.clear()
            }
            sb.append(line).append('\n')
        }
        if (sb.isNotBlank()) pages += PageText(ExtractedPage(pages.size + 1, sb.toString().trim()), false)
        return pages
    }

    private suspend fun ocr(image: InputImage): String = recognizer.process(image).await().text

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
    }

    companion object {
        const val MAX_PAGES = 300
        const val MIN_TEXT_CHARS = 25
    }
}
