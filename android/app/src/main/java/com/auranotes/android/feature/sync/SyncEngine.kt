package com.auranotes.android.feature.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.auranotes.android.AuraNotesApplication
import com.auranotes.android.core.data.NoteRepository
import com.auranotes.android.core.data.SettingsRepository
import com.auranotes.android.core.data.SyncWireJson
import com.auranotes.android.core.model.Note
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.net.URLEncoder

/**
 * Bidirectional sync engine implementing:
 * - Anonymous Cloud Vault Key sync (`/api/sync/vault/:key`)
 * - Signed-in Account sync (`/api/notes`, `/api/notes/:id`)
 * - Hanging-GET push watch loop (`/api/notes/watch`, `/api/sync/vault/:key/watch`)
 */
class SyncEngine(
    private val context: Context,
    private val noteRepo: NoteRepository,
    private val settingsRepo: SettingsRepository,
    private val network: AuraNetworkClient,
    private val authRepo: AuthRepository
) {
    private val syncMutex = Mutex()

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun syncVaultWithCloud(vaultKey: String): Result<SyncRunSummary> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanKey = vaultKey.trim()
                require(SyncLogic.isValidVaultKey(cleanKey)) {
                    "Sync Vault Key must be 8–128 characters using letters, numbers, dashes, or underscores."
                }
                check(isOnline()) { "You are offline. Notes stay saved on this device until you reconnect." }

                val localNotes = noteRepo.getAllNotesOnce()
                val localSettings = settingsRepo.getAppSettingsOnce()
                val deviceId = settingsRepo.getOrCreateDeviceId()
                val tombstones = settingsRepo.getDeletedTombstones()

                val payload = SyncVaultPayload(
                    vaultKey = cleanKey,
                    notes = localNotes,
                    settings = SyncLogic.toWireSettings(localSettings),
                    deletedNoteIds = tombstones.keys.toList(),
                    updatedAt = System.currentTimeMillis(),
                    clientDeviceId = deviceId
                )
                val serialized = SyncWireJson.encodeToString(payload)
                require(serialized.toByteArray(Charsets.UTF_8).size <= SyncLogic.MAX_SYNC_PAYLOAD_BYTES) {
                    "This vault exceeds the 20 MB sync limit. Export a backup or remove large drawings."
                }

                val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
                val req = network.buildRequest("/api/sync/vault/$encodedKey")
                    .post(serialized.toRequestBody(AuraNetworkClient.JSON_MEDIA))
                    .build()

                val responseObj: SyncVaultResponse = network.httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("Vault sync failed (${resp.code}): ${raw.take(200)}")
                    }
                    SyncWireJson.decodeFromString<SyncVaultResponse>(raw)
                }

                val now = System.currentTimeMillis()
                val combinedTombstones = tombstones.toMutableMap()
                for (id in responseObj.deletedNoteIds) {
                    if (!combinedTombstones.containsKey(id)) combinedTombstones[id] = now
                }
                if (responseObj.deletedNoteIds.isNotEmpty()) {
                    settingsRepo.mergeDeletedTombstones(combinedTombstones)
                }

                val mergedNotes = SyncLogic.mergeNotes(localNotes, responseObj.notes, combinedTombstones)
                val localById = localNotes.associateBy { it.id }
                val mergedById = mergedNotes.associateBy { it.id }

                // Apply remote deletions locally
                var deletedCount = 0
                for (id in localById.keys) {
                    if (!mergedById.containsKey(id)) {
                        noteRepo.deleteLocalOnly(id)
                        deletedCount++
                    }
                }
                // Upsert newly pulled or updated remote notes
                var pulledCount = 0
                val toUpsert = mutableListOf<Note>()
                for (note in mergedNotes) {
                    val existing = localById[note.id]
                    if (existing == null || note.updatedAt > existing.updatedAt) {
                        toUpsert.add(note)
                        pulledCount++
                    }
                }
                if (toUpsert.isNotEmpty()) noteRepo.upsertAll(toUpsert)

                val mergedSettings = SyncLogic.mergeSettings(localSettings, responseObj.settings)
                settingsRepo.updateAppSettings {
                    mergedSettings.copy(
                        syncVaultKey = cleanKey,
                        lastSyncedAt = now
                    )
                }

                SyncRunSummary(
                    mode = "Vault",
                    pushed = localNotes.size,
                    pulled = pulledCount,
                    deleted = deletedCount,
                    syncedAt = now
                )
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    suspend fun syncAccountNotes(userId: String): Result<SyncRunSummary> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                check(isOnline()) { "You are offline. Notes stay saved on this device until you reconnect." }

                val remoteMeta = listAccountNotes(userId).associateBy { it.id }.toMutableMap()
                val tombstones = settingsRepo.getDeletedTombstones()
                // Only load id -> updatedAt metadata from Room (0 bytes of note payloads in RAM)
                val localUpdatedAt = noteRepo.getAllUpdatedAtMap().toMutableMap()

                var pushed = 0
                var pulled = 0
                var deleted = 0

                // 1. Push local deletions that the server still has as live notes
                for ((id, deletedAt) in tombstones) {
                    val remote = remoteMeta[id] ?: continue
                    if (remote.deleted) continue
                    val localTs = localUpdatedAt[id]
                    if (localTs != null && localTs > deletedAt) continue
                    deleteAccountNote(userId, id)
                    remoteMeta[id] = remote.copy(deleted = true, updatedAt = maxOf(remote.updatedAt, deletedAt))
                    deleted++
                }

                // 2. Apply remote deletions locally unless local copy is newer
                for (meta in remoteMeta.values.toList()) {
                    if (!meta.deleted) continue
                    val localTs = localUpdatedAt[meta.id] ?: continue
                    if (localTs > meta.updatedAt) {
                        val fullLocal = noteRepo.getNote(meta.id)
                        if (fullLocal != null && pushAccountNote(userId, fullLocal)) {
                            pushed++
                            remoteMeta[meta.id] = meta.copy(deleted = false, updatedAt = fullLocal.updatedAt)
                        }
                    } else {
                        noteRepo.deleteLocalOnly(meta.id)
                        localUpdatedAt.remove(meta.id)
                        deleted++
                    }
                }

                // 3. Push notes new or newer locally (one note at a time, streaming JSON)
                for ((noteId, localTs) in localUpdatedAt.entries.toList()) {
                    val meta = remoteMeta[noteId]
                    if (meta != null && !meta.deleted && meta.updatedAt >= localTs) continue
                    val fullLocal = noteRepo.getNote(noteId) ?: continue
                    if (pushAccountNote(userId, fullLocal)) {
                        pushed++
                        remoteMeta[fullLocal.id] = AccountNoteMeta(
                            id = fullLocal.id,
                            title = fullLocal.title,
                            tags = fullLocal.tags,
                            color = fullLocal.color,
                            pinned = fullLocal.isPinned,
                            createdAt = fullLocal.createdAt,
                            updatedAt = fullLocal.updatedAt,
                            deleted = false
                        )
                    }
                }

                // 4. Pull notes new or newer on the server (streamed directly to disk, one at a time)
                for (meta in remoteMeta.values.toList()) {
                    if (meta.deleted) continue
                    val localTs = localUpdatedAt[meta.id]
                    if (localTs != null && localTs >= meta.updatedAt) continue
                    val saved = fetchAndSaveAccountNote(userId, meta.id, localTs) ?: continue
                    localUpdatedAt[saved.id] = saved.updatedAt
                    pulled++
                }

                val now = System.currentTimeMillis()
                settingsRepo.updateAppSettings { it.copy(lastSyncedAt = now) }

                SyncRunSummary(
                    mode = "Account",
                    pushed = pushed,
                    pulled = pulled,
                    deleted = deleted,
                    syncedAt = now
                )
            }
        }
    }

    private suspend fun listAccountNotes(userId: String): List<AccountNoteMeta> {
        val req = network.buildRequest("/api/notes", accountHeader = userId).get().build()
        return network.httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 401) error("Sign in required to sync account notes.")
            if (resp.code == 503) error("Account storage is not configured on the server.")
            if (!resp.isSuccessful) error("Failed to list account notes (${resp.code})")
            val raw = resp.body?.string().orEmpty()
            SyncWireJson.decodeFromString<AccountNotesListResponse>(raw).notes
        }
    }

    /**
     * Streams a single remote note straight to a temporary file on disk using a small
     * buffer (never buffering the whole JSON response in a giant JVM String), decodes
     * it via `decodeFromStream`, and atomically commits the file into [NotePayloadStore].
     */
    private suspend fun fetchAndSaveAccountNote(
        userId: String,
        id: String,
        localUpdatedAt: Long?
    ): Note? {
        val encoded = URLEncoder.encode(id, "UTF-8")
        val req = network.buildRequest("/api/notes/$encoded", accountHeader = userId).get().build()
        val tempFile = noteRepo.createTempDownloadFile("sync_dl")
        try {
            val downloaded = network.httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@use false
                if (!resp.isSuccessful) error("Failed to fetch note $id (${resp.code})")
                val stream = resp.body?.byteStream() ?: return@use false
                BufferedOutputStream(FileOutputStream(tempFile), 32 * 1024).use { out ->
                    stream.copyTo(out, 32 * 1024)
                }
                true
            }
            if (!downloaded) return null
            return noteRepo.saveDownloadedNoteFile(tempFile, id, localUpdatedAt)
        } finally {
            if (tempFile.exists()) {
                runCatching { tempFile.delete() }
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun pushAccountNote(userId: String, note: Note): Boolean {
        val encoded = URLEncoder.encode(note.id, "UTF-8")
        val streamingBody = object : RequestBody() {
            override fun contentType(): MediaType = AuraNetworkClient.JSON_MEDIA
            override fun writeTo(sink: BufferedSink) {
                SyncWireJson.encodeToStream(note, sink.outputStream())
            }
        }
        val req = network.buildRequest("/api/notes/$encoded", accountHeader = userId).put(streamingBody).build()
        return network.httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 409) return@use false
            if (resp.code == 401) error("Sign in required to upload notes.")
            if (!resp.isSuccessful) {
                val err = resp.body?.string().orEmpty().take(180)
                error("Upload failed (${resp.code}): $err")
            }
            true
        }
    }

    private suspend fun deleteAccountNote(userId: String, id: String) {
        val encoded = URLEncoder.encode(id, "UTF-8")
        val req = network.buildRequest("/api/notes/$encoded", accountHeader = userId).delete().build()
        network.httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@use
            if (!resp.isSuccessful) error("Delete note failed (${resp.code})")
        }
    }

    /**
     * Hanging-GET push channel mirroring `src/services/liveSyncService.ts`.
     * Runs until coroutine cancellation and invokes [onRemoteChanged] within ~1s of edits on another device.
     */
    suspend fun runWatchLoop(
        signedInUserId: String?,
        vaultKey: String,
        onRemoteChanged: suspend () -> Unit
    ) = withContext(Dispatchers.IO) {
        val isAccount = !signedInUserId.isNullOrBlank()
        val cleanKey = vaultKey.trim()
        if (!isAccount && !SyncLogic.isValidVaultKey(cleanKey)) return@withContext

        val deviceId = settingsRepo.getOrCreateDeviceId()
        var version: String? = null
        var backoffMs = 1000L

        while (currentCoroutineContext().isActive) {
            if (!isOnline()) {
                delay(3000L)
                continue
            }
            try {
                val path = if (isAccount) {
                    if (version == null) "/api/notes/watch"
                    else "/api/notes/watch?v=${URLEncoder.encode(version, "UTF-8")}"
                } else {
                    val encKey = URLEncoder.encode(cleanKey, "UTF-8")
                    val encDev = URLEncoder.encode(deviceId, "UTF-8")
                    if (version == null) "/api/sync/vault/$encKey/watch?device=$encDev"
                    else "/api/sync/vault/$encKey/watch?v=${URLEncoder.encode(version, "UTF-8")}&device=$encDev"
                }

                val req = network.buildRequest(path, accountHeader = signedInUserId).get().build()
                val reply: WatchReply? = network.watchClient.newCall(req).execute().use { resp ->
                    if (resp.code in listOf(401, 404, 405, 501)) return@withContext
                    if (!resp.isSuccessful) error("Watch HTTP ${resp.code}")
                    val raw = resp.body?.string().orEmpty()
                    val obj: JsonObject = SyncWireJson.parseToJsonElement(raw).jsonObject
                    val changed = obj["changed"]?.jsonPrimitive?.booleanOrNull == true
                    val ver = obj["version"]?.jsonPrimitive?.contentOrNull
                    WatchReply(changed = changed, version = ver)
                }

                backoffMs = 1000L
                if (reply != null) {
                    val nextVer = reply.version ?: version
                    if (version == null) {
                        version = nextVer ?: "0"
                    } else {
                        version = nextVer ?: version
                        if (reply.changed) onRemoteChanged()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(15_000L)
            }
        }
    }

    fun enqueueBackgroundSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<AuraSyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "aura_notes_sync",
            ExistingWorkPolicy.REPLACE,
            req
        )
    }
}

class AuraSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? AuraNotesApplication ?: return Result.success()
        val settings = app.settingsRepository.getAppSettingsOnce()
        if (!settings.autoSyncEnabled) return Result.success()

        val session = app.authRepository.fetchSession()
        val res = when {
            session is AuthSession.SignedIn -> app.syncEngine.syncAccountNotes(session.user.id)
            SyncLogic.isValidVaultKey(settings.syncVaultKey) -> app.syncEngine.syncVaultWithCloud(settings.syncVaultKey)
            else -> return Result.success()
        }
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}
