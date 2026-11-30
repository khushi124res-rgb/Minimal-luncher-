package com.minimallauncher.app.data

import android.content.Context
import android.content.SharedPreferences
import com.minimallauncher.app.model.PopUpFolder
import org.json.JSONArray
import org.json.JSONObject

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("minimal_launcher_prefs", Context.MODE_PRIVATE)

    fun getFavorites(): Set<String> =
        prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun setFavorites(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_FAVORITES, packages.take(homeAppCount).toSet()).apply()
    }

    fun toggleFavorite(packageName: String): Boolean {
        val current = getFavorites().toMutableSet()
        val added = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            if (current.size >= homeAppCount) {
                return false
            }
            current.add(packageName)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITES, current).apply()
        return added
    }

    fun getHiddenApps(): Set<String> =
        prefs.getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet()

    fun hideApp(packageName: String) {
        val current = getHiddenApps().toMutableSet()
        current.add(packageName)
        prefs.edit().putStringSet(KEY_HIDDEN, current).apply()
    }

    fun unhideApp(packageName: String) {
        val current = getHiddenApps().toMutableSet()
        current.remove(packageName)
        prefs.edit().putStringSet(KEY_HIDDEN, current).apply()
    }

    fun getUsageBreakerApps(): Set<String> =
        prefs.getStringSet(KEY_USAGE_BREAKER, emptySet())?.toSet() ?: emptySet()

    fun setUsageBreakerApps(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_USAGE_BREAKER, packages).apply()
    }

    fun getMusicApps(): Set<String> =
        prefs.getStringSet(KEY_MUSIC_APPS, emptySet())?.toSet() ?: emptySet()

    fun setMusicApps(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_MUSIC_APPS, packages).apply()
    }

    fun getWidgetIds(): List<Int> {
        val raw = prefs.getString(KEY_WIDGET_IDS, "") ?: ""
        return raw.split(",").mapNotNull { it.toIntOrNull() }
    }

    fun addWidgetId(id: Int) {
        val current = getWidgetIds().toMutableList()
        if (!current.contains(id)) {
            current.add(id)
            prefs.edit().putString(KEY_WIDGET_IDS, current.joinToString(",")).apply()
        }
    }

    fun removeWidgetId(id: Int) {
        val current = getWidgetIds().filter { it != id }
        prefs.edit().putString(KEY_WIDGET_IDS, current.joinToString(",")).apply()
    }

    fun getCustomName(packageName: String): String? =
        prefs.getString(KEY_RENAME_PREFIX + packageName, null)

    fun setCustomName(packageName: String, name: String?) {
        val editor = prefs.edit()
        if (name.isNullOrBlank()) {
            editor.remove(KEY_RENAME_PREFIX + packageName)
        } else {
            editor.putString(KEY_RENAME_PREFIX + packageName, name.trim())
        }
        editor.apply()
    }

    fun getFolders(): List<PopUpFolder> {
        val raw = prefs.getStringSet(KEY_FOLDERS, emptySet()) ?: emptySet()
        return raw.mapNotNull { entry ->
            val parts = entry.split("|", limit = 3)
            if (parts.size == 3 && parts[1].isNotBlank()) {
                val pkgs = parts[2].split(",").filter { it.isNotBlank() }
                PopUpFolder(id = parts[0], name = parts[1], packages = pkgs)
            } else null
        }.sortedBy { it.name.lowercase() }
    }

    fun saveFolder(folder: PopUpFolder) {
        val current = getFolders().filter { it.id != folder.id }.toMutableList()
        current.add(folder)
        persistFolders(current)
    }

    fun deleteFolder(folderId: String) {
        val current = getFolders().filter { it.id != folderId }
        persistFolders(current)
    }

    private fun persistFolders(folders: List<PopUpFolder>) {
        val serialized = folders.map { "${it.id}|${it.name.replace("|", "")}|${it.packages.joinToString(",")}" }.toSet()
        prefs.edit().putStringSet(KEY_FOLDERS, serialized).apply()
    }

    // Number of apps displayed on home screen (1..8, default 8)
    var homeAppCount: Int
        get() = prefs.getInt(KEY_HOME_APP_COUNT, MAX_HOME_APPS).coerceIn(MIN_HOME_APPS, MAX_HOME_APPS)
        set(value) = prefs.edit().putInt(KEY_HOME_APP_COUNT, value.coerceIn(MIN_HOME_APPS, MAX_HOME_APPS)).apply()

    // When true, initial home screen only shows the configured home apps (1..8) until user swipes up
    var cleanHomeOnlyUntilSwipe: Boolean
        get() = prefs.getBoolean(KEY_CLEAN_HOME_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_CLEAN_HOME_ONLY, value).apply()

    var iconMode: Int
        get() = prefs.getInt(KEY_ICON_MODE, ICON_MODE_TEXT_ONLY)
        set(value) = prefs.edit().putInt(KEY_ICON_MODE, value).apply()

    var iconPackPackage: String
        get() = prefs.getString(KEY_ICON_PACK_PKG, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ICON_PACK_PKG, value).apply()

    var themeMode: Int
        get() = prefs.getInt(KEY_THEME_MODE, THEME_AMOLED)
        set(value) = prefs.edit().putInt(KEY_THEME_MODE, value).apply()

    var accentColorHex: String
        get() = prefs.getString(KEY_ACCENT_HEX, "#4DD0E1") ?: "#4DD0E1"
        set(value) = prefs.edit().putString(KEY_ACCENT_HEX, value).apply()

    var iconSizeDp: Int
        get() = prefs.getInt(KEY_ICON_SIZE_DP, 34)
        set(value) = prefs.edit().putInt(KEY_ICON_SIZE_DP, value).apply()

    var textSizeSp: Int
        get() = prefs.getInt(KEY_TEXT_SIZE_SP, 20)
        set(value) = prefs.edit().putInt(KEY_TEXT_SIZE_SP, value).apply()

    var clockStyle: Int
        get() = prefs.getInt(KEY_CLOCK_STYLE, CLOCK_LIGHT)
        set(value) = prefs.edit().putInt(KEY_CLOCK_STYLE, value).apply()

    var fontStyle: Int
        get() = prefs.getInt(KEY_FONT_STYLE, FONT_SANS)
        set(value) = prefs.edit().putInt(KEY_FONT_STYLE, value).apply()

    var leftHanded: Boolean
        get() = prefs.getBoolean(KEY_LEFT_HANDED, false)
        set(value) = prefs.edit().putBoolean(KEY_LEFT_HANDED, value).apply()

    var hideStatusBar: Boolean
        get() = prefs.getBoolean(KEY_HIDE_STATUS_BAR, false)
        set(value) = prefs.edit().putBoolean(KEY_HIDE_STATUS_BAR, value).apply()

    var showSearchBar: Boolean
        get() = prefs.getBoolean(KEY_SHOW_SEARCH_BAR, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_SEARCH_BAR, value).apply()

    var showAlphabetScroller: Boolean
        get() = prefs.getBoolean(KEY_SHOW_SCROLLER, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_SCROLLER, value).apply()

    var inlineNotifications: Boolean
        get() = prefs.getBoolean(KEY_INLINE_NOTIFS, false)
        set(value) = prefs.edit().putBoolean(KEY_INLINE_NOTIFS, value).apply()

    var showCalendarAgenda: Boolean
        get() = prefs.getBoolean(KEY_CALENDAR_AGENDA, false)
        set(value) = prefs.edit().putBoolean(KEY_CALENDAR_AGENDA, value).apply()

    var doubleTapAction: Int
        get() = prefs.getInt(KEY_DOUBLE_TAP_ACTION, GESTURE_LOCK)
        set(value) = prefs.edit().putInt(KEY_DOUBLE_TAP_ACTION, value).apply()

    var swipeDownAction: Int
        get() = prefs.getInt(KEY_SWIPE_DOWN_ACTION, GESTURE_NOTIFS)
        set(value) = prefs.edit().putInt(KEY_SWIPE_DOWN_ACTION, value).apply()

    var threeFingerSwipeDownAction: Int
        get() = prefs.getInt(KEY_THREE_FINGER_SWIPE_DOWN, GESTURE_SCREENSHOT)
        set(value) = prefs.edit().putInt(KEY_THREE_FINGER_SWIPE_DOWN, value).apply()

    var swipeUpAction: Int
        get() = prefs.getInt(KEY_SWIPE_UP_ACTION, GESTURE_ALL_APPS)
        set(value) = prefs.edit().putInt(KEY_SWIPE_UP_ACTION, value).apply()

    var longPressEmptyAction: Int
        get() = prefs.getInt(KEY_LONG_PRESS_EMPTY, GESTURE_SETTINGS)
        set(value) = prefs.edit().putInt(KEY_LONG_PRESS_EMPTY, value).apply()

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    fun exportToJson(): String {
        val root = JSONObject()
        root.put("favorites", JSONArray(getFavorites().toList()))
        root.put("hidden", JSONArray(getHiddenApps().toList()))
        root.put("usageBreaker", JSONArray(getUsageBreakerApps().toList()))
        root.put("musicApps", JSONArray(getMusicApps().toList()))
        root.put("folders", JSONArray(prefs.getStringSet(KEY_FOLDERS, emptySet())?.toList() ?: emptyList<String>()))

        val customNamesObj = JSONObject()
        for ((key, value) in prefs.all) {
            if (key.startsWith(KEY_RENAME_PREFIX) && value is String && value.isNotBlank()) {
                customNamesObj.put(key.removePrefix(KEY_RENAME_PREFIX), value)
            }
        }
        root.put("customNames", customNamesObj)

        root.put("homeAppCount", homeAppCount)
        root.put("cleanHomeOnlyUntilSwipe", cleanHomeOnlyUntilSwipe)
        root.put("iconMode", iconMode)
        root.put("iconPackPackage", iconPackPackage)
        root.put("themeMode", themeMode)
        root.put("accentColorHex", accentColorHex)
        root.put("iconSizeDp", iconSizeDp)
        root.put("textSizeSp", textSizeSp)
        root.put("clockStyle", clockStyle)
        root.put("fontStyle", fontStyle)
        root.put("leftHanded", leftHanded)
        root.put("hideStatusBar", hideStatusBar)
        root.put("showSearchBar", showSearchBar)
        root.put("showAlphabetScroller", showAlphabetScroller)
        root.put("inlineNotifications", inlineNotifications)
        root.put("showCalendarAgenda", showCalendarAgenda)
        root.put("doubleTapAction", doubleTapAction)
        root.put("swipeDownAction", swipeDownAction)
        root.put("threeFingerSwipeDownAction", threeFingerSwipeDownAction)
        root.put("swipeUpAction", swipeUpAction)
        root.put("longPressEmptyAction", longPressEmptyAction)
        return root.toString(2)
    }

    fun importFromJson(jsonStr: String): Boolean {
        return try {
            val root = JSONObject(jsonStr)
            fun readSet(key: String): Set<String> {
                val arr = root.optJSONArray(key) ?: return emptySet()
                val set = HashSet<String>(arr.length())
                for (i in 0 until arr.length()) {
                    set.add(arr.getString(i))
                }
                return set
            }
            val editor = prefs.edit()
            // Clear existing custom rename keys before restoring
            for (key in prefs.all.keys) {
                if (key.startsWith(KEY_RENAME_PREFIX)) {
                    editor.remove(key)
                }
            }
            val customNamesObj = root.optJSONObject("customNames")
            if (customNamesObj != null) {
                val keys = customNamesObj.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    val customLabel = customNamesObj.optString(pkg, "").trim()
                    if (customLabel.isNotEmpty()) {
                        editor.putString(KEY_RENAME_PREFIX + pkg, customLabel)
                    }
                }
            }

            val count = root.optInt("homeAppCount", MAX_HOME_APPS).coerceIn(MIN_HOME_APPS, MAX_HOME_APPS)
            editor
                .putStringSet(KEY_FAVORITES, readSet("favorites").take(count).toSet())
                .putStringSet(KEY_HIDDEN, readSet("hidden"))
                .putStringSet(KEY_USAGE_BREAKER, readSet("usageBreaker"))
                .putStringSet(KEY_MUSIC_APPS, readSet("musicApps"))
                .putStringSet(KEY_FOLDERS, readSet("folders"))
                .putInt(KEY_HOME_APP_COUNT, count)
                .putBoolean(KEY_CLEAN_HOME_ONLY, root.optBoolean("cleanHomeOnlyUntilSwipe", true))
                .putInt(KEY_ICON_MODE, root.optInt("iconMode", ICON_MODE_TEXT_ONLY))
                .putString(KEY_ICON_PACK_PKG, root.optString("iconPackPackage", ""))
                .putInt(KEY_THEME_MODE, root.optInt("themeMode", THEME_AMOLED))
                .putString(KEY_ACCENT_HEX, root.optString("accentColorHex", "#4DD0E1"))
                .putInt(KEY_ICON_SIZE_DP, root.optInt("iconSizeDp", 34))
                .putInt(KEY_TEXT_SIZE_SP, root.optInt("textSizeSp", 20))
                .putInt(KEY_CLOCK_STYLE, root.optInt("clockStyle", CLOCK_LIGHT))
                .putInt(KEY_FONT_STYLE, root.optInt("fontStyle", FONT_SANS))
                .putBoolean(KEY_LEFT_HANDED, root.optBoolean("leftHanded", false))
                .putBoolean(KEY_HIDE_STATUS_BAR, root.optBoolean("hideStatusBar", false))
                .putBoolean(KEY_SHOW_SEARCH_BAR, root.optBoolean("showSearchBar", false))
                .putBoolean(KEY_SHOW_SCROLLER, root.optBoolean("showAlphabetScroller", false))
                .putBoolean(KEY_INLINE_NOTIFS, root.optBoolean("inlineNotifications", false))
                .putBoolean(KEY_CALENDAR_AGENDA, root.optBoolean("showCalendarAgenda", false))
                .putInt(KEY_DOUBLE_TAP_ACTION, root.optInt("doubleTapAction", GESTURE_LOCK))
                .putInt(KEY_SWIPE_DOWN_ACTION, root.optInt("swipeDownAction", GESTURE_NOTIFS))
                .putInt(KEY_THREE_FINGER_SWIPE_DOWN, root.optInt("threeFingerSwipeDownAction", GESTURE_SCREENSHOT))
                .putInt(KEY_SWIPE_UP_ACTION, root.optInt("swipeUpAction", GESTURE_ALL_APPS))
                .putInt(KEY_LONG_PRESS_EMPTY, root.optInt("longPressEmptyAction", GESTURE_SETTINGS))
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val MIN_HOME_APPS = 1
        const val MAX_HOME_APPS = 8

        const val ICON_MODE_FULL = 0
        const val ICON_MODE_DOTS = 1
        const val ICON_MODE_TEXT_ONLY = 2

        const val THEME_AMOLED = 0
        const val THEME_WALLPAPER = 1
        const val THEME_LIGHT = 2

        const val CLOCK_LIGHT = 0
        const val CLOCK_BOLD = 1
        const val CLOCK_COMPACT = 2

        const val FONT_SANS = 0
        const val FONT_MONO = 1
        const val FONT_SERIF = 2

        // Gesture actions
        const val GESTURE_NONE = 0
        const val GESTURE_LOCK = 1
        const val GESTURE_NOTIFS = 2
        const val GESTURE_SCREENSHOT = 3
        const val GESTURE_ALL_APPS = 4
        const val GESTURE_SEARCH = 5
        const val GESTURE_QUICK_SETTINGS = 6
        const val GESTURE_RECENTS = 7
        const val GESTURE_SETTINGS = 8

        private const val KEY_FAVORITES = "favorites"
        private const val KEY_HIDDEN = "hidden_apps"
        private const val KEY_USAGE_BREAKER = "usage_breaker_apps"
        private const val KEY_MUSIC_APPS = "music_apps"
        private const val KEY_WIDGET_IDS = "home_widget_ids"
        private const val KEY_FOLDERS = "popup_folders"
        private const val KEY_RENAME_PREFIX = "rename_"
        private const val KEY_HOME_APP_COUNT = "home_app_count"
        private const val KEY_CLEAN_HOME_ONLY = "clean_home_only_until_swipe"
        private const val KEY_ICON_MODE = "icon_mode"
        private const val KEY_ICON_PACK_PKG = "icon_pack_pkg"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT_HEX = "accent_color_hex"
        private const val KEY_ICON_SIZE_DP = "icon_size_dp"
        private const val KEY_TEXT_SIZE_SP = "text_size_sp"
        private const val KEY_CLOCK_STYLE = "clock_style"
        private const val KEY_FONT_STYLE = "font_style"
        private const val KEY_LEFT_HANDED = "left_handed"
        private const val KEY_HIDE_STATUS_BAR = "hide_status_bar"
        private const val KEY_SHOW_SEARCH_BAR = "show_search_bar"
        private const val KEY_SHOW_SCROLLER = "show_alphabet_scroller"
        private const val KEY_INLINE_NOTIFS = "inline_notifs"
        private const val KEY_CALENDAR_AGENDA = "calendar_agenda"
        private const val KEY_DOUBLE_TAP_ACTION = "double_tap_action"
        private const val KEY_SWIPE_DOWN_ACTION = "swipe_down_action"
        private const val KEY_THREE_FINGER_SWIPE_DOWN = "three_finger_swipe_down_action"
        private const val KEY_SWIPE_UP_ACTION = "swipe_up_action"
        private const val KEY_LONG_PRESS_EMPTY = "long_press_empty_action"
    }
}
