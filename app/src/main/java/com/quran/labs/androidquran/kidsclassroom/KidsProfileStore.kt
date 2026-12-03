package com.quran.labs.androidquran.kidsclassroom

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.UUID

/**
 * Represents a single child learner profile on a shared family device.
 * Each profile owns its own isolated stars, Surah medallions, streak, revision history,
 * and Kids Classroom settings (last Surah/Ayah, Qari, difficulty, repeat targets).
 */
data class KidsProfile(
  val id: String,
  val name: String,
  val avatarEmoji: String = KidsProfileStore.DEFAULT_AVATAR,
  val accentColorHex: Long = KidsProfileStore.DEFAULT_ACCENT_HEX,
  val createdAtMillis: Long = 0L
)

data class KidsProfilesState(
  val profiles: List<KidsProfile> = emptyList(),
  val activeProfileId: String = KidsProfileStore.DEFAULT_PROFILE_ID
) {
  val activeProfile: KidsProfile
    get() = profiles.firstOrNull { it.id == activeProfileId }
      ?: profiles.firstOrNull()
      ?: KidsProfile(
        id = KidsProfileStore.DEFAULT_PROFILE_ID,
        name = "",
        avatarEmoji = KidsProfileStore.DEFAULT_AVATAR,
        accentColorHex = KidsProfileStore.DEFAULT_ACCENT_HEX
      )
}

/**
 * Persistent local multi-kid profile manager for families sharing a single Android phone or tablet.
 *
 * The first profile uses [DEFAULT_PROFILE_ID] (`"default"`) so existing single-child installs
 * automatically keep 100% of their legacy SharedPreferences (stars, badges, tricky words, settings)
 * with zero migration data loss. Additional profiles receive isolated SharedPreferences files
 * keyed by `"${baseName}_$profileId"`.
 */
object KidsProfileStore {

  const val DEFAULT_PROFILE_ID = "default"
  const val DEFAULT_AVATAR = "🌟"
  const val DEFAULT_ACCENT_HEX = 0xFF0F766EL

  private const val PREFS_NAME = "tilawi_kids_profiles_prefs"
  private const val KEY_PROFILES_JSON = "profiles_v1_json"
  private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
  private const val LEGACY_REWARDS_PREFS = "tilawi_kids_rewards_prefs"
  private const val LEGACY_LEARNER_NAME_KEY = "learner_profile_name"

  val AVATAR_CHOICES: List<String> = listOf(
    "🌟", "🦁", "🦋", "🚀", "🌙", "🐳",
    "🦊", "🌸", "🦉", "🐼", "🐝", "⛵"
  )

  val ACCENT_COLOR_CHOICES: List<Long> = listOf(
    0xFF0F766EL, // Emerald Teal
    0xFF0284C7L, // Ocean Sky
    0xFFD97706L, // Warm Amber
    0xFF7C3AEDL, // Royal Violet
    0xFFE11D48L, // Berry Rose
    0xFF059669L  // Forest Green
  )

  private val lock = Any()

  @Volatile
  private var initialized = false

  private val _state = MutableStateFlow(KidsProfilesState())
  val state: StateFlow<KidsProfilesState> = _state.asStateFlow()

  fun activeProfileId(): String = _state.value.activeProfileId.ifBlank { DEFAULT_PROFILE_ID }

  fun prefsNameForProfile(baseName: String, profileId: String = activeProfileId()): String {
    val cleanId = profileId.trim()
    return if (cleanId.isBlank() || cleanId == DEFAULT_PROFILE_ID) {
      baseName
    } else {
      "${baseName}_$cleanId"
    }
  }

  fun initialize(context: Context) {
    if (initialized) return
    val appCtx = context.applicationContext
    synchronized(lock) {
      if (initialized) return
      loadOrSeedLocked(appCtx)
      initialized = true
    }
    val activeId = _state.value.activeProfileId
    RewardsDataStore.switchProfile(appCtx, activeId)
    KidsSurahAnalysisStore.switchProfile(appCtx, activeId)
  }

