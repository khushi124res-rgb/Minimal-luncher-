package com.minimallauncher.app.ui

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.minimallauncher.app.R
import com.minimallauncher.app.data.AppRepository
import com.minimallauncher.app.data.PrefsManager
import com.minimallauncher.app.databinding.ActivitySettingsBinding
import com.minimallauncher.app.model.PopUpFolder
import com.minimallauncher.app.service.MinimalAccessibilityService
import kotlinx.coroutines.launch
import java.util.UUID

class SettingsActivity : AppCompatActivity() {
companion object {
    private const val WIDGET_HOST_ID = 1024 // Any unique positive integer
}

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager
    private lateinit var repository: AppRepository
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost
    private var pendingWidgetId: Int = -1
    private var isSyncingControls: Boolean = false

    private val calendarPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            prefs.showCalendarAgenda = granted
            isSyncingControls = true
            binding.switchCalendarAgenda.isChecked = granted
            isSyncingControls = false
        }

    private val homeRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshButtonLabels()
        }

    private val pickWallpaperLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                try {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        val bitmap = BitmapFactory.decodeStream(stream)
                        if (bitmap != null) {
                            WallpaperManager.getInstance(applicationContext).setBitmap(bitmap)
                            prefs.themeMode = PrefsManager.THEME_WALLPAPER
                            refreshButtonLabels()
                            Toast.makeText(this, "Wallpaper updated!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "Could not decode image", Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (_: Exception) {
                    Toast.makeText(this, "Failed to set wallpaper", Toast.LENGTH_SHORT).show()
                }
            }
        }

    private val pickWidgetLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val widgetId = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
            if (result.resultCode == Activity.RESULT_OK && widgetId != -1) {
                pendingWidgetId = widgetId
                val info = appWidgetManager.getAppWidgetInfo(pendingWidgetId)
                if (info?.configure != null) {
                    val cfgIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                        component = info.configure
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId)
                    }
                    try {
                        configureWidgetLauncher.launch(cfgIntent)
                    } catch (_: Exception) {
                        prefs.addWidgetId(pendingWidgetId)
                        pendingWidgetId = -1
                    }
                } else {
                    prefs.addWidgetId(pendingWidgetId)
                    pendingWidgetId = -1
                    Toast.makeText(this, "Widget added to Home Stack", Toast.LENGTH_SHORT).show()
                }
            } else if (pendingWidgetId != -1) {
                appWidgetHost.deleteAppWidgetId(pendingWidgetId)
                pendingWidgetId = -1
            }
        }

    private val configureWidgetLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val widgetId = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
            if (result.resultCode == Activity.RESULT_OK && widgetId != -1) {
                pendingWidgetId = widgetId
                prefs.addWidgetId(pendingWidgetId)
                Toast.makeText(this, "Widget added to Home Stack", Toast.LENGTH_SHORT).show()
            } else if (pendingWidgetId != -1) {
                appWidgetHost.deleteAppWidgetId(pendingWidgetId)
            }
            pendingWidgetId = -1
        }

    private val exportBackupLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(prefs.exportToJson().toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(this, "Backup exported!", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this, "Export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }

    private val importBackupLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    if (json != null && prefs.importFromJson(json)) {
                        syncAllControls()
                        Toast.makeText(this, "Backup restored!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Invalid backup file", Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(this, "Import failed", Toast.LENGTH_SHORT).show()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_MinimalLauncher_Settings)
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        prefs = PrefsManager(this)
        repository = AppRepository(this, prefs)
        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = AppWidgetHost(this, MainActivity.WIDGET_HOST_ID)

        syncAllControls()

        // General settings
        binding.btnIconPack.setOnClickListener { showIconPackPicker() }

        binding.btnChangeWallpaper.setOnClickListener {
            val options = arrayOf("Pick Image from Gallery", "System Wallpaper Picker")
            AlertDialog.Builder(this)
                .setTitle("Change Wallpaper")
                .setItems(options) { _, which ->
                    if (which == 0) {
                        try {
                            pickWallpaperLauncher.launch("image/*")
                        } catch (_: Exception) {
                            Toast.makeText(this, "Gallery unavailable", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        safeStartActivity(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper picker unavailable")
                    }
                }.show()
        }

        binding.btnThemeStyle.setOnClickListener {
            val options = arrayOf("AMOLED Black (Battery Saver)", "Wallpaper Translucent", "Light Minimal")
            AlertDialog.Builder(this)
                .setTitle("Choose Theme")
                .setSingleChoiceItems(options, prefs.themeMode) { dialog, which ->
                    prefs.themeMode = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnAccentColor.setOnClickListener {
            val names = arrayOf("Teal", "Amber", "Mint", "Coral", "Lavender", "Pure White")
            val hexes = arrayOf("#4DD0E1", "#FFB74D", "#69F0AE", "#FF8A80", "#B388FF", "#FFFFFF")
            val idx = hexes.indexOf(prefs.accentColorHex).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("Accent Color")
                .setSingleChoiceItems(names, idx) { dialog, which ->
                    prefs.accentColorHex = hexes[which]; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnIconStyle.setOnClickListener {
            val options = arrayOf("App Icons", "Niagara Dots (Minimal)", "Text Only (Clean)")
            AlertDialog.Builder(this)
                .setTitle("Icon Mode")
                .setSingleChoiceItems(options, prefs.iconMode) { dialog, which ->
                    prefs.iconMode = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnIconSize.setOnClickListener {
            val names = arrayOf("Small (28dp)", "Medium (34dp)", "Large (42dp)")
            val sizes = intArrayOf(28, 34, 42)
            val idx = sizes.indexOf(prefs.iconSizeDp).coerceAtLeast(1)
            AlertDialog.Builder(this)
                .setTitle("Icon Size")
                .setSingleChoiceItems(names, idx) { dialog, which ->
                    prefs.iconSizeDp = sizes[which]; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnTextSize.setOnClickListener {
            val names = arrayOf("Compact (15sp)", "Medium (17sp)", "Large (20sp)")
            val sizes = intArrayOf(15, 17, 20)
            val idx = sizes.indexOf(prefs.textSizeSp).coerceAtLeast(2)
            AlertDialog.Builder(this)
                .setTitle("Text Size")
                .setSingleChoiceItems(names, idx) { dialog, which ->
                    prefs.textSizeSp = sizes[which]; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnFontStyle.setOnClickListener {
            val options = arrayOf("Sans Serif", "Monospace", "Serif")
            AlertDialog.Builder(this)
                .setTitle("Font")
                .setSingleChoiceItems(options, prefs.fontStyle) { dialog, which ->
                    prefs.fontStyle = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnClockStyle.setOnClickListener {
            val options = arrayOf("Light", "Bold Modern", "Compact")
            AlertDialog.Builder(this)
                .setTitle("Clock Style")
                .setSingleChoiceItems(options, prefs.clockStyle) { dialog, which ->
                    prefs.clockStyle = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.switchHideStatusBar.setOnCheckedChangeListener { _, v ->
            if (!isSyncingControls) prefs.hideStatusBar = v
        }

        // Home Apps (1..8 maximum limit) & All Apps Drawer
        binding.btnHomeAppCount.setOnClickListener {
            val counts = (PrefsManager.MIN_HOME_APPS..PrefsManager.MAX_HOME_APPS).toList()
            val labels = counts.map { n ->
                if (n == 1) "1 App" else if (n == PrefsManager.MAX_HOME_APPS) "$n Apps (Maximum)" else "$n Apps"
            }.toTypedArray()
            val currentIdx = (prefs.homeAppCount - PrefsManager.MIN_HOME_APPS).coerceIn(0, labels.lastIndex)
            AlertDialog.Builder(this)
                .setTitle("Home Screen Apps Count (Max 8)")
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    prefs.homeAppCount = counts[which]
                    val trimmed = prefs.getFavorites().take(prefs.homeAppCount).toSet()
                    prefs.setFavorites(trimmed)
                    refreshButtonLabels()
                    dialog.dismiss()
                }.show()
        }

        binding.btnSelectHomeApps.setOnClickListener {
            showCappedAppPicker(
                title = "Choose Home Apps (Up to ${prefs.homeAppCount})",
                maxSelectable = prefs.homeAppCount,
                initialSelection = prefs.getFavorites()
            ) { chosen ->
                prefs.setFavorites(chosen)
                refreshButtonLabels()
                Toast.makeText(this, "Saved ${chosen.size} home apps", Toast.LENGTH_SHORT).show()
            }
        }

        binding.switchCleanHomeOnly.setOnCheckedChangeListener { _, v ->
            if (!isSyncingControls) prefs.cleanHomeOnlyUntilSwipe = v
        }
        binding.switchShowSearchBar.setOnCheckedChangeListener { _, v ->
            if (!isSyncingControls) prefs.showSearchBar = v
        }
        binding.switchShowScroller.setOnCheckedChangeListener { _, v ->
            if (!isSyncingControls) prefs.showAlphabetScroller = v
        }
        binding.switchLeftHanded.setOnCheckedChangeListener { _, v ->
            if (!isSyncingControls) prefs.leftHanded = v
        }

        // Gestures
        val gestureOptions = arrayOf(
            "Disabled",
            "Lock Screen",
            "Open Notifications",
            "Take Screenshot",
            "Show All Apps",
            "Open Search",
            "Open Quick Settings",
            "Open Recents",
            "Launcher Settings"
        )

        binding.btnDoubleTapAction.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Double-Tap Gesture")
                .setSingleChoiceItems(gestureOptions, prefs.doubleTapAction) { dialog, which ->
                    prefs.doubleTapAction = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnSwipeDownAction.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Swipe-Down Gesture")
                .setSingleChoiceItems(gestureOptions, prefs.swipeDownAction) { dialog, which ->
                    prefs.swipeDownAction = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnThreeFingerSwipeDown.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("3-Finger Swipe Down Gesture")
                .setSingleChoiceItems(gestureOptions, prefs.threeFingerSwipeDownAction) { dialog, which ->
                    prefs.threeFingerSwipeDownAction = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnSwipeUpAction.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Swipe-Up Gesture")
                .setSingleChoiceItems(gestureOptions, prefs.swipeUpAction) { dialog, which ->
                    prefs.swipeUpAction = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnLongPressEmpty.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Long Press Empty Space Gesture")
                .setSingleChoiceItems(gestureOptions, prefs.longPressEmptyAction) { dialog, which ->
                    prefs.longPressEmptyAction = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.switchInlineNotifs.setOnCheckedChangeListener { _, v ->
            if (!isSyncingControls) prefs.inlineNotifications = v
        }
        binding.switchCalendarAgenda.setOnCheckedChangeListener { _, isChecked ->
            if (isSyncingControls) return@setOnCheckedChangeListener
            if (isChecked && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR)
                != PackageManager.PERMISSION_GRANTED
            ) {
                calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
            } else {
                prefs.showCalendarAgenda = isChecked
            }
        }

        binding.btnManageWidgets.setOnClickListener { showManageWidgetsDialog() }
        binding.btnCreateFolder.setOnClickListener { showManageFoldersDialog() }
        binding.btnMusicHeadphones.setOnClickListener {
            showMultiSelectAppDialog("Headphone Quick-Launch Music Apps", prefs.getMusicApps()) {
                prefs.setMusicApps(it)
            }
        }
        binding.btnUsageBreaker.setOnClickListener {
            showMultiSelectAppDialog("Usage Breaker (5s Mindful Pause)", prefs.getUsageBreakerApps()) {
                prefs.setUsageBreakerApps(it)
            }
        }
        binding.btnManageHidden.setOnClickListener { showHiddenAppsDialog() }
        binding.btnSetDefaultLauncher.setOnClickListener { requestDefaultHomeLauncher() }
        binding.btnNotificationAccess.setOnClickListener {
            safeStartActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Notification settings unavailable")
        }
        binding.btnAccessibilityAccess.setOnClickListener {
            safeStartActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Accessibility settings unavailable")
        }
        binding.btnExportBackup.setOnClickListener {
            try {
                exportBackupLauncher.launch("minimal_launcher_backup.json")
            } catch (_: Exception) {
                Toast.makeText(this, "File picker unavailable", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnImportBackup.setOnClickListener {
            try {
                importBackupLauncher.launch(arrayOf("application/json"))
            } catch (_: Exception) {
                Toast.makeText(this, "File picker unavailable", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnResetSettings.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset all settings?")
                .setMessage("This resets home apps, folders, themes, and preferences.")
                .setPositiveButton("Reset") { _, _ ->
                    prefs.resetAll()
                    syncAllControls()
                    Toast.makeText(this, "Settings reset", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshButtonLabels()
    }

    private fun safeStartActivity(intent: Intent, fallbackMsg: String) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, fallbackMsg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun isNotificationAccessEnabled(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun isAccessibilityEnabled(): Boolean {
        if (MinimalAccessibilityService.instance?.get() != null) return true
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(packageName)
    }

    private fun gestureName(action: Int): String = when (action) {
        PrefsManager.GESTURE_LOCK -> "Lock Screen"
        PrefsManager.GESTURE_NOTIFS -> "Open Notifications"
        PrefsManager.GESTURE_SCREENSHOT -> "Take Screenshot"
        PrefsManager.GESTURE_ALL_APPS -> "Show All Apps"
        PrefsManager.GESTURE_SEARCH -> "Open Search"
        PrefsManager.GESTURE_QUICK_SETTINGS -> "Open Quick Settings"
        PrefsManager.GESTURE_RECENTS -> "Open Recents"
        PrefsManager.GESTURE_SETTINGS -> "Launcher Settings"
        else -> "Disabled"
    }

    private fun isDefaultHomeLauncher(): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val res: ResolveInfo? = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return res?.activityInfo?.packageName == packageName
    }

    private fun requestDefaultHomeLauncher() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME) && !roleManager.isRoleHeld(RoleManager.ROLE_HOME)) {
                try {
                    homeRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                    return
                } catch (_: Exception) {
                }
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (_: Exception) {
            safeStartActivity(Intent(Settings.ACTION_SETTINGS), "Settings unavailable")
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun syncAllControls() {
        isSyncingControls = true
        binding.switchHideStatusBar.isChecked = prefs.hideStatusBar
        binding.switchCleanHomeOnly.isChecked = prefs.cleanHomeOnlyUntilSwipe
        binding.switchShowSearchBar.isChecked = prefs.showSearchBar
        binding.switchShowScroller.isChecked = prefs.showAlphabetScroller
        binding.switchLeftHanded.isChecked = prefs.leftHanded
        binding.switchInlineNotifs.isChecked = prefs.inlineNotifications
        binding.switchCalendarAgenda.isChecked = prefs.showCalendarAgenda
        isSyncingControls = false
        refreshButtonLabels()
    }

    private fun refreshButtonLabels() {
        binding.btnThemeStyle.text = "Theme: " + when (prefs.themeMode) {
            PrefsManager.THEME_WALLPAPER -> "Wallpaper Translucent"
            PrefsManager.THEME_LIGHT -> "Light Minimal"
            else -> "AMOLED Black"
        }
        binding.btnAccentColor.text = "Accent Color: " + when (prefs.accentColorHex) {
            "#FFB74D" -> "Amber"
            "#69F0AE" -> "Mint"
            "#FF8A80" -> "Coral"
            "#B388FF" -> "Lavender"
            "#FFFFFF" -> "Pure White"
            else -> "Teal"
        }
        binding.btnIconPack.text = if (prefs.iconPackPackage.isEmpty()) "Icon Pack: System Default" else "Icon Pack: Custom"
        binding.btnIconStyle.text = "Icon Mode: " + when (prefs.iconMode) {
            PrefsManager.ICON_MODE_DOTS -> "Niagara Dots"
            PrefsManager.ICON_MODE_TEXT_ONLY -> "Text Only"
            else -> "App Icons"
        }
        binding.btnIconSize.text = "Icon Size: " + when (prefs.iconSizeDp) {
            28 -> "Small (28dp)"; 42 -> "Large (42dp)"; else -> "Medium (34dp)"
        }
        binding.btnTextSize.text = "Text Size: " + when (prefs.textSizeSp) {
            15 -> "Compact (15sp)"; 17 -> "Medium (17sp)"; else -> "Large (20sp)"
        }
        binding.btnClockStyle.text = "Clock Style: " + when (prefs.clockStyle) {
            PrefsManager.CLOCK_BOLD -> "Bold Modern"; PrefsManager.CLOCK_COMPACT -> "Compact"; else -> "Light"
        }
        binding.btnFontStyle.text = "Font: " + when (prefs.fontStyle) {
            PrefsManager.FONT_MONO -> "Monospace"; PrefsManager.FONT_SERIF -> "Serif"; else -> "Sans Serif"
        }
        binding.btnHomeAppCount.text = "Home Apps Limit: ${prefs.homeAppCount} (Max 8)"
        binding.btnSelectHomeApps.text = "Choose Home Apps (${prefs.getFavorites().size}/${prefs.homeAppCount} Pinned)"

        binding.btnDoubleTapAction.text = "Double-Tap: ${gestureName(prefs.doubleTapAction)}"
        binding.btnSwipeDownAction.text = "Swipe-Down: ${gestureName(prefs.swipeDownAction)}"
        binding.btnThreeFingerSwipeDown.text = "3-Finger Swipe Down: ${gestureName(prefs.threeFingerSwipeDownAction)}"
        binding.btnSwipeUpAction.text = "Swipe-Up: ${gestureName(prefs.swipeUpAction)}"
        binding.btnLongPressEmpty.text = "Long Press Empty Space: ${gestureName(prefs.longPressEmptyAction)}"

        binding.btnSetDefaultLauncher.text = if (isDefaultHomeLauncher()) {
            "Default Home Screen: Active ✓ (Tap to Change)"
        } else {
            "Set Minimal Launcher as Default Home"
        }
        binding.btnNotificationAccess.text = if (isNotificationAccessEnabled()) {
            "Notification & Media Access: Active ✓"
        } else {
            "Enable Notification & Media Access"
        }
        binding.btnAccessibilityAccess.text = if (isAccessibilityEnabled()) {
            "Gestures & Lock (Accessibility): Active ✓"
        } else {
            "Enable Gestures & Lock (Accessibility)"
        }
    }

    private fun showIconPackPicker() {
        val packs = repository.iconPackManager.getInstalledIconPacks()
        val labels = (listOf("System Default") + packs.map { it.label }).toTypedArray()
        val pkgs = listOf("") + packs.map { it.packageName }
        val currentIdx = pkgs.indexOf(prefs.iconPackPackage).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(if (packs.isEmpty()) "Icon Pack (Install any icon pack)" else "Choose Icon Pack")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.iconPackPackage = pkgs[which]
                prefs.iconMode = PrefsManager.ICON_MODE_FULL
                refreshButtonLabels()
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showCappedAppPicker(
        title: String,
        maxSelectable: Int,
        initialSelection: Set<String>,
        onSave: (Set<String>) -> Unit
    ) {
        lifecycleScope.launch {
            val apps = repository.loadApps(emptyMap())
            if (isFinishing || isDestroyed) return@launch
            val labels = apps.map { it.displayLabel }.toTypedArray()
            val selected = initialSelection.take(maxSelectable).toMutableSet()
            val checked = BooleanArray(apps.size) { selected.contains(apps[it].packageName) }

            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(title)
                .setMultiChoiceItems(labels, checked) { dialog, idx, isChecked ->
                    val pkg = apps[idx].packageName
                    if (isChecked) {
                        if (selected.size >= maxSelectable) {
                            checked[idx] = false
                            (dialog as? AlertDialog)?.listView?.setItemChecked(idx, false)
                            Toast.makeText(
                                this@SettingsActivity,
                                "Maximum $maxSelectable apps allowed on Home Screen",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            selected.add(pkg)
                        }
                    } else {
                        selected.remove(pkg)
                    }
                }
                .setPositiveButton("Save") { _, _ -> onSave(selected) }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun showManageWidgetsDialog() {
        val ids = prefs.getWidgetIds()
        val items = (ids.map { id ->
            val label = appWidgetManager.getAppWidgetInfo(id)?.loadLabel(packageManager) ?: "Widget #$id"
            "$label — Tap to Remove"
        } + "+ Add Home Widget (Stack up to 4)").toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Home Widgets & Stack")
            .setItems(items) { _, which ->
                if (which == ids.size) {
                    if (ids.size >= 4) {
                        Toast.makeText(this, "Widget stack max is 4", Toast.LENGTH_SHORT).show()
                    } else {
                        pendingWidgetId = appWidgetHost.allocateAppWidgetId()
                        val pickIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId)
                        }
                        try {
                            pickWidgetLauncher.launch(pickIntent)
                        } catch (_: Exception) {
                            appWidgetHost.deleteAppWidgetId(pendingWidgetId)
                            pendingWidgetId = -1
                            Toast.makeText(this, "Widget picker unavailable", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    val removeId = ids[which]
                    prefs.removeWidgetId(removeId)
                    appWidgetHost.deleteAppWidgetId(removeId)
                    Toast.makeText(this, "Widget removed", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showMultiSelectAppDialog(
        title: String,
        currentSelection: Set<String>,
        onSave: (Set<String>) -> Unit
    ) {
        lifecycleScope.launch {
            val apps = repository.loadApps(emptyMap())
            if (isFinishing || isDestroyed) return@launch
            val labels = apps.map { it.displayLabel }.toTypedArray()
            val checked = BooleanArray(apps.size) { currentSelection.contains(apps[it].packageName) }
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(title)
                .setMultiChoiceItems(labels, checked) { _, idx, isChecked -> checked[idx] = isChecked }
                .setPositiveButton("Save") { _, _ ->
                    val chosen = apps.filterIndexed { i, _ -> checked[i] }.map { it.packageName }.toSet()
                    onSave(chosen)
                    Toast.makeText(this@SettingsActivity, "Saved (${chosen.size} apps)", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun showManageFoldersDialog() {
        val folders = prefs.getFolders()
        val items = (folders.map { "${it.name} (${it.packages.size} apps) — Tap to Delete" } +
            "+ Create New Pop-up Folder").toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Pop-up Folders")
            .setItems(items) { _, which ->
                if (which == folders.size) promptCreateFolder()
                else {
                    prefs.deleteFolder(folders[which].id)
                    Toast.makeText(this, "Deleted ${folders[which].name}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun promptCreateFolder() {
        val nameInput = EditText(this).apply { hint = "Folder name (e.g. Social, Work)" }
        AlertDialog.Builder(this)
            .setTitle("New Pop-up Folder")
            .setView(nameInput)
            .setPositiveButton("Next") { _, _ ->
                val folderName = nameInput.text.toString().trim()
                if (folderName.isEmpty()) return@setPositiveButton
                showMultiSelectAppDialog("Select apps for $folderName", emptySet()) { chosen ->
                    if (chosen.isNotEmpty()) {
                        prefs.saveFolder(PopUpFolder(UUID.randomUUID().toString(), folderName, chosen.toList()))
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showHiddenAppsDialog() {
        lifecycleScope.launch {
            val hidden = repository.loadHiddenApps()
            if (isFinishing || isDestroyed) return@launch
            if (hidden.isEmpty()) {
                Toast.makeText(this@SettingsActivity, "No hidden apps", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val labels = hidden.map { it.second }.toTypedArray()
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle("Tap an app to unhide")
                .setItems(labels) { _, which ->
                    prefs.unhideApp(hidden[which].first)
                    Toast.makeText(this@SettingsActivity, "Unhidden ${labels[which]}", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Close", null)
                .show()
        }
    }
}
