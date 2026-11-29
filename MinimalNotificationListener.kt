package com.minimallauncher.app.service

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.minimallauncher.app.model.MediaInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

class MinimalNotificationListener : NotificationListenerService() {

    private var sessionManager: MediaSessionManager? = null
    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateMediaFromControllers(controllers)
        }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refreshMediaSession()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refreshMediaSession()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = WeakReference(this)
        try {
            sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            sessionManager?.addOnActiveSessionsChangedListener(
                sessionsChangedListener,
                ComponentName(this, MinimalNotificationListener::class.java)
            )
        } catch (_: SecurityException) {
        }
        refreshNotifications()
        refreshMediaSession()
    }

    override fun onListenerDisconnected() {
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Exception) {
        }
        currentController?.unregisterCallback(mediaCallback)
        instance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshNotifications()
        refreshMediaSession()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshNotifications()
        refreshMediaSession()
    }

    private fun refreshNotifications() {
        val active = try {
            activeNotifications ?: emptyArray()
        } catch (_: Exception) {
            emptyArray()
        }

        val grouped = HashMap<String, MutableList<StatusBarNotification>>()
        for (sbn in active) {
            if (sbn.packageName == packageName) continue
            if (sbn.isOngoing) continue
            grouped.getOrPut(sbn.packageName) { mutableListOf() }.add(sbn)
        }

        val result = HashMap<String, Pair<Int, String?>>(grouped.size)
        val replyMap = HashMap<String, Pair<Notification.Action, RemoteInput>>()

        for ((pkg, list) in grouped) {
            val latest = list.maxByOrNull { it.postTime }
            val extras = latest?.notification?.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            val preview = when {
                !title.isNullOrEmpty() && !text.isNullOrEmpty() -> "$title: $text"
                !text.isNullOrEmpty() -> text
                !title.isNullOrEmpty() -> title
                else -> "${list.size} notification${if (list.size > 1) "s" else ""}"
            }
            result[pkg] = list.size to preview

            // Capture inline reply action if available (e.g., WhatsApp, Messages, Telegram)
            val actions = latest?.notification?.actions
            if (actions != null) {
                for (action in actions) {
                    val ri = action.remoteInputs?.firstOrNull()
                    if (ri != null && action.actionIntent != null) {
                        replyMap[pkg] = action to ri
                        break
                    }
                }
            }
        }
        replyActions = replyMap
        _notificationsFlow.value = result
    }

    private fun refreshMediaSession() {
        try {
            val mgr = sessionManager ?: return
            val component = ComponentName(this, MinimalNotificationListener::class.java)
            updateMediaFromControllers(mgr.getActiveSessions(component))
        } catch (_: SecurityException) {
            _mediaFlow.value = null
        } catch (_: Exception) {
            _mediaFlow.value = null
        }
    }

    private fun updateMediaFromControllers(controllers: List<MediaController>?) {
        val activeController = controllers?.firstOrNull {
            val state = it.playbackState?.state
            state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_PAUSED
        }
        if (currentController?.sessionToken != activeController?.sessionToken) {
            currentController?.unregisterCallback(mediaCallback)
            currentController = activeController
            currentController?.registerCallback(mediaCallback)
        }
        if (activeController == null) {
            _mediaFlow.value = null
        } else {
            val meta = activeController.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Playing Media"
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
            val isPlaying = activeController.playbackState?.state == PlaybackState.STATE_PLAYING
            _mediaFlow.value = MediaInfo(title = title, artist = artist, isPlaying = isPlaying)
        }
    }

    fun dismissPackageNotifications(targetPkg: String) {
        try {
            val active = activeNotifications ?: return
            for (sbn in active) {
                if (sbn.packageName == targetPkg && !sbn.isOngoing) {
                    cancelNotification(sbn.key)
                }
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        @Volatile
        private var instance: WeakReference<MinimalNotificationListener>? = null

        @Volatile
        private var replyActions: Map<String, Pair<Notification.Action, RemoteInput>> = emptyMap()

        private val _notificationsFlow =
            MutableStateFlow<Map<String, Pair<Int, String?>>>(emptyMap())
        val notificationsFlow: StateFlow<Map<String, Pair<Int, String?>>> =
            _notificationsFlow.asStateFlow()

        private val _mediaFlow = MutableStateFlow<MediaInfo?>(null)
        val mediaFlow: StateFlow<MediaInfo?> = _mediaFlow.asStateFlow()

        @Volatile
        private var currentController: MediaController? = null

        fun canReply(packageName: String): Boolean = replyActions.containsKey(packageName)

        fun sendInlineReply(context: Context, packageName: String, replyText: String): Boolean {
            val pair = replyActions[packageName] ?: return false
            return try {
                val intent = Intent()
                val bundle = Bundle()
                bundle.putCharSequence(pair.second.resultKey, replyText)
                RemoteInput.addResultsToIntent(arrayOf(pair.second), intent, bundle)
                pair.first.actionIntent.send(context, 0, intent)
                true
            } catch (_: Exception) {
                false
            }
        }

        fun dismissForPackage(packageName: String) {
            instance?.get()?.dismissPackageNotifications(packageName)
        }

        fun togglePlayPause() {
            val ctrl = currentController ?: return
            if (ctrl.playbackState?.state == PlaybackState.STATE_PLAYING) {
                ctrl.transportControls.pause()
            } else {
                ctrl.transportControls.play()
            }
        }

        fun skipNext() {
            currentController?.transportControls?.skipToNext()
        }

        fun skipPrevious() {
            currentController?.transportControls?.skipToPrevious()
        }
    }
}
