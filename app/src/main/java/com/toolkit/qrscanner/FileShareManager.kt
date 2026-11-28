package com.toolkit.qrscanner

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import java.io.InputStream
import java.io.OutputStream

/**
 * 共享目录管理：使用 SAF 让用户授权 Download 目录，文件直接放在该目录下。
 * 上传采用 .qrpart 临时文件 + 完成后改名的机制，避免中断留下半成品。
 */
object FileShareManager {

    private const val PREFS_NAME = "transfer_prefs"
    private const val KEY_TREE_URI = "tree_uri"
    private const val TEMP_SUFFIX = ".qrpart"

    private lateinit var appContext: Context
    private lateinit var prefs: SharedPreferences

    data class SharedFile(
        val docId: String,
        val name: String,
        val size: Long,
        val mimeType: String,
        val isDirectory: Boolean,
        val uri: Uri
    )

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun hasFolder(): Boolean = getTreeUri() != null

    fun getTreeUri(): Uri? = prefs.getString(KEY_TREE_URI, null)?.let { Uri.parse(it) }

    /** 保存用户授权的目录，并持久化权限 */
    fun setFolder(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        appContext.contentResolver.takePersistableUriPermission(uri, flags)
        prefs.edit().putString(KEY_TREE_URI, uri.toString()).apply()
    }

    private fun rootDocId(): String? {
        val tree = getTreeUri() ?: return null
        return try {
            DocumentsContract.getTreeDocumentId(tree)
        } catch (_: Exception) {
            null
        }
    }

    /** 列出共享目录（Download 根目录）下的文件 */
    fun listFiles(): List<SharedFile> {
        val tree = getTreeUri() ?: return emptyList()
        val rootId = rootDocId() ?: return emptyList()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        val result = mutableListOf<SharedFile>()
        try {
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: docId
                    val size = if (cursor.isNull(2)) 0L else cursor.getLong(2)
                    val mime = cursor.getString(3) ?: "application/octet-stream"
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    result.add(SharedFile(docId, name, size, mime, isDir, uri))
                }
            }
        } catch (_: Exception) {
            // 授权失效时返回空列表
        }

        return result.sortedWith(compareBy({ it.isDirectory.not() }, { it.name.lowercase() }))
    }

    fun findByName(name: String): SharedFile? = listFiles().firstOrNull { it.name == name }

    fun openInput(file: SharedFile): InputStream? = try {
        appContext.contentResolver.openInputStream(file.uri)
    } catch (_: Exception) {
        null
    }

    /** 创建临时文件用于接收上传 */
    fun createTempFile(tempName: String): Uri? {
        val tree = getTreeUri() ?: return null
        val rootId = rootDocId() ?: return null
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
        return try {
            DocumentsContract.createDocument(
                appContext.contentResolver,
                parentUri,
                "application/octet-stream",
                tempName
            )
        } catch (_: Exception) {
            null
        }
    }

    fun openOutput(uri: Uri): OutputStream? = try {
        appContext.contentResolver.openOutputStream(uri)
    } catch (_: Exception) {
        null
    }

    fun delete(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(appContext.contentResolver, uri)
        } catch (_: Exception) {
            // 忽略
        }
    }

    /** 临时文件改名为正式文件；若同名文件已存在则先删除 */
    fun commitTemp(tempUri: Uri, finalName: String): Boolean {
        return try {
            findByName(finalName)?.let { delete(it.uri) }
            DocumentsContract.renameDocument(appContext.contentResolver, tempUri, finalName) != null
        } catch (_: Exception) {
            false
        }
    }

    /** 启动时清理上次传输中断遗留的临时文件 */
    fun cleanupTempFiles() {
        listFiles()
            .filter { it.name.endsWith(TEMP_SUFFIX, ignoreCase = true) }
            .forEach { delete(it.uri) }
    }

    fun isTempName(name: String): Boolean = name.endsWith(TEMP_SUFFIX, ignoreCase = true)

    fun tempNameFor(finalName: String): String = "$finalName$TEMP_SUFFIX"
}
