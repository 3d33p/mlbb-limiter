package app.mlbblimiter

import android.app.Application
import com.google.android.material.color.DynamicColors

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Android 12+: use the wallpaper-based colours. Older versions keep the built-in blue palette.
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
