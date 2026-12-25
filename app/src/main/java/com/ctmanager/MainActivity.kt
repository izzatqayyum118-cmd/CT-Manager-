package com.ctmanager

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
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
    private var searchQuery = ""
    private var categoryFilter = ""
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
            setPadding(dp(18), dp(18), dp(18), dp(8))
            setBackgroundColor(0xFF000000.toInt())
        }

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
        }
        top.addView(label("Browse", 32f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label("⋮", 27f, white).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(4), 0)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setItems(arrayOf("Pilih folder", "Shizuku access", "Tentang CT Manager")) { _, which ->
                        when (which) {
                            0 -> chooseFolder()
                            1 -> requestShizukuAccess()
                            2 -> AlertDialog.Builder(this@MainActivity).setMessage("CT Manager 0.2.0\\nFile manager Android dengan akses folder SAF dan dukungan izin Shizuku.").setPositiveButton("OK", null).show()
                        }
                    }.show()
            }
        })
        page.addView(top)

        val search = EditText(this).apply {
            hint = "⌕  Search files"
            textSize = 15f
            setSingleLine(true)
            setTextColor(white)
            setHintTextColor(muted)
            setPadding(dp(16), 0, dp(16), 0)
            setBackgroundColor(0xFF171717.toInt())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString()?.trim()?.lowercase() ?: ""
                    refreshFiles()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        page.addView(search, LinearLayout.LayoutParams(-1, dp(48)).apply {
            topMargin = dp(18)
            bottomMargin = dp(16)
        })

        val storage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            setBackgroundColor(0xFF1B1B1B.toInt())
        }
        val storageHead = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        storageHead.addView(label("Local Files", 16f, white), LinearLayout.LayoutParams(0, -2, 1f))
        storageHead.addView(label("Manage", 14f, 0xFF4C9AFF.toInt()).apply {
            setOnClickListener { chooseFolder() }
        })
        storage.addView(storageHead)
        val storageStats = storageStats()
        storage.addView(label(storageStats.first, 25f, white, true).apply {
            setPadding(0, dp(24), 0, dp(2))
        })
        storage.addView(label(storageStats.second, 12f, muted))
        val bar = View(this).apply { setBackgroundColor(0xFF28518B.toInt()) }
        val usedBar = View(this).apply { setBackgroundColor(0xFF2684FF.toInt()) }
        val progress = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF263B59.toInt())
            addView(usedBar, LinearLayout.LayoutParams(0, dp(6), storageStats.third))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, dp(6), 1f - storageStats.third))
        }
        storage.addView(progress, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(12) })
        page.addView(storage, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        val shortcuts = arrayOf(
            arrayOf("▲", "Images", "image"), arrayOf("▶", "Videos", "video"),
            arrayOf("▤", "Documents", "document"), arrayOf("♫", "Audio", "audio"),
            arrayOf("▣", "APKs", "apk"), arrayOf("▧", "Zips", "zip"),
            arrayOf("↙", "Received", "received"), arrayOf("↓", "Downloads", "downloads")
        )
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setBackgroundColor(0xFF1B1B1B.toInt())
        }
        for (rowIndex in 0..1) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0..3) {
                val item = shortcuts[rowIndex * 4 + col]
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(2), dp(10), dp(2), dp(10))
                    isClickable = true
                    setOnClickListener {
                        if (item[2] == "received" || item[2] == "downloads") {
                            toast("Pilih folder ${item[1]} melalui Manage")
                            chooseFolder()
                        } else {
                            categoryFilter = item[2]
                            refreshFiles()
                        }
                    }
                }
                cell.addView(label(item[0], 26f, when (item[2]) {
                    "image" -> 0xFF36C4D2.toInt()
                    "video" -> 0xFF7565E8.toInt()
                    "document" -> 0xFFFFC34D.toInt()
                    "audio" -> 0xFFE65D72.toInt()
                    "apk" -> 0xFF35B88A.toInt()
                    "zip" -> 0xFF5599EF.toInt()
                    else -> 0xFF20BFA7.toInt()
                }, true).apply { gravity = Gravity.CENTER })
                cell.addView(label(item[1], 12f, white).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, 0)
                })
                row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            grid.addView(row)
        }
        page.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(20) })

        val locationsTitle = label("Locations", 15f, muted).apply {
            setPadding(dp(2), 0, 0, dp(10))
        }
        page.addView(locationsTitle)
        val locations = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1B1B1B.toInt())
        }
        locations.addView(locationRow("▯", "My Phone", "Pilih folder penyimpanan") { chooseFolder() })
        locations.addView(locationRow("▣", "Shizuku access", if (::shizukuStatus.isInitialized) shizukuStatus.text.toString() else "Periksa koneksi") { requestShizukuAccess() })
        page.addView(locations, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })

        val fileHeader = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fileHeader.addView(label("Files", 17f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        fileHeader.addView(label("＋", 24f, 0xFF4C9AFF.toInt()).apply {
            setPadding(dp(12), 0, dp(6), 0)
            setOnClickListener { createItem(true) }
        })
        page.addView(fileHeader)
        locationLabel = label("Belum ada folder dipilih", 12f, muted).apply {
            setPadding(0, dp(4), 0, dp(10))
        }
        page.addView(locationLabel)
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(actionButton("＋  BUAT FILE TEKS", false) { createItem(false) },
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        setContentView(page)
    }

    private fun storageStats(): Triple<String, String, Float> {
        return try {
            val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
            val total = stat.totalBytes.coerceAtLeast(1L)
            val free = stat.availableBytes.coerceAtLeast(0L)
            val used = (total - free).coerceAtLeast(0L)
            val gb = 1024.0 * 1024.0 * 1024.0
            Triple(String.format("%.0f GB", used / gb), String.format("of %.0f GB total", total / gb), (used.toFloat() / total).coerceIn(0.02f, 0.98f))
        } catch (_: Exception) {
            Triple("Storage", "Storage information unavailable", 0.4f)
        }
    }

    private fun locationRow(symbol: String, title: String, subtitle: String, action: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(13))
            isClickable = true
            setOnClickListener { action() }
        }
        row.addView(label(symbol, 22f, muted, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
            addView(label(title, 15f, white))
            addView(label(subtitle, 11f, muted).apply { setPadding(0, dp(3), 0, 0) })
        }
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label("›", 24f, muted))
        return row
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
        val allEntries = folder.listFiles()
        val entries = allEntries.filter { file ->
            val name = (file.name ?: "").lowercase()
            val queryMatches = searchQuery.isBlank() || name.contains(searchQuery)
            val ext = name.substringAfterLast('.', "")
            val categoryMatches = when (categoryFilter) {
                "" -> true
                "image" -> ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg")
                "video" -> ext in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi")
                "document" -> ext in setOf("pdf", "doc", "docx", "txt", "rtf", "odt", "xls", "xlsx", "ppt", "pptx", "md", "json")
                "audio" -> ext in setOf("mp3", "wav", "ogg", "m4a", "flac", "aac", "opus")
                "apk" -> ext == "apk"
                "zip" -> ext in setOf("zip", "7z", "rar", "tar", "gz")
                else -> true
            }
            queryMatches && categoryMatches
        }.sortedWith(compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase() ?: "" })
        if (categoryFilter.isNotBlank()) {
            locationLabel.text = "${folder.name ?: "Folder"}  •  ${categoryFilter.uppercase()}"
        } else {
            locationLabel.text = folder.name ?: "Folder dipilih"
        }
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
