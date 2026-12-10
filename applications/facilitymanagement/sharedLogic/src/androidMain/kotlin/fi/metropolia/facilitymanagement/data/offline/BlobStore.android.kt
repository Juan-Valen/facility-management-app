package fi.metropolia.facilitymanagement.data.offline

import fi.metropolia.facilitymanagement.data.settings.AndroidPlatform
import java.io.File

private class FileBlobStore(private val dir: File) : BlobStore {
    init { dir.mkdirs() }
    private fun file(name: String) = File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
    override fun read(name: String): String? = file(name).takeIf { it.exists() }?.readText()
    override fun write(name: String, text: String?) {
        val f = file(name)
        if (text == null) { f.delete(); return }
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f) // atomic replace: a crash never leaves half a file
    }
}

actual fun platformBlobStore(): BlobStore =
    AndroidPlatform.appContext()?.let { FileBlobStore(File(it.filesDir, "offline")) } ?: InMemoryBlobStore()