  /**
   * Creates a new child profile on this device and optionally activates it immediately.
   */
  fun createProfile(
    context: Context,
    name: String,
    avatarEmoji: String = DEFAULT_AVATAR,
    accentColorHex: Long = DEFAULT_ACCENT_HEX,
    switchImmediately: Boolean = true
  ): KidsProfile {
    val appCtx = context.applicationContext
    initialize(appCtx)
    val sanitizedName = name.trim().take(28)
    val safeAvatar = avatarEmoji.takeIf { it.isNotBlank() } ?: DEFAULT_AVATAR
    val profile = KidsProfile(
      id = "kid_${UUID.randomUUID().toString().replace("-", "").take(12)}",
      name = sanitizedName,
      avatarEmoji = safeAvatar,
      accentColorHex = accentColorHex,
      createdAtMillis = System.currentTimeMillis()
    )

    synchronized(lock) {
      val updatedList = _state.value.profiles + profile
      val nextActiveId = if (switchImmediately) profile.id else _state.value.activeProfileId
      _state.value = KidsProfilesState(profiles = updatedList, activeProfileId = nextActiveId)
      persistLocked(appCtx)
    }

    // Seed the new profile's rewards learner name immediately
    RewardsDataStore.setLearnerNameForProfile(appCtx, profile.id, sanitizedName)

    if (switchImmediately) {
      activateProfileStores(appCtx, profile.id)
    }
    return profile
  }

  /**
   * Switches the active child profile, reloading isolated Rewards, Surah Analysis, and
   * Kids Classroom settings for that child.
   */
  fun switchActiveProfile(context: Context, profileId: String): Boolean {
    val appCtx = context.applicationContext
    initialize(appCtx)
    val exists: Boolean
    synchronized(lock) {
      exists = _state.value.profiles.any { it.id == profileId }
      if (!exists) return false
      if (_state.value.activeProfileId != profileId) {
        _state.value = _state.value.copy(activeProfileId = profileId)
        persistLocked(appCtx)
      }
    }
    activateProfileStores(appCtx, profileId)
    return true
  }

  /**
   * Updates an existing child profile's name, avatar emoji, and accent color.
   */
  fun updateProfile(
    context: Context,
    profileId: String,
    name: String,
    avatarEmoji: String,
    accentColorHex: Long
  ): Boolean {
    val appCtx = context.applicationContext
    initialize(appCtx)
    val sanitizedName = name.trim().take(28)
    val safeAvatar = avatarEmoji.takeIf { it.isNotBlank() } ?: DEFAULT_AVATAR
    var isActive = false
    synchronized(lock) {
      val cur = _state.value
      if (cur.profiles.none { it.id == profileId }) return false
      val updated = cur.profiles.map { p ->
        if (p.id == profileId) {
          p.copy(
            name = sanitizedName,
            avatarEmoji = safeAvatar,
            accentColorHex = accentColorHex
          )
        } else {
          p
        }
      }
      isActive = cur.activeProfileId == profileId
      _state.value = cur.copy(profiles = updated)
      persistLocked(appCtx)
    }
    RewardsDataStore.setLearnerNameForProfile(appCtx, profileId, sanitizedName)
    if (isActive) {
      RewardsDataStore.switchProfile(appCtx, profileId)
    }
    return true
  }

  /**
   * Convenience sync called whenever legacy `EditLearnerNameDialog` updates the active learner name.
   */
  fun syncActiveProfileName(context: Context, name: String) {
    val appCtx = context.applicationContext
    initialize(appCtx)
    val active = _state.value.activeProfile
    updateProfile(
      context = appCtx,
      profileId = active.id,
      name = name,
      avatarEmoji = active.avatarEmoji,
      accentColorHex = active.accentColorHex
    )
  }

  /**
   * Deletes a child profile and wipes its isolated progress stores.
   * Refuses to delete the final remaining profile on the device.
   */
  fun deleteProfile(context: Context, profileId: String): Boolean {
    val appCtx = context.applicationContext
    initialize(appCtx)
    val nextActiveToLoad: String?
    synchronized(lock) {
      val cur = _state.value
      if (cur.profiles.size <= 1) return false
      if (cur.profiles.none { it.id == profileId }) return false
      val remaining = cur.profiles.filterNot { it.id == profileId }
      val nextActive = if (cur.activeProfileId == profileId) remaining.first().id else cur.activeProfileId
      nextActiveToLoad = if (cur.activeProfileId == profileId) nextActive else null
      _state.value = KidsProfilesState(profiles = remaining, activeProfileId = nextActive)
      persistLocked(appCtx)
    }

    RewardsDataStore.clearProfileData(appCtx, profileId)
    KidsSurahAnalysisStore.clearProfileData(appCtx, profileId)
    KidsClassroomManager.clearProfileData(appCtx, profileId)

    if (nextActiveToLoad != null) {
      activateProfileStores(appCtx, nextActiveToLoad)
    }
    return true
  }

