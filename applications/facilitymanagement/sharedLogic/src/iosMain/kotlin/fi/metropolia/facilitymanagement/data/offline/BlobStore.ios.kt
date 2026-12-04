package fi.metropolia.facilitymanagement.data.offline

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class FileBlobStore(private val dir: String) : BlobStore {
    init {
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
    }
    private fun path(name: String) = "$dir/" + name.replace(Regex("[^A-Za-z0-9._-]"), "_")
    override fun read(name: String): String? = NSString.stringWithContentsOfFile(path(name), NSUTF8StringEncoding, null)
    override fun write(name: String, text: String?) {
        if (text == null) {
            NSFileManager.defaultManager.removeItemAtPath(path(name), null)
            return
        }
        NSString.create(string = text).writeToFile(path(name), atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }
}

actual fun platformBlobStore(): BlobStore {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String
        ?: return InMemoryBlobStore()
    return FileBlobStore("$base/weclean-offline")
}
