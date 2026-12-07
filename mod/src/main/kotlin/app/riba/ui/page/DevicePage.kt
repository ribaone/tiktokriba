package app.riba.ui.page

import android.app.AlertDialog
import android.view.View
import app.riba.core.Prefs
import app.riba.feature.system.DeviceIdentity
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/** The device identity TikTok sees: the mod's own Android ID, and a fresh start as a new phone. */
class DevicePage : Page() {
    override fun title(strings: Strings) = strings.device

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val rows = mutableListOf(
            kit.toggle(s.ownAndroidId, s.ownAndroidIdHint, Glyph.shield(p.text), Prefs.spoofIds) { on ->
                if (on) DeviceIdentity.enable() else Prefs.spoofIds = false
                screen.refresh()
                screen.offerRestart()
            },
        )
        if (Prefs.spoofIds && Prefs.androidId.isNotEmpty()) {
            rows += kit.row(s.currentId, Prefs.androidId, Glyph.document(p.text), end = null)
        }
        rows += kit.row(s.newDevice, s.newDeviceHint, Glyph.restart(p.text), end = null) { confirm(screen) }
        root.addView(kit.group(null, *rows.toTypedArray(), note = s.deviceNote))
        return root
    }

    private fun confirm(screen: RibaScreen) {
        val s = screen.strings
        val theme = if (screen.palette.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        AlertDialog.Builder(screen.activity, theme)
            .setTitle(s.newDeviceTitle)
            .setMessage(s.newDeviceText)
            .setNegativeButton(s.cancel, null)
            .setPositiveButton(s.newDeviceGo) { _, _ ->
                DeviceIdentity.newDevice(screen.activity)
                RibaScreen.restartTikTok(screen.activity)
            }
            .show()
    }
}
