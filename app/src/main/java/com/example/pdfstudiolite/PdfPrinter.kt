package com.example.pdfstudiolite

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.File
import java.io.FileOutputStream

/** Android native print dialog (physical printers or Save as PDF). */
object PdfPrinter {
    fun print(context: Context, temporaryPdf: File, title: String, numberOfPages: Int) {
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?, callback: LayoutResultCallback?, extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) { callback?.onLayoutCancelled(); return }
                val info = PrintDocumentInfo.Builder(title)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(numberOfPages.coerceAtLeast(1)).build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?, destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?, callback: WriteResultCallback?
            ) {
                if (cancellationSignal?.isCanceled == true) { callback?.onWriteCancelled(); return }
                try {
                    requireNotNull(destination) { "Print destination missing" }
                    FileOutputStream(destination.fileDescriptor).use { out ->
                        temporaryPdf.inputStream().use { it.copyTo(out) }
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { callback?.onWriteFailed(e.message ?: "Printing failed") }
            }
            override fun onFinish() { temporaryPdf.delete() }
        }
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        printManager.print(title, adapter, null)
    }
}
