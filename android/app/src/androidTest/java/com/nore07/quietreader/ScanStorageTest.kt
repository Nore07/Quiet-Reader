package com.nore07.quietreader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = ScanStorage(context)

    @Test fun optionalSharedAccessIsNeverGrantedByOpeningTheScanner() {
        val access = ScanAccess(context, storage)
        assertTrue(access.supportsShared())
        if (!access.canReadShared()) {
            assertThrows(IllegalArgumentException::class.java) { access.volumes() }
            assertFalse(access.canReadShared())
        }
    }

    @Test fun treeUsesStableIdAndNestedStorageFolderForSourceHints() {
        val tree = DocumentsContract.buildTreeDocumentUri(
            "com.android.externalstorage.documents", "primary:Download/WeChat/小说")
        val folder = storage.tree(tree)
        assertTrue(folder.folder.endsWith("Download/WeChat/小说"))
        assertEquals(BookOrigin.WeChat, classify(ScanFile("k","u","书名.epub",folder.folder,1))!!.origin)
        assertEquals("primary:Download/WeChat/小说", DocumentsContract.getDocumentId(Uri.parse(folder.location)))
        assertThrows(IllegalArgumentException::class.java) { storage.tree(Uri.parse("file:///Download/")) }
    }
}
