package com.nore07.quietreader

import android.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser
import java.io.File

/** Exercises only the two built-in, script-free Chinese fixtures on the real WebView. */
@RunWith(AndroidJUnit4::class)
class ReadiumTrialTest {
    @Test fun epub2() = exercise(2)
    @Test fun epub3() = exercise(3)

    private fun exercise(version: Int) {
        ActivityScenario.launch(EpubTrialActivity::class.java).use { scenario ->
            lateinit var host: EpubTrialActivity
            scenario.onActivity { host = it }
            check(host.packageName.endsWith(".qa"))
            val file = File.createTempFile("trial-", ".epub", host.cacheDir)
            try {
                file.writeBytes(EpubFixture.create(version))
                runBlocking {
                    val retriever = AssetRetriever(host.contentResolver, DefaultHttpClient())
                    val asset = requireNotNull(retriever.retrieve(file.toUrl()).getOrNull())
                    val publication = requireNotNull(PublicationOpener(EpubParser())
                        .open(asset, allowUserInteraction = false).getOrNull())
                    try {
                        assertEquals(2, publication.readingOrder.size)
                        withContext(Dispatchers.Main) {
                            verifyNavigator(host.mount(publication))
                        }
                    } finally {
                        scenario.close()
                        publication.close()
                    }
                }
            } finally {
                file.delete()
            }
        }
    }

    private suspend fun verifyNavigator(nav: EpubNavigatorFragment) {
        suspend fun waitUntil(probe: suspend () -> Boolean) {
            withTimeout(15_000) { while (!probe()) delay(80) }
        }
        waitUntil { nav.evaluateJavascript("!!document.getElementById('first')") == "true" }
        val before = nav.currentLocator.value
        assertTrue(nav.goForward(animated = false))
        waitUntil { nav.currentLocator.value != before }
        suspend fun select(id: String) = run {
            val code = """(function(){
              const target=document.getElementById('$id');
              const s=window.getSelection(), r=document.createRange();
              r.selectNodeContents(target);s.removeAllRanges();s.addRange(r);
              return s.toString();
            })()"""
            assertTrue(nav.evaluateJavascript(code).orEmpty().contains(EpubFixture.sentence))
            requireNotNull(nav.currentSelection()).locator
        }
        val first = select("first")
        val second = select("second")
        assertEquals(EpubFixture.sentence, second.text.highlight)
        assertNotEquals(first, second)
        nav.clearSelection()
        val mark = Decoration("two", second, Decoration.Style.Highlight(Color.YELLOW))
        nav.applyDecorations(listOf(mark), "trial")
        assertTrue(nav.go(second))
        waitUntil {
            nav.evaluateJavascript("""(function(){
                const r = document.getElementById('second').getBoundingClientRect();
                const a = document.getElementById('first').getBoundingClientRect();
                return r.left < innerWidth && r.right > 0 && a.right <= 0;
            })()""") == "true"
        }
        nav.applyDecorations(emptyList(), "trial")
    }
}
