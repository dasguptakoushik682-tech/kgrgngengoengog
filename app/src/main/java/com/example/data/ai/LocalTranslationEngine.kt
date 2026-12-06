package com.example.data.ai

import android.util.Log
import com.example.data.firebase.FirestoreSyncRepository
import com.example.data.local.ExamDao
import com.example.data.local.TranslationCacheEntity
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

private const val LOCAL_TRANS_TAG = "LocalTranslationEngine"

/**
 * On-device / local text translator contract supporting English <-> Bengali.
 */
interface LocalTextTranslator {
    suspend fun translateText(
        text: String,
        sourceLangCode: String,
        targetLangCode: String
    ): Result<String>

    fun close() {}
}

/**
 * Local persistent/in-memory cache contract so identical questions/options/titles
 * reuse existing translations without invoking Gemini again.
 */
interface TranslationCacheStore {
    suspend fun get(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String
    ): String?

    suspend fun put(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String,
        translatedText: String,
        engineUsed: String
    )

    suspend fun count(): Int = 0
}

object TranslationCacheKeyHelper {
    fun normalizeSource(text: String): String =
        text.trim().replace(Regex("\\s+"), " ")

    fun buildKey(sourceLangCode: String, targetLangCode: String, sourceText: String): String {
        val norm = normalizeSource(sourceText)
        val raw = "${sourceLangCode.lowercase()}|${targetLangCode.lowercase()}|$norm"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

class InMemoryTranslationCacheStore : TranslationCacheStore {
    private val map = ConcurrentHashMap<String, String>()

    override suspend fun get(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String
    ): String? {
        if (sourceText.isBlank()) return null
        val key = TranslationCacheKeyHelper.buildKey(sourceLangCode, targetLangCode, sourceText)
        return map[key]
    }

    override suspend fun put(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String,
        translatedText: String,
        engineUsed: String
    ) {
        if (sourceText.isBlank() || translatedText.isBlank()) return
        val key = TranslationCacheKeyHelper.buildKey(sourceLangCode, targetLangCode, sourceText)
        map[key] = translatedText.trim()
    }

    override suspend fun count(): Int = map.size
}

class RoomTranslationCacheStore(
    private val dao: ExamDao
) : TranslationCacheStore {
    private val memoryL1 = ConcurrentHashMap<String, String>()

    override suspend fun get(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String
    ): String? {
        if (sourceText.isBlank()) return null
        val key = TranslationCacheKeyHelper.buildKey(sourceLangCode, targetLangCode, sourceText)
        memoryL1[key]?.let { return it }
        val dbHit = runCatching { dao.getCachedTranslation(key)?.translatedText }.getOrNull()
        if (!dbHit.isNullOrBlank()) {
            memoryL1[key] = dbHit
            return dbHit
        }
        return null
    }

    override suspend fun put(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String,
        translatedText: String,
        engineUsed: String
    ) {
        val cleanTarget = translatedText.trim()
        val normSource = TranslationCacheKeyHelper.normalizeSource(sourceText)
        if (normSource.isBlank() || cleanTarget.isBlank()) return
        val key = TranslationCacheKeyHelper.buildKey(sourceLangCode, targetLangCode, normSource)
        memoryL1[key] = cleanTarget
        val now = System.currentTimeMillis()
        runCatching {
            dao.upsertTranslationCache(
                listOf(
                    TranslationCacheEntity(
                        cacheKey = key,
                        sourceLang = sourceLangCode.lowercase(),
                        targetLang = targetLangCode.lowercase(),
                        sourceText = normSource.take(2000),
                        translatedText = cleanTarget.take(3000),
                        engineUsed = engineUsed.take(80),
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
            )
        }.onFailure { err ->
            Log.w(LOCAL_TRANS_TAG, "Failed to persist translation cache entry", err)
        }
    }

    override suspend fun count(): Int =
        runCatching { dao.countCachedTranslations() }.getOrDefault(memoryL1.size)
}

/**
 * Dual-tier persistent translation cache backed by BOTH Local Room Database and Cloud Firestore:
 * - Reads Memory L1 -> Room DB -> Firestore (`translation_cache/{cacheKey}`), backfilling Room on cloud hits.
 * - Writes immediately to Room DB and best-effort to Firestore so repeated questions across any device
 *   reuse cached translations without invoking Gemini again.
 */
class DualTranslationCacheStore(
    private val roomStore: RoomTranslationCacheStore,
    private val cloudSync: FirestoreSyncRepository?
) : TranslationCacheStore {

    override suspend fun get(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String
    ): String? {
        roomStore.get(sourceLangCode, targetLangCode, sourceText)?.let { return it }
        if (sourceText.isBlank() || cloudSync == null || !cloudSync.isCloudConnected.value) {
            return null
        }
        val key = TranslationCacheKeyHelper.buildKey(sourceLangCode, targetLangCode, sourceText)
        val cloudHit = cloudSync.getTranslationCacheEntry(key)
        if (!cloudHit.isNullOrBlank()) {
            roomStore.put(sourceLangCode, targetLangCode, sourceText, cloudHit, "Firestore Cache")
            return cloudHit
        }
        return null
    }

    override suspend fun put(
        sourceLangCode: String,
        targetLangCode: String,
        sourceText: String,
        translatedText: String,
        engineUsed: String
    ) {
        roomStore.put(sourceLangCode, targetLangCode, sourceText, translatedText, engineUsed)
        val normSource = TranslationCacheKeyHelper.normalizeSource(sourceText)
        val cleanTarget = translatedText.trim()
        if (normSource.isBlank() || cleanTarget.isBlank()) return
        if (cloudSync != null && cloudSync.isCloudConnected.value) {
            val key = TranslationCacheKeyHelper.buildKey(sourceLangCode, targetLangCode, normSource)
            cloudSync.pushTranslationCacheEntry(
                cacheKey = key,
                sourceLang = sourceLangCode.lowercase(),
                targetLang = targetLangCode.lowercase(),
                sourceText = normSource,
                translatedText = cleanTarget,
                engineUsed = engineUsed
            )
        }
    }

    override suspend fun count(): Int = roomStore.count()
}

/**
 * Primary offline/local English <-> Bengali translator backed by ML Kit On-Device Translation.
 * - Zero API quota limits (supports unlimited exam papers and unlimited questions).
 * - Downloads the ~30MB on-device EN/BN translation pack once if needed, then executes offline.
 * - Wraps native/Play Services calls defensively so missing model or offline JVM tests degrade cleanly.
 */
class MlKitOnDeviceTranslator(
    private val allowCellularModelDownload: Boolean = true,
    private val modelTimeoutMs: Long = 25_000L
) : LocalTextTranslator {

    private val enToBnMutex = Mutex()
    private val bnToEnMutex = Mutex()

    @Volatile
    private var enToBnClient: Translator? = null

    @Volatile
    private var bnToEnClient: Translator? = null

    @Volatile
    private var enToBnModelReady: Boolean = false

    @Volatile
    private var bnToEnModelReady: Boolean = false

    private fun getOrCreateClient(enToBn: Boolean): Translator {
        return if (enToBn) {
            enToBnClient ?: synchronized(this) {
                enToBnClient ?: Translation.getClient(
                    TranslatorOptions.Builder()
                        .setSourceLanguage(TranslateLanguage.ENGLISH)
                        .setTargetLanguage(TranslateLanguage.BENGALI)
                        .build()
                ).also { enToBnClient = it }
            }
        } else {
            bnToEnClient ?: synchronized(this) {
                bnToEnClient ?: Translation.getClient(
                    TranslatorOptions.Builder()
                        .setSourceLanguage(TranslateLanguage.BENGALI)
                        .setTargetLanguage(TranslateLanguage.ENGLISH)
                        .build()
                ).also { bnToEnClient = it }
            }
        }
    }

    override suspend fun translateText(
        text: String,
        sourceLangCode: String,
        targetLangCode: String
    ): Result<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success("")
        if (!trimmed.any { it.isLetter() }) return Result.success(trimmed)

        val isEnToBn = sourceLangCode.equals("en", ignoreCase = true) &&
            targetLangCode.equals("bn", ignoreCase = true)
        val isBnToEn = sourceLangCode.equals("bn", ignoreCase = true) &&
            targetLangCode.equals("en", ignoreCase = true)
        if (!isEnToBn && !isBnToEn) {
            return Result.failure(
                IllegalArgumentException("Unsupported local translation pair: $sourceLangCode -> $targetLangCode")
            )
        }

        return try {
            val client = getOrCreateClient(enToBn = isEnToBn)
            val mutex = if (isEnToBn) enToBnMutex else bnToEnMutex
            val alreadyReady = if (isEnToBn) enToBnModelReady else bnToEnModelReady
            if (!alreadyReady) {
                mutex.withLock {
                    val stillNotReady = if (isEnToBn) !enToBnModelReady else !bnToEnModelReady
                    if (stillNotReady) {
                        val conditions = DownloadConditions.Builder().apply {
                            if (!allowCellularModelDownload) requireWifi()
                        }.build()
                        withTimeout(modelTimeoutMs) {
                            client.downloadModelIfNeeded(conditions).await()
                        }
                        if (isEnToBn) enToBnModelReady = true else bnToEnModelReady = true
                    }
                }
            }
            val translated = withTimeout(15_000L) {
                client.translate(trimmed).await()
            }.trim()
            if (translated.isBlank()) {
                Result.failure(IllegalStateException("On-device translator returned empty output."))
            } else {
                Result.success(translated)
            }
        } catch (e: TimeoutCancellationException) {
            Result.failure(Exception("On-device translation model timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(LOCAL_TRANS_TAG, "On-device ML Kit translation failed ($sourceLangCode -> $targetLangCode)", t)
            Result.failure(Exception(t.localizedMessage ?: "On-device translation unavailable.", t))
        }
    }

    /**
     * Checks whether both English and Bengali ML Kit offline translation packs are downloaded
     * locally and downloads any missing pack so unlimited offline translation works immediately.
     */
    suspend fun ensureOfflineModelsReady(requireWifi: Boolean = false): Result<String> {
        return try {
            val enModel = TranslateRemoteModel.Builder(TranslateLanguage.ENGLISH).build()
            val bnModel = TranslateRemoteModel.Builder(TranslateLanguage.BENGALI).build()
            val modelManager = RemoteModelManager.getInstance()
            val enDownloaded = runCatching { modelManager.isModelDownloaded(enModel).await() }.getOrDefault(false)
            val bnDownloaded = runCatching { modelManager.isModelDownloaded(bnModel).await() }.getOrDefault(false)
            if (enDownloaded && bnDownloaded) {
                enToBnModelReady = true
                bnToEnModelReady = true
                return Result.success("Offline Models Ready (EN ↔ বাংলা)")
            }
            val conditions = DownloadConditions.Builder().apply {
                if (requireWifi) requireWifi()
            }.build()
            withTimeout(modelTimeoutMs) {
                if (!enDownloaded) {
                    modelManager.download(enModel, conditions).await()
                }
                if (!bnDownloaded) {
                    modelManager.download(bnModel, conditions).await()
                }
            }
            enToBnModelReady = true
            bnToEnModelReady = true
            Result.success("Offline Models Ready (EN ↔ বাংলা)")
        } catch (e: TimeoutCancellationException) {
            Result.failure(Exception("Offline model download timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(LOCAL_TRANS_TAG, "Offline translation model check/download failed", t)
            Result.failure(Exception(t.localizedMessage ?: "Offline model download unavailable.", t))
        }
    }

    override fun close() {
        runCatching { enToBnClient?.close() }
        runCatching { bnToEnClient?.close() }
        enToBnClient = null
        bnToEnClient = null
        enToBnModelReady = false
        bnToEnModelReady = false
    }
}
