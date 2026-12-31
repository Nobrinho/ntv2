package com.ntv2.app.core.preferences

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.ntv2.app.core.ui.CardLoadingStyle
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "ntv2_prefs")

class UserPreferencesDataStore(
    private val context: Context
) {
    private val minDurationKey = intPreferencesKey("min_duration_minutes")
    private val activeChannelKey = longPreferencesKey("active_channel_id")
    private val showCoversKey = booleanPreferencesKey("show_covers")
    private val animationsKey = booleanPreferencesKey("animations_enabled")
    private val castPhotosKey = booleanPreferencesKey("cast_photos")
    private val trailerPreviewKey = booleanPreferencesKey("trailer_preview")
    private val nativeBlurGlowKey = booleanPreferencesKey("ambient_native_blur")
    private val cardLoadingStyleKey = stringPreferencesKey("card_loading_style")
    private val onboardingCompletedKey = booleanPreferencesKey("onboarding_completed")
    private val toursSeenKey = stringSetPreferencesKey("tours_seen")

    val minDurationMinutes: Flow<Int> = context.dataStore.data.map { prefs: Preferences ->
        prefs[minDurationKey] ?: 15
    }

    suspend fun setMinDurationMinutes(value: Int) {
        context.dataStore.edit { prefs ->
            prefs[minDurationKey] = value
        }
    }

    /** Canal atualmente exibido na biblioteca (0 = nenhum/escolher o primeiro habilitado). */
    val activeChannelId: Flow<Long> = context.dataStore.data.map { prefs: Preferences ->
        prefs[activeChannelKey] ?: 0L
    }

    suspend fun setActiveChannelId(value: Long) {
        context.dataStore.edit { prefs ->
            prefs[activeChannelKey] = value
        }
    }

    /** Exibir capas (pôsteres/thumbs) na interface. */
    val showCovers: Flow<Boolean> = context.dataStore.data.map { it[showCoversKey] ?: true }

    suspend fun setShowCovers(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[showCoversKey] = value }
    }

    /** Animações e transições da interface (ex.: intro/splash). */
    val animationsEnabled: Flow<Boolean> = context.dataStore.data.map { it[animationsKey] ?: true }

    suspend fun setAnimationsEnabled(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[animationsKey] = value }
    }

    /** Exibir fotos do elenco na tela de detalhes (senão, só os nomes). */
    val castPhotos: Flow<Boolean> = context.dataStore.data.map { it[castPhotosKey] ?: true }

    suspend fun setCastPhotos(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[castPhotosKey] = value }
    }

    /** Tocar o trailer (sem som) no fundo dos detalhes. */
    val trailerPreview: Flow<Boolean> = context.dataStore.data.map { it[trailerPreviewKey] ?: true }

    suspend fun setTrailerPreview(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[trailerPreviewKey] = value }
    }

    /**
     * Iluminação da capa no carregamento do player: true = desfoque nativo (Android 12+);
     * false = versão compatível (pôster minúsculo ampliado), que roda em qualquer aparelho.
     */
    /** Animação do card enquanto a capa carrega (nome do CardLoadingStyle). */
    val cardLoadingStyle: Flow<String> = context.dataStore.data.map {
        it[cardLoadingStyleKey] ?: CardLoadingStyle.DEFAULT.name
    }

    suspend fun setCardLoadingStyle(value: String) {
        context.dataStore.edit { prefs -> prefs[cardLoadingStyleKey] = value }
    }

    val nativeBlurGlow: Flow<Boolean> = context.dataStore.data.map { it[nativeBlurGlowKey] ?: true }

    suspend fun setNativeBlurGlow(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[nativeBlurGlowKey] = value }
    }

    /** Introdução (onboarding) já vista: só aparece na primeira abertura, antes do login. */
    val onboardingCompleted: Flow<Boolean> = context.dataStore.data.map { it[onboardingCompletedKey] ?: false }

    suspend fun setOnboardingCompleted(value: Boolean) {
        context.dataStore.edit { prefs -> prefs[onboardingCompletedKey] = value }
    }

    /** Tour e dicas já vistos neste aparelho, no formato "perfil:tour". */
    val toursSeen: Flow<Set<String>> = context.dataStore.data.map { it[toursSeenKey].orEmpty() }

    suspend fun setTourSeen(id: String) {
        context.dataStore.edit { prefs -> prefs[toursSeenKey] = prefs[toursSeenKey].orEmpty() + id }
    }

    /** Rever: o tour e as dicas do perfil voltam a aparecer. */
    suspend fun clearToursSeen(profileId: String) {
        context.dataStore.edit { prefs ->
            prefs[toursSeenKey] = prefs[toursSeenKey].orEmpty().filterNot { it.startsWith("$profileId:") }.toSet()
        }
    }
}
