package app.riba.feature.account

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * Makes "Continue with Google" work in a re-signed TikTok.
 *
 * TikTok has two Google providers:
 *  - "google": Google Sign-In through Play Services. Play Services checks the
 *    app's package name against its signing certificate, and ours is not
 *    ByteDance's, so this one can only end in DEVELOPER_ERROR;
 *  - "google_web": OAuth in the browser (AppAuth with PKCE) and a redirect to
 *    TikTok's own com.googleusercontent.apps.* scheme, which TikTok's manifest
 *    already declares. Google does not look at the signature for this kind of
 *    client.
 *
 * TikTok picks between them itself: if the "google" provider says it is
 * available it is used, otherwise "google_web". So GoogleAuth.isAvailable()
 * answers false, and TikTok takes its own web route. Nothing about the login
 * itself is touched; the browser talks to Google and TikTok directly.
 */
object GoogleSignIn : Feature {
    override val id = "google"

    private const val PLAY_SERVICES_AUTH = "com.bytedance.lobby.google.GoogleAuth"
    private const val WEB_AUTH = "com.bytedance.lobby.google.GoogleWebAuth"

    override fun install(env: Env): Boolean {
        val native = env.findClass(PLAY_SERVICES_AUTH)
        if (native == null) {
            Diary.w(id, "no $PLAY_SERVICES_AUTH in this TikTok")
            return false
        }
        // Without the web provider there is nothing to fall back to; leave it alone.
        if (env.findClass(WEB_AUTH) == null) {
            Diary.w(id, "no $WEB_AUTH in this TikTok; Google sign-in left as it is")
            return false
        }
        val isAvailable = native.getDeclaredMethod("isAvailable")
        if (Hooks.before(isAvailable) { it.result = false } == null) return false
        Diary.i(id, "Google sign-in goes through the browser")
        return true
    }
}
