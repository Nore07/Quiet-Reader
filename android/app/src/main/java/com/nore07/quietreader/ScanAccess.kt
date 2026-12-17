package com.nore07.quietreader

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract

data class FolderGrant(val uri: Uri, val directory: ScanDirectory, val saved: Boolean)

/** Tree access belongs to the system. Do not keep an app-side list of private paths. */
class ScanAccess(private val context: Context, private val storage: ScanStorage) {
    private val resolver = context.contentResolver

    fun savedFolders(): List<FolderGrant> = resolver.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
        .mapNotNull { permission ->
            try { FolderGrant(permission.uri, storage.tree(permission.uri), true) }
            catch (_: RuntimeException) { null }
        }

    fun rememberFolder(uri: Uri): FolderGrant {
        val folder = storage.tree(uri)
        val saved = try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        } catch (_: SecurityException) { false }
        return FolderGrant(uri, folder, saved)
    }

    fun forgetFolder(folder: FolderGrant) {
        if (folder.saved) resolver.releasePersistableUriPermission(folder.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    @Suppress("DEPRECATION")
    fun supportsShared(): Boolean {
        // Release builds omit both permissions and therefore the broad scan option.
        val permissions = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Manifest.permission.MANAGE_EXTERNAL_STORAGE in permissions
            else Manifest.permission.READ_EXTERNAL_STORAGE in permissions
    }

    fun canReadShared(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    } catch (_: RuntimeException) {
        // Some systems have no mounted primary volume while storage is unavailable.
        false
    }

    @Suppress("DEPRECATION")
    fun volumes(): List<ScanDirectory> {
        require(supportsShared() && canReadShared())
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty().mapNotNull { volume ->
                volume.directory?.let { it to if (volume.isPrimary) "本机" else volume.getDescription(context) }
            }
        } else {
            val primary = Environment.getExternalStorageDirectory()
            val secondary = context.getExternalFilesDirs(null).filterNotNull().mapNotNull {
                it.parentFile?.parentFile?.parentFile?.parentFile
            }.filter { it != primary }
            listOf(primary to "本机") + secondary.mapIndexed { i, file -> file to ("存储卡 " + (i + 1)) }
        }
        return volumes.distinctBy { it.first }.mapNotNull { (root, name) ->
            if (Environment.getExternalStorageState(root) !in
                listOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)) null
            else storage.volume(root, name)
        }
    }
}
