package com.minimallauncher.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import androidx.core.content.res.ResourcesCompat
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

data class InstalledIconPack(
    val packageName: String,
    val label: String
)

class IconPackManager(private val context: Context) {

    private var loadedPackPkg: String? = null
    private var packResources: Resources? = null
    private val componentMap = HashMap<String, String>() // "pkg/cls" -> drawableName

    fun getInstalledIconPacks(): List<InstalledIconPack> {
        val pm = context.packageManager
        val themes = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.gau.go.launcherex.theme",
            "com.anddoes.launcher.THEME"
        )
        val seen = HashSet<String>()
        val packs = ArrayList<InstalledIconPack>()
        for (action in themes) {
            val resolved = pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA)
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (seen.add(pkg)) {
                    val label = ri.loadLabel(pm)?.toString() ?: pkg
                    packs.add(InstalledIconPack(pkg, label))
                }
            }
        }
        return packs.sortedBy { it.label.lowercase() }
    }

    @Synchronized
    fun ensurePackLoaded(packPackageName: String) {
        if (packPackageName.isEmpty() || packPackageName == loadedPackPkg) return
        componentMap.clear()
        loadedPackPkg = packPackageName
        try {
            val res = context.packageManager.getResourcesForApplication(packPackageName)
            packResources = res
            val xmlId = res.getIdentifier("appfilter", "xml", packPackageName)
            if (xmlId != 0) {
                parseAppFilter(res.getXml(xmlId))
            } else {
                try {
                    res.assets.open("appfilter.xml").use { stream ->
                        val factory = XmlPullParserFactory.newInstance()
                        val parser = factory.newPullParser()
                        parser.setInput(stream, "UTF-8")
                        parseAppFilter(parser)
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
            packResources = null
        }
    }

    private fun parseAppFilter(parser: XmlPullParser) {
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name == "item") {
                val component = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")
                if (!component.isNullOrEmpty() && !drawable.isNullOrEmpty()) {
                    // Format: ComponentInfo{com.whatsapp/com.whatsapp.Main}
                    val start = component.indexOf('{')
                    val end = component.indexOf('}')
                    if (start >= 0 && end > start) {
                        val key = component.substring(start + 1, end)
                        componentMap[key] = drawable
                    }
                }
            }
            eventType = parser.next()
        }
    }

    fun loadIconFromPack(packPackageName: String, appPackage: String, activityName: String): Drawable? {
        if (packPackageName.isEmpty()) return null
        ensurePackLoaded(packPackageName)
        val res = packResources ?: return null
        val key = "$appPackage/$activityName"
        val drawableName = componentMap[key] ?: return null
        val resId = res.getIdentifier(drawableName, "drawable", packPackageName)
        if (resId == 0) return null
        return try {
            ResourcesCompat.getDrawable(res, resId, null)
        } catch (_: Exception) {
            null
        }
    }
}
