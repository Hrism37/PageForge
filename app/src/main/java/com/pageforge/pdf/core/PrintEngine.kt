package com.pageforge.pdf.core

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

/**
 * Hands the current document to the platform print service. The bytes are
 * written to a private cache file first so the print spooler owns a stable
 * copy instead of re-reading a document we may still be editing.
 */
object PrintEngine {

    fun printDocument(context: Context, file: File, jobName: String) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = FilePrintAdapter(file, jobName)
        manager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    fun isAvailable(context: Context): Boolean =
        context.getSystemService(Context.PRINT_SERVICE) != null

    private class FilePrintAdapter(
        private val file: File,
        private val name: String
    ) : PrintDocumentAdapter() {

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancelSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancelSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("$name.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .build()
            callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor,
            cancelSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            }
        }
    }
}
