package com.minimallauncher.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.minimallauncher.app.R
import com.minimallauncher.app.data.AppRepository
import com.minimallauncher.app.data.PrefsManager
import com.minimallauncher.app.databinding.ItemAppBinding
import com.minimallauncher.app.databinding.ItemSectionHeaderBinding
import com.minimallauncher.app.model.AppInfo
import com.minimallauncher.app.model.LauncherListItem
import com.minimallauncher.app.model.PopUpFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class AppListAdapter(
    private val repository: AppRepository,
    private val scope: CoroutineScope,
    private val onAppClick: (AppInfo) -> Unit,
    private val onAppLongClick: (AppInfo) -> Unit,
    private val onFolderClick: (PopUpFolder) -> Unit,
    private val onNotificationClick: (AppInfo) -> Unit
) : ListAdapter<LauncherListItem, RecyclerView.ViewHolder>(DiffCallback) {

    var iconMode: Int = PrefsManager.ICON_MODE_FULL
        set(value) { if (field != value) { field = value; notifyDataSetChanged() } }

    var iconSizeDp: Int = 34
        set(value) { if (field != value) { field = value; notifyDataSetChanged() } }

    var textSizeSp: Int = 17
        set(value) { if (field != value) { field = value; notifyDataSetChanged() } }

    var accentColor: Int = Color.parseColor("#4DD0E1")
        set(value) { if (field != value) { field = value; notifyDataSetChanged() } }

    var isLightTheme: Boolean = false
        set(value) { if (field != value) { field = value; notifyDataSetChanged() } }

    var appTypeface: Typeface = Typeface.SANS_SERIF
        set(value) { if (field != value) { field = value; notifyDataSetChanged() } }

    var showInlineNotifications: Boolean = true
        set(value) { if (field != value) { field = value; notifyDataSetChanged() } }

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is LauncherListItem.SectionHeader -> TYPE_HEADER
        is LauncherListItem.FolderItem -> TYPE_FOLDER
        is LauncherListItem.AppItem -> TYPE_APP
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderViewHolder(ItemSectionHeaderBinding.inflate(inflater, parent, false))
            TYPE_FOLDER -> FolderViewHolder(ItemAppBinding.inflate(inflater, parent, false))
            else -> AppViewHolder(ItemAppBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is LauncherListItem.SectionHeader -> (holder as HeaderViewHolder).bind(item)
            is LauncherListItem.FolderItem -> (holder as FolderViewHolder).bind(item.folder)
            is LauncherListItem.AppItem -> (holder as AppViewHolder).bind(item.app)
        }
    }

    inner class HeaderViewHolder(
        private val binding: ItemSectionHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: LauncherListItem.SectionHeader) {
            binding.sectionTitle.text = item.title
            binding.sectionTitle.typeface = appTypeface
            binding.sectionTitle.setTextColor(accentColor)
        }
    }

    inner class FolderViewHolder(
        private val binding: ItemAppBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(folder: PopUpFolder) {
            val ctx = binding.root.context
            binding.appName.text = "▸ ${folder.name}"
            binding.appName.textSize = textSizeSp.toFloat()
            binding.appName.typeface = appTypeface
            binding.appName.setTextColor(
                ContextCompat.getColor(ctx, if (isLightTheme) R.color.text_primary_light else R.color.text_primary_dark)
            )
            binding.appIcon.visibility = View.GONE
            binding.appDot.visibility = View.VISIBLE
            (binding.appDot.background as? GradientDrawable)?.setColor(accentColor)
            binding.notifBadge.visibility = View.VISIBLE
            binding.notifBadge.text = folder.packages.size.toString()
            binding.notifBadge.setTextColor(accentColor)
            binding.notificationPreview.visibility = View.GONE
            binding.root.setOnClickListener { onFolderClick(folder) }
            binding.root.setOnLongClickListener(null)
        }
    }

    inner class AppViewHolder(
        private val binding: ItemAppBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(app: AppInfo) {
            val ctx = binding.root.context
            binding.appName.text = app.displayLabel
            binding.appName.textSize = textSizeSp.toFloat()
            binding.appName.typeface = appTypeface
            binding.appName.setTextColor(
                ContextCompat.getColor(ctx, if (isLightTheme) R.color.text_primary_light else R.color.text_primary_dark)
            )

            val iconPx = (iconSizeDp * ctx.resources.displayMetrics.density).toInt()
            val lp = binding.appIcon.layoutParams
            if (lp.width != iconPx) {
                lp.width = iconPx
                lp.height = iconPx
                binding.appIcon.layoutParams = lp
            }

            when (iconMode) {
                PrefsManager.ICON_MODE_FULL -> {
                    binding.appDot.visibility = View.GONE
                    binding.appIcon.visibility = View.VISIBLE
                    val key = "${app.packageName}/${app.activityName}"
                    binding.appIcon.tag = key
                    val cached = repository.getCachedIcon(app.packageName, app.activityName)
                    if (cached != null) {
                        binding.appIcon.setImageDrawable(cached)
                    } else {
                        binding.appIcon.setImageDrawable(null)
                        scope.launch {
                            val loaded = repository.loadIconAsync(app.packageName, app.activityName)
                            if (binding.appIcon.tag == key && loaded != null) {
                                binding.appIcon.setImageDrawable(loaded)
                            }
                        }
                    }
                }
                PrefsManager.ICON_MODE_DOTS -> {
                    binding.appIcon.visibility = View.GONE
                    binding.appDot.visibility = View.VISIBLE
                    (binding.appDot.background as? GradientDrawable)?.setColor(accentColor)
                }
                else -> {
                    binding.appIcon.visibility = View.GONE
                    binding.appDot.visibility = View.GONE
                }
            }

            if (showInlineNotifications && app.notificationCount > 0) {
                binding.notifBadge.visibility = View.VISIBLE
                binding.notifBadge.text = app.notificationCount.toString()
                binding.notifBadge.setTextColor(accentColor)
                if (!app.notificationPreview.isNullOrBlank()) {
                    binding.notificationPreview.visibility = View.VISIBLE
                    binding.notificationPreview.text = "• ${app.notificationPreview}"
                    binding.notificationPreview.setTextColor(accentColor)
                    binding.notificationPreview.setOnClickListener { onNotificationClick(app) }
                } else {
                    binding.notificationPreview.visibility = View.GONE
                }
            } else {
                binding.notifBadge.visibility = View.GONE
                binding.notificationPreview.visibility = View.GONE
            }

            binding.root.setOnClickListener { onAppClick(app) }
            binding.root.setOnLongClickListener {
                onAppLongClick(app)
                true
            }
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_FOLDER = 1
        private const val TYPE_APP = 2

        private object DiffCallback : DiffUtil.ItemCallback<LauncherListItem>() {
            override fun areItemsTheSame(oldItem: LauncherListItem, newItem: LauncherListItem): Boolean = when {
                oldItem is LauncherListItem.SectionHeader && newItem is LauncherListItem.SectionHeader ->
                    oldItem.id == newItem.id
                oldItem is LauncherListItem.FolderItem && newItem is LauncherListItem.FolderItem ->
                    oldItem.folder.id == newItem.folder.id
                oldItem is LauncherListItem.AppItem && newItem is LauncherListItem.AppItem ->
                    oldItem.app.packageName == newItem.app.packageName
                else -> false
            }

            override fun areContentsTheSame(oldItem: LauncherListItem, newItem: LauncherListItem): Boolean =
                oldItem == newItem
        }
    }
}
