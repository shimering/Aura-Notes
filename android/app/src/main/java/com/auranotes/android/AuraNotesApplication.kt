package com.auranotes.android

import android.app.Application
import com.auranotes.android.core.data.NotePayloadStore
import com.auranotes.android.core.data.NoteRepository
import com.auranotes.android.core.data.SettingsRepository
import com.auranotes.android.core.data.db.AuraDatabase
import com.auranotes.android.feature.richtext.AuraImageStore
import com.auranotes.android.feature.sync.AuraNetworkClient
import com.auranotes.android.feature.sync.AuthRepository
import com.auranotes.android.feature.sync.SyncEngine

class AuraNotesApplication : Application() {
    val database: AuraDatabase by lazy { AuraDatabase.getInstance(this) }
    val payloadStore: NotePayloadStore by lazy { NotePayloadStore(filesDir) }
    val noteRepository: NoteRepository by lazy { NoteRepository(database.noteDao(), payloadStore) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val networkClient: AuraNetworkClient by lazy { AuraNetworkClient(settingsRepository) }
    val imageStore: AuraImageStore by lazy { AuraImageStore(networkClient) }
    val authRepository: AuthRepository by lazy { AuthRepository(networkClient, settingsRepository) }
    val syncEngine: SyncEngine by lazy {
        SyncEngine(this, noteRepository, settingsRepository, networkClient, authRepository)
    }
}
