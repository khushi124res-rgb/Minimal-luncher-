package com.minimallauncher.app.model

data class AppInfo(
    val packageName: String,
    val activityName: String,
    val originalLabel: String,
    val displayLabel: String,
    val isFavorite: Boolean,
    val notificationCount: Int = 0,
    val notificationPreview: String? = null
)

data class PopUpFolder(
    val id: String,
    val name: String,
    val packages: List<String>
)

sealed class LauncherListItem {
    data class SectionHeader(val title: String, val id: String) : LauncherListItem()
    data class FolderItem(val folder: PopUpFolder) : LauncherListItem()
    data class AppItem(val app: AppInfo) : LauncherListItem()
}

data class MediaInfo(
    val title: String,
    val artist: String,
    val isPlaying: Boolean
)
