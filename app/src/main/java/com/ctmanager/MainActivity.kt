package com.ctmanager

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import java.io.File
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : Activity() {
    companion object {
        init {
            // Native helpers are optional: a missing ABI must never crash app startup.
            runCatching { System.loadLibrary("ctnative") }
            runCatching { System.loadLibrary("ct_rust") }
        }
        @JvmStatic external fun nativeFileLabel(name: String): String
        @JvmStatic external fun rustFileCategory(name: String): String
    }
    private val pickFolderRequest = 4101
    private var currentFolder: DocumentFile? = null
    private var rootFolder: DocumentFile? = null
    private val folderHistory = mutableListOf<DocumentFile>()
    private lateinit var content: LinearLayout
    private lateinit var locationLabel: TextView
    private lateinit var pathTitle: TextView
    private lateinit var pathSubtitle: TextView
    private lateinit var searchBox: EditText
    private lateinit var shizukuStatus: TextView
    private var searchQuery = ""
    private var categoryFilter = ""
    private var pendingTransfer: DocumentFile? = null
    private var pendingCut = false
    private lateinit var activityDatabase: FileActivityDatabase
    private val shizukuRequestCode = 2407
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == shizukuRequestCode) {
            updateShizukuStatus()
            toast(if (grantResult == PackageManager.PERMISSION_GRANTED) "Shizuku permission granted" else "Shizuku permission denied")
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
        activityDatabase = FileActivityDatabase(this)
        buildScreen()
        restoreFolder()
        updateShizukuStatus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun buildScreen() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7)); setBackgroundColor(panel)
        }
        bar.addView(label("CT", 18f, accent, true).apply {
            gravity = Gravity.CENTER; setOnClickListener { onBackPressed() }
        }, LinearLayout.LayoutParams(dp(40), dp(52)))
        val path = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        pathTitle = label("CT MANAGER", 19f, white, true)
        pathSubtitle = label("FILE EXPLORER", 10f, accent, true)
        path.addView(pathTitle); path.addView(pathSubtitle)
        bar.addView(path, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(label("⌕", 28f, white).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                searchBox.visibility = if (searchBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                if (searchBox.visibility == View.VISIBLE) searchBox.requestFocus()
            }
        }, LinearLayout.LayoutParams(dp(42), dp(48)))
        bar.addView(label("⋮", 26f, white).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setItems(arrayOf("Multi-select", "Create  ›", "Settings", "About", "Donate", "Paste", "Activity history", "Exit")) { _, which ->
                        when (which) {
                            0 -> toast("Long-press a file to open its actions")
                            1 -> AlertDialog.Builder(this@MainActivity)
                                .setItems(arrayOf("Folder", "Text file")) { _, item -> createItem(item == 0) }.show()
                            2 -> showSettingsScreen()
                            3 -> AlertDialog.Builder(this@MainActivity).setTitle("CT Manager")
                                .setMessage("CT Manager 0.2.0\nAndroid file manager\n\nCreated by @kazuki-takahashi118")
                                .setPositiveButton("OK", null).show()
                            4 -> showSupportDialog()
                            5 -> pastePending()
                            6 -> showActivityHistory()
                            7 -> finish()
                        }
                    }.show()
            }
        }, LinearLayout.LayoutParams(dp(38), dp(48)))
        page.addView(bar)
        searchBox = EditText(this).apply {
            hint = "Search files and folders"; textSize = 14f; setSingleLine(true)
            setTextColor(white); setHintTextColor(muted); setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(0xFF303030.toInt()); visibility = View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString()?.trim()?.lowercase() ?: ""; refreshFiles()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        page.addView(searchBox, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(dp(10), dp(8), dp(10), dp(4)) })
        locationLabel = label("Select storage folder", 11f, muted, true).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(0xFF171A1B.toInt())
        }
        page.addView(locationLabel)
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(14)) }
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(6), dp(5), dp(6))
            setBackgroundColor(0xFF171A1B.toInt())
        }
        fun tool(labelText: String, symbol: String, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(4), dp(4), dp(4), dp(4))
                setOnClickListener { action() }
                addView(label(symbol, 19f, accent, true).apply { gravity = Gravity.CENTER })
                addView(label(labelText, 10f, white, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
            }
            bottom.addView(item, LinearLayout.LayoutParams(0, dp(54), 1f))
        }
        tool("Up", "↑") {
            val current = currentFolder
            if (current != null && current.uri != rootFolder?.uri) {
                currentFolder = if (folderHistory.isNotEmpty()) folderHistory.removeAt(folderHistory.lastIndex)
                    else current.parentFile ?: rootFolder
                refreshFiles()
            } else toast("Already at storage root")
        }
        tool("New", "+") {
            AlertDialog.Builder(this@MainActivity).setTitle("Create")
                .setItems(arrayOf("New folder", "New text file")) { _, which -> createItem(which == 0) }.show()
        }
        tool("Search", "⌕") {
            searchBox.visibility = if (searchBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (searchBox.visibility == View.VISIBLE) searchBox.requestFocus()
            else { searchBox.setText(""); searchQuery = ""; refreshFiles() }
        }
        tool("Storage", "▤") { chooseFolder() }
        page.addView(bottom)
        setContentView(page)
    }

    private fun showSettingsScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setBackgroundColor(0xFF293247.toInt())
        }
        bar.addView(label("CT", 18f, accent, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener { buildScreen(); refreshFiles() }
        }, LinearLayout.LayoutParams(dp(46), dp(52)))
        bar.addView(label("Preferences", 21f, white, true))
        page.addView(bar)
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val sections = arrayOf(
            "Personalization",
            "Storage Control",
            "Explorer Behavior",
            "Archive Lab",
            "System Bridge",
            "About CT Manager"
        )
        val descriptions = arrayOf(
            "Make CT Manager feel like your own",
            "Manage storage permissions and access",
            "Control how files appear in the explorer",
            "Archive tools and format support",
            "Connect Android system services",
            "App information and ways to support the project"
        )
        sections.forEachIndexed { index, name ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(24), dp(17), dp(18), dp(17))
                isClickable = true
                setBackgroundResource(android.R.drawable.list_selector_background)
                addView(label(name, 16f, white))
                addView(label(descriptions[index], 11f, muted).apply {
                    setPadding(0, dp(4), 0, 0)
                    visibility = View.GONE
                })
                setOnClickListener { showSettingsSection(name) }
            }
            list.addView(item, LinearLayout.LayoutParams(-1, dp(66)))
        }
        scroll.addView(list)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(page)
    }

    private fun showSettingsSection(section: String) {
        when (section) {
            "Personalization" -> AlertDialog.Builder(this).setTitle("Personalization")
                .setMessage("CT Manager currently uses its signature dark graphite and lime theme. More appearance controls are planned.")
                .setPositiveButton("OK", null).show()
            "Storage Control" -> AlertDialog.Builder(this).setTitle("Storage Control")
                .setItems(arrayOf("Manage all-files access", "Choose a storage folder")) { _, which ->
                    if (which == 0) requestAllFilesAccess() else chooseFolder()
                }.show()
            "Explorer Behavior" -> AlertDialog.Builder(this).setTitle("Explorer Behavior")
                .setItems(arrayOf("Hidden-file visibility", "Sort by name (A–Z)")) { _, which ->
                    toast(if (which == 0) "Hidden-file controls are planned for a future update" else "The explorer currently sorts folders first, then by name")
                }.show()
            "Archive Lab" -> AlertDialog.Builder(this).setTitle("Archive Lab")
                .setMessage("Archive creation and extraction are planned for a future CT Manager update.")
                .setPositiveButton("OK", null).show()
            "System Bridge" -> AlertDialog.Builder(this).setTitle("System Bridge")
                .setMessage("Shizuku: " + (if (try { Shizuku.pingBinder() } catch (_: Exception) { false }) "Connected" else "Not connected") +
                    "\n\nThe protected-folder browser uses a Shizuku UserService. Access depends on Android and device restrictions.")
                .setItems(arrayOf("Browse Android/data and Android/obb", "Request Shizuku access", "Close")) { _, which ->
                    when (which) {
                        0 -> openProtectedStorage()
                        1 -> requestShizukuAccess()
                    }
                }.show()
            "About CT Manager" -> AlertDialog.Builder(this).setTitle("CT Manager")
                .setMessage("CT Manager 0.2.0\nAn independent Android file manager.\n\nThank you for trying CT Manager.")
                .setNeutralButton("Support the project") { _, _ -> showSupportDialog() }
                .setPositiveButton("Done", null).show()
        }
    }

    private fun showSupportDialog() {
        val supportPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(8))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        supportPanel.addView(label("♥", 38f, 0xFF718FE2.toInt(), true).apply {
            gravity = Gravity.CENTER
        })
        supportPanel.addView(label("Support CT Manager", 19f, white, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        })
        supportPanel.addView(label(
            "If CT Manager is useful to you, your support helps fund new features and app improvements.",
            14f, muted
        ).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER })
        supportPanel.addView(label("PayPal donations: Coming soon", 13f, 0xFF8FAEFF.toInt(), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
        AlertDialog.Builder(this)
            .setView(supportPanel)
            .setPositiveButton("Got it", null)
            .show()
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
                toast("Start the Shizuku service first")
                return
            }
            if (Shizuku.isPreV11()) {
                toast("This Shizuku version is not supported")
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                toast("CT Manager already has Shizuku permission")
            } else {
                Shizuku.requestPermission(shizukuRequestCode)
            }
            updateShizukuStatus()
        } catch (_: Exception) {
            toast("Shizuku is not ready. Check the Shizuku service.")
            updateShizukuStatus()
        }
    }

    private fun openProtectedStorage() {
        try {
            if (!Shizuku.pingBinder()) {
                toast("Start the Shizuku service first")
                return
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(shizukuRequestCode)
                toast("Grant Shizuku permission, then open the protected-folder browser again")
                return
            }
            startActivity(Intent(this, ProtectedStorageActivity::class.java))
        } catch (_: Exception) {
            toast("Shizuku is not ready. Check the system bridge.")
        }
    }

    private fun updateShizukuStatus() {
        if (!::shizukuStatus.isInitialized) return
        val status = try {
            when {
                !Shizuku.pingBinder() -> "Inactive — start Shizuku"
                Shizuku.isPreV11() -> "Outdated version — Shizuku v11+ required"
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ->
                    "Connected • permission granted (UID ${Shizuku.getUid()})"
                else -> "Connected • permission not granted"
            }
        } catch (_: Exception) {
            "Not connected"
        }
        runOnUiThread { shizukuStatus.text = status }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        Shizuku.removeBinderReceivedListener(shizukuBinderListener)
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener)
        if (::activityDatabase.isInitialized) activityDatabase.close()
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
            try {
                contentResolver.takePersistableUriPermission(uri, flags)
                rootFolder = DocumentFile.fromTreeUri(this, uri)
                currentFolder = rootFolder
                folderHistory.clear()
                refreshFiles()
            } catch (_: SecurityException) {
                toast("Android did not grant access to this folder")
            }
        }
    }

    private fun restoreFolder() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
            openInternalStorage()
            return
        }
        val permission = contentResolver.persistedUriPermissions
            .firstOrNull { it.isReadPermission && it.isWritePermission }
        if (permission != null) {
            rootFolder = DocumentFile.fromTreeUri(this, permission.uri)
            currentFolder = rootFolder
            folderHistory.clear()
            refreshFiles()
        } else {
            addEmptyState("Grant All files access to browse your device storage.")
            AlertDialog.Builder(this)
                .setTitle("Storage access")
                .setMessage("Allow CT Manager to access your device storage. Android/data and Android/obb remain restricted by Android.")
                .setNegativeButton("Not now", null)
                .setNeutralButton("Choose folder") { _, _ -> chooseFolder() }
                .setPositiveButton("Grant access") { _, _ -> requestAllFilesAccess() }
                .show()
        }
    }

    private fun openInternalStorage() {
        val root = DocumentFile.fromFile(Environment.getExternalStorageDirectory())
        rootFolder = root
        currentFolder = root
        folderHistory.clear()
        refreshFiles()
    }

    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            openInternalStorage()
            return
        }
        if (Environment.isExternalStorageManager()) {
            openInternalStorage()
            toast("Storage access enabled")
            return
        }
        try {
            startActivity(Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName")
            ))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager() && ::content.isInitialized &&
            (currentFolder == null || currentFolder?.uri?.scheme == "file")) {
            openInternalStorage()
        }
    }

    override fun onBackPressed() {
        val current = currentFolder
        val root = rootFolder
        if (current != null && root != null && current.uri != root.uri) {
            currentFolder = if (folderHistory.isNotEmpty()) folderHistory.removeAt(folderHistory.lastIndex)
                else current.parentFile ?: root
            refreshFiles()
        } else {
            super.onBackPressed()
        }
    }

    private fun isProtectedAndroidFolder(folder: DocumentFile): Boolean {
        val path = folder.uri.path?.lowercase() ?: return false
        return path.contains("/android/data") || path.contains("/android/obb")
    }


    private fun refreshFiles() {
        if (!::content.isInitialized) return
        content.removeAllViews()
        val folder = currentFolder
        if (folder == null) {
            if (::locationLabel.isInitialized) locationLabel.text = "Select storage folder"
            if (::pathTitle.isInitialized) { pathTitle.text = "0"; pathSubtitle.text = "/storage/emulated" }
            addEmptyState("Choose a folder to start browsing.")
            return
        }
        val folderName = folder.name ?: "Storage"
        if (::pathTitle.isInitialized) pathTitle.text = folderName
        if (::pathSubtitle.isInitialized) pathSubtitle.text = folder.uri.lastPathSegment ?: "Selected folder"
        val protectedPath = isProtectedAndroidFolder(folder)
        val entries = try {
            folder.listFiles().toList().filter { file ->
                searchQuery.isBlank() || (file.name ?: "").lowercase().contains(searchQuery)
            }.sortedWith(compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase() ?: "" })
        } catch (_: Exception) {
            toast("Unable to read this folder. Check its storage permission.")
            emptyList()
        }
        val folderCount = entries.count { it.isDirectory }
        val fileCount = entries.size - folderCount
        locationLabel.text = "$folderName  ·  $folderCount folders  ·  $fileCount files"
        if (folder.uri != rootFolder?.uri && searchQuery.isBlank()) {
            content.addView(explorerRow("parent", "..", "Parent folder") {
                currentFolder = if (folderHistory.isNotEmpty()) folderHistory.removeAt(folderHistory.lastIndex)
                else folder.parentFile ?: rootFolder
            refreshFiles()
            })
        }
        if (entries.isEmpty()) {
            if (content.childCount == 0) {
                addEmptyState(
                    if (protectedPath) "Android restricts direct access to this folder on this device."
                    else "This folder is empty."
                )
            }
            return
        }
        entries.forEach { file ->
            val count = if (file.isDirectory) try { file.listFiles().size } catch (_: Exception) { 0 } else 0
            val subtitle = if (file.isDirectory) if (count == 0) "Empty" else "$count items" else {
                val bytes = file.length()
                if (bytes >= 1048576) String.format("%.1f MB", bytes / 1048576.0)
                else if (bytes >= 1024) String.format("%.1f KB", bytes / 1024.0) else "$bytes B"
            }
            val icon = if (file.isDirectory) "folder" else fileCategory(file.name ?: "")
            content.addView(explorerRow(icon, file.name ?: "Unnamed file", subtitle) {
                if (file.isDirectory) {
                    currentFolder?.let { folderHistory.add(it) }
                    currentFolder = file
                    refreshFiles()
                } else showFileActions(file)
            }.apply { setOnLongClickListener { showFileActions(file); true } }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) })
        }
    }

    private fun explorerRow(iconText: String, name: String, subtitle: String, action: () -> Unit): View {
        val isFolder = iconText == "folder" || iconText == "parent"
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(10), dp(6))
            setBackgroundColor(panel)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val glyph = when (iconText) {
            "folder" -> "▱"
            "parent" -> "↑"
            "apk" -> "A"
            "archive" -> "Z"
            "image" -> "▧"
            "audio" -> "♫"
            "video" -> "▶"
            "pdf" -> "P"
            "text" -> "T"
            "document" -> "D"
            "spreadsheet" -> "▦"
            "presentation" -> "▤"
            else -> "•"
        }
        val iconColor = when (iconText) {
            "folder", "parent" -> accent
            "apk" -> 0xFF83C9A0.toInt()
            "archive" -> 0xFF9CB6D8.toInt()
            "image" -> 0xFF82BFD0.toInt()
            "audio" -> 0xFFB9A0D8.toInt()
            "video" -> 0xFFD69A8D.toInt()
            "pdf" -> 0xFFD58C8C.toInt()
            "text" -> 0xFFB6C5A8.toInt()
            "document" -> 0xFFB5A5D8.toInt()
            "spreadsheet" -> 0xFF8FBF9A.toInt()
            "presentation" -> 0xFFD8B27C.toInt()
            "code" -> 0xFF78A9D4.toInt()
            "font" -> 0xFFB99BD6.toInt()
            "database" -> 0xFF6FAEAA.toInt()
            else -> 0xFF89918E.toInt()
        }
        val icon = FileTypeIcon(this, iconText, iconColor)
        row.addView(icon, LinearLayout.LayoutParams(dp(38), dp(42)))
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, 0, 0)
            addView(label(name, 14f, white))
            addView(label(subtitle, 11f, muted).apply { setPadding(0, dp(3), 0, 0) })
        }
        row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
        if (iconText == "apk") {
            row.addView(label("INSTALL", 9f, accent, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(7), dp(5), dp(7), dp(5))
            })
        } else if (isFolder) {
            row.addView(label("›", 21f, muted).apply { gravity = Gravity.CENTER })
        }
        val divider = View(this).apply { setBackgroundColor(0xFF252A2B.toInt()) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row, LinearLayout.LayoutParams(-1, dp(60)))
            addView(divider, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun fileCategory(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "apk" -> "apk"
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "jar", "apks", "xapk" -> "archive"
            "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic", "heif" -> "image"
            "mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "mid", "midi" -> "audio"
            "mp4", "mkv", "mov", "avi", "webm", "3gp", "mpeg", "mpg" -> "video"
            "pdf" -> "pdf"
            "txt", "md", "log", "ini", "cfg", "csv" -> "text"
            "doc", "docx", "odt", "rtf" -> "document"
            "xls", "xlsx", "ods" -> "spreadsheet"
            "ppt", "pptx", "odp" -> "presentation"
            "kt", "java", "cpp", "c", "h", "hpp", "js", "ts", "html", "css", "py", "rs", "json", "xml", "sh" -> "code"
            "ttf", "otf", "woff", "woff2" -> "font"
            "db", "sqlite", "sqlite3" -> "database"
            else -> "file"
        }
    }

    private inner class FileTypeIcon(
        context: android.content.Context,
        private val kind: String,
        private val tint: Int
    ) : View(context) {
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
        private val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp(1.4f).toFloat()
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
        private val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w * .5f
            if (kind == "folder" || kind == "parent") {
                fill.color = tint
                val tab = android.graphics.RectF(w*.15f, h*.22f, w*.53f, h*.40f)
                canvas.drawRoundRect(tab, dp(3f).toFloat(), dp(3f).toFloat(), fill)
                val body = android.graphics.RectF(w*.10f, h*.34f, w*.90f, h*.80f)
                canvas.drawRoundRect(body, dp(5f).toFloat(), dp(5f).toFloat(), fill)
                fill.color = 0x33FFFFFF
                canvas.drawRoundRect(w*.15f, h*.40f, w*.84f, h*.48f, dp(3f).toFloat(), dp(3f).toFloat(), fill)
                if (kind == "parent") {
                    textPaint.color = 0xFF24301A.toInt()
                    textPaint.textSize = dp(13f).toFloat()
                    canvas.drawText("↑", cx, h*.68f, textPaint)
                }
                return
            }

            // A consistent paper silhouette with a distinct, color-coded type label.
            val paper = android.graphics.Path().apply {
                moveTo(w*.25f, h*.10f)
                lineTo(w*.62f, h*.10f)
                lineTo(w*.82f, h*.30f)
                lineTo(w*.82f, h*.88f)
                lineTo(w*.25f, h*.88f)
                close()
            }
            fill.color = 0xFFE9ECE9.toInt()
            canvas.drawPath(paper, fill)
            fill.color = tint
            val fold = android.graphics.Path().apply {
                moveTo(w*.62f, h*.10f)
                lineTo(w*.62f, h*.30f)
                lineTo(w*.82f, h*.30f)
                close()
            }
            canvas.drawPath(fold, fill)
            canvas.drawRoundRect(w*.29f, h*.48f, w*.75f, h*.75f, dp(3f).toFloat(), dp(3f).toFloat(), fill)
            val tag = when (kind) {
                "apk" -> "APK"
                "archive" -> "ZIP"
                "image" -> "IMG"
                "audio" -> "♪"
                "video" -> "▶"
                "pdf" -> "PDF"
                "text" -> "TXT"
                "document" -> "DOC"
                "spreadsheet" -> "XLS"
                "presentation" -> "PPT"
                "code" -> "</>"
                "font" -> "Aa"
                "database" -> "DB"
                else -> "FILE"
            }
            textPaint.color = 0xFFFFFFFF.toInt()
            textPaint.textSize = dp(if (tag.length > 3) 7f else 9f).toFloat()
            canvas.drawText(tag, cx, h*.66f, textPaint)
            stroke.color = tint
            stroke.strokeWidth = dp(1f).toFloat()
            canvas.drawLine(w*.34f, h*.39f, w*.58f, h*.39f, stroke)
        }
    }

    private fun addEmptyState(message: String = "Choose a folder to view files here.") {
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
            toast("Choose a folder first")
            return
        }
        val input = EditText(this).apply {
            hint = if (isFolder) "Folder name" else "filename.txt"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle(if (isFolder) "New folder" else "New text file")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank() || name.contains("/")) {
                    toast("Invalid name")
                    return@setPositiveButton
                }
                val created = if (isFolder) parent.createDirectory(name)
                    else parent.createFile("text/plain", name)
                if (created == null) toast("Failed to create item") else {
                    activityDatabase.record(if (isFolder) "CREATE_FOLDER" else "CREATE_FILE", name, created.uri.toString())
                    refreshFiles()
                }
            }.show()
    }

    private fun installApk(file: DocumentFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this)
                .setTitle("Allow app installation")
                .setMessage("Allow CT Manager to request APK installations in Android settings. Android will still ask you to confirm each installation.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open settings") { _, _ ->
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                    } catch (_: Exception) {
                        toast("Open Android Settings and allow installs from CT Manager")
                    }
                }.show()
            return
        }

        try {
            // FileProvider only serves app-owned paths. Copy the selected APK into
            // the configured cache subdirectory so both file:// and SAF sources work.
            val apkCacheDir = File(cacheDir, "apk").apply { if (!exists()) mkdirs() }
            val safeName = (file.name ?: "package.apk").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val cachedApk = File(apkCacheDir, "${System.currentTimeMillis()}_$safeName")
            contentResolver.openInputStream(file.uri)?.use { input ->
                cachedApk.outputStream().use { output -> input.copyTo(output) }
            } ?: throw java.io.IOException("Unable to read selected APK")

            val apkUri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                cachedApk
            )
            val mimeType = "application/vnd.android.package-archive"
            val readFlag = Intent.FLAG_GRANT_READ_URI_PERMISSION
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(apkUri, mimeType)
                addFlags(readFlag)
                clipData = android.content.ClipData.newUri(contentResolver, "CT Manager APK", apkUri)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }
            startActivity(installIntent)
        } catch (error: Exception) {
            val message = when (error) {
                is SecurityException -> "Android denied access to this APK. Check CT Manager's install permission."
                is android.content.ActivityNotFoundException -> "No Android package installer is available. Check that the system Package Installer is enabled."
                is java.io.IOException -> "Unable to read or prepare this APK file."
                else -> "Could not open Android's APK installer: ${error.javaClass.simpleName}"
            }
            toast(message)
        }
    }

    private fun openFile(file: DocumentFile) {
        if (file.name?.endsWith(".apk", true) == true) {
            installApk(file)
            return
        }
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
                .setNegativeButton("Close", null)
                .setPositiveButton("Save") { _, _ ->
                    try {
                        contentResolver.openOutputStream(file.uri, "wt")?.use {
                            it.write(editor.text.toString().toByteArray(Charsets.UTF_8))
                        }
                        toast("File saved")
                    } catch (_: Exception) {
                        toast("Failed to save file")
                    }
                }.show()
        } catch (_: Exception) {
            toast("Unable to open file")
        }
    }

    private fun showFileActions(file: DocumentFile) {
        val actions = arrayOf("Open", "Cut", "Copy", "Rename", "Delete", "File information")
        AlertDialog.Builder(this).setTitle(file.name ?: "File actions")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> if (file.isDirectory) { currentFolder = file; refreshFiles() } else openFile(file)
                    1 -> { pendingTransfer = file; pendingCut = true; toast("Ready to move. Open a destination folder and choose Paste.") }
                    2 -> { pendingTransfer = file; pendingCut = false; toast("Copied to clipboard. Open a destination folder and choose Paste.") }
                    3 -> renameDocument(file)
                    4 -> confirmDelete(file)
                    5 -> showInfo(file)
                }
            }.show()
    }

    private fun renameDocument(file: DocumentFile) {
        val input = EditText(this).apply {
            setSingleLine(true)
            setText(file.name ?: "")
            setSelection(text.length)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("Rename")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isBlank() || newName == "." || newName == ".." || newName.contains("/") || newName.contains("\\\\")) {
                    toast("Invalid file name")
                    return@setPositiveButton
                }
                if (newName == file.name) return@setPositiveButton
                val parent = file.parentFile
                if (parent?.findFile(newName) != null) {
                    toast("A file with that name already exists")
                    return@setPositiveButton
                }
                if (file.renameTo(newName)) {
                    activityDatabase.record("RENAME", newName, file.uri.toString())
                    refreshFiles()
                    toast("Renamed successfully")
                } else {
                    toast("Unable to rename this item. Check folder permissions.")
                }
            }.show()
    }

    private var transferring = false

    private fun pastePending() {
        if (transferring) { toast("Still working on the previous paste"); return }
        val source = pendingTransfer ?: run { toast("Clipboard is empty"); return }
        val destination = currentFolder ?: run { toast("Choose a destination folder first"); return }
        val move = pendingCut
        if (source.isDirectory && isInside(destination, source)) {
            toast("A folder cannot be copied into itself")
            return
        }
        if (move && source.parentFile?.uri == destination.uri) {
            toast("The item is already in this folder")
            return
        }
        transferring = true
        toast(if (move) "Moving…" else "Copying…")
        Thread {
            val error = try {
                copyDocument(source, destination)
                if (move && !source.delete()) "Copied, but the original could not be removed" else null
            } catch (_: Exception) {
                "Unable to copy this item. Check folder permissions and free space."
            }
            runOnUiThread {
                transferring = false
                if (error == null) activityDatabase.record(if (move) "MOVE" else "COPY", source.name ?: "Unknown", destination.uri.toString())
                if (error == null && pendingTransfer === source) {
                    pendingTransfer = null
                    pendingCut = false
                }
                if (!isDestroyed) {
                    refreshFiles()
                    toast(error ?: "File operation completed")
                }
            }
        }.start()
    }

    // Walk SAF/file document parents instead of relying on URI string prefixes.
    private fun isInside(child: DocumentFile, folder: DocumentFile): Boolean {
        val folderUri = folder.uri.normalizeScheme()
        var current: DocumentFile? = child
        val visited = mutableSetOf<String>()
        while (current != null) {
            val key = current.uri.normalizeScheme().toString()
            if (!visited.add(key)) return false
            if (key == folderUri.toString()) return true
            current = current.parentFile
        }
        return false
    }

    private fun copyDocument(source: DocumentFile, destination: DocumentFile) {
        val targetName = uniqueDocumentName(destination, source.name ?: "Unnamed")
        if (source.isDirectory) {
            val target = destination.createDirectory(targetName) ?: throw java.io.IOException("Unable to create destination folder")
            source.listFiles().forEach { child -> copyDocument(child, target) }
        } else {
            val target = destination.createFile(source.type ?: "application/octet-stream", targetName)
                ?: throw java.io.IOException("Unable to create destination file")
            contentResolver.openInputStream(source.uri)?.use { input ->
                contentResolver.openOutputStream(target.uri, "w")?.use { output -> input.copyTo(output) }
                    ?: throw java.io.IOException("Unable to write destination file")
            } ?: throw java.io.IOException("Unable to read source file")
        }
    }

    private fun uniqueDocumentName(folder: DocumentFile, name: String): String {
        if (folder.findFile(name) == null) return name
        val dot = name.lastIndexOf(46.toChar())
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (folder.findFile("$base ($index)$extension") != null) index++
        return "$base ($index)$extension"
    }
    private fun showActivityHistory() {
        val entries = activityDatabase.recent()
        if (entries.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Activity history")
                .setMessage("No file activity has been recorded yet.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Recent activity")
            .setItems(entries.toTypedArray(), null)
            .setPositiveButton("Close", null)
            .setNeutralButton("Clear history") { _, _ ->
                activityDatabase.writableDatabase.delete("file_activity", null, null)
                toast("Activity history cleared")
            }
            .show()
    }

    private fun showInfo(file: DocumentFile) {
        AlertDialog.Builder(this)
            .setTitle(file.name ?: "Info file")
            .setMessage("Type: ${file.type ?: "Unknown"}\nSize: ${file.length()} bytes\nLocation: ${file.uri}")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun confirmDelete(file: DocumentFile) {
        AlertDialog.Builder(this)
            .setTitle("Delete item?")
            .setMessage("Delete ${file.name}?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                if (file.delete()) {
                    activityDatabase.record("DELETE", file.name ?: "Unknown", file.uri.toString())
                    refreshFiles()
                } else toast("Unable to delete item")
            }.show()
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
