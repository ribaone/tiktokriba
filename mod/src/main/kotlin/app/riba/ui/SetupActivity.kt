package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import app.riba.core.Diary
import app.riba.core.Prefs
import app.riba.ui.page.SetupPage

/**
 * The first-run screen, shown in place of TikTok's first activity while TikTok
 * is held stopped (Riba.attach): nothing of TikTok has run yet, so what is set
 * here (a new device identity above all) is in place before TikTok first
 * starts. Like the kill-switch screen it is not in the manifest; the guarded
 * AppComponentFactory hands it out. "Start TikTok" restarts the process, and
 * TikTok then starts as usual. Leaving without it keeps the screen for next time.
 */
class SetupActivity : Activity() {
    private var screen: Dialog? = null
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        setTheme(
            if (night) android.R.style.Theme_DeviceDefault_NoActionBar
            else android.R.style.Theme_DeviceDefault_Light_NoActionBar,
        )
        super.onCreate(savedInstanceState)
        // This screen is always Material 3, whatever theme is chosen for TikTok: only the scheme is built, TikTok is not recoloured.
        runCatching { app.riba.feature.theme.ThemeEngine.build(this, theme = app.riba.feature.theme.ThemeEngine.MATERIAL, user = emptyMap()) }
            .onFailure { Diary.w("setup", "no Material scheme", it) }
        window.setBackgroundDrawable(ColorDrawable((Palette.material(this) ?: Palette.basic(this)).background))
        screen = RibaScreen.openStandalone(this, SetupPage { start() }) {
            if (!done && !isFinishing && !isChangingConfigurations) finishAndRemoveTask()
        }
    }

    private fun start() {
        done = true
        Prefs.setSetupPending(false)
        Diary.i("setup", "done: starting TikTok")
        RibaScreen.restartTikTok(this)
    }

    override fun onDestroy() {
        screen?.setOnDismissListener(null)
        screen?.dismiss()
        super.onDestroy()
    }
}
