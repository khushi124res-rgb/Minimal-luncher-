package com.minimallauncher.app.data

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.CalendarContract
import android.provider.Settings
import android.util.LruCache
import androidx.core.content.ContextCompat
import com.minimallauncher.app.model.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppRepository(
    private val context: Context,
    private val prefs: PrefsManager
) {
    private val launcherApps =
        context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    private val iconCache = LruCache<String, Drawable>(160)
    val iconPackManager = IconPackManager(context)
    private var lastIconPackPkg: String = prefs.iconPackPackage

    fun clearIconCacheIfPackChanged() {
        val currentPack = prefs.iconPackPackage
        if (currentPack != lastIconPackPkg) {
            lastIconPackPkg = currentPack
            iconCache.evictAll()
        }
    }

    suspend fun loadApps(
        notifMap: Map<String, Pair<Int, String?>>
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        val favorites = prefs.getFavorites()
        val hidden = prefs.getHiddenApps()
        val selfPkg = context.packageName
        val userHandle = Process.myUserHandle()

        val activities = launcherApps.getActivityList(null, userHandle)
        val seen = HashSet<String>(activities.size)
        val result = ArrayList<AppInfo>(activities.size)

        for (info in activities) {
            val pkg = info.applicationInfo.packageName
            if (pkg == selfPkg || hidden.contains(pkg) || !seen.add(pkg)) continue

            val originalLabel = info.label?.toString()?.trim().orEmpty().ifEmpty { pkg }
            val displayLabel = prefs.getCustomName(pkg) ?: originalLabel
            val notif = notifMap[pkg]

            result.add(
                AppInfo(
                    packageName = pkg,
                    activityName = info.componentName.className,
                    originalLabel = originalLabel,
                    displayLabel = displayLabel,
                    isFavorite = favorites.contains(pkg),
                    notificationCount = notif?.first ?: 0,
                    notificationPreview = notif?.second
                )
            )
        }

        result.sortBy { it.displayLabel.lowercase() }
        result
    }

    suspend fun loadHiddenApps(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val hidden = prefs.getHiddenApps()
        if (hidden.isEmpty()) return@withContext emptyList()
        val activities = launcherApps.getActivityList(null, Process.myUserHandle())
        activities
            .filter { hidden.contains(it.applicationInfo.packageName) }
            .distinctBy { it.applicationInfo.packageName }
            .map { it.applicationInfo.packageName to (it.label?.toString() ?: it.applicationInfo.packageName) }
            .sortedBy { it.second.lowercase() }
    }

    fun getCachedIcon(packageName: String, activityName: String): Drawable? =
        iconCache.get("${prefs.iconPackPackage}:$packageName/$activityName")

    suspend fun loadIconAsync(packageName: String, activityName: String): Drawable? =
        withContext(Dispatchers.IO) {
            val packPkg = prefs.iconPackPackage
            val key = "$packPkg:$packageName/$activityName"
            iconCache.get(key)?.let { return@withContext it }
            try {
                val packIcon = if (packPkg.isNotEmpty()) {
                    iconPackManager.loadIconFromPack(packPkg, packageName, activityName)
                } else null

                val icon = packIcon ?: run {
                    val intent = Intent().setComponent(ComponentName(packageName, activityName))
                    val info = launcherApps.resolveActivity(intent, Process.myUserHandle())
                    info?.getBadgedIcon(0)
                        ?: context.packageManager.getApplicationIcon(packageName)
                }
                iconCache.put(key, icon)
                icon
            } catch (_: Exception) {
                null
            }
        }

    suspend fun getNextCalendarEvent(): String? = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext null
        }
        val now = System.currentTimeMillis()
        val end = now + 24L * 60 * 60 * 1000
        val projection = arrayOf(
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.ALL_DAY
        )
        val selection =
            "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ? AND ${CalendarContract.Events.DELETED} = 0"
        val args = arrayOf(now.toString(), end.toString())
        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                args,
                "${CalendarContract.Events.DTSTART} ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val title = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: "Upcoming Event"
                    val start = cursor.getLong(1)
                    val allDay = cursor.getInt(2) == 1
                    return@withContext if (allDay) {
                        "Today  •  $title"
                    } else {
                        val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(start))
                        "$timeStr  •  $title"
                    }
                }
            }
        } catch (_: Exception) {
        }
        null
    }

    fun launchApp(packageName: String, activityName: String) {
        try {
            launcherApps.startMainActivity(
                ComponentName(packageName, activityName),
                Process.myUserHandle(),
                null,
                null
            )
        } catch (_: Exception) {
            val fallback = context.packageManager.getLaunchIntentForPackage(packageName)
            if (fallback != null) {
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(fallback)
            }
        }
    }

    fun getAppShortcuts(packageName: String): List<ShortcutInfo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return emptyList()
        return try {
            if (!launcherApps.hasShortcutHostPermission()) return emptyList()
            val query = LauncherApps.ShortcutQuery().apply {
                setPackage(packageName)
                setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                )
            }
            launcherApps.getShortcuts(query, Process.myUserHandle())?.take(4) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun startShortcut(shortcut: ShortcutInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        try {
            launcherApps.startShortcut(shortcut, null, null)
        } catch (_: Exception) {
        }
    }

    fun openAppInfo(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun uninstallApp(packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
