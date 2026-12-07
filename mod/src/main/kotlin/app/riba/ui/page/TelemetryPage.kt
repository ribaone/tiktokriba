package app.riba.ui.page

import android.view.View
import app.riba.core.Prefs
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/** Analytics: what may be sent, each tracker on its own. */
class TelemetryPage : Page() {
    override fun title(strings: Strings) = strings.analytics

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val root = kit.vertical()
        root.addView(
            kit.group(
                s.telemetryParts,
                kit.toggle(s.telemetryAppLog, s.telemetryAppLogHint, null, Prefs.sendAppLog) { Prefs.sendAppLog = it },
                kit.toggle(s.telemetryAppsFlyer, s.telemetryAppsFlyerHint, null, Prefs.sendAppsFlyer) { Prefs.sendAppsFlyer = it },
                kit.toggle(s.telemetryFirebase, s.telemetryFirebaseHint, null, Prefs.sendFirebase) { Prefs.sendFirebase = it },
                note = s.noTelemetryNote,
            ),
        )
        return root
    }
}