  /**
   * Reads `(totalStars, earnedSurahBadgesCount)` for any profile without mutating active state.
   */
  fun readProfileStats(context: Context, profileId: String): Pair<Int, Int> {
    return RewardsDataStore.readStatsForProfile(context.applicationContext, profileId)
  }

  internal fun clearForTests(context: Context) {
    val appCtx = context.applicationContext
    synchronized(lock) {
      val existingProfiles = _state.value.profiles
      for (p in existingProfiles) {
        if (p.id != DEFAULT_PROFILE_ID) {
          RewardsDataStore.clearProfileData(appCtx, p.id)
          KidsSurahAnalysisStore.clearProfileData(appCtx, p.id)
          KidsClassroomManager.clearProfileData(appCtx, p.id)
        }
      }
      prefs(appCtx).edit().clear().commit()
      initialized = false
      _state.value = KidsProfilesState()
    }
    RewardsDataStore.switchProfile(appCtx, DEFAULT_PROFILE_ID)
    KidsSurahAnalysisStore.switchProfile(appCtx, DEFAULT_PROFILE_ID)
  }

  private fun activateProfileStores(appCtx: Context, profileId: String) {
    RewardsDataStore.switchProfile(appCtx, profileId)
    KidsSurahAnalysisStore.switchProfile(appCtx, profileId)
    KidsClassroomManager.onActiveProfileSwitched(appCtx)
  }

  private fun prefs(appCtx: Context): SharedPreferences =
    appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private fun loadOrSeedLocked(appCtx: Context) {
    val sp = prefs(appCtx)
    val rawJson = sp.getString(KEY_PROFILES_JSON, null)
    val parsed = mutableListOf<KidsProfile>()
    if (!rawJson.isNullOrBlank()) {
      try {
        val arr = JSONArray(rawJson)
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val id = obj.optString("id", "").trim()
          if (id.isBlank()) continue
          parsed.add(
            KidsProfile(
              id = id,
              name = obj.optString("name", "").trim().take(28),
              avatarEmoji = obj.optString("avatar", DEFAULT_AVATAR).ifBlank { DEFAULT_AVATAR },
              accentColorHex = obj.optLong("color", DEFAULT_ACCENT_HEX),
              createdAtMillis = obj.optLong("createdAt", 0L)
            )
          )
        }
      } catch (t: Throwable) {
        Timber.e(t, "Failed to parse KidsProfileStore JSON")
      }
    }

    if (parsed.isEmpty()) {
      val legacyName = appCtx.getSharedPreferences(LEGACY_REWARDS_PREFS, Context.MODE_PRIVATE)
        .getString(LEGACY_LEARNER_NAME_KEY, "")
        ?.trim()
        ?.take(28)
        .orEmpty()
      parsed.add(
        KidsProfile(
          id = DEFAULT_PROFILE_ID,
          name = legacyName,
          avatarEmoji = DEFAULT_AVATAR,
          accentColorHex = DEFAULT_ACCENT_HEX,
          createdAtMillis = System.currentTimeMillis()
        )
      )
      _state.value = KidsProfilesState(profiles = parsed, activeProfileId = DEFAULT_PROFILE_ID)
      persistLocked(appCtx)
      return
    }

    val savedActive = sp.getString(KEY_ACTIVE_PROFILE_ID, null)
    val resolvedActive = if (savedActive != null && parsed.any { it.id == savedActive }) {
      savedActive
    } else {
      parsed.first().id
    }
    _state.value = KidsProfilesState(profiles = parsed, activeProfileId = resolvedActive)
  }

  private fun persistLocked(appCtx: Context) {
    try {
      val arr = JSONArray()
      for (p in _state.value.profiles) {
        val obj = JSONObject()
        obj.put("id", p.id)
        obj.put("name", p.name)
        obj.put("avatar", p.avatarEmoji)
        obj.put("color", p.accentColorHex)
        obj.put("createdAt", p.createdAtMillis)
        arr.put(obj)
      }
      prefs(appCtx).edit()
        .putString(KEY_PROFILES_JSON, arr.toString())
        .putString(KEY_ACTIVE_PROFILE_ID, _state.value.activeProfileId)
        .apply()
    } catch (t: Throwable) {
      Timber.e(t, "Failed to persist KidsProfileStore")
    }
  }
}
