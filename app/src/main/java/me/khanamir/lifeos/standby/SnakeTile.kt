package me.khanamir.lifeos.standby

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * "Lock + snake" in Android's own Quick Settings, so it's one tap from the notification shade in any app:
 * locks the phone and shows the music snake on the lock screen.
 */
class SnakeTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; label = "Lock + snake"; if (Build.VERSION.SDK_INT >= 29) subtitle = "LIFE.OS"; updateTile() }
    }

    override fun onClick() {
        val setup = SnakeOnLock.setup(applicationContext)
        if (setup != null) {
            android.widget.Toast.makeText(applicationContext, setup.second, android.widget.Toast.LENGTH_LONG).show()
            open(setup.first)
            return
        }
        SnakeOnLock.now(applicationContext)
    }

    @Suppress("DEPRECATION")
    private fun open(i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else startActivityAndCollapse(i)
        } catch (_: Exception) {}
    }
}
