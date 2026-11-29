package com.minimallauncher.app.ui

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.minimallauncher.app.R
import com.minimallauncher.app.data.AppRepository
import com.minimallauncher.app.data.PrefsManager
import com.minimallauncher.app.databinding.ActivitySettingsBinding
import com.minimallauncher.app.model.PopUpFolder
import kotlinx.coroutines.launch
import java.util.UUID

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager
    private lateinit var repository: AppRepository
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost
    private var pendingWidgetId: Int = -1

    private val calendarPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            prefs.showCalendarAgenda = granted
            binding.switchCalendarAgenda.isChecked = granted
        }

    private val homeRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshButtonLabels()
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
                    configureWidgetLauncher.launch(cfgIntent)
                } else {
                    prefs.addWidgetId(pendingWidgetId)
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

        binding.btnIconPack.setOnClickListener { showIconPackPicker() }

        binding.btnIconStyle.setOnClickListener {
            val options = arrayOf("App Icons", "Niagara Dots (Minimal)", "Text Only (Ultra-Fast)")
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
            val idx = sizes.indexOf(prefs.textSizeSp).coerceAtLeast(1)
            AlertDialog.Builder(this)
                .setTitle("Text Size")
                .setSingleChoiceItems(names, idx) { dialog, which ->
                    prefs.textSizeSp = sizes[which]; refreshButtonLabels(); dialog.dismiss()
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

        binding.btnFontStyle.setOnClickListener {
            val options = arrayOf("Sans Serif", "Monospace", "Serif")
            AlertDialog.Builder(this)
                .setTitle("Font")
                .setSingleChoiceItems(options, prefs.fontStyle) { dialog, which ->
                    prefs.fontStyle = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.switchHideStatusBar.setOnCheckedChangeListener { _, v -> prefs.hideStatusBar = v }
        binding.switchShowSearchBar.setOnCheckedChangeListener { _, v -> prefs.showSearchBar = v }
        binding.switchShowScroller.setOnCheckedChangeListener { _, v -> prefs.showAlphabetScroller = v }
        binding.switchLeftHanded.setOnCheckedChangeListener { _, v -> prefs.leftHanded = v }
        binding.switchInlineNotifs.setOnCheckedChangeListener { _, v -> prefs.inlineNotifications = v }
        binding.switchCalendarAgenda.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR)
                != PackageManager.PERMISSION_GRANTED
            ) {
                calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
            } else {
                prefs.showCalendarAgenda = isChecked
            }
        }

        binding.btnDoubleTapAction.setOnClickListener {
            val options = arrayOf("Lock Screen", "Open Search", "Disabled")
            AlertDialog.Builder(this)
                .setTitle("Double-Tap Gesture")
                .setSingleChoiceItems(options, prefs.doubleTapAction) { dialog, which ->
                    prefs.doubleTapAction = which; refreshButtonLabels(); dialog.dismiss()
                }.show()
        }

        binding.btnSwipeDownAction.setOnClickListener {
            val options = arrayOf("Open Notifications", "Open Search", "Disabled")
            val idx = when (prefs.swipeDownAction) {
                PrefsManager.GESTURE_SEARCH -> 1
                PrefsManager.GESTURE_NONE -> 2
                else -> 0
            }
            AlertDialog.Builder(this)
                .setTitle("Swipe-Down Gesture")
                .setSingleChoiceItems(options, idx) { dialog, which ->
                    prefs.swipeDownAction = when (which) {
                        1 -> PrefsManager.GESTURE_SEARCH
                        2 -> PrefsManager.GESTURE_NONE
                        else -> PrefsManager.GESTURE_NOTIFS
                    }
                    refreshButtonLabels(); dialog.dismiss()
                }.show()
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
        binding.btnNotificationAccess.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        binding.btnAccessibilityAccess.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        binding.btnExportBackup.setOnClickListener { exportBackupLauncher.launch("minimal_launcher_backup.json") }
        binding.btnImportBackup.setOnClickListener { importBackupLauncher.launch(arrayOf("application/json")) }
        binding.btnResetSettings.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset all settings?")
                .setMessage("This resets favorites, folders, themes, and preferences.")
                .setPositiveButton("Reset") { _, _ ->
                    prefs.resetAll()
                    syncAllControls()
                    Toast.makeText(this, "Settings reset", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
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
                homeRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun syncAllControls() {
        binding.switchHideStatusBar.isChecked = prefs.hideStatusBar
        binding.switchShowSearchBar.isChecked = prefs.showSearchBar
        binding.switchShowScroller.isChecked = prefs.showAlphabetScroller
        binding.switchLeftHanded.isChecked = prefs.leftHanded
        binding.switchInlineNotifs.isChecked = prefs.inlineNotifications
        binding.switchCalendarAgenda.isChecked = prefs.showCalendarAgenda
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
            28 -> "Small"; 42 -> "Large"; else -> "Medium"
        }
        binding.btnTextSize.text = "Text Size: " + when (prefs.textSizeSp) {
            15 -> "Compact"; 20 -> "Large"; else -> "Medium"
        }
        binding.btnClockStyle.text = "Clock Style: " + when (prefs.clockStyle) {
            PrefsManager.CLOCK_BOLD -> "Bold Modern"; PrefsManager.CLOCK_COMPACT -> "Compact"; else -> "Light"
        }
        binding.btnFontStyle.text = "Font: " + when (prefs.fontStyle) {
            PrefsManager.FONT_MONO -> "Monospace"; PrefsManager.FONT_SERIF -> "Serif"; else -> "Sans Serif"
        }
        binding.btnDoubleTapAction.text = "Double-Tap: " + when (prefs.doubleTapAction) {
            PrefsManager.GESTURE_SEARCH -> "Open Search"; PrefsManager.GESTURE_NONE -> "Disabled"; else -> "Lock Screen"
        }
        binding.btnSetDefaultLauncher.text = if (isDefaultHomeLauncher()) {
            "Default Home Screen: Active ✓ (Tap to Change)"
        } else {
            "Set Minimal Launcher as Default Home"
        }
        binding.btnSwipeDownAction.text = "Swipe-Down: " + when (prefs.swipeDownAction) {
            PrefsManager.GESTURE_SEARCH -> "Open Search"; PrefsManager.GESTURE_NONE -> "Disabled"; else -> "Notifications"
        }
    }

    private fun showIconPackPicker() {
        val packs = repository.iconPackManager.getInstalledIconPacks()
        val labels = (listOf("System Default") + packs.map { it.label }).toTypedArray()
        val pkgs = listOf("") + packs.map { it.packageName }
        val currentIdx = pkgs.indexOf(prefs.iconPackPackage).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(if (packs.isEmpty()) "Icon Pack (Install any icon pack from Play Store)" else "Choose Icon Pack")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.iconPackPackage = pkgs[which]
                prefs.iconMode = PrefsManager.ICON_MODE_FULL
                refreshButtonLabels()
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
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
                        pickWidgetLauncher.launch(pickIntent)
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
