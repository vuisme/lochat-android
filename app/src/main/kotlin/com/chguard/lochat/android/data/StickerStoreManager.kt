package com.chguard.lochat.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.chguard.lochat.android.data.model.StickerItem
import com.chguard.lochat.android.data.model.StickerPack
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Full-Resolution Animated & Static Sticker Store:
 * - `.tgs` Telegram Animated Stickers -> gunzipped 512x512 Lottie JSON (`image/tgs`, 60fps vector, compatible with LoChat Desktop!)
 * - `.webm` Telegram Video Stickers -> full 512x512 VP9 `.webm` (`video/webm`)
 * - `.webp` / `.gif` / `.png` -> full 512x512 lossless original files (animated WebP & GIF supported!)
 */
class StickerStoreManager(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val sessionStore: SecureSessionStore,
) {
    companion object {
        const val FAVORITES_PACK_ID = "favorites"
        const val BUILTIN_PACK_ID = "lochat_builtin_v1"

        internal fun classifyTelegramStickerPackKind(
            tgsCount: Int,
            webmCount: Int,
            staticCount: Int,
        ): TelegramStickerPackKind {
            val nonZeroKinds = (if (tgsCount > 0) 1 else 0) +
                (if (webmCount > 0) 1 else 0) +
                (if (staticCount > 0) 1 else 0)
            return when {
                nonZeroKinds > 1 -> TelegramStickerPackKind.MIXED
                tgsCount > 0 -> TelegramStickerPackKind.TGS_ANIMATED
                webmCount > 0 -> TelegramStickerPackKind.WEBM_VIDEO
                staticCount > 0 -> TelegramStickerPackKind.STATIC_WEBP
                else -> TelegramStickerPackKind.PUBLIC_PREVIEW
            }
        }

        internal fun shouldPrewarmVideoStickerItem(
            mimeType: String,
            localFilePath: String?,
        ): Boolean = AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode(mimeType, localFilePath)
    }

    enum class TelegramStickerPackKind {
        TGS_ANIMATED,
        WEBM_VIDEO,
        STATIC_WEBP,
        MIXED,
        PUBLIC_PREVIEW,
    }

    data class TelegramStickerPackPreview(
        val slug: String,
        val title: String,
        val totalCount: Int,
        val tgsCount: Int,
        val webmCount: Int,
        val staticCount: Int,
        val kind: TelegramStickerPackKind,
        val hasBotToken: Boolean,
    )

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val mutex = Mutex()
    private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prewarmStarted = AtomicBoolean(false)
    private val transcodeLocks = ConcurrentHashMap<String, Mutex>()
    private val rootDir = File(context.filesDir, "lochat_stickers").apply { mkdirs() }
    private val compatGifCacheDir = File(rootDir, "compat_gif_cache").apply { mkdirs() }
    private val manifestFile = File(rootDir, "packs_manifest_v2.json")
    private val legacyManifestFile = File(rootDir, "packs_manifest_v1.json")
    private val mxcCacheFile = File(rootDir, "sticker_mxc_cache_v1.json")

    private val _packs = MutableStateFlow<List<StickerPack>>(emptyList())
    val packs: StateFlow<List<StickerPack>> = _packs.asStateFlow()

    private val _telegramBotToken = MutableStateFlow("")
    val telegramBotToken: StateFlow<String> = _telegramBotToken.asStateFlow()

    private var mxcByHash: MutableMap<String, String> = HashMap()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _telegramBotToken.value = sessionStore.loadTelegramBotToken()
            if (mxcCacheFile.exists()) {
                runCatching {
                    mxcByHash = json.decodeFromString<Map<String, String>>(mxcCacheFile.readText()).toMutableMap()
                }
            }

            val sourceManifest = when {
                manifestFile.exists() -> manifestFile
                legacyManifestFile.exists() -> legacyManifestFile
                else -> null
            }
            val savedPacks = if (sourceManifest != null) {
                runCatching {
                    json.decodeFromString<List<StickerPack>>(sourceManifest.readText())
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val builtIn = ensureBuiltInPackGenerated()
            val favExisting = savedPacks.firstOrNull { it.id == FAVORITES_PACK_ID }
                ?: StickerPack(
                    id = FAVORITES_PACK_ID,
                    title = "Yêu thích",
                    isFavorites = true,
                    items = emptyList(),
                )
            val customPacks = savedPacks.filter { !it.isBuiltIn && it.id != FAVORITES_PACK_ID }
            val merged = buildList {
                if (favExisting.items.isNotEmpty()) add(favExisting)
                addAll(customPacks)
                add(builtIn)
                if (favExisting.items.isEmpty()) add(favExisting)
            }
            _packs.value = merged
            persistManifestLocked(merged)
        }
        launchBackgroundPrewarmForVideoStickers()
    }

    suspend fun updateTelegramBotToken(token: String) {
        val clean = token.trim()
        sessionStore.saveTelegramBotToken(clean)
        _telegramBotToken.value = clean
    }

    fun getCachedMxcForBytes(bytes: ByteArray, homeserver: String): String? {
        val key = "$homeserver|${sha256Hex(bytes)}"
        return synchronized(mxcByHash) { mxcByHash[key] }
    }

    fun cacheMxcForBytes(bytes: ByteArray, homeserver: String, mxcUrl: String) {
        val key = "$homeserver|${sha256Hex(bytes)}"
        synchronized(mxcByHash) {
            mxcByHash[key] = mxcUrl
            runCatching { mxcCacheFile.writeText(json.encodeToString(mxcByHash.toMap())) }
        }
    }

    data class PreparedStickerPayload(
        val bytes: ByteArray,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val localPreviewPath: String?,
        val thumbnailBytes: ByteArray? = null,
        val thumbnailMimeType: String? = null,
        val canReuseItemMxc: Boolean = true,
    )

    /**
     * Prepares a sticker payload matching LoChat's official `dimension.lochat.com` / `m.sticker` spec:
     * - `.tgs` / Lottie JSON -> uncompressed UTF-8 Lottie JSON (`image/tgs`, 60fps vector, `256x256`).
     * - `.webm` / video stickers -> transcoded transparent animated GIF (`image/gif`) + PNG thumbnail (`image/png`).
     * - `.webp` / `.gif` / `.png` -> kept lossless as-is.
     */
    suspend fun prepareStickerForSend(
        item: StickerItem,
        rawBytes: ByteArray,
    ): PreparedStickerPayload = withContext(Dispatchers.Default) {
        val lowerMime = item.mimeType.lowercase(Locale.US).trim()
        val lowerPath = item.localFilePath?.lowercase(Locale.US)?.trim().orEmpty()
        val isTgsLottie = lowerMime == "image/tgs" ||
            lowerMime == "application/x-tgsticker" ||
            lowerMime == "application/json" ||
            lowerPath.endsWith(".tgs") ||
            lowerPath.endsWith(".json")

        if (isTgsLottie) {
            val lottieJsonBytes = maybeGunzipTgsToLottieJson(rawBytes, item.mimeType)
            val normW = if (item.width > 256) (item.width / 2).coerceIn(128, 256) else item.width.coerceIn(128, 256)
            val normH = if (item.height > 256) (item.height / 2).coerceIn(128, 256) else item.height.coerceIn(128, 256)
            return@withContext PreparedStickerPayload(
                bytes = lottieJsonBytes,
                mimeType = "image/tgs",
                width = normW,
                height = normH,
                localPreviewPath = item.localFilePath,
                thumbnailBytes = null,
                thumbnailMimeType = null,
                canReuseItemMxc = true,
            )
        }

        if (!AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode(item.mimeType, item.localFilePath)) {
            val (w, h) = decodeImageBounds(rawBytes)
            return@withContext PreparedStickerPayload(
                bytes = rawBytes,
                mimeType = item.mimeType.ifBlank { "image/webp" },
                width = if (item.width > 0) item.width else w,
                height = if (item.height > 0) item.height else h,
                localPreviewPath = item.localFilePath,
                canReuseItemMxc = true,
            )
        }

        val cacheKey = "${sha256Hex(rawBytes).take(24)}_v2"
        val cachedGif = File(compatGifCacheDir, "$cacheKey.gif")
        val lockKey = item.localFilePath?.takeIf { it.isNotBlank() } ?: cacheKey
        val itemLock = transcodeLocks.computeIfAbsent(lockKey) { Mutex() }

        return@withContext itemLock.withLock {
            // 1. Check if background pre-render already converted sibling `<name>.gif` in pack dir
            val siblingGif = item.localFilePath?.let(::File)?.let { orig ->
                File(orig.parentFile, "${orig.nameWithoutExtension}.gif")
            }
            if (siblingGif != null && siblingGif.isFile && siblingGif.length() > 0L) {
                val gifBytes = runCatching { siblingGif.readBytes() }.getOrNull()
                if (gifBytes != null && gifBytes.isNotEmpty()) {
                    val (w, h) = decodeImageBounds(gifBytes)
                    return@withLock PreparedStickerPayload(
                        bytes = gifBytes,
                        mimeType = "image/gif",
                        width = w,
                        height = h,
                        localPreviewPath = siblingGif.absolutePath,
                        thumbnailBytes = null,
                        thumbnailMimeType = null,
                        canReuseItemMxc = false,
                    )
                }
            }

            // 2. Check compat GIF cache
            if (cachedGif.isFile && cachedGif.length() > 0L) {
                val gifBytes = runCatching { cachedGif.readBytes() }.getOrNull()
                if (gifBytes != null && gifBytes.isNotEmpty()) {
                    val (w, h) = decodeImageBounds(gifBytes)
                    return@withLock PreparedStickerPayload(
                        bytes = gifBytes,
                        mimeType = "image/gif",
                        width = w,
                        height = h,
                        localPreviewPath = cachedGif.absolutePath,
                        thumbnailBytes = null,
                        thumbnailMimeType = null,
                        canReuseItemMxc = false,
                    )
                }
            }

            val isWebm = lowerMime.contains("webm") || lowerPath.endsWith(".webm")

            val transcoded = if (isWebm) {
                val localFile = item.localFilePath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
                if (localFile != null) {
                    AnimatedStickerTranscoder.transcodeWebmToGif(localFile)
                } else {
                    val tmp = File(compatGifCacheDir, "tmp_$cacheKey.webm")
                    try {
                        tmp.writeBytes(rawBytes)
                        AnimatedStickerTranscoder.transcodeWebmToGif(tmp)
                    } finally {
                        tmp.delete()
                    }
                }
            } else {
                AnimatedStickerTranscoder.transcodeLottieJsonToGif(rawBytes)
            }

            if (transcoded != null && transcoded.gifBytes.isNotEmpty()) {
                val tmpGif = File(compatGifCacheDir, "$cacheKey.gif.tmp")
                runCatching {
                    tmpGif.writeBytes(transcoded.gifBytes)
                    if (!tmpGif.renameTo(cachedGif)) {
                        cachedGif.writeBytes(transcoded.gifBytes)
                        tmpGif.delete()
                    }
                }.onFailure { tmpGif.delete() }

                return@withLock PreparedStickerPayload(
                    bytes = transcoded.gifBytes,
                    mimeType = "image/gif",
                    width = transcoded.width,
                    height = transcoded.height,
                    localPreviewPath = cachedGif.takeIf { it.isFile && it.length() > 0L }?.absolutePath ?: item.localFilePath,
                    thumbnailBytes = null,
                    thumbnailMimeType = null,
                    canReuseItemMxc = false,
                )
            }

            PreparedStickerPayload(
                bytes = rawBytes,
                mimeType = item.mimeType,
                width = item.width,
                height = item.height,
                localPreviewPath = item.localFilePath,
                canReuseItemMxc = true,
            )
        }
    }

    suspend fun addFavoriteSticker(
        label: String,
        mimeType: String,
        bytes: ByteArray,
        mxcUrl: String? = null,
    ): Result<StickerItem> = withContext(Dispatchers.IO) {
        runCatching {
            val favDir = File(rootDir, FAVORITES_PACK_ID).apply { mkdirs() }
            val unpackedBytes = maybeGunzipTgsToLottieJson(bytes, mimeType)
            val effectiveMime = if (unpackedBytes !== bytes || mimeType == "image/tgs") "image/tgs" else mimeType.ifBlank { "image/webp" }
            val hash = sha256Hex(unpackedBytes).take(20)
            val newItem = if (effectiveMime.startsWith("video/", ignoreCase = true) || effectiveMime.contains("webm", ignoreCase = true)) {
                saveWebmAsReadyGifOrFallback(
                    packDir = favDir,
                    baseName = "fav_$hash",
                    rawBytes = unpackedBytes,
                    id = "fav_$hash",
                    label = label.trim().ifBlank { "Sticker" },
                    emoji = "⭐",
                    fallbackW = 512,
                    fallbackH = 512,
                )
            } else {
                val ext = extensionForMime(effectiveMime)
                val outFile = File(favDir, "fav_$hash.$ext")
                if (!outFile.exists()) {
                    outFile.writeBytes(unpackedBytes)
                }
                val (w, h) = if (effectiveMime == "image/tgs") {
                    512 to 512
                } else {
                    decodeImageBounds(unpackedBytes)
                }
                StickerItem(
                    id = "fav_$hash",
                    label = label.trim().ifBlank { "Sticker" },
                    emoji = "⭐",
                    localFilePath = outFile.absolutePath,
                    mxcUrl = mxcUrl?.takeIf { it.startsWith("mxc://") },
                    mimeType = effectiveMime,
                    width = w,
                    height = h,
                )
            }

            mutex.withLock {
                val current = _packs.value.toMutableList()
                val favIdx = current.indexOfFirst { it.id == FAVORITES_PACK_ID }
                val updatedFav = if (favIdx >= 0) {
                    val existing = current[favIdx]
                    val nextItems = listOf(newItem) + existing.items.filterNot { it.id == newItem.id }
                    existing.copy(items = nextItems)
                } else {
                    StickerPack(
                        id = FAVORITES_PACK_ID,
                        title = "Yêu thích",
                        isFavorites = true,
                        items = listOf(newItem),
                    )
                }
                if (favIdx >= 0) current.removeAt(favIdx)
                current.add(0, updatedFav)
                _packs.value = current
                persistManifestLocked(current)
            }
            newItem
        }
    }

    suspend fun removeStickerPack(packId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val target = _packs.value.firstOrNull { it.id == packId } ?: return@withLock
            if (target.isBuiltIn || target.isFavorites) return@withLock
            runCatching { File(rootDir, packId).deleteRecursively() }
            val next = _packs.value.filterNot { it.id == packId }
            _packs.value = next
            persistManifestLocked(next)
        }
    }

    suspend fun previewTelegramStickerPack(
        rawLinkOrSlug: String,
        overrideBotToken: String? = null,
    ): Result<TelegramStickerPackPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val slug = extractTelegramPackSlug(rawLinkOrSlug)
                ?: error("Link gói Telegram không hợp lệ.")
            val token = overrideBotToken?.trim()?.takeIf { it.isNotEmpty() }
                ?: _telegramBotToken.value.trim().takeIf { it.isNotEmpty() }

            if (!token.isNullOrBlank()) {
                val setUrl = "https://api.telegram.org/bot$token/getStickerSet?name=$slug"
                val setJsonObj = httpClient.newCall(Request.Builder().url(setUrl).get().build()).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val parsed = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                    if (!resp.isSuccessful || parsed?.get("ok")?.jsonPrimitive?.booleanOrNull != true) {
                        val desc = parsed?.get("description")?.jsonPrimitive?.content ?: "HTTP ${resp.code}"
                        error(desc)
                    }
                    parsed["result"]?.jsonObject ?: error("Không đọc được thông tin gói.")
                }

                val title = setJsonObj["title"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } ?: slug
                val arr = setJsonObj["stickers"]?.jsonArray ?: error("Gói sticker trống.")
                var tgsCount = 0
                var webmCount = 0
                var staticCount = 0
                for (elem in arr) {
                    val st = elem.jsonObject
                    when {
                        st["is_animated"]?.jsonPrimitive?.booleanOrNull == true -> tgsCount++
                        st["is_video"]?.jsonPrimitive?.booleanOrNull == true -> webmCount++
                        else -> staticCount++
                    }
                }
                return@runCatching TelegramStickerPackPreview(
                    slug = slug,
                    title = title,
                    totalCount = arr.size,
                    tgsCount = tgsCount,
                    webmCount = webmCount,
                    staticCount = staticCount,
                    kind = classifyTelegramStickerPackKind(tgsCount, webmCount, staticCount),
                    hasBotToken = true,
                )
            }

            val html = httpClient.newCall(
                Request.Builder()
                    .url("https://t.me/addstickers/$slug")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/134.0.0.0 Safari/537.36")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) error("Không truy cập được gói (HTTP ${resp.code}).")
                resp.body?.string().orEmpty()
            }
            val titleMatch = Regex("""<meta\s+property=["']og:title["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.trim()
                ?.removePrefix("Add sticker set ")
                ?.removeSuffix(" on Telegram")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: slug
            TelegramStickerPackPreview(
                slug = slug,
                title = titleMatch,
                totalCount = 0,
                tgsCount = 0,
                webmCount = 0,
                staticCount = 0,
                kind = TelegramStickerPackKind.PUBLIC_PREVIEW,
                hasBotToken = false,
            )
        }
    }

    suspend fun importTelegramStickerPack(
        rawLinkOrSlug: String,
        overrideBotToken: String? = null,
    ): Result<StickerPack> = withContext(Dispatchers.IO) {
        runCatching {
            val slug = extractTelegramPackSlug(rawLinkOrSlug)
                ?: error("Link gói Telegram không hợp lệ (ví dụ: https://t.me/addstickers/Animals).")

            val packId = "tg_${slug.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "_")}"
            upsertTransientPack(
                StickerPack(
                    id = packId,
                    title = slug,
                    sourceSlug = slug,
                    items = emptyList(),
                    isInstalling = true,
                    installedCount = 0,
                    totalCount = 0,
                )
            )

            try {
                val token = overrideBotToken?.trim()?.takeIf { it.isNotEmpty() }
                    ?: _telegramBotToken.value.trim().takeIf { it.isNotEmpty() }

                if (overrideBotToken != null && overrideBotToken.trim().isNotEmpty()) {
                    updateTelegramBotToken(overrideBotToken.trim())
                }

                if (!token.isNullOrBlank()) {
                    return@runCatching importViaTelegramBotApi(slug, token)
                }

                importViaPublicTelegramWebPage(slug)
            } catch (t: Throwable) {
                removeTransientPackIfInstalling(packId)
                throw t
            }
        }
    }

    /**
     * Downloads FULL-RESOLUTION (512x512) animated `.tgs` (60fps Lottie vector), `.webm` (VP9 video),
     * and `.webp` stickers directly via Telegram Bot API `getStickerSet` + `getFile`.
     */
    private suspend fun importViaTelegramBotApi(slug: String, botToken: String): StickerPack {
        val setUrl = "https://api.telegram.org/bot$botToken/getStickerSet?name=$slug"
        val setJsonObj = httpClient.newCall(Request.Builder().url(setUrl).get().build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val parsed = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            if (!resp.isSuccessful || parsed?.get("ok")?.jsonPrimitive?.booleanOrNull != true) {
                val desc = parsed?.get("description")?.jsonPrimitive?.content ?: "HTTP ${resp.code}"
                error("Telegram API báo lỗi: $desc")
            }
            parsed["result"]?.jsonObject ?: error("Không đọc được dữ liệu gói sticker.")
        }

        val packTitle = setJsonObj["title"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } ?: slug
        val stickersArr = setJsonObj["stickers"]?.jsonArray ?: error("Gói sticker trống.")
        val packId = "tg_${slug.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "_")}"
        val packDir = File(rootDir, packId).apply {
            deleteRecursively()
            mkdirs()
        }

        val batch = stickersArr.take(60)
        upsertTransientPack(
            StickerPack(
                id = packId,
                title = packTitle,
                sourceSlug = slug,
                items = emptyList(),
                isInstalling = true,
                installedCount = 0,
                totalCount = batch.size,
            )
        )

        val downloadedItems = ArrayList<StickerItem>()
        for ((idx, elem) in batch.withIndex()) {
            val st = elem.jsonObject
            val isAnimatedTgs = st["is_animated"]?.jsonPrimitive?.booleanOrNull == true
            val isVideoWebm = st["is_video"]?.jsonPrimitive?.booleanOrNull == true
            val emoji = st["emoji"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "✨"

            // ALWAYS fetch primary full-resolution 512x512 `file_id` (NEVER tiny 100x100 `thumbnail`!)
            val primaryFileId = st["file_id"]?.jsonPrimitive?.content
            val w = (st["width"]?.jsonPrimitive?.intOrNull ?: 512).coerceAtLeast(256)
            val h = (st["height"]?.jsonPrimitive?.intOrNull ?: 512).coerceAtLeast(256)

            val downloaded = if (primaryFileId != null) {
                runCatching {
                    val infoUrl = "https://api.telegram.org/bot$botToken/getFile?file_id=$primaryFileId"
                    val filePath = httpClient.newCall(Request.Builder().url(infoUrl).get().build()).execute().use { r ->
                        if (!r.isSuccessful) return@use null
                        json.parseToJsonElement(r.body?.string().orEmpty())
                            .jsonObject["result"]?.jsonObject?.get("file_path")?.jsonPrimitive?.content
                    } ?: return@runCatching null

                    val dlUrl = "https://api.telegram.org/file/bot$botToken/$filePath"
                    val rawBytes = httpClient.newCall(Request.Builder().url(dlUrl).get().build()).execute().use { r ->
                        if (!r.isSuccessful) null else r.body?.bytes()
                    } ?: return@runCatching null

                    when {
                        isAnimatedTgs || filePath.endsWith(".tgs", ignoreCase = true) -> {
                            val lottieJsonBytes = gunzipBytes(rawBytes)
                            val localFile = File(packDir, "st_${idx}_$slug.json")
                            localFile.writeBytes(lottieJsonBytes)
                            StickerItem(
                                id = "${packId}_$idx",
                                label = "$emoji $packTitle",
                                emoji = emoji,
                                localFilePath = localFile.absolutePath,
                                mimeType = "image/tgs",
                                width = w,
                                height = h,
                            )
                        }
                        isVideoWebm || filePath.endsWith(".webm", ignoreCase = true) -> {
                            saveWebmAsReadyGifOrFallback(
                                packDir = packDir,
                                baseName = "st_${idx}_$slug",
                                rawBytes = rawBytes,
                                id = "${packId}_$idx",
                                label = "$emoji $packTitle",
                                emoji = emoji,
                                fallbackW = w,
                                fallbackH = h,
                            )
                        }
                        else -> {
                            val ext = filePath.substringAfterLast('.', "webp").lowercase(Locale.US)
                            val mime = when (ext) {
                                "png" -> "image/png"
                                "gif" -> "image/gif"
                                "jpg", "jpeg" -> "image/jpeg"
                                else -> "image/webp"
                            }
                            val localFile = File(packDir, "st_${idx}_$slug.$ext")
                            localFile.writeBytes(rawBytes)
                            StickerItem(
                                id = "${packId}_$idx",
                                label = "$emoji $packTitle",
                                emoji = emoji,
                                localFilePath = localFile.absolutePath,
                                mimeType = mime,
                                width = w,
                                height = h,
                            )
                        }
                    }
                }.getOrNull()
            } else {
                null
            }

            if (downloaded != null) {
                downloadedItems.add(downloaded)
            }
            upsertTransientPack(
                StickerPack(
                    id = packId,
                    title = packTitle,
                    sourceSlug = slug,
                    items = downloadedItems.toList(),
                    isInstalling = true,
                    installedCount = idx + 1,
                    totalCount = batch.size,
                )
            )
        }

        if (downloadedItems.isEmpty()) {
            error("Không tải được sticker nào từ gói '$slug'. Hãy kiểm tra lại tên gói hoặc Bot Token.")
        }

        val newPack = StickerPack(
            id = packId,
            title = packTitle,
            sourceSlug = slug,
            items = downloadedItems,
            isInstalling = false,
            installedCount = downloadedItems.size,
            totalCount = downloadedItems.size,
        )
        saveOrReplacePack(newPack)
        return newPack
    }

    private suspend fun importViaPublicTelegramWebPage(slug: String): StickerPack {
        val pageUrl = "https://t.me/addstickers/$slug"
        val req = Request.Builder()
            .url(pageUrl)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/134.0.0.0 Safari/537.36")
            .get()
            .build()

        val html = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Không truy cập được t.me/addstickers/$slug (HTTP ${resp.code}).")
            resp.body?.string().orEmpty()
        }

        val titleMatch = Regex("""<meta\s+property=["']og:title["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)?.trim()
            ?.removePrefix("Add sticker set ")
            ?.removeSuffix(" on Telegram")
            ?.trim()
            ?: slug

        val imageUrls = LinkedHashSet<String>()
        Regex("""https://cdn[0-9]*\.cdn-telegram\.org/file/[^\s"'<>)]+|https://cdn[0-9]*\.telesco\.pe/file/[^\s"'<>)]+""")
            .findAll(html)
            .forEach { imageUrls.add(it.value) }

        // Note: Without a Bot Token, Telegram's web preview only exposes 1 static preview image (`og:image`),
        // NOT the 512x512 `.tgs`/`.webm`/`.webp` pack files! Inform Operator clearly instead of importing 1 blurry icon!
        if (imageUrls.size < 2) {
            error("Để tải trọn bộ Sticker ĐỘNG (.tgs/.webm) & độ nét gốc 512px từ Telegram, hãy dán Telegram Bot Token (tạo 10 giây tại @BotFather) vào ô bên dưới hoặc chọn tệp .zip gói sticker.")
        }

        val packId = "tg_${slug.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "_")}"
        val packDir = File(rootDir, packId).apply {
            deleteRecursively()
            mkdirs()
        }
        val items = ArrayList<StickerItem>()
        val targetUrls = imageUrls.take(50)
        upsertTransientPack(
            StickerPack(
                id = packId,
                title = titleMatch,
                sourceSlug = slug,
                items = emptyList(),
                isInstalling = true,
                installedCount = 0,
                totalCount = targetUrls.size,
            )
        )

        targetUrls.forEachIndexed { idx, imgUrl ->
            runCatching {
                val bytes = httpClient.newCall(Request.Builder().url(imgUrl).get().build()).execute().use { r ->
                    if (!r.isSuccessful) null else r.body?.bytes()
                } ?: return@runCatching
                val (w, h) = decodeImageBounds(bytes)
                val ext = when {
                    imgUrl.endsWith(".png", true) -> "png"
                    imgUrl.endsWith(".gif", true) -> "gif"
                    else -> "webp"
                }
                val file = File(packDir, "web_${idx}.$ext")
                file.writeBytes(bytes)
                items.add(
                    StickerItem(
                        id = "${packId}_w$idx",
                        label = titleMatch,
                        localFilePath = file.absolutePath,
                        mimeType = "image/$ext",
                        width = w,
                        height = h,
                    )
                )
            }
            upsertTransientPack(
                StickerPack(
                    id = packId,
                    title = titleMatch,
                    sourceSlug = slug,
                    items = items.toList(),
                    isInstalling = true,
                    installedCount = idx + 1,
                    totalCount = targetUrls.size,
                )
            )
        }

        if (items.isEmpty()) {
            error("Hãy nhập Telegram Bot Token (@BotFather) để tải gói '$slug' chất lượng gốc 512px & ảnh động.")
        }

        val pack = StickerPack(
            id = packId,
            title = titleMatch,
            sourceSlug = slug,
            items = items,
            isInstalling = false,
            installedCount = items.size,
            totalCount = items.size,
        )
        saveOrReplacePack(pack)
        return pack
    }

    /**
     * Imports a manual Sticker Pack from `.tgs`, `.webm`, `.webp`, `.gif`, `.png`, `.jpg` OR `.zip` archive.
     */
    suspend fun importManualPackFromUris(
        packTitle: String,
        uris: List<Uri>,
    ): Result<StickerPack> = withContext(Dispatchers.IO) {
        runCatching {
            require(uris.isNotEmpty()) { "Chưa chọn tệp sticker hoặc gói .zip nào." }
            val cleanTitle = packTitle.trim().ifBlank { "Sticker của tôi" }
            val packId = "custom_${UUID.randomUUID().toString().take(8)}"
            val packDir = File(rootDir, packId).apply { mkdirs() }
            upsertTransientPack(
                StickerPack(
                    id = packId,
                    title = cleanTitle,
                    items = emptyList(),
                    isInstalling = true,
                    installedCount = 0,
                    totalCount = uris.size,
                )
            )
            try {
                val resolver = context.contentResolver
                val items = ArrayList<StickerItem>()
                val supportedExts = setOf("tgs", "json", "webm", "webp", "gif", "png", "jpg", "jpeg")

                for ((uriIdx, uri) in uris.withIndex()) {
                    var displayName = "sticker"
                    resolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) {
                            displayName = c.getString(idx) ?: displayName
                        }
                    }
                    val mime = resolver.getType(uri).orEmpty()
                    val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: continue

                    if (displayName.endsWith(".zip", ignoreCase = true) || mime.contains("zip", ignoreCase = true)) {
                        ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null && items.size < 80) {
                                val entryName = entry.name.substringAfterLast('/')
                                val ext = entryName.substringAfterLast('.', "").lowercase(Locale.US)
                                if (!entry.isDirectory && ext in supportedExts) {
                                    val bos = ByteArrayOutputStream()
                                    zis.copyTo(bos)
                                    val entryBytes = bos.toByteArray()
                                    if (entryBytes.isNotEmpty()) {
                                        saveSingleManualStickerEntry(
                                            packId = packId,
                                            packDir = packDir,
                                            idx = items.size,
                                            baseLabel = entryName.substringBeforeLast('.').ifBlank { cleanTitle },
                                            ext = ext,
                                            rawBytes = entryBytes,
                                        )?.let {
                                            items.add(it)
                                            if (items.size % 4 == 0) {
                                                upsertTransientPack(
                                                    StickerPack(
                                                        id = packId,
                                                        title = cleanTitle,
                                                        items = items.toList(),
                                                        isInstalling = true,
                                                        installedCount = items.size,
                                                        totalCount = 0,
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                        }
                    } else {
                        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US).let {
                            if (it in supportedExts) it else extensionForMime(mime)
                        }
                        saveSingleManualStickerEntry(
                            packId = packId,
                            packDir = packDir,
                            idx = items.size,
                            baseLabel = displayName.substringBeforeLast('.').ifBlank { cleanTitle },
                            ext = ext,
                            rawBytes = rawBytes,
                        )?.let { items.add(it) }
                        upsertTransientPack(
                            StickerPack(
                                id = packId,
                                title = cleanTitle,
                                items = items.toList(),
                                isInstalling = true,
                                installedCount = uriIdx + 1,
                                totalCount = uris.size,
                            )
                        )
                    }
                }

                if (items.isEmpty()) {
                    packDir.deleteRecursively()
                    error("Không tìm thấy tệp sticker hợp lệ (.tgs, .webm, .webp, .gif, .png) trong lựa chọn.")
                }

                val pack = StickerPack(
                    id = packId,
                    title = cleanTitle,
                    items = items,
                    isInstalling = false,
                    installedCount = items.size,
                    totalCount = items.size,
                )
                saveOrReplacePack(pack)
                pack
            } catch (t: Throwable) {
                removeTransientPackIfInstalling(packId)
                throw t
            }
        }
    }

    private fun saveSingleManualStickerEntry(
        packId: String,
        packDir: File,
        idx: Int,
        baseLabel: String,
        ext: String,
        rawBytes: ByteArray,
    ): StickerItem? {
        return runCatching {
            when (ext) {
                "tgs" -> {
                    val lottieBytes = gunzipBytes(rawBytes)
                    val out = File(packDir, "m_${idx}.json")
                    out.writeBytes(lottieBytes)
                    StickerItem(
                        id = "${packId}_m$idx",
                        label = baseLabel,
                        localFilePath = out.absolutePath,
                        mimeType = "image/tgs",
                        width = 512,
                        height = 512,
                    )
                }
                "json" -> {
                    val out = File(packDir, "m_${idx}.json")
                    out.writeBytes(rawBytes)
                    StickerItem(
                        id = "${packId}_m$idx",
                        label = baseLabel,
                        localFilePath = out.absolutePath,
                        mimeType = "image/tgs",
                        width = 512,
                        height = 512,
                    )
                }
                "webm" -> {
                    saveWebmAsReadyGifOrFallback(
                        packDir = packDir,
                        baseName = "m_${idx}",
                        rawBytes = rawBytes,
                        id = "${packId}_m$idx",
                        label = baseLabel,
                        emoji = "✨",
                        fallbackW = 512,
                        fallbackH = 512,
                    )
                }
                else -> {
                    val out = File(packDir, "m_${idx}.$ext")
                    out.writeBytes(rawBytes)
                    val (w, h) = decodeImageBounds(rawBytes)
                    StickerItem(
                        id = "${packId}_m$idx",
                        label = baseLabel,
                        localFilePath = out.absolutePath,
                        mimeType = if (ext == "jpg") "image/jpeg" else "image/$ext",
                        width = w,
                        height = h,
                    )
                }
            }
        }.getOrNull()
    }

    private fun saveWebmAsReadyGifOrFallback(
        packDir: File,
        baseName: String,
        rawBytes: ByteArray,
        id: String,
        label: String,
        emoji: String,
        fallbackW: Int,
        fallbackH: Int,
    ): StickerItem {
        val outGif = File(packDir, "$baseName.gif")
        val tmpWebm = File(packDir, "$baseName.tmp.webm")
        try {
            tmpWebm.writeBytes(rawBytes)
            val transcoded = AnimatedStickerTranscoder.transcodeWebmToGif(tmpWebm)
            if (transcoded != null && transcoded.gifBytes.isNotEmpty()) {
                val tmpGif = File(packDir, "$baseName.tmp.gif")
                tmpGif.writeBytes(transcoded.gifBytes)
                if (!tmpGif.renameTo(outGif)) {
                    outGif.writeBytes(transcoded.gifBytes)
                    tmpGif.delete()
                }
                return StickerItem(
                    id = id,
                    label = label,
                    emoji = emoji,
                    localFilePath = outGif.absolutePath,
                    mimeType = "image/gif",
                    width = transcoded.width,
                    height = transcoded.height,
                )
            }
        } catch (_: Throwable) {
            // Fallback cleanly to storing raw .webm below
        } finally {
            tmpWebm.delete()
        }

        val fallbackWebm = File(packDir, "$baseName.webm")
        fallbackWebm.writeBytes(rawBytes)
        return StickerItem(
            id = id,
            label = label,
            emoji = emoji,
            localFilePath = fallbackWebm.absolutePath,
            mimeType = "video/webm",
            width = fallbackW,
            height = fallbackH,
        )
    }

    /**
     * Silently pre-renders any existing legacy `.webm` stickers already saved on disk into
     * ready-to-send `image/gif` files sequentially in the background so tapping send is instant.
     */
    private fun launchBackgroundPrewarmForVideoStickers() {
        if (!prewarmStarted.compareAndSet(false, true)) return
        prewarmScope.launch {
            val snapshot = _packs.value.toList()
            for (pack in snapshot) {
                if (pack.isBuiltIn || pack.isInstalling) continue
                for (item in pack.items) {
                    if (!shouldPrewarmVideoStickerItem(item.mimeType, item.localFilePath)) continue
                    val webmPath = item.localFilePath ?: continue
                    val webmFile = File(webmPath)
                    if (!webmFile.isFile || webmFile.length() <= 0L) continue

                    val lock = transcodeLocks.computeIfAbsent(webmPath) { Mutex() }
                    lock.withLock {
                        val outGif = File(webmFile.parentFile, "${webmFile.nameWithoutExtension}.gif")
                        var converted = false
                        var targetW = item.width
                        var targetH = item.height

                        if (outGif.isFile && outGif.length() > 0L) {
                            val (w, h) = decodeImageBounds(outGif.readBytes())
                            targetW = w
                            targetH = h
                            converted = true
                        } else if (webmFile.isFile) {
                            val res = runCatching {
                                AnimatedStickerTranscoder.transcodeWebmToGif(webmFile)
                            }.getOrNull()
                            if (res != null && res.gifBytes.isNotEmpty()) {
                                val tmpGif = File(webmFile.parentFile, "${webmFile.nameWithoutExtension}.tmp.gif")
                                runCatching {
                                    tmpGif.writeBytes(res.gifBytes)
                                    if (!tmpGif.renameTo(outGif)) {
                                        outGif.writeBytes(res.gifBytes)
                                        tmpGif.delete()
                                    }
                                    targetW = res.width
                                    targetH = res.height
                                    converted = outGif.isFile && outGif.length() > 0L
                                }.onFailure { tmpGif.delete() }
                            }
                        }

                        if (converted) {
                            mutex.withLock {
                                val updatedPacks = _packs.value.map { existingPack ->
                                    if (existingPack.id != pack.id) {
                                        existingPack
                                    } else {
                                        existingPack.copy(
                                            items = existingPack.items.map { existingItem ->
                                                if (existingItem.id != item.id) {
                                                    existingItem
                                                } else {
                                                    existingItem.copy(
                                                        localFilePath = outGif.absolutePath,
                                                        mimeType = "image/gif",
                                                        mxcUrl = null,
                                                        width = targetW,
                                                        height = targetH,
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                                _packs.value = updatedPacks
                                persistManifestLocked(updatedPacks)
                            }
                            runCatching { webmFile.delete() }
                        }
                    }
                }
            }
        }
    }

    private suspend fun upsertTransientPack(transientPack: StickerPack) {
        mutex.withLock {
            val current = _packs.value.toMutableList()
            val existingIdx = current.indexOfFirst { it.id == transientPack.id }
            if (existingIdx >= 0) {
                current[existingIdx] = transientPack
            } else {
                val insertIdx = if (current.firstOrNull()?.id == FAVORITES_PACK_ID && current.first().items.isNotEmpty()) 1 else 0
                current.add(insertIdx.coerceAtMost(current.size), transientPack)
            }
            _packs.value = current
        }
    }

    private suspend fun removeTransientPackIfInstalling(packId: String) {
        mutex.withLock {
            val current = _packs.value
            if (current.any { it.id == packId && it.isInstalling }) {
                _packs.value = current.filterNot { it.id == packId && it.isInstalling }
            }
        }
    }

    private suspend fun saveOrReplacePack(newPack: StickerPack) {
        mutex.withLock {
            val current = _packs.value.filterNot { it.id == newPack.id }.toMutableList()
            val insertIdx = if (current.firstOrNull()?.id == FAVORITES_PACK_ID && current.first().items.isNotEmpty()) 1 else 0
            current.add(insertIdx.coerceAtMost(current.size), newPack)
            _packs.value = current
            persistManifestLocked(current)
        }
    }

    private fun persistManifestLocked(packs: List<StickerPack>) {
        runCatching {
            val serializable = packs.filter { !it.isBuiltIn && !it.isInstalling }
            manifestFile.writeText(json.encodeToString(serializable))
        }
    }

    private fun extractTelegramPackSlug(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        Regex("""addstickers/([A-Za-z0-9_]+)""", RegexOption.IGNORE_CASE).find(trimmed)?.let {
            return it.groupValues[1]
        }
        Regex("""set=([A-Za-z0-9_]+)""", RegexOption.IGNORE_CASE).find(trimmed)?.let {
            return it.groupValues[1]
        }
        if (trimmed.matches(Regex("""^[A-Za-z][A-Za-z0-9_]{1,63}$"""))) {
            return trimmed
        }
        return null
    }

    fun maybeGunzipTgsToLottieJson(bytes: ByteArray, mimeType: String): ByteArray {
        if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            return runCatching { gunzipBytes(bytes) }.getOrDefault(bytes)
        }
        if (mimeType.equals("application/x-tgsticker", ignoreCase = true)) {
            return runCatching { gunzipBytes(bytes) }.getOrDefault(bytes)
        }
        return bytes
    }

    private fun gunzipBytes(compressed: ByteArray): ByteArray {
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            val bos = ByteArrayOutputStream()
            gis.copyTo(bos)
            return bos.toByteArray()
        }
    }

    private fun ensureBuiltInPackGenerated(): StickerPack {
        val dir = File(rootDir, BUILTIN_PACK_ID).apply { mkdirs() }
        data class Spec(val id: String, val emoji: String, val caption: String, val c1: Int, val c2: Int)
        val specs = listOf(
            Spec("ok_chot", "👌", "CHỐT ĐƠN!", 0xFF2191FF.toInt(), 0xFF0058D6.toInt()),
            Spec("da_nhan", "✅", "ĐÃ NHẬN", 0xFF0BB885.toInt(), 0xFF067C59.toInt()),
            Spec("cam_on", "🙏", "CẢM ƠN SẾP", 0xFFF59E0B.toInt(), 0xFFD97706.toInt()),
            Spec("gap_lam", "🔥", "GẤP LẮM!", 0xFFE02D3C.toInt(), 0xFF9F1239.toInt()),
            Spec("qua_dinh", "🚀", "QUÁ ĐỈNH!", 0xFF7C3AED.toInt(), 0xFF4F46E5.toInt()),
            Spec("haha", "😂", "CƯỜI XỈU", 0xFFEC4899.toInt(), 0xFFBE185D.toInt()),
            Spec("tha_tim", "❤️", "YÊU THƯƠNG", 0xFFF43F5E.toInt(), 0xFFE11D48.toInt()),
            Spec("dang_xu_ly", "⚡", "ĐANG XỬ LÝ", 0xFF0EA5E9.toInt(), 0xFF0369A1.toInt()),
            Spec("dong_y", "👍", "NHẤT TRÍ!", 0xFF10B981.toInt(), 0xFF047857.toInt()),
            Spec("chuc_mung", "🎉", "TUYỆT VỜI", 0xFF8B5CF6.toInt(), 0xFF6D28D9.toInt()),
            Spec("suy_nghi", "🤔", "ĐỂ XEM ĐÃ", 0xFF64748B.toInt(), 0xFF334155.toInt()),
            Spec("nghi_ngoi", "☕", "CÀ PHÊ THÔI", 0xFFD97706.toInt(), 0xFF92400E.toInt()),
        )

        val items = specs.map { spec ->
            val outFile = File(dir, "${spec.id}_512.png")
            if (!outFile.exists() || outFile.length() == 0L) {
                renderBuiltInStickerPng(outFile, spec.emoji, spec.caption, spec.c1, spec.c2)
            }
            StickerItem(
                id = "builtin_${spec.id}",
                label = "${spec.emoji} ${spec.caption}",
                emoji = spec.emoji,
                localFilePath = outFile.absolutePath,
                mimeType = "image/png",
                width = 512,
                height = 512,
            )
        }

        return StickerPack(
            id = BUILTIN_PACK_ID,
            title = "LoChat Nhanh",
            isBuiltIn = true,
            items = items,
        )
    }

    private fun renderBuiltInStickerPng(
        outFile: File,
        emoji: String,
        caption: String,
        colorStart: Int,
        colorEnd: Int,
    ) {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                32f,
                32f,
                size - 32f,
                size - 32f,
                colorStart,
                colorEnd,
                Shader.TileMode.CLAMP,
            )
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 14f
            color = 0xFFFFFFFF.toInt()
        }
        val rect = RectF(36f, 36f, size - 36f, size - 36f)
        canvas.drawRoundRect(rect, 110f, 110f, cardPaint)
        canvas.drawRoundRect(rect, 110f, 110f, borderPaint)

        val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 204f
        }
        canvas.drawText(emoji, size / 2f, 268f, emojiPaint)

        val pillRect = RectF(48f, 338f, size - 48f, 446f)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF0FFFFFF.toInt()
        }
        canvas.drawRoundRect(pillRect, 54f, 54f, pillPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 46f
            color = colorEnd
        }
        canvas.drawText(caption, size / 2f, 408f, textPaint)

        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        bmp.recycle()
    }

    private fun decodeImageBounds(bytes: ByteArray): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }
        val w = if (opts.outWidth > 0) opts.outWidth else 512
        val h = if (opts.outHeight > 0) opts.outHeight else 512
        return w to h
    }

    private fun extensionForMime(mime: String): String = when {
        mime.equals("image/tgs", true) -> "json"
        mime.contains("webm", true) -> "webm"
        mime.contains("png", true) -> "png"
        mime.contains("gif", true) -> "gif"
        mime.contains("jpeg", true) || mime.contains("jpg", true) -> "jpg"
        else -> "webp"
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
