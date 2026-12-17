package com.nore07.quietreader

import androidx.fragment.app.FragmentActivity
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.publication.Publication

/** An isolated QA-only host, never registered in the reader APK. */
class EpubTrialActivity : FragmentActivity() {
    fun mount(publication: Publication): EpubNavigatorFragment {
        val factory = EpubNavigatorFactory(publication).createFragmentFactory(initialLocator = null)
        val navigator = factory.instantiate(classLoader, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment
        supportFragmentManager.fragmentFactory = factory
        supportFragmentManager.beginTransaction().replace(android.R.id.content, navigator).commitNow()
        return navigator
    }
}
