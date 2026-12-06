package com.example.data.firebase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.example.data.local.CloudFileEntity
import com.example.data.local.ExamDao
import com.example.data.model.CloudFileRecord
import com.example.data.model.StorageCategory
import com.example.data.model.StorageDiagnosticReport
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageReference
import com.google.firebase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val TAG = "FirebaseStorageRepo"

class FirebaseStorageRepository(
    private val context: Context,
    private val dao: ExamDao
) {
    private fun vaultDir(category: StorageCategory): File =
        File(context.filesDir, "cloud_vault/${category.folderName}").apply { mkdirs() }

    fun configuredBucketName(): String {
        val appBucket = runCatching {
            FirebaseApp.getInstance().options.storageBucket.orEmpty()
        }.getOrDefault("")
        val normalized = appBucket.removePrefix("gs://").trim()
        if (normalized.isNotBlank()) return normalized
        return runCatching {
            Firebase.storage.reference.bucket.removePrefix("gs://").trim()
        }.getOrDefault("")
    }

    private fun configuredProjectId(): String =
        runCatching { FirebaseApp.getInstance().options.projectId.orEmpty().trim() }.getOrDefault("")

    private fun storageInstanceForBucket(bucketName: String? = null): FirebaseStorage {
        val target = bucketName?.removePrefix("gs://")?.trim().orEmpty().ifBlank { configuredBucketName() }
        return if (target.isNotBlank()) {
            FirebaseStorage.getInstance("gs://$target")
        } else {
            Firebase.storage
        }
    }

    fun buildStoragePath(
        category: StorageCategory,
        fileId: String,
        fileName: String
    ): String {
        val safeName = sanitizeFileName(fileName)
        return "vidyasagar/${category.folderName}/${fileId}_$safeName"
    }

    fun resolveLocalVaultFile(
        category: StorageCategory,
        fileId: String,
        fileName: String
    ): File = File(vaultDir(category), "${fileId}_${sanitizeFileName(fileName)}")

    fun observeCloudFiles(): Flow<List<CloudFileRecord>> =
        dao.observeCloudFiles().map { list -> list.map { it.toDomain() } }

    /**
     * Stages a picked/captured URI (PDF, Image, Camera Photo) into the permanent local vault
     * and records metadata in Room immediately so OCR processing never depends on temporary URIs
     * or fails if Firebase Storage bucket is not yet provisioned.
     */
    suspend fun stageUriToLocalVault(
        uri: Uri,
        category: StorageCategory,
        preferredName: String,
        mimeType: String
    ): Result<CloudFileRecord> = withContext(Dispatchers.IO) {
        try {
            val safeName = sanitizeFileName(preferredName)
            val id = "file_${UUID.randomUUID().toString().take(10)}"
            val localFile = resolveLocalVaultFile(category, id, safeName)

            val copiedBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                localFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(
                CloudSyncException(CloudSyncErrorType.UPLOAD_FAILED, "Upload Failed: Unable to read selected file.")
            )

            if (copiedBytes <= 0L || !localFile.exists() || localFile.length() <= 0L) {
                runCatching { localFile.delete() }
                return@withContext Result.failure(
                    CloudSyncException(CloudSyncErrorType.UPLOAD_FAILED, "Upload Failed: Selected file is empty (0 bytes).")
                )
            }

            val storagePath = buildStoragePath(category, id, safeName)
            val record = CloudFileRecord(
                id = id,
                fileName = safeName,
                category = category.folderName,
                mimeType = mimeType,
                storagePath = storagePath,
                localCachePath = localFile.absolutePath,
                downloadUrl = "",
                sizeBytes = localFile.length(),
                syncedToCloud = false,
                createdAtMillis = System.currentTimeMillis()
            )
            dao.upsertCloudFile(record.toEntity())
            Result.success(record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(classifyStorageException(e, preferredName, isUpload = true))
        }
    }

    /**
     * Uploads an already-staged local vault [CloudFileRecord] to Firebase Storage and updates
     * Room with the remote download URL and synced status.
     */
    suspend fun syncRecordToCloud(record: CloudFileRecord): Result<CloudFileRecord> = withContext(Dispatchers.IO) {
        try {
            val vaultFile = File(record.localCachePath)
            if (!vaultFile.exists() || vaultFile.length() <= 0L) {
                return@withContext Result.failure(
                    CloudSyncException(
                        CloudSyncErrorType.UPLOAD_FAILED,
                        "Upload Failed: Local file missing or empty at ${record.localCachePath}."
                    )
                )
            }
            val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
                ?: return@withContext Result.success(record)

            val storagePath = record.storagePath.ifBlank {
                buildStoragePath(StorageCategory.fromFolder(record.category), record.id, record.fileName)
            }

            val downloadUrl = uploadFileToConfiguredBucketWithFallback(
                vaultFile = vaultFile,
                storagePath = storagePath,
                mimeType = record.mimeType,
                ownerUid = currentUser.uid
            )

            val updated = record.copy(
                storagePath = storagePath,
                downloadUrl = downloadUrl,
                sizeBytes = vaultFile.length(),
                syncedToCloud = true
            )
            dao.upsertCloudFile(updated.toEntity())
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Cloud Storage upload failed; local vault cached at ${record.localCachePath}: ${e.message}", e)
            Result.failure(classifyStorageException(e, record.fileName, isUpload = true))
        }
    }

    suspend fun uploadUri(
        uri: Uri,
        category: StorageCategory,
        preferredName: String,
        mimeType: String
    ): Result<CloudFileRecord> {
        val staged = stageUriToLocalVault(uri, category, preferredName, mimeType)
            .getOrElse { return Result.failure(it) }
        return syncRecordToCloud(staged)
    }

    suspend fun uploadLocalFile(
        localFile: File,
        fileId: String = "file_${UUID.randomUUID().toString().take(10)}",
        fileName: String = localFile.name,
        category: StorageCategory,
        mimeType: String
    ): Result<CloudFileRecord> = withContext(Dispatchers.IO) {
        try {
            if (!localFile.exists() || localFile.length() <= 0L) {
                return@withContext Result.failure(
                    CloudSyncException(
                        CloudSyncErrorType.UPLOAD_FAILED,
                        "Upload Failed: Local file $fileName does not exist or is empty."
                    )
                )
            }
            val safeName = sanitizeFileName(fileName)
            val vaultFile = if (localFile.parentFile == vaultDir(category)) {
                localFile
            } else {
                resolveLocalVaultFile(category, fileId, safeName).also { dst ->
                    localFile.copyTo(dst, overwrite = true)
                }
            }

            val storagePath = buildStoragePath(category, fileId, safeName)
            val initialRecord = CloudFileRecord(
                id = fileId,
                fileName = safeName,
                category = category.folderName,
                mimeType = mimeType,
                storagePath = storagePath,
                localCachePath = vaultFile.absolutePath,
                downloadUrl = "",
                sizeBytes = vaultFile.length(),
                syncedToCloud = false,
                createdAtMillis = System.currentTimeMillis()
            )
            dao.upsertCloudFile(initialRecord.toEntity())

            val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
            if (currentUser == null) {
                return@withContext Result.success(initialRecord)
            }

            try {
                val downloadUrl = uploadFileToConfiguredBucketWithFallback(
                    vaultFile = vaultFile,
                    storagePath = storagePath,
                    mimeType = mimeType,
                    ownerUid = currentUser.uid
                )
                val syncedRecord = initialRecord.copy(downloadUrl = downloadUrl, syncedToCloud = true)
                dao.upsertCloudFile(syncedRecord.toEntity())
                Result.success(syncedRecord)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Cloud Storage upload failed; local vault cached: ${e.message}", e)
                Result.failure(classifyStorageException(e, safeName, isUpload = true))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(classifyStorageException(e, fileName, isUpload = true))
        }
    }

    /**
     * Compresses a user-selected avatar image into a square-ish <= 512px JPEG stored in
     * app-internal filesDir/avatars and uploads to Firebase Storage at
     * vidyasagar/profile_pictures/{uid}/avatar.jpg when signed in.
     * Returns Pair(localFileUri, remoteDownloadUrlOrEmpty).
     */
    suspend fun uploadProfilePicture(
        uri: Uri,
        ownerId: String
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        try {
            val safeId = sanitizeFileName(ownerId.ifBlank { "user" })
            val avatarsDir = File(context.filesDir, "avatars").apply { mkdirs() }
            val localAvatarFile = File(avatarsDir, "${safeId}_avatar.jpg")

            val sampledBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, opts)
                val maxSide = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
                var sample = 1
                while (maxSide / sample > 1024) sample *= 2
                sample
            } ?: 1

            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inSampleSize = sampledBitmap }
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return@withContext Result.failure(
                CloudSyncException(CloudSyncErrorType.UPLOAD_FAILED, "Unable to read selected profile image.")
            )

            val scale = 512f / maxOf(decoded.width, decoded.height).coerceAtLeast(1).toFloat()
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else {
                decoded
            }

            localAvatarFile.outputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
            scaled.recycle()

            val localUriString = Uri.fromFile(localAvatarFile).toString()
            val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
                ?: return@withContext Result.success(localUriString to "")

            val storagePath = "vidyasagar/profile_pictures/${currentUser.uid}/avatar.jpg"
            val remoteUrl = runCatching {
                uploadFileToConfiguredBucketWithFallback(
                    vaultFile = localAvatarFile,
                    storagePath = storagePath,
                    mimeType = "image/jpeg",
                    ownerUid = currentUser.uid
                )
            }.getOrElse { err ->
                Log.w(TAG, "Profile picture cloud upload deferred; using local avatar cache: ${err.message}")
                ""
            }
            Result.success(localUriString to remoteUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(classifyStorageException(e, "avatar.jpg", isUpload = true))
        }
    }

    private suspend fun uploadFileToConfiguredBucketWithFallback(
        vaultFile: File,
        storagePath: String,
        mimeType: String,
        ownerUid: String
    ): String {
        val primaryBucket = configuredBucketName()
        val metadata = com.google.firebase.storage.storageMetadata {
            contentType = mimeType.ifBlank { "application/octet-stream" }
            setCustomMetadata("ownerId", ownerUid)
        }
        val primaryStorage = storageInstanceForBucket(primaryBucket)
        val primaryRef = primaryStorage.reference.child(storagePath)
        return try {
            val snap = primaryRef.putFile(Uri.fromFile(vaultFile), metadata).await()
            val resolvedRef = snap.metadata?.reference ?: primaryRef
            resolvedRef.downloadUrl.await().toString()
        } catch (primaryErr: StorageException) {
            val projectId = configuredProjectId()
            val canTryLegacyBucket = primaryErr.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND &&
                primaryBucket.endsWith(".firebasestorage.app") &&
                projectId.isNotBlank()
            if (!canTryLegacyBucket) throw primaryErr

            val legacyBucket = "$projectId.appspot.com"
            Log.w(TAG, "Primary bucket '$primaryBucket' returned object-not-found; probing fallback bucket '$legacyBucket'")
            val legacyRef = storageInstanceForBucket(legacyBucket).reference.child(storagePath)
            val snap = legacyRef.putFile(Uri.fromFile(vaultFile), metadata).await()
            val resolvedRef = snap.metadata?.reference ?: legacyRef
            resolvedRef.downloadUrl.await().toString()
        }
    }

    /**
     * Runs a comprehensive Storage Diagnostic covering bucket configuration, upload path patterns
     * (PDF / Image / Camera), local FileProvider readiness, Storage Rules alignment, and a live
     * cloud probe when signed in.
     */
    suspend fun runStorageDiagnostic(testCloudUpload: Boolean = true): StorageDiagnosticReport =
        withContext(Dispatchers.IO) {
            val bucketName = configuredBucketName().ifBlank { "Not configured in google-services.json" }
            val probeId = "diag_${UUID.randomUUID().toString().take(8)}"
            val pdfPath = buildStoragePath(StorageCategory.QUESTION_PAPER_PDF, probeId, "diagnostic_paper.pdf")
            val imagePath = buildStoragePath(StorageCategory.OCR_IMAGE, probeId, "diagnostic_page.jpg")
            val cameraPath = buildStoragePath(StorageCategory.CAMERA_CAPTURE, probeId, "diagnostic_camera.jpg")
            val verifiedSummary =
                "PDF: $pdfPath\nImage: $imagePath\nCamera: $cameraPath"

            val localProbeFile = resolveLocalVaultFile(
                StorageCategory.QUESTION_PAPER_PDF,
                probeId,
                "diagnostic_paper.pdf"
            )
            var fileLocation = localProbeFile.absolutePath
            var uploadResult: String
            var downloadUrlResult: String
            var rulesStatus: String

            try {
                localProbeFile.writeBytes(
                    "%PDF-1.4\n% Vidyasagar Institute Storage Diagnostic Probe\n".toByteArray(Charsets.UTF_8)
                )
                val fileProviderOk = runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localProbeFile)
                }.isSuccess
                fileLocation = "${localProbeFile.absolutePath} (FileProvider=${if (fileProviderOk) "OK" else "Failed"})"

                val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
                if (!testCloudUpload) {
                    rulesStatus = "Local rules configured (Auth + Admin/Teacher + <=25MB); cloud probe skipped"
                    uploadResult = "Local Vault Staging OK (${localProbeFile.length()} bytes)"
                    downloadUrlResult = "Local Vault Ready (Offline Mode)"
                } else if (currentUser == null) {
                    rulesStatus = "Sign-in required for cloud Storage Rules verification (storage.rules requires request.auth != null)"
                    uploadResult = "Local Vault OK (${localProbeFile.length()} bytes); Cloud skipped (Not signed in)"
                    downloadUrlResult = "Requires Google Sign-In to generate remote download URL"
                } else {
                    try {
                        val url = uploadFileToConfiguredBucketWithFallback(
                            vaultFile = localProbeFile,
                            storagePath = pdfPath,
                            mimeType = "application/pdf",
                            ownerUid = currentUser.uid
                        )
                        // Clean up probe object in cloud after verifying download URL
                        runCatching {
                            storageInstanceForBucket(bucketName).reference.child(pdfPath).delete().await()
                        }
                        rulesStatus = "Active & Verified (Signed in as ${currentUser.email ?: currentUser.uid})"
                        uploadResult = "SUCCESS • Uploaded & verified (${localProbeFile.length()} bytes)"
                        downloadUrlResult = url
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: StorageException) {
                        when (e.errorCode) {
                            StorageException.ERROR_OBJECT_NOT_FOUND -> {
                                rulesStatus = "Bucket or storage.rules NOT provisioned in Firebase Console ($bucketName)"
                                uploadResult = "Object does not exist at location ($bucketName/$pdfPath) — OCR still works via Local Vault"
                                downloadUrlResult = "Unavailable until Storage bucket is enabled in Firebase Console"
                            }
                            StorageException.ERROR_NOT_AUTHORIZED,
                            StorageException.ERROR_NOT_AUTHENTICATED -> {
                                rulesStatus = "Denied by storage.rules (Verify user is Admin/Teacher in Firestore and rules deployed)"
                                uploadResult = "Permission Denied (${e.errorCode}): ${e.localizedMessage}"
                                downloadUrlResult = "Denied by Firebase Storage Rules"
                            }
                            else -> {
                                rulesStatus = "Storage probe error (${e.errorCode})"
                                uploadResult = "Failed (${e.errorCode}): ${e.localizedMessage}"
                                downloadUrlResult = "Unavailable (${e.localizedMessage ?: "Storage error"})"
                            }
                        }
                    } catch (e: Exception) {
                        rulesStatus = "Diagnostic probe exception"
                        uploadResult = "Failed: ${e.localizedMessage ?: "Unknown error"}"
                        downloadUrlResult = "Unavailable"
                    }
                }
            } finally {
                runCatching { localProbeFile.delete() }
            }

            StorageDiagnosticReport(
                isRunning = false,
                storageBucketName = bucketName,
                uploadPath = pdfPath,
                fileLocation = fileLocation,
                storageRulesStatus = rulesStatus,
                uploadResult = uploadResult,
                downloadUrlResult = downloadUrlResult,
                verifiedPathsSummary = verifiedSummary,
                lastTestedAtMillis = System.currentTimeMillis()
            )
        }

    private fun classifyStorageException(
        e: Exception,
        fileName: String,
        isUpload: Boolean = true
    ): CloudSyncException {
        if (e is CloudSyncException) return e
        if (e is StorageException) {
            if (e.errorCode == StorageException.ERROR_NOT_AUTHORIZED ||
                e.errorCode == StorageException.ERROR_NOT_AUTHENTICATED
            ) {
                return CloudSyncException(
                    CloudSyncErrorType.PERMISSION_DENIED,
                    "Permission Denied: Storage access rejected for $fileName (${e.localizedMessage ?: e.errorCode}).",
                    e
                )
            }
            if (e.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND) {
                val bucket = configuredBucketName().ifBlank { "default bucket" }
                return CloudSyncException(
                    CloudSyncErrorType.UPLOAD_FAILED,
                    "Upload Failed: Object does not exist at location ($bucket). Ensure Firebase Storage is enabled and storage.rules are deployed; $fileName is saved locally for OCR.",
                    e
                )
            }
        }
        return if (isUpload) {
            CloudSyncException(
                CloudSyncErrorType.UPLOAD_FAILED,
                "Upload Failed: ${e.localizedMessage ?: "Failed to upload $fileName to Cloud Storage."}",
                e
            )
        } else {
            CloudSyncException(
                CloudSyncErrorType.SYNC_FAILED,
                "Sync Failed: ${e.localizedMessage ?: "Cloud Storage sync failed for $fileName."}",
                e
            )
        }
    }

    suspend fun downloadToLocal(record: CloudFileRecord): Result<File> = withContext(Dispatchers.IO) {
        try {
            val localFile = File(record.localCachePath).takeIf { record.localCachePath.isNotBlank() }
                ?: resolveLocalVaultFile(StorageCategory.fromFolder(record.category), record.id, record.fileName)

            if (localFile.exists() && localFile.length() > 0L) {
                return@withContext Result.success(localFile)
            }
            if (record.storagePath.isBlank()) {
                return@withContext Result.failure(
                    CloudSyncException(
                        CloudSyncErrorType.SYNC_FAILED,
                        "Sync Failed: No storage path available for ${record.fileName}."
                    )
                )
            }
            localFile.parentFile?.mkdirs()
            val ref = storageInstanceForBucket().reference.child(record.storagePath)
            ref.getFile(localFile).await()
            dao.upsertCloudFile(
                record.copy(
                    localCachePath = localFile.absolutePath,
                    sizeBytes = localFile.length(),
                    syncedToCloud = true
                ).toEntity()
            )
            Result.success(localFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(classifyStorageException(e, record.fileName, isUpload = false))
        }
    }

    suspend fun getPreviewUri(record: CloudFileRecord): Result<Uri> {
        val localFile = File(record.localCachePath)
        val resolvedFile = if (localFile.exists() && localFile.length() > 0L) {
            localFile
        } else {
            downloadToLocal(record).getOrElse { err ->
                if (record.downloadUrl.isNotBlank()) {
                    return Result.success(Uri.parse(record.downloadUrl))
                }
                return Result.failure(err)
            }
        }
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", resolvedFile)
        }
    }

    suspend fun deleteFile(record: CloudFileRecord): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (record.syncedToCloud && record.storagePath.isNotBlank() &&
                runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() != null
            ) {
                try {
                    storageInstanceForBucket().reference.child(record.storagePath).delete().await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: StorageException) {
                    if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) {
                        return@withContext Result.failure(
                            classifyStorageException(e, record.fileName, isUpload = false)
                        )
                    }
                }
            }
            if (record.localCachePath.isNotBlank()) {
                runCatching { File(record.localCachePath).delete() }
            }
            dao.deleteCloudFile(record.id)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(classifyStorageException(e, record.fileName, isUpload = false))
        }
    }

    suspend fun pruneStaleTempCache(maxAgeMillis: Long = 24L * 60L * 60L * 1000L) = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - maxAgeMillis
        listOf("reports", "camera_captures", "dropped_papers").forEach { dirName ->
            val dir = File(context.cacheDir, dirName)
            if (dir.exists()) {
                dir.listFiles()?.forEach { file ->
                    if (file.lastModified() < cutoff) {
                        runCatching { file.delete() }
                    }
                }
            }
        }
    }

    private fun CloudFileRecord.toEntity() = CloudFileEntity(
        id = id,
        fileName = fileName,
        category = category,
        mimeType = mimeType,
        storagePath = storagePath,
        localCachePath = localCachePath,
        downloadUrl = downloadUrl,
        sizeBytes = sizeBytes,
        syncedToCloud = syncedToCloud,
        createdAtMillis = createdAtMillis
    )

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").ifBlank { "document.bin" }.take(80)
}
