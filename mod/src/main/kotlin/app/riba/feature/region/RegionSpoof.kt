package app.riba.feature.region

import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.telephony.SubscriptionInfo
import android.telephony.TelephonyManager
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.HookCall
import app.riba.hook.Hooks
import app.riba.hook.MethodHook
import java.util.Locale

/**
 * Makes TikTok believe the phone is in another country.
 *
 * TikTok works out its region from two places, and both are answered here:
 *  - the SIM and the network (carrier_region, mcc_mnc): every TelephonyManager
 *    and SubscriptionInfo question about country and operator;
 *  - the system locale's country (sys_region): the country of
 *    Resources.getSystem()'s configuration, with the language left as it is.
 *
 * The UI language is never touched. store_region is set by TikTok's server when
 * the account is made and no client can move it; the IP address is a matter
 * for a VPN.
 */
object RegionSpoof : Feature {
    override val id = "region"

    /** With a country chosen, TikTok must not start showing the real one. */
    override fun required(env: Env) = Prefs.region.isNotEmpty()

    override fun install(env: Env): Boolean {
        val iso = Prefs.region
        if (iso.isEmpty()) {
            Diary.i(id, "off")
            return true
        }
        val country = Countries.byIso(iso) ?: run {
            Diary.w(id, "unknown country '$iso'")
            return false
        }

        val tm = TelephonyManager::class.java
        // The four answers carrier_region and mcc_mnc are made of: without any one
        // of them the real country gets through.
        val essential = listOf(
            answer(tm, "getSimCountryIso", country.iso.lowercase(Locale.ROOT)),
            answer(tm, "getNetworkCountryIso", country.iso.lowercase(Locale.ROOT)),
            answer(tm, "getSimOperator", country.operator),
            answer(tm, "getNetworkOperator", country.operator),
        )
        var hooks = essential.sum()
        hooks += answer(tm, "getSimOperatorName", country.carrier)
        hooks += answer(tm, "getNetworkOperatorName", country.carrier)
        hooks += answer(tm, "getSimState", TelephonyManager.SIM_STATE_READY)
        hooks += answer(tm, "getPhoneType", TelephonyManager.PHONE_TYPE_GSM)
        hooks += answer(tm, "hasIccCard", true)
        hooks += answer(tm, "isNetworkRoaming", false)

        val sub = SubscriptionInfo::class.java
        hooks += answer(sub, "getCountryIso", country.iso.lowercase(Locale.ROOT))
        hooks += answer(sub, "getMccString", country.mcc)
        hooks += answer(sub, "getMncString", country.mnc)
        hooks += answer(sub, "getMcc", country.mcc.toInt())
        hooks += answer(sub, "getMnc", country.mnc.toInt())
        hooks += answer(sub, "getCarrierName", country.carrier)
        hooks += answer(sub, "getDisplayName", country.carrier)

        val system = SystemCountry.pin(env, country.iso)
        Diary.i(id, "presenting ${country.iso} (${country.operator} ${country.carrier}), $hooks hooks, system country ${if (system) "moved" else "NOT moved"}")
        return essential.all { it > 0 } && system
    }

    /**
     * Hooks every public overload of [name] whose return type can carry [value]
     * and answers it with [value] instead of asking the phone.
     */
    private fun answer(cls: Class<*>, name: String, value: Any): Int {
        val hook = object : MethodHook() {
            override fun before(call: HookCall) {
                call.result = value
            }
        }
        return cls.declaredMethods.count { method ->
            method.name == name && fits(method.returnType, value) && Hooks.hook(method, hook) != null
        }
    }

    private fun fits(type: Class<*>, value: Any): Boolean = when (value) {
        is String -> type == String::class.java || type == CharSequence::class.java
        is Int -> type == Int::class.javaPrimitiveType
        is Boolean -> type == Boolean::class.javaPrimitiveType
        else -> false
    }
}

/**
 * Keeps the country of the system configuration on [iso] while leaving its
 * language, script and the rest alone. The framework rebuilds that object on
 * every configuration change, so it is put back each time.
 */
private object SystemCountry {
    fun pin(env: Env, iso: String): Boolean {
        val ok = apply(iso)
        env.app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                apply(iso)
            }
            override fun onLowMemory() {}
        })
        return ok
    }

    private fun apply(iso: String): Boolean = runCatching {
        val config = Resources.getSystem().configuration
        if (Build.VERSION.SDK_INT >= 24) {
            val list = config.locales
            if (list.isEmpty) return@runCatching false
            if (list[0].country != iso) {
                val moved = Array(list.size()) { i -> if (i == 0) withCountry(list[0], iso) else list[i] }
                config.setLocales(LocaleList(*moved))
            }
            config.locales[0].country == iso
        } else {
            @Suppress("DEPRECATION")
            val current = config.locale ?: return@runCatching false
            @Suppress("DEPRECATION")
            if (current.country != iso) config.locale = withCountry(current, iso)
            @Suppress("DEPRECATION")
            config.locale.country == iso
        }
    }.onFailure { Diary.w("region", "could not move the system country", it) }.getOrDefault(false)

    private fun withCountry(locale: Locale, iso: String): Locale =
        Locale.Builder().setLocale(locale).setRegion(iso).build()
}
