package com.ctmanager

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : Activity() {
    private val pickFolderRequest = 4101
    private var currentFolder: DocumentFile? = null
    private lateinit var content: LinearLayout
    private lateinit var locationLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        restoreFolder()
    }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(0xFF101114.toInt())
        }

        val title = TextView(this).apply {
            text = "CT Manager"
            textSize = 25f
            setTextColor(0xFFFFFFFF.toInt())
        }
        page.addView(title)

        locationLabel = TextView(this).apply {
            text = "Pilih folder untuk mulai"
            textSize = 13f
            setTextColor(0xFFB8BBC4.toInt())
            setPadding(0, 8, 0, 14)
        }
        page.addView(locationLabel)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(actionButton("Pilih folder") { chooseFolder() })
        actions.addView(actionButton("Folder baru") { createItem(true) })
        actions.addView(actionButton("File baru") { createItem(false) })
        page.addView(actions)

        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 12, 0, 0)
        }
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(page)
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 11f
        setOnClickListener { action() }
    }

    private fun chooseFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickFolderRequest)
    }

    @Deprecated("Using the activity result callback for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickFolderRequest && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val flags = data.flags and
                (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags)
            currentFolder = DocumentFile.fromTreeUri(this, uri)
            refreshFiles()
        }
    }

    private fun restoreFolder() {
        val permission = contentResolver.persistedUriPermissions
            .firstOrNull { it.isReadPermission && it.isWritePermission }
        if (permission != null) {
            currentFolder = DocumentFile.fromTreeUri(this, permission.uri)
            refreshFiles()
        }
    }

    private fun refreshFiles() {
        content.removeAllViews()
        val folder = currentFolder
        if (folder == null) {
            locationLabel.text = "Belum ada folder yang dipilih"
            return
        }
        locationLabel.text = folder.name ?: "Folder dipilih"
        val entries = folder.listFiles().sortedWith(
            compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase() ?: "" }
        )
        if (entries.isEmpty()) {
            addMessage("Folder ini kosong.")
            return
        }
        entries.forEach { file ->
            val row = TextView(this).apply {
                text = (if (file.isDirectory) "📁  " else "📄  ") + (file.name ?: "Tanpa nama")
                textSize = 16f
                setTextColor(0xFFF0F0F0.toInt())
                setPadding(12, 15, 12, 15)
                setBackgroundColor(0xFF1B1D22.toInt())
                setOnClickListener {
                    if (file.isDirectory) {
                        currentFolder = file
                        refreshFiles()
                    } else {
                        openFile(file)
                    }
                }
                setOnLongClickListener {
                    confirmDelete(file)
                    true
                }
            }
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = 6
            content.addView(row, params)
        }
    }

    private fun addMessage(message: String) {
        content.addView(TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(0xFFB8BBC4.toInt())
            setPadding(8, 18, 8, 18)
        })
    }

    private fun createItem(isFolder: Boolean) {
        val parent = currentFolder ?: run {
            toast("Pilih folder dulu")
            return
        }
        val input = EditText(this).apply {
            hint = if (isFolder) "Nama folder" else "nama.txt"
        }
        AlertDialog.Builder(this)
            .setTitle(if (isFolder) "Buat folder" else "Buat file teks")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Buat") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank() || name.contains("/")) {
                    toast("Nama tidak valid")
                    return@setPositiveButton
                }
                val created = if (isFolder) parent.createDirectory(name)
                    else parent.createFile("text/plain", name)
                if (created == null) toast("Gagal membuat item") else refreshFiles()
            }.show()
    }

    private fun openFile(file: DocumentFile) {
        val mime = file.type ?: ""
        if (!(mime.startsWith("text/") || file.name?.endsWith(".txt", true) == true ||
                    file.name?.endsWith(".md", true) == true ||
                    file.name?.endsWith(".json", true) == true)) {
            showInfo(file)
            return
        }
        try {
            val text = contentResolver.openInputStream(file.uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream)).readText()
            } ?: ""
            val editor = EditText(this).apply {
                setText(text)
                gravity = Gravity.TOP
                minLines = 12
                setTextColor(0xFFEEEEEE.toInt())
                setHintTextColor(0xFF888888.toInt())
                setBackgroundColor(0xFF181A1F.toInt())
                setPadding(18, 18, 18, 18)
            }
            AlertDialog.Builder(this)
                .setTitle(file.name ?: "Editor")
                .setView(editor)
                .setNegativeButton("Tutup", null)
                .setPositiveButton("Simpan") { _, _ ->
                    try {
                        contentResolver.openOutputStream(file.uri, "wt")?.use {
                            it.write(editor.text.toString().toByteArray(Charsets.UTF_8))
                        }
                        toast("File disimpan")
                    } catch (_: Exception) {
                        toast("Gagal menyimpan file")
                    }
                }.show()
        } catch (_: Exception) {
            toast("Tidak bisa membuka file")
        }
    }

    private fun showInfo(file: DocumentFile) {
        AlertDialog.Builder(this)
            .setTitle(file.name ?: "Info file")
            .setMessage("Tipe: ${file.type ?: "Tidak diketahui"}\nUkuran: ${file.length()} bytes\nLokasi: ${file.uri}")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun confirmDelete(file: DocumentFile) {
        AlertDialog.Builder(this)
            .setTitle("Hapus item?")
            .setMessage("Hapus ${file.name}?")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                if (file.delete()) refreshFiles() else toast("Tidak bisa menghapus item")
            }.show()
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
