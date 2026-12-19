package com.hisaabkitaab.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A backup taken apart, for tests that damage or rewrite one piece of it. */
class ZipBytes(val entries: LinkedHashMap<String, ByteArray>) {
    var manifest: BackupManifest
        get() = BackupFormat.decode(entries.getValue(BackupFormat.MANIFEST).decodeToString())
        set(value) { entries[BackupFormat.MANIFEST] = BackupFormat.encode(value).toByteArray() }

    /** Replaces a file and updates its hash and size in the manifest, as a forger would. */
    fun replaceAndRehash(path: String, bytes: ByteArray) {
        entries[path] = bytes
        manifest = manifest.copy(
            files = manifest.files.map { if (it.path == path) it.copy(sha256 = Sha256.of(bytes), size = bytes.size.toLong()) else it },
        )
    }

    /** Runs SQL on the backup's database and rehashes it. */
    fun editDatabase(dir: File, vararg sql: String) {
        dir.mkdirs()
        val file = File(dir, "edit-${System.nanoTime()}.db")
        file.writeBytes(entries.getValue(BackupFormat.DATABASE))
        val c = BundledSQLiteDriver().open(file.absolutePath)
        try { sql.forEach { c.execSQL(it) } } finally { c.close() }
        replaceAndRehash(BackupFormat.DATABASE, file.readBytes())
        file.delete()
    }

    fun bytes(): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    companion object {
        fun of(bytes: ByteArray): ZipBytes {
            val map = LinkedHashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    map[e.name] = zip.readBytes()
                }
            }
            return ZipBytes(map)
        }
    }
}
