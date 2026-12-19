package com.hisaabkitaab.ui.care

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.hisaabkitaab.backup.BackupFormat
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/** A file the user chose to save a backup into. */
interface SaveTarget {
    fun open(): OutputStream

    /** Removes the file again, when the backup could not be written into it. */
    fun delete()
}

/** A file the user chose to read a backup from. */
fun interface OpenSource {
    fun open(): InputStream
}

/**
 * How the backup screens ask the user for a file: the phone's own save and open dialogs, which
 * reach the phone, an SD card, Google Drive or anything else the user has. The app needs no
 * storage permission and never sees other files. Tests swap in their own through
 * [LocalDocumentFiles], since a test cannot drive the system's dialog.
 */
interface DocumentFiles {
    /** Returns a function that asks where to save a file named like its argument. */
    @Composable
    fun rememberSave(onPicked: (SaveTarget?) -> Unit): (suggestedName: String) -> Unit

    /** Returns a function that asks which file to open. */
    @Composable
    fun rememberOpen(onPicked: (OpenSource?) -> Unit): () -> Unit
}

object SystemDocumentFiles : DocumentFiles {
    @Composable
    override fun rememberSave(onPicked: (SaveTarget?) -> Unit): (String) -> Unit {
        val resolver = LocalContext.current.contentResolver
        val callback = rememberUpdatedState(onPicked)
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupFormat.MIME)) { uri: Uri? ->
            callback.value(
                uri?.let {
                    object : SaveTarget {
                        // "wt": write from the start, cutting off anything a file of that name held.
                        override fun open(): OutputStream =
                            resolver.openOutputStream(it, "wt") ?: throw FileNotFoundException("The chosen file cannot be written")

                        override fun delete() {
                            try {
                                DocumentsContract.deleteDocument(resolver, it)
                            } catch (_: Exception) {
                                // Some places do not allow deleting; the half-written file stays.
                            }
                        }
                    }
                },
            )
        }
        return { name -> launcher.launch(name) }
    }

    @Composable
    override fun rememberOpen(onPicked: (OpenSource?) -> Unit): () -> Unit {
        val resolver = LocalContext.current.contentResolver
        val callback = rememberUpdatedState(onPicked)
        // Any type: a .hkbackup file has no type of its own, so the dialog could not pick it out.
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            callback.value(
                uri?.let {
                    OpenSource { resolver.openInputStream(it) ?: throw FileNotFoundException("The chosen file cannot be read") }
                },
            )
        }
        return { launcher.launch(arrayOf("*/*")) }
    }
}

val LocalDocumentFiles = staticCompositionLocalOf<DocumentFiles> { SystemDocumentFiles }
