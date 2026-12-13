package app.riba.feature.server

import android.app.Activity
import android.widget.Toast
import app.riba.core.Diary
import app.riba.core.RibaApi
import app.riba.ui.Glyph
import app.riba.ui.InputSheet
import app.riba.ui.Sheet
import app.riba.ui.Strings
import org.json.JSONObject

/**
 * What the profile "⋯" offers through the Riba server: reporting a scammer, and
 * for an admin whose TikTok account is linked, giving a badge and marking or
 * unmarking SCAM (the admin API takes the client token of a linked admin).
 */
object ServerActions {
    fun options(activity: Activity, uid: String): List<Sheet.Option> {
        val s = Strings.of(activity.resources)
        val me = RibaAccount.account?.optString("uid")
        if (me == null || me == uid) return emptyList()
        val profile = Profiles.cached(uid)
        return listOfNotNull(
            Sheet.Option(s.reportScam, s.reportScamHint, { c -> Glyph.warning(c) }, danger = true) { report(activity, uid) },
            if (RibaAccount.can("badges.give")) Sheet.Option(s.adminGiveBadge, s.adminHint, { c -> Glyph.heart(c) }) { giveBadge(activity, uid) } else null,
            if (RibaAccount.can("scam.mark")) {
                if (profile?.scam != null) Sheet.Option(s.adminUnmarkScam, s.adminHint, { c -> Glyph.shield(c) }) { unmarkScam(activity, uid) }
                else Sheet.Option(s.adminMarkScam, s.adminHint, { c -> Glyph.shield(c) }) { markScam(activity, uid) }
            } else null,
        )
    }

    private fun toast(activity: Activity, text: String) = activity.runOnUiThread { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show() }

    /** Runs [call] off the main thread with the account's token; tells the person how it went. */
    private fun send(activity: Activity, ok: String, call: (String) -> RibaApi.Reply, after: () -> Unit = {}) {
        val s = Strings.of(activity.resources)
        RibaAccount.handler.post {
            val token = RibaAccount.token() ?: return@post toast(activity, s.reportSignedOut)
            val reply = call(token)
            toast(activity, when {
                reply.ok -> ok.also { after() }
                reply.errorCode == "already_reported" -> s.reportAlready
                reply.status == 429 -> s.reportLimit
                reply.status == -1 -> s.sendFailed
                else -> reply.json?.optJSONObject("error")?.optString("message") ?: s.sendFailed
            })
            if (!reply.ok) Diary.w("server", "${reply.status} ${reply.errorCode}")
        }
    }

    private fun report(activity: Activity, uid: String) {
        val s = Strings.of(activity.resources)
        InputSheet.show(activity, s.reportScamTitle, s.reportScamPlaceholder, s.reportSend, minLength = 10) { reason ->
            send(activity, s.reportSent, { token ->
                RibaApi.post("/v1/users/reportscam", JSONObject().put("uid", uid).put("reason", reason.take(1000)), token)
            })
        }
    }

    private fun giveBadge(activity: Activity, uid: String) {
        val s = Strings.of(activity.resources)
        RibaAccount.handler.post {
            val token = RibaAccount.token() ?: return@post
            val items = RibaApi.get("/admin/v1/badges?limit=100", token).json?.optJSONArray("items") ?: return@post toast(activity, s.sendFailed)
            val badges = (0 until items.length()).map { items.getJSONObject(it) }
            fun put(badgeId: String?) = send(activity, s.adminDone, { t ->
                RibaApi.request("PUT", "/admin/v1/users/$uid/badge", JSONObject().put("badgeId", badgeId ?: JSONObject.NULL), t)
            }) { ProfileBadge.refresh(uid) }
            Sheet.show(activity, s.adminGiveBadge, badges.map { b ->
                Sheet.Option(b.getString("name"), b.optString("description").takeIf { it.isNotBlank() }, { c -> Glyph.heart(c) }) { put(b.getString("id")) }
            } + Sheet.Option(s.adminNoBadge, null, { c -> Glyph.close(c) }) { put(null) })
        }
    }

    private fun markScam(activity: Activity, uid: String) {
        val s = Strings.of(activity.resources)
        InputSheet.show(activity, s.adminMarkScamTitle, s.reportScamPlaceholder, s.adminMarkScam) { reason ->
            send(activity, s.adminDone, { token ->
                RibaApi.request("PUT", "/admin/v1/users/$uid/scam", JSONObject().put("reason", reason.take(1000)), token)
            }) { ProfileBadge.refresh(uid) }
        }
    }

    private fun unmarkScam(activity: Activity, uid: String) {
        val s = Strings.of(activity.resources)
        send(activity, s.adminDone, { token -> RibaApi.request("DELETE", "/admin/v1/users/$uid/scam", null, token) }) { ProfileBadge.refresh(uid) }
    }
}
