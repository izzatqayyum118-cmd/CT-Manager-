package com.ctmanager

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : Activity() {
    companion object {
        init { System.loadLibrary("ctnative") }
        @JvmStatic external fun nativeFileLabel(name: String): String
    }
    private val pickFolderRequest = 4101
    private var currentFolder: DocumentFile? = null
    private var rootFolder: DocumentFile? = null
    private lateinit var content: LinearLayout
    private lateinit var locationLabel: TextView
    private lateinit var shizukuStatus: TextView
    private val shizukuRequestCode = 2407
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == shizukuRequestCode) {
            updateShizukuStatus()
            toast(if (grantResult == PackageManager.PERMISSION_GRANTED) "Izin Shizuku diberikan" else "Izin Shizuku ditolak")
        }
    }
    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener { updateShizukuStatus() }
    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener { updateShizukuStatus() }
    private val bg = 0xFF111315.toInt()
    private val panel = 0xFF1B1F21.toInt()
    private val muted = 0xFF929A98.toInt()
    private val white = 0xFFF0F3F1.toInt()
    private val accent = 0xFFB6E36A.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        Shizuku.addBinderReceivedListener(shizukuBinderListener)
        Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
        buildScreen()
        restoreFolder()
        updateShizukuStatus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(12))
            setBackgroundColor(bg)
        }

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mark = TextView(this).apply {
            text = "CT"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(bg)
            gravity = Gravity.CENTER
            setBackgroundColor(accent)
            val size = dp(42)
            layoutParams = LinearLayout.LayoutParams(size, size)
        }
        brand.addView(mark)
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        brandText.addView(label("CT MANAGER", 18f, white, true))
        brandText.addView(label("FILE EXPLORER  /  ANDROID", 10f, muted))
        brand.addView(brandText)
        page.addView(brand)

        page.addView(label("Your files,\nunder control.", 27f, white, true).apply {
            setPadding(0, dp(28), 0, dp(5))
        })
        page.addView(label("Pilih folder untuk mulai mengelola file.", 13f, muted).apply {
            setPadding(0, 0, 0, dp(18))
        })

        val pick = actionButton("PILIH FOLDER", true) { chooseFolder() }
        page.addView(pick, LinearLayout.LayoutParams(-1, dp(48)))

        val shizukuCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(panel)
        }
        shizukuCard.addView(label("SHIZUKU ACCESS", 10f, muted, true))
        shizukuStatus = label("Memeriksa layanan Shizuku…", 13f, white, true).apply {
            setPadding(0, dp(5), 0, dp(9))
        }
        shizukuCard.addView(shizukuStatus)
        shizukuCard.addView(actionButton("CEK / MINTA IZIN", false) { requestShizukuAccess() })
        val shizukuParams = LinearLayout.LayoutParams(-1, -2)
        shizukuParams.topMargin = dp(10)
        page.addView(shizukuCard, shizukuParams)

        val locationCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(panel)
        }
        locationCard.addView(label("LOKASI SEKARANG", 10f, muted, true))
        locationLabel = label("Belum ada folder dipilih", 14f, white, true).apply {
            setPadding(0, dp(5), 0, 0)
        }
        locationCard.addView(locationLabel)
        val cardParams = LinearLayout.LayoutParams(-1, -2)
        cardParams.topMargin = dp(16)
        page.addView(locationCard, cardParams)

        val section = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(22), 0, dp(10))
        }
        section.addView(label("FILE & FOLDER", 12f, white, true))
        section.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        section.addView(label("TAP UNTUK BUKA", 9f, muted))
        page.addView(section)

        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        footer.addView(actionButton("＋  FOLDER", false) { createItem(true) },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) })
        footer.addView(actionButton("＋  FILE", false) { createItem(false) },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(6) })
        page.addView(footer)
        setContentView(page)
    }

    private fun actionButton(textValue: String, primary: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = textValue
            textSize = 11f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (primary) bg else white)
            setBackgroundColor(if (primary) accent else panel)
            setOnClickListener { action() }
        }

    private fun requestShizukuAccess() {
        try {
            if (!Shizuku.pingBinder()) {
                toast("Jalankan layanan Shizuku terlebih dahulu")
                return
            }
            if (Shizuku.isPreV11()) {
                toast("Versi Shizuku ini belum didukung")
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                toast("CT Manager sudah diberi izin Shizuku")
            } else {
                Shizuku.requestPermission(shizukuRequestCode)
            }
            updateShizukuStatus()
        } catch (_: Exception) {
            toast("Shizuku belum siap. Periksa layanan Shizuku.")
            updateShizukuStatus()
        }
    }

    private fun updateShizukuStatus() {
        if (!::shizukuStatus.isInitialized) return
        val status = try {
            when {
                !Shizuku.pingBinder() -> "Tidak aktif — jalankan Shizuku"
                Shizuku.isPreV11() -> "Versi lama — perlu Shizuku v11+"
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ->
                    "Terhubung • izin diberikan (UID ${Shizuku.getUid()})"
                else -> "Terhubung • izin belum diberikan"
            }
        } catch (_: Exception) {
            "Belum terhubung"
        }
        runOnUiThread { shizukuStatus.text = status }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        Shizuku.removeBinderReceivedListener(shizukuBinderListener)
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener)
        super.onDestroy()
    }

    private fun chooseFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickFolderRequest)
    }

    @Deprecated("Using activity result callback for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickFolderRequest && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val flags = data.flags and
                (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags)
            rootFolder = DocumentFile.fromTreeUri(this, uri)
            currentFolder = rootFolder
            refreshFiles()
        }
    }

    private fun restoreFolder() {
        val permission = contentResolver.persistedUriPermissions
            .firstOrNull { it.isReadPermission && it.isWritePermission }
        if (permission != null) {
            rootFolder = DocumentFile.fromTreeUri(this, permission.uri)
            currentFolder = rootFolder
            refreshFiles()
        } else {
            addEmptyState()
        }
    }

    override fun onBackPressed() {
        val current = currentFolder
        val root = rootFolder
        if (current != null && root != null && current.uri != root.uri) {
            currentFolder = current.parentFile ?: root
            refreshFiles()
        } else {
            super.onBackPressed()
        }
    }

    private fun refreshFiles() {
        content.removeAllViews()
        val folder = currentFolder
        if (folder == null) {
            locationLabel.text = "Belum ada folder dipilih"
            addEmptyState()
            return
        }
        locationLabel.text = folder.name ?: "Folder dipilih"
        val entries = folder.listFiles().sortedWith(
            compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase() ?: "" }
        )
        if (entries.isEmpty()) {
            addEmptyState("Folder ini masih kosong.")
            return
        }
        entries.forEach { file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(13), dp(12), dp(12), dp(12))
                setBackgroundColor(panel)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (file.isDirectory) {
                        currentFolder = file
                        refreshFiles()
                    } else openFile(file)
                }
                setOnLongClickListener {
                    confirmDelete(file)
                    true
                }
            }
            val icon = label(if (file.isDirectory) "▰" else "▤", 21f, accent, true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            }
            row.addView(icon)
            val details = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, 0, 0)
            }
            details.addView(label(file.name ?: "Tanpa nama", 14f, white, true))
            details.addView(label(if (file.isDirectory) "FOLDER" else nativeFileLabel(file.name ?: ""), 10f, muted).apply {
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label("›", 24f, muted))
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(7)
            content.addView(row, params)
        }
    }

    private fun addEmptyState(message: String = "Pilih folder untuk melihat file di sini.") {
        content.removeAllViews()
        val empty = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(30), dp(18), dp(30))
            setBackgroundColor(panel)
        }
        empty.addView(label("▱", 32f, accent, true).apply { gravity = Gravity.CENTER })
        empty.addView(label(message, 13f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
        content.addView(empty)
    }

    private fun createItem(isFolder: Boolean) {
        val parent = currentFolder ?: run {
            toast("Pilih folder dulu")
            return
        }
        val input = EditText(this).apply {
            hint = if (isFolder) "Nama folder" else "nama.txt"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle(if (isFolder) "Folder baru" else "File teks baru")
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
                setTextColor(white)
                setHintTextColor(muted)
                setBackgroundColor(panel)
                setPadding(dp(14), dp(14), dp(14), dp(14))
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
