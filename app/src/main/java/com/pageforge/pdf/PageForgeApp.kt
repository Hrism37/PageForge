package com.pageforge.pdf

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class PageForgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
    }
}
