package me.khanamir.lifeos

import android.app.Application
import me.khanamir.lifeos.data.Diag

/** Starts before anything else so every crash, in any screen or service, is written to the on-phone error log. */
class LifeApp : Application() {
    override fun onCreate() { super.onCreate(); Diag.install(this); me.khanamir.lifeos.data.AppCtx.ctx = this }
}
