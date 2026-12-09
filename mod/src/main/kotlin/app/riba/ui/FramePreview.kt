package app.riba.ui

import android.content.Context
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import app.riba.Riba
import app.riba.core.Account
import app.riba.feature.server.AvatarFrames
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.Profiles

/**
 * Your own avatar with a frame around it, as others see it: the avatar
 * [sizePx] wide in the middle, the frame AvatarFrames.SCALE times that around
 * it (an animated frame plays). [own] false: a grey disc instead of the
 * avatar, for a small picture of the frame alone.
 */
class FramePreview(context: Context, private val sizePx: Int, background: Int, own: Boolean = true) : FrameLayout(context) {
    private val frame = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private var url: String? = null

    init {
        val side = (sizePx * AvatarFrames.SCALE).toInt()
        val avatar = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            this.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(background)
            }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
        }
        addView(avatar, LayoutParams(sizePx, sizePx, Gravity.CENTER))
        addView(frame, LayoutParams(side, side, Gravity.CENTER))
        if (own) Account.avatarUrls(Riba.env).lastOrNull()?.let { address ->
            ProfileBadge.Icons.load(address) { bitmap -> if (bitmap != null) avatar.setImageBitmap(bitmap) }
        }
    }

    /** Shows [item] around the avatar, or none. */
    fun show(item: Profiles.Badge?) {
        val address = item?.iconUrl
        url = address
        if (address == null) {
            frame.setImageDrawable(null)
            return
        }
        AvatarFrames.picture(address) { shared ->
            if (url == address) frame.setImageDrawable(shared?.piece())
        }
    }
}
