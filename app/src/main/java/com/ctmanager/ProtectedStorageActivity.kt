package com.ctmanager

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.content.pm.PackageManager
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import org.json.JSONObject
import java.io.File

class ProtectedStorageActivity : Activity() {
    private var service: IShizukuFileService? = null
    private var currentPath: String? = null
    private var pendingPath: String? = null
    private var pendingMove = false
    private lateinit var page: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var title: TextView
    private lateinit var status: TextView

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, ShizukuFileService::class.java.name))
            .daemon(false)
            .processNameSuffix("protected-files")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = IShizukuFileService.Stub.asInterface(binder)
            status.text = "System bridge connected"
            showRoots()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            status.text = "System bridge disconnected"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                status.text = "Shizuku permission is required. Return to CT Manager settings."
                return
            }
            Shizuku.bindUserService(args, connection)
            status.text = "Connecting to system bridge…"
        } catch (_: Exception) {
            status.text = "Unable to start the system bridge."
        }
    }

    private fun buildUi() {
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
            setBackgroundColor(0xFF111315.toInt())
        }
        title = TextView(this).apply {
            text = "Protected storage"
            textSize = 21f
            setTextColor(0xFFF0F3F1.toInt())
        }
        status = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF929A98.toInt())
            setPadding(0, 6, 0, 12)
        }
        page.addView(title)
        page.addView(status)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(button("Android/data") { openPath("/storage/emulated/0/Android/data") }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(button("Android/obb") { openPath("/storage/emulated/0/Android/obb") }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(controls)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(button("Up") { goUp() }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(button("New folder") { createFolder() }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(button("Paste") { paste() }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(actions)
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 8, 0, 8) }
        scroll.addView(list)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(button("Close") { finish() })
        setContentView(page)
    }

    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun showRoots() {
        currentPath = null
        title.text = "Protected storage"
        list.removeAllViews()
        addRow("Android/data", "App data folders", { openPath("/storage/emulated/0/Android/data") })
        addRow("Android/obb", "App expansion folders", { openPath("/storage/emulated/0/Android/obb") })
    }

    private fun openPath(path: String) {
        val remote = service ?: run {
            status.text = "System bridge is not connected."
            return
        }
        Thread {
            val response = try { remote.listFiles(path) } catch (error: Exception) {
                JSONObject().put("error", error.message ?: "Bridge request failed").toString()
            }
            runOnUiThread {
                val data = try { JSONObject(response) } catch (_: Exception) { JSONObject().put("error", "Invalid response from system bridge.") }
                val error = data.optString("error")
                if (error.isNotBlank()) {
                    status.text = error
                    return@runOnUiThread
                }
                currentPath = path
                title.text = path.substringAfterLast('/')
                status.text = path
                list.removeAllViews()
                val items = data.optJSONArray("items")
                if (items == null || items.length() == 0) {
                    addRow("This folder is empty", "", {})
                    return@runOnUiThread
                }
                for (index in 0 until items.length()) {
                    val item = items.getJSONObject(index)
                    val name = item.optString("name")
                    val itemPath = item.optString("path")
                    val directory = item.optBoolean("directory")
                    val size = item.optLong("size")
                    val detail = if (directory) "Folder" else "$size bytes"
                    addRow(name, detail, { if (directory) openPath(itemPath) else showActions(itemPath, name, false) }) {
                        showActions(itemPath, name, directory)
                    }
                }
            }
        }.start()
    }

    private fun addRow(name: String, detail: String, click: () -> Unit, longClick: (() -> Unit)? = null) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 13, 14, 13)
            setBackgroundColor(0xFF1B1F21.toInt())
            isClickable = true
            setOnClickListener { click() }
            if (longClick != null) setOnLongClickListener { longClick(); true }
        }
        val nameView = TextView(this).apply { text = name; textSize = 14f; setTextColor(0xFFF0F3F1.toInt()) }
        val detailView = TextView(this).apply { text = detail; textSize = 11f; setTextColor(0xFF929A98.toInt()) }
        row.addView(nameView)
        row.addView(detailView)
        list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 5 })
    }

    private fun showActions(path: String, name: String, directory: Boolean) {
        val choices = arrayOf("Open", "Copy", "Cut", "Rename", "Delete", "Information")
        AlertDialog.Builder(this).setTitle(name).setItems(choices) { _, which ->
            when (which) {
                0 -> if (directory) openPath(path) else showInfo(path, name)
                1 -> { pendingPath = path; pendingMove = false; status.text = "Copied: $name" }
                2 -> { pendingPath = path; pendingMove = true; status.text = "Ready to move: $name" }
                3 -> rename(path, name)
                4 -> confirmDelete(path, name)
                5 -> showInfo(path, name)
            }
        }.show()
    }

    private fun showInfo(path: String, name: String) {
        AlertDialog.Builder(this).setTitle(name).setMessage(path)
            .setPositiveButton("OK", null).show()
    }

    private fun rename(path: String, oldName: String) {
        val input = EditText(this).apply { setText(oldName); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("Rename").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val remote = service ?: return@setPositiveButton
                val newName = input.text.toString().trim()
                runOperation("Renaming…") { remote.rename(path, newName) }
            }.show()
    }

    private fun confirmDelete(path: String, name: String) {
        AlertDialog.Builder(this).setTitle("Delete item?")
            .setMessage("Delete $name and its contents?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                val remote = service ?: return@setPositiveButton
                runOperation("Deleting…") { remote.delete(path) }
            }.show()
    }

    private fun createFolder() {
        val parent = currentPath ?: return
        val input = EditText(this).apply { hint = "Folder name" }
        AlertDialog.Builder(this).setTitle("New folder").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val remote = service ?: return@setPositiveButton
                val name = input.text.toString().trim()
                runOperation("Creating folder…") { remote.createDirectory(parent, name) }
            }.show()
    }

    private fun paste() {
        val source = pendingPath ?: run { toast("Clipboard is empty"); return }
        val destination = currentPath ?: run { toast("Choose a destination folder"); return }
        val remote = service ?: return
        runOperation(if (pendingMove) "Moving…" else "Copying…") {
            val success = if (pendingMove) remote.move(source, destination) else remote.copy(source, destination)
            if (success) { pendingPath = null; pendingMove = false }
            success
        }
    }

    private fun runOperation(message: String, operation: () -> Boolean) {
        status.text = message
        Thread {
            val success = try { operation() } catch (_: Exception) { false }
            runOnUiThread {
                status.text = if (success) "Operation completed" else "Operation failed. Android may restrict this folder."
                currentPath?.let { openPath(it) }
            }
        }.start()
    }

    private fun goUp() {
        val path = currentPath ?: return showRoots()
        val parent = File(path).parentFile?.path ?: return showRoots()
        if (parent == "/storage/emulated/0/Android") showRoots() else openPath(parent)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        try { Shizuku.unbindUserService(args, connection, true) } catch (_: Exception) {}
        super.onDestroy()
    }
}