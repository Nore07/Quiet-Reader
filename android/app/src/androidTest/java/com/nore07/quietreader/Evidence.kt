package com.nore07.quietreader

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Opt-in, test variant only. Never takes a screenshot of other apps or the status bar. */
fun AndroidComposeTestRule<*, MainActivity>.capture(name: String) {
    if (InstrumentationRegistry.getArguments().getString("evidence") != "true") return
    waitForIdle()
    val bitmap = runOnIdle {
        check(activity.packageName.endsWith(".qa"))
        val view = activity.window.decorView
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }
    File(activity.cacheDir, "$name.png").outputStream().use {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
    }
    bitmap.recycle()
}
