package com.nore07.quietreader

import android.app.Application
import android.content.ComponentCallbacks2
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** One database and write queue per app, including across activity replacement. */
class QuietApplication : Application() {
    val database by lazy { ReaderDatabase.open(this) }
    val io = Dispatchers.IO.limitedParallelism(1)
    val writes = CoroutineScope(SupervisorJob() + io)
    val library by lazy { Library(File(filesDir, "books"), database) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            EpubImages.clear()
            PdfBook.clear()
        }
    }
}
