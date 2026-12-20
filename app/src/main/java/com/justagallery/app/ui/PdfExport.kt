package com.justagallery.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.print.PrintHelper
import com.justagallery.app.data.Media
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Save as PDF and Print. Android's own PdfDocument and print framework; nothing is uploaded anywhere.

/** PdfDocument keeps every page in memory until it is written, so one PDF is limited to a size every phone can hold. */
private const val MAX_PDF_PHOTOS = 40

/** A4 is 595 x 842 points. Each photo gets its own page, turned to landscape when the photo is wide, scaled to fit. */
internal suspend fun writePdf(context: Context, items: List<Media>, out: OutputStream): Int {
    val document = PdfDocument()
    var pages = 0
    try {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for (media in items) {
            if (media.isVideo) continue
            val photo = decodePhoto(context, media.uri, 1600) ?: continue
            val wide = photo.width > photo.height
            val pageW = if (wide) 842 else 595
            val pageH = if (wide) 595 else 842
            val page = document.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pages + 1).create())
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            val margin = 28f
            val scale = minOf((pageW - 2 * margin) / photo.width, (pageH - 2 * margin) / photo.height)
            val w = photo.width * scale
            val h = photo.height * scale
            val left = (pageW - w) / 2f
            val top = (pageH - h) / 2f
            canvas.drawBitmap(photo, null, RectF(left, top, left + w, top + h), paint)
            document.finishPage(page)
            // Not recycled: the PDF writer may still read the pixels until the document is written
            pages++
        }
        check(pages > 0) { "No photos to put in a PDF" }
        document.writeTo(out)
    } finally {
        document.close()
    }
    return pages
}

private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

/**
 * Returns a function that asks where to save, then writes a multi-page A4 PDF of the photos it was given.
 * The system file picker is used, so no storage permission is needed on any Android version.
 */
@Composable
internal fun rememberPdfExporter(): (List<Media>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(emptyList<Media>()) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val items = pending
        pending = emptyList()
        if (uri != null && items.isNotEmpty()) {
            busy = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        checkNotNull(context.contentResolver.openOutputStream(uri)).use { writePdf(context, items, it) }
                    }.isSuccess
                }
                busy = false
                Pill.show(if (ok) "PDF saved" else "Couldn't save the PDF")
            }
        }
    }
    if (busy) GlassDialog({}, confirmButton = {}, title = { Text("Creating PDF…") },
        text = { LinearProgressIndicator() })
    return { items ->
        val photos = items.filter { !it.isVideo }
        when {
            photos.isEmpty() -> Pill.show("Choose at least one photo")
            photos.size > MAX_PDF_PHOTOS -> Pill.show("Choose up to $MAX_PDF_PHOTOS photos for one PDF")
            else -> {
                pending = photos
                runCatching { picker.launch("JustAGallery_${stamp()}.pdf") }
                    .onFailure { Pill.show("No file picker found") }
            }
        }
    }
}

/** Streams a finished PDF file to the system print dialog. */
private class PdfPrintAdapter(private val file: File, private val name: String) : PrintDocumentAdapter() {
    override fun onLayout(
        old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?,
        callback: LayoutResultCallback, extras: Bundle?
    ) {
        if (cancel?.isCanceled == true) { callback.onLayoutCancelled(); return }
        callback.onLayoutFinished(PrintDocumentInfo.Builder(name)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(), true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?, destination: ParcelFileDescriptor, cancel: CancellationSignal?,
        callback: WriteResultCallback
    ) {
        try {
            FileInputStream(file).use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            callback.onWriteFailed(e.message)
        }
    }
}

/**
 * Returns a function that opens the system print dialog. One photo goes through PrintHelper (with its fit-to-page
 * option); several photos are put into a temporary PDF first so they print as one job, one photo per page.
 */
@Composable
internal fun rememberPrinter(): (List<Media>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return { items ->
        val photos = items.filter { !it.isVideo }
        val host = context.findActivity() ?: context
        when {
            photos.isEmpty() -> Pill.show("Choose at least one photo")
            photos.size > MAX_PDF_PHOTOS -> Pill.show("Choose up to $MAX_PDF_PHOTOS photos to print at once")
            photos.size == 1 -> runCatching {
                PrintHelper(host).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }
                    .printBitmap("JustAGallery photo", Uri.parse(photos[0].uri))
            }.onFailure { Pill.show("Couldn't open the print dialog") }
            else -> scope.launch {
                val file = withContext(Dispatchers.IO) {
                    context.cacheDir.listFiles { f -> f.name.startsWith("print_") }?.forEach { it.delete() }
                    val target = File(context.cacheDir, "print_${stamp()}.pdf")
                    runCatching { target.outputStream().use { writePdf(context, photos, it) }; target }.getOrNull()
                }
                if (file == null) Pill.show("Couldn't prepare the photos to print")
                else runCatching {
                    (host.getSystemService(Context.PRINT_SERVICE) as PrintManager)
                        .print("JustAGallery photos", PdfPrintAdapter(file, "JustAGallery photos"), null)
                }.onFailure { Pill.show("Couldn't open the print dialog") }
            }
        }
    }
}
