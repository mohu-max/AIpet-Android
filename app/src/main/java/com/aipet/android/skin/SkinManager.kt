package com.aipet.android.skin

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.aipet.android.monitor.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

data class PetSkinItem(
    val id: String,          // "" = built-in canvas, "builtin:..." = bundled asset, otherwise filename in filesDir/skins/
    val displayName: String,
    val filePath: String,    // non-empty for user-imported skins in filesDir/skins/
    val formatTag: String,   // "内置" | "内置 · WEBP" | "PNG" | "GIF 动图" | "WEBP"
    val isAnimated: Boolean,
    val isBuiltIn: Boolean = false,
    val assetPath: String = "" // non-empty for bundled assets in assets/
) {
    val usesBuiltInCanvas: Boolean
        get() = id == BUILT_IN_ID && filePath.isBlank() && assetPath.isBlank()

    fun toFileOrNull(): File? = filePath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }

    /**
     * Coil 可直接加载的数据源：用户导入立绘返回 File，内置资源立绘返回 file:///android_asset/...
     */
    fun toImageModelOrNull(): Any? {
        if (assetPath.isNotBlank()) return "file:///android_asset/$assetPath"
        return toFileOrNull()
    }

    companion object {
        const val BUILT_IN_ID = ""
        const val BUILT_IN_MISS_ID = "builtin:miss.webp"

        val BUILT_IN = PetSkinItem(
            id = BUILT_IN_ID,
            displayName = "默认动态占位小人",
            filePath = "",
            formatTag = "内置",
            isAnimated = true,
            isBuiltIn = true,
            assetPath = ""
        )

        val BUILT_IN_MISS = PetSkinItem(
            id = BUILT_IN_MISS_ID,
            displayName = "Miss",
            filePath = "",
            formatTag = "内置 · WEBP",
            isAnimated = false,
            isBuiltIn = true,
            assetPath = "default_skins/miss.webp"
        )

        val ALL_BUILT_IN = listOf(BUILT_IN, BUILT_IN_MISS)
    }
}

/**
 * 桌宠立绘私有目录管理器：
 * - 所有相册/文件导入的 .png / .gif / .webp 均自动复制至 App 私有目录 filesDir/skins/；
 * - 不依赖临时外部 URI 权限，手机重启后立绘依然稳定可用；
 * - 维护轻量 skins_meta.json 保存友好展示名称。
 */
class SkinManager(private val context: Context) {

    companion object {
        private const val SKINS_DIR_NAME = "skins"
        private const val META_FILE_NAME = "skins_meta.json"
        private const val MAX_SKIN_BYTES = 25L * 1024L * 1024L // 25 MB safety guard
        private val SUPPORTED_EXTS = setOf("png", "gif", "webp")
    }

    private val skinsDir: File
        get() = File(context.filesDir, SKINS_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    private val metaFile: File
        get() = File(skinsDir, META_FILE_NAME)

    private val _skins = MutableStateFlow<List<PetSkinItem>>(PetSkinItem.ALL_BUILT_IN)
    val skins: StateFlow<List<PetSkinItem>> = _skins.asStateFlow()

    init {
        refreshSync()
    }

    fun refreshSync(): List<PetSkinItem> {
        val dir = skinsDir
        val namesMap = readMetaNames()
        val files = dir.listFiles()
            ?.filter { f ->
                f.isFile && f.extension.lowercase(Locale.ROOT) in SUPPORTED_EXTS
            }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

        val customItems = files.map { file ->
            val ext = file.extension.lowercase(Locale.ROOT)
            val animated = when (ext) {
                "gif" -> true
                "webp" -> isAnimatedWebp(file)
                else -> false
            }
            val tag = when {
                ext == "gif" -> "GIF 动图"
                ext == "webp" && animated -> "WEBP 动图"
                else -> ext.uppercase(Locale.ROOT)
            }
            val displayName = namesMap[file.name]?.takeIf { it.isNotBlank() }
                ?: file.nameWithoutExtension.removePrefix("skin_").take(24).ifBlank { file.name }
            PetSkinItem(
                id = file.name,
                displayName = displayName,
                filePath = file.absolutePath,
                formatTag = tag,
                isAnimated = animated,
                isBuiltIn = false
            )
        }

        val all = buildList {
            addAll(PetSkinItem.ALL_BUILT_IN)
            addAll(customItems)
        }
        _skins.value = all
        return all
    }

    fun resolveSkinById(skinId: String): PetSkinItem {
        if (skinId.isBlank()) return PetSkinItem.BUILT_IN
        PetSkinItem.ALL_BUILT_IN.firstOrNull { it.id == skinId }?.let { return it }
        return _skins.value.firstOrNull { it.id == skinId }
            ?: run {
                val refreshed = refreshSync()
                refreshed.firstOrNull { it.id == skinId } ?: PetSkinItem.BUILT_IN
            }
    }

    suspend fun importSkin(uri: Uri): Result<PetSkinItem> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val originalName = queryDisplayName(uri)
            val mime = resolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()

            val bytes = resolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_SKIN_BYTES) {
                        throw IllegalArgumentException("图片文件过大（上限 25MB），请压缩后再导入。")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            } ?: throw IllegalStateException("无法读取所选图片文件。")

