package org.famlogic.launcher

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.famlogic.core.share.EntryPoints

/**
 * The Quick add tile in Android's Quick Settings. Tapping it opens Quick add on Home, as the person is signed in. On a
 * locked phone it asks to unlock first, so it never shows anything from behind the lock. It carries no words, group or
 * person of its own.
 */
class QuickAddTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        unlockAndRun {
            val open = Intent(this, LauncherActivity::class.java).setAction(EntryPoints.QUICK_ADD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(open)
            }
        }
    }
}
