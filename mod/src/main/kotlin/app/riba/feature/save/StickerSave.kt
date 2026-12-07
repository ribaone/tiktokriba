package app.riba.feature.save

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import app.riba.ui.Strings
import java.lang.reflect.Modifier

/**
 * A "Download" button next to "Save" in TikTok's sticker sheet.
 *
 * The sheet a tapped sticker opens is an obfuscated LinearLayout; the patcher
 * finds it (anchor "sticker.sheet": it shows the sticker in a SmartImageView,
 * has TUX buttons, and talks to the IM sticker store). Its bind method is the
 * one taking the sheet's model, which carries the sticker as a UrlModel and a
 * description (text, TUX variant) of each button. After bind, a real TuxButton
 * of the same class and variant as Save is put right after it, with Save's
 * layout params; it downloads the sticker.
 */
object StickerSave : Feature {
    override val id = "sticker"

    private const val TUX_TEXT = "com.bytedance.tux.input.TuxTextView"
    private const val URL_MODEL = "com.ss.android.ugc.aweme.base.model.UrlModel"
    private const val TAG_KEY = 0x52494241 // "RIBA"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val sheet = env.target.anchor("sticker.sheet")?.let(env::findClass)
        val tuxText = env.findClass(TUX_TEXT)
        val urlModel = env.findClass(URL_MODEL)
        if (sheet == null || tuxText == null || urlModel == null) {
            Diary.w(id, "no sticker sheet anchor")
            return false
        }
        // TikTok's buttons on the sheet: fields of a TuxTextView subclass (TuxButton).
        val buttons = sheet.declaredFields.filter { !Modifier.isStatic(it.modifiers) && it.type != tuxText && tuxText.isAssignableFrom(it.type) }
            .onEach { it.isAccessible = true }
        val bind = sheet.declaredMethods.firstOrNull { m ->
            m.parameterTypes.isNotEmpty() && m.parameterTypes[0].declaredFields.any { it.type == urlModel }
        }
        if (buttons.isEmpty() || bind == null) {
            Diary.w(id, "sticker sheet has no buttons or bind")
            return false
        }
        return Hooks.after(bind) { call ->
            val view = call.thisObject as? ViewGroup ?: return@after
            val model = call.args[0] ?: return@after
            runCatching { addDownload(view, model, buttons.mapNotNull { it.get(view) as? TextView }, urlModel) }
                .onFailure { Diary.e(id, "could not add the button", it) }
        } != null
    }

    private fun addDownload(sheet: ViewGroup, model: Any, buttons: List<TextView>, urlModel: Class<*>) {
        if (sheet.getTag(TAG_KEY) != null) return
        val urls = (Reflect.call(Reflect.fieldOfType(model, urlModel)?.get(model), "getUrlList") as? List<*>)
            .orEmpty().filterIsInstance<String>().filter { it.startsWith("http") }
        if (urls.isEmpty()) return
        // Save: of TikTok's buttons, the one that comes last in its row (it may only be
        // made visible after bind, once TikTok knows whether the sticker is saved).
        val save = buttons.maxByOrNull { (it.parent as? ViewGroup)?.indexOfChild(it) ?: -1 } ?: return
        val row = save.parent as? ViewGroup ?: return
        val context = save.context
        val twin = save.javaClass.getConstructor(Context::class.java).newInstance(context) as TextView
        variantOf(model, save.text)?.let { v ->
            runCatching { save.javaClass.getMethod("setButtonVariant", Int::class.javaPrimitiveType).invoke(twin, v) }
        }
        twin.text = Strings.of(context.resources).stickerDownloadShort
        twin.setOnClickListener {
            Saver.saveUrls(context, urls, "sticker_${System.currentTimeMillis()}", Saver.Kind.IMAGE)
        }
        val params = save.layoutParams
        val copy = when (params) {
            is LinearLayout.LayoutParams -> LinearLayout.LayoutParams(params)
            is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(params)
            else -> ViewGroup.LayoutParams(params)
        }
        row.addView(twin, row.indexOfChild(save) + 1, copy)
        sheet.setTag(TAG_KEY, true)
        Diary.i(id, "download button added next to '${save.text}'")
    }

    /**
     * The TUX variant TikTok gave Save, from the sheet model: each button is
     * described by an object holding its text and its variant (the one int in it).
     */
    private fun variantOf(model: Any, text: CharSequence?): Int? {
        for (f in model.javaClass.declaredFields) {
            f.isAccessible = true
            val spec = f.get(model) ?: continue
            val fields = spec.javaClass.declaredFields.onEach { it.isAccessible = true }
            val label = fields.firstOrNull { CharSequence::class.java.isAssignableFrom(it.type) }?.get(spec) as? CharSequence ?: continue
            if (label.toString() != text?.toString()) continue
            return fields.firstOrNull { it.type == Int::class.javaPrimitiveType }?.getInt(spec)
        }
        return null
    }
}
