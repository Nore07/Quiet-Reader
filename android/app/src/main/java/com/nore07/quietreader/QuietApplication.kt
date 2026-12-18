package com.nore07.quietreader

import android.app.ActivityManager
import android.app.Application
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
    val scanCovers by lazy { ScanCovers(this) }
    internal val shelfCovers by lazy { ShelfCovers(this) }

    override fun onCreate() {
        super.onCreate()
        configureCaches(getSystemService(ActivityManager::class.java)?.isLowRamDevice == true)
    }

    internal fun configureCaches(lowRam: Boolean) {
        EpubImages.configureCache(lowRam)
        PdfBook.configureCache(lowRam)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Includes running-low callbacks from older devices and UI_HIDDEN on current Android.
        if (level > 0) {
            EpubImages.clear()
            PdfBook.clear()
            scanCovers.clear()
            shelfCovers.clear()
        }
    }
}
