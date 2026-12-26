package com.ctmanager

import android.content.Context
import androidx.annotation.Keep
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

@Keep
class ShizukuFileService @Keep constructor() : IShizukuFileService.Stub() {
    @Keep
    constructor(context: Context) : this()

    override fun destroy() {
        System.exit(0)
    }

    private fun allowed(file: File): File? {
        return try {
            val canonical = file.canonicalFile
            val roots = arrayOf(
                File("/storage/emulated/0/Android/data").canonicalFile,
                File("/storage/emulated/0/Android/obb").canonicalFile
            )
            val path = canonical.path
            if (roots.any { root ->
                    path == root.path || path.startsWith(root.path + File.separator)
                }) canonical else null
        } catch (_: Exception) {
            null
        }
    }

    private fun validName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." &&
            !name.contains("/") && !name.contains("\\\\") &&
            name.none { it.code < 32 }

    override fun listFiles(path: String): String {
        return try {
            val directory = allowed(File(path))
                ?: return JSONObject().put("error", "Access to this path is not allowed.").toString()
            if (!directory.isDirectory) {
                return JSONObject().put("error", "This folder is unavailable.").toString()
            }
            val files = directory.listFiles()
                ?: return JSONObject().put("error", "Android denied access to this folder.").toString()
            val result = JSONArray()
            files.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
                .forEach { file ->
                    val safe = allowed(file) ?: return@forEach
                    result.put(JSONObject()
                        .put("name", safe.name)
                        .put("path", safe.path)
                        .put("directory", safe.isDirectory)
                        .put("size", if (safe.isFile) safe.length() else 0L))
                }
            JSONObject().put("items", result).toString()
        } catch (error: Exception) {
            JSONObject().put("error", error.message ?: "Unable to read this folder.").toString()
        }
    }

    override fun createDirectory(parentPath: String, name: String): Boolean {
        val parent = allowed(File(parentPath)) ?: return false
        return validName(name) && parent.isDirectory && File(parent, name).mkdir()
    }

    override fun createFile(parentPath: String, name: String): Boolean {
        val parent = allowed(File(parentPath)) ?: return false
        return try {
            validName(name) && parent.isDirectory && File(parent, name).createNewFile()
        } catch (_: Exception) {
            false
        }
    }

    override fun rename(path: String, newName: String): Boolean {
        val source = allowed(File(path)) ?: return false
        if (!validName(newName)) return false
        val target = File(source.parentFile, newName)
        if (allowed(target) == null || target.exists()) return false
        return source.renameTo(target)
    }

    override fun delete(path: String): Boolean {
        val target = allowed(File(path)) ?: return false
        val roots = setOf("/storage/emulated/0/Android/data", "/storage/emulated/0/Android/obb")
        if (target.path in roots) return false
        return deleteTree(target)
    }

    private fun deleteTree(file: File): Boolean {
        if (file.isDirectory) {
            val children = file.listFiles() ?: return false
            for (child in children) {
                if (allowed(child) == null || !deleteTree(child)) return false
            }
        }
        return file.delete()
    }

    override fun copy(sourcePath: String, destinationDirectory: String): Boolean {
        return try {
            val source = allowed(File(sourcePath)) ?: return false
            val destination = allowed(File(destinationDirectory)) ?: return false
            if (!source.exists() || !destination.isDirectory) return false
            if (source.isDirectory && (destination.canonicalPath == source.canonicalPath ||
                    destination.canonicalPath.startsWith(source.canonicalPath + File.separator))) return false
            if (source.canonicalPath == destination.canonicalPath) return false
            val target = File(destination, uniqueName(destination, source.name))
            val copied = copyTree(source, target)
            if (!copied && target.exists()) deleteTree(target)
            copied
        } catch (_: Exception) {
            false
        }
    }

    override fun move(sourcePath: String, destinationDirectory: String): Boolean {
        val source = allowed(File(sourcePath)) ?: return false
        val copied = copy(sourcePath, destinationDirectory)
        if (!copied) return false
        return deleteTree(source)
    }

    private fun copyTree(source: File, target: File): Boolean {
        if (allowed(source) == null || allowed(target) == null) return false
        if (source.isDirectory) {
            if (!target.mkdir()) return false
            val children = source.listFiles() ?: return false
            for (child in children) {
                val childTarget = File(target, child.name)
                if (!copyTree(child, childTarget)) return false
            }
            return true
        }
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        return true
    }

    private fun uniqueName(folder: File, original: String): String {
        if (!File(folder, original).exists()) return original
        val dot = original.lastIndexOf('.')
        val base = if (dot > 0) original.substring(0, dot) else original
        val extension = if (dot > 0) original.substring(dot) else ""
        var index = 1
        while (File(folder, "$base ($index)$extension").exists()) index++
        return "$base ($index)$extension"
    }
}