            if (bytes.size < 12) {
                throw IllegalArgumentException("所选文件为空或不是合法图片。")
            }

            val detectedExt = detectImageExt(bytes, mime, originalName)
                ?: throw IllegalArgumentException("暂不支持该图片格式，请选择 PNG / GIF / WebP")

            val fileName = "skin_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$detectedExt"
            val targetFile = File(skinsDir, fileName)
            FileOutputStream(targetFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }

            val friendlyName = originalName
                ?.substringBeforeLast('.')
                ?.trim()
                ?.take(24)
                ?.takeIf { it.isNotEmpty() }
                ?: "自定义立绘"

            val namesMap = readMetaNames().toMutableMap()
            namesMap[fileName] = friendlyName
            writeMetaNames(namesMap)

            val refreshed = refreshSync()
            val imported = refreshed.first { it.id == fileName }
            AppLogger.i("已导入立绘「${imported.displayName}」(${imported.formatTag}) -> filesDir/skins/$fileName")
            imported
        }
    }

    suspend fun deleteSkin(skinId: String): Boolean = withContext(Dispatchers.IO) {
        if (skinId.isBlank() || PetSkinItem.ALL_BUILT_IN.any { it.id == skinId }) return@withContext false
        val target = File(skinsDir, skinId)
        val deleted = if (target.exists()) target.delete() else true
        val namesMap = readMetaNames().toMutableMap()
        if (namesMap.remove(skinId) != null) {
            writeMetaNames(namesMap)
        }
        refreshSync()
        if (deleted) {
            AppLogger.i("已删除自定义立绘：$skinId")
        }
        deleted
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun detectImageExt(bytes: ByteArray, mime: String, fileName: String?): String? {
        // 1. Magic bytes check (most reliable even when Gallery strips extension)
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            return "png"
        }
        if (bytes.size >= 6 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte()
        ) {
            return "gif"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }

        // 2. Fallback to MIME / filename extension
        return when {
            "gif" in mime -> "gif"
            "webp" in mime -> "webp"
            "png" in mime -> "png"
            else -> {
                val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
                if (ext in SUPPORTED_EXTS) ext else null
            }
        }
    }

    private fun isAnimatedWebp(file: File): Boolean {
        return runCatching {
            val headerLen = minOf(file.length(), 4096L).toInt()
            if (headerLen < 16) return@runCatching false
            val buf = ByteArray(headerLen)
            file.inputStream().use { it.read(buf) }
            val text = String(buf, Charsets.ISO_8859_1)
            text.contains("ANIM") || text.contains("ANMF")
        }.getOrDefault(false)
    }

    private fun readMetaNames(): Map<String, String> {
        val f = metaFile
        if (!f.exists()) return emptyMap()
        return runCatching {
            val obj = JSONObject(f.readText())
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, obj.optString(k, ""))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun writeMetaNames(map: Map<String, String>) {
        runCatching {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            metaFile.writeText(obj.toString())
        }
    }
}
