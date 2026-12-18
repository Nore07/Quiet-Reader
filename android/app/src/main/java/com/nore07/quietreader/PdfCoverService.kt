package com.nore07.quietreader

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.*
import androidx.core.graphics.createBitmap
import androidx.core.os.BundleCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min
import kotlin.math.roundToInt

private const val INPUT = "document"
private const val OUTPUT = "thumbnail"

/** This isolated, unexported process receives one read-only descriptor, never a storage grant. */
class PdfCoverService : Service() {
    private val worker = HandlerThread("pdf-thumbnail")

    override fun onCreate() {
        super.onCreate()
        worker.start()
    }

    private fun render(input: ParcelFileDescriptor): Bitmap? = PdfRenderer(input).use { renderer ->
        if (renderer.pageCount !in 1..PdfBook.MAX_PAGES) return null
        renderer.openPage(0).use { page ->
            if (page.width !in 1..100_000 || page.height !in 1..100_000) return null
            val scale = min(EpubImages.THUMB_WIDTH.toFloat() / page.width,
                EpubImages.THUMB_HEIGHT.toFloat() / page.height)
            val image = createBitmap((page.width * scale).roundToInt().coerceAtLeast(1),
                (page.height * scale).roundToInt().coerceAtLeast(1))
            image.eraseColor(Color.WHITE)
            page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            image
        }
    }

    override fun onBind(intent: Intent): IBinder = Messenger(Handler(worker.looper) { request ->
        val image = try {
            BundleCompat.getParcelable(request.data, INPUT, ParcelFileDescriptor::class.java)?.use(::render)
        } catch (_: Exception) { null }
        try {
            request.replyTo?.send(Message.obtain().apply { data = Bundle().apply { putParcelable(OUTPUT, image) } })
        } catch (_: RemoteException) { /* The results screen closed. */ }
        true
    }).binder

    override fun onDestroy() {
        worker.quitSafely()
        super.onDestroy()
    }
}

/** All requests are serialized by the preview loader. Close the binding even on cancellation. */
internal suspend fun pdfThumbnail(context: Context, input: ParcelFileDescriptor): Bitmap? =
    withContext(Dispatchers.Main.immediate) {
        val response = CompletableDeferred<Bitmap?>()
        val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
            response.complete(BundleCompat.getParcelable(message.data, OUTPUT, Bitmap::class.java))
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (response.isCompleted) return
                try {
                    Messenger(service).send(Message.obtain().apply {
                        replyTo = reply
                        data = Bundle().apply { putParcelable(INPUT, input) }
                    })
                } catch (_: RemoteException) { response.complete(null) }
            }

            override fun onServiceDisconnected(name: ComponentName) { response.complete(null) }
            override fun onBindingDied(name: ComponentName) { response.complete(null) }
            override fun onNullBinding(name: ComponentName) { response.complete(null) }
        }
        val intent = Intent(context, PdfCoverService::class.java)
        if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) return@withContext null
        try {
            withTimeoutOrNull(6000) { response.await() }
        } finally {
            response.cancel()
            context.unbindService(connection)
        }
    }
