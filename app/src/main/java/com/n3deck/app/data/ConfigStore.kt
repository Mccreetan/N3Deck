package com.n3deck.app.data

import android.content.Context
import com.n3deck.app.model.DeckConfig
import org.json.JSONObject

class ConfigStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("n3deck", Context.MODE_PRIVATE)

    fun loadConfig(): DeckConfig {
        return try {
            val raw = prefs.getString(KEY_CONFIG, null)
            if (raw.isNullOrEmpty()) DeckConfig.default()
            else DeckConfig.fromJson(JSONObject(raw))
        } catch (t: Throwable) {
            DeckConfig.default()
        }
    }

    fun saveConfig(config: DeckConfig) {
        prefs.edit().putString(KEY_CONFIG, config.toJson().toString()).apply()
    }

    fun allowUnknownHid(): Boolean = prefs.getBoolean(KEY_ALLOW_UNKNOWN_HID, false)

    fun setAllowUnknownHid(value: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_UNKNOWN_HID, value).apply()
    }

    fun autoStart(): Boolean = prefs.getBoolean(KEY_AUTO_START, true)

    fun setAutoStart(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_START, value).apply()
    }

    companion object {
        private const val KEY_CONFIG = "config_v1"
        private const val KEY_ALLOW_UNKNOWN_HID = "allow_unknown_hid"
        private const val KEY_AUTO_START = "auto_start"
    }
}