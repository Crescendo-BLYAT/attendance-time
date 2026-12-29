package com.crescendotime.attendancetime.server

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File

/**
 * The second place for backups: a USB drive, memory card or any folder the person picked. Only the
 * app may write there, so it does what the server does by itself on Windows.
 */
object SecondFolder {
    private const val EXT = ".attbak"
    private const val KEEP = 14 // automatic copies, as in care.go
    private const val HELD = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    fun name(c: Context): String? = c.prefs.getString("folder_name", null)
    fun ok(c: Context): Boolean = c.prefs.getBoolean("folder_ok", true)

    fun set(c: Context, tree: Uri) {
        clear(c)
        c.contentResolver.takePersistableUriPermission(tree, HELD)
        // Such as "primary:Documents/Backups" or "1A2B-3C4D:Backups".
        val id = DocumentsContract.getTreeDocumentId(tree)
        val label = runCatching { c.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
        val away = if (id.startsWith("primary:")) "This tablet, " else if (Regex("^[0-9A-F]{4}-[0-9A-F]{4}:").containsMatchIn(id)) "USB drive or card, " else ""
        c.prefs.edit().putString("folder", tree.toString()).putString("folder_name", away + (label ?: "chosen folder")).putBoolean("folder_ok", true).apply()
    }

    fun clear(c: Context) {
        c.prefs.getString("folder", null)?.let { runCatching { c.contentResolver.releasePersistableUriPermission(Uri.parse(it), HELD) } }
        c.prefs.edit().remove("folder").remove("folder_name").remove("folder_ok").apply()
    }

    /** Copies what is missing there. Without the drive it does nothing and catches up later. */
    @Synchronized fun copy(c: Context) {
        val tree = Uri.parse(c.prefs.getString("folder", null) ?: return)
        val ok = runCatching { fill(c, tree) }.isSuccess
        if (c.prefs.getString("folder", null) == tree.toString()) c.prefs.edit().putBoolean("folder_ok", ok).apply()
    }

    private fun fill(c: Context, tree: Uri) {
        val r = c.contentResolver
        val top = DocumentsContract.getTreeDocumentId(tree)
        val there = HashMap<String, String>()
        r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, top), arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)!!
            .use { while (it.moveToNext()) there[it.getString(1) ?: continue] = it.getString(0) }
        fun remove(id: String) = DocumentsContract.deleteDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, id))
        there.filterKeys { it.endsWith("$EXT.part") }.forEach { (_, id) -> runCatching { remove(id) } } // the drive was pulled out halfway
        val here = File(c.dataFolder, "backups").listFiles { f -> f.name.endsWith(EXT) }.orEmpty().associateBy { it.name }
        val old = (there.keys + here.keys).filter { it.endsWith(" daily$EXT") }.distinct().sortedDescending().drop(KEEP).toSet()
        old.forEach { n -> there[n]?.let { runCatching { remove(it) } } }
        for ((name, file) in here) {
            if (name in there || name in old) continue
            val doc = DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, top), "application/octet-stream", "$name.part")!!
            r.openOutputStream(doc, "w")!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            DocumentsContract.renameDocument(r, doc, name)
        }
    }
}
