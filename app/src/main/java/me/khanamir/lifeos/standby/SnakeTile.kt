package me.khanamir.lifeos.standby

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** "Music snake" in Quick Settings: opens the snake without locking (no PIN afterwards). */
class SnakeOpenTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; label = "Music snake"; if (Build.VERSION.SDK_INT >= 29) subtitle = "No lock"; updateTile() }
    }
    @Suppress("DEPRECATION")
    override fun onClick() {
        val i = Intent(this, StandbyActivity::class.java).putExtra(StandbyActivity.SNAKE, true).putExtra(StandbyActivity.WHY, "open").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Opening from the shade over the lock screen would ask to unlock first; Android handles that.
        try {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else startActivityAndCollapse(i)
        } catch (_: Exception) {}
    }
}
