package dev.chemi.flock

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Flock's one activity: full screen, kept on, showing the swipeable screens. */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        val prefs = applicationContext.getSharedPreferences("flock", Context.MODE_PRIVATE)
        // Flock 1.0 kept the clock's settings under "settings".
        prefs.getString("settings", null)?.let { old ->
            prefs.edit {
                if (!prefs.contains("screen.clock")) putString("screen.clock", old)
                remove("settings")
            }
        }
        val screens = SCREENS.map { it.load(prefs) }
        val app = Stored(prefs, "app", AppSettings.serializer(), AppSettings())
        setContent { FlockApp(screens, app) }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
