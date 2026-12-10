package io.github.wordbar.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.wordbar.model.Accent
import io.github.wordbar.model.BarButtons
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.ThemePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.wordBarDataStore: DataStore<Preferences> by preferencesDataStore(name = "wordbar_settings")

interface SettingsRepository {
    val settings: Flow<DisplaySettings>
    suspend fun getCurrent(): DisplaySettings
    suspend fun update(transform: (DisplaySettings) -> DisplaySettings): DisplaySettings
}

class DataStoreSettingsRepository(
    context: Context,
) : SettingsRepository {
    private val dataStore = context.applicationContext.wordBarDataStore

    override val settings: Flow<DisplaySettings> = dataStore.data.map { prefs ->
        prefs.toDisplaySettings()
    }

    override suspend fun getCurrent(): DisplaySettings = settings.first()

    override suspend fun update(transform: (DisplaySettings) -> DisplaySettings): DisplaySettings {
        var saved = DisplaySettings()
        dataStore.edit { mutable ->
            val current = mutable.toDisplaySettings()
            saved = transform(current).clamped()
            mutable[KEY_DICT] = saved.dictKey
            mutable[KEY_MODE] = saved.displayMode.name
            mutable[KEY_STAY_SEC] = saved.staySec
            mutable[KEY_SPEED] = saved.scrollSpeedDp
            mutable[KEY_ORDER] = saved.playOrder.name
            mutable[KEY_SKIP_KNOWN] = saved.skipKnown
            mutable[KEY_BOOST_UNKNOWN] = saved.boostUnknown
            mutable[KEY_AUTO_SPEAK] = saved.autoSpeak
            mutable[KEY_TAP_SPEAK] = saved.tapToSpeak
            mutable[KEY_ACCENT] = saved.accent.name
            mutable[KEY_HIDE_PRON] = saved.hidePron
            mutable[KEY_DUCK_AUDIO] = saved.duckAudio
            mutable[KEY_THEME] = saved.themePreset.name
            mutable[KEY_FONT_SIZE] = saved.fontSizeSp
            mutable[KEY_OPACITY] = saved.barOpacity
            mutable[KEY_WIDTH_FRAC] = saved.barWidthFraction
            mutable[KEY_BTN_MASK] = saved.barButtons.toMask()
            mutable[KEY_DAILY_GOAL] = saved.dailyGoal
            mutable[KEY_POS_X_FRAC] = saved.overlayXFraction
            mutable[KEY_POS_Y_PX] = saved.overlayYPx
            mutable[KEY_AUTO_DOCK_LAND] = saved.autoDockLandscape
            mutable[KEY_BOOT_REMINDER] = saved.bootReminder
            mutable[KEY_LAST_WORD_ID] = saved.lastWordId
        }
        return saved
    }

    private fun Preferences.toDisplaySettings(): DisplaySettings {
        val defaults = DisplaySettings()
        return DisplaySettings(
            dictKey = this[KEY_DICT] ?: defaults.dictKey,
            displayMode = enumOrDefault(this[KEY_MODE], defaults.displayMode),
            staySec = this[KEY_STAY_SEC] ?: defaults.staySec,
            scrollSpeedDp = this[KEY_SPEED] ?: defaults.scrollSpeedDp,
            playOrder = enumOrDefault(this[KEY_ORDER], defaults.playOrder),
            skipKnown = this[KEY_SKIP_KNOWN] ?: defaults.skipKnown,
            boostUnknown = this[KEY_BOOST_UNKNOWN] ?: defaults.boostUnknown,
            autoSpeak = this[KEY_AUTO_SPEAK] ?: defaults.autoSpeak,
            tapToSpeak = this[KEY_TAP_SPEAK] ?: defaults.tapToSpeak,
            accent = enumOrDefault(this[KEY_ACCENT], defaults.accent),
            hidePron = this[KEY_HIDE_PRON] ?: defaults.hidePron,
            duckAudio = this[KEY_DUCK_AUDIO] ?: defaults.duckAudio,
            themePreset = enumOrDefault(this[KEY_THEME], defaults.themePreset),
            fontSizeSp = this[KEY_FONT_SIZE] ?: defaults.fontSizeSp,
            barOpacity = this[KEY_OPACITY] ?: defaults.barOpacity,
            barWidthFraction = this[KEY_WIDTH_FRAC] ?: defaults.barWidthFraction,
            barButtons = this[KEY_BTN_MASK]?.let { BarButtons.fromMask(it) } ?: defaults.barButtons,
            dailyGoal = this[KEY_DAILY_GOAL] ?: defaults.dailyGoal,
            overlayXFraction = this[KEY_POS_X_FRAC] ?: defaults.overlayXFraction,
            overlayYPx = this[KEY_POS_Y_PX] ?: defaults.overlayYPx,
            autoDockLandscape = this[KEY_AUTO_DOCK_LAND] ?: defaults.autoDockLandscape,
            bootReminder = this[KEY_BOOT_REMINDER] ?: defaults.bootReminder,
            lastWordId = this[KEY_LAST_WORD_ID] ?: defaults.lastWordId,
        ).clamped()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }

    companion object {
        private val KEY_DICT = stringPreferencesKey("dict_key")
        private val KEY_MODE = stringPreferencesKey("display_mode")
        private val KEY_STAY_SEC = intPreferencesKey("stay_sec")
        private val KEY_SPEED = intPreferencesKey("scroll_speed_dp")
        private val KEY_ORDER = stringPreferencesKey("play_order")
        private val KEY_SKIP_KNOWN = booleanPreferencesKey("skip_known")
        private val KEY_BOOST_UNKNOWN = booleanPreferencesKey("boost_unknown")
        private val KEY_AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        private val KEY_TAP_SPEAK = booleanPreferencesKey("tap_to_speak")
        private val KEY_ACCENT = stringPreferencesKey("accent")
        private val KEY_HIDE_PRON = booleanPreferencesKey("hide_pron")
        private val KEY_DUCK_AUDIO = booleanPreferencesKey("duck_audio")
        private val KEY_THEME = stringPreferencesKey("theme_preset")
        private val KEY_FONT_SIZE = intPreferencesKey("font_size_sp")
        private val KEY_OPACITY = floatPreferencesKey("bar_opacity")
        private val KEY_WIDTH_FRAC = floatPreferencesKey("bar_width_fraction")
        private val KEY_BTN_MASK = intPreferencesKey("bar_buttons_mask")
        private val KEY_DAILY_GOAL = intPreferencesKey("daily_goal")
        private val KEY_POS_X_FRAC = floatPreferencesKey("overlay_x_fraction")
        private val KEY_POS_Y_PX = intPreferencesKey("overlay_y_px")
        private val KEY_AUTO_DOCK_LAND = booleanPreferencesKey("auto_dock_landscape")
        private val KEY_BOOT_REMINDER = booleanPreferencesKey("boot_reminder")
        private val KEY_LAST_WORD_ID = longPreferencesKey("last_word_id")
    }
}
