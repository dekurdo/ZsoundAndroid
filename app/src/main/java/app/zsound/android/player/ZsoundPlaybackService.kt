package app.zsound.android.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.zsound.android.MainActivity
import app.zsound.android.ZsoundApplication

/**
 * What the headset, the notification and the lock screen drive. Each ExoPlayer holds a single track, so on its own it
 * has no "next": skipping goes through the app's queue.
 */
@OptIn(UnstableApi::class)
private class QueuePlayer(player: Player, private val queue: PlayerController) : ForwardingPlayer(player) {
    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
        .addAll(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
        )
        .build()

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
    override fun seekToNext() = queue.next()
    override fun seekToNextMediaItem() = queue.next()
    override fun seekToPrevious() = queue.previous()
    override fun seekToPreviousMediaItem() = queue.previous()
}

@OptIn(UnstableApi::class)
class ZsoundPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as ZsoundApplication
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val initialPlayer = QueuePlayer(app.playerController.currentSessionPlayer(), app.playerController)
        val session = MediaSession.Builder(this, initialPlayer)
            .setSessionActivity(openAppIntent)
            .build()
        mediaSession = session
        app.playerController.onSessionPlayerChanged = { newPlayer ->
            session.player = QueuePlayer(newPlayer, app.playerController)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        val app = application as? ZsoundApplication
        app?.playerController?.onSessionPlayerChanged = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
