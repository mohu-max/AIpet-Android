package com.aipet.android.data

import android.content.Context
import com.aipet.android.monitor.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 独立文件持久化短期/无限制会话记忆：
 * - 存储于 App 私有目录 `context.filesDir/memory_history.json`，不占用 DataStore Preferences；
 * - 所有读写/清空通过同一 Mutex 在 Dispatchers.IO 串行执行；
 * - 写入采用原子替换（先写 `.tmp` 并 flush/sync，再 `renameTo`），防止强杀进程导致 JSON 截断损坏。
 */
class MemoryStorage(context: Context) {

    companion object {
        const val MAX_STORED_MEMORY = 10_000
        private const val MEMORY_FILE_NAME = "memory_history.json"
        private const val MEMORY_TMP_NAME = "memory_history.json.tmp"
    }

    private val appContext = context.applicationContext
    private val ioMutex = Mutex()

    private val memoryFile: File
        get() = File(appContext.filesDir, MEMORY_FILE_NAME)

    private val tempFile: File
        get() = File(appContext.filesDir, MEMORY_TMP_NAME)

    suspend fun loadAll(): List<MemoryEntry> = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            val file = memoryFile
            if (!file.exists() || file.length() <= 0L) {
                return@withContext emptyList()
            }
            runCatching {
                val raw = file.readText(Charsets.UTF_8).trim()
                if (raw.isEmpty()) return@runCatching emptyList()
                val arr = JSONArray(raw)
                val all = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val assistantText = obj.optString("assistantText", "")
                        if (assistantText.isBlank()) continue
                        val kind = obj.optString("kind", "watch").ifBlank { "watch" }
                        val userText = obj.optString("userText", "")
                        add(
                            MemoryEntry(
                                kind = kind,
                                assistantText = assistantText,
                                userText = userText
                            )
                        )
                    }
                }
                if (all.size > MAX_STORED_MEMORY) all.takeLast(MAX_STORED_MEMORY) else all
            }.onFailure { err ->
                AppLogger.w("读取 memory_history.json 失败，已安全忽略：${err.localizedMessage ?: err.javaClass.simpleName}")
            }.getOrDefault(emptyList())
        }
    }

    suspend fun saveAll(entries: List<MemoryEntry>) = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                val validEntries = entries.filter { it.assistantText.isNotBlank() }
                val capped = if (validEntries.size > MAX_STORED_MEMORY) {
                    validEntries.takeLast(MAX_STORED_MEMORY)
                } else {
                    validEntries
                }
                val arr = JSONArray()
                for (entry in capped) {
                    arr.put(
                        JSONObject().apply {
                            put("kind", entry.kind)
                            put("assistantText", entry.assistantText)
                            if (entry.userText.isNotBlank()) {
                                put("userText", entry.userText)
                            }
                        }
                    )
                }

                val target = memoryFile
                val tmp = tempFile
                target.parentFile?.let { parent ->
                    if (!parent.exists()) parent.mkdirs()
                }

                val bytes = arr.toString().toByteArray(Charsets.UTF_8)
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }

                if (!tmp.renameTo(target)) {
                    // Fallback on filesystems where renameTo does not overwrite existing target
                    if (target.exists()) {
                        target.delete()
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                }
            }.onFailure { err ->
                runCatching { tempFile.delete() }
                AppLogger.w("持久化写入 memory_history.json 失败：${err.localizedMessage ?: err.javaClass.simpleName}")
            }
        }
    }

    suspend fun clear() = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (tempFile.exists()) tempFile.delete()
                if (memoryFile.exists()) memoryFile.delete()
            }.onFailure { err ->
                AppLogger.w("删除 memory_history.json 失败：${err.localizedMessage ?: err.javaClass.simpleName}")
            }
        }
    }
}
