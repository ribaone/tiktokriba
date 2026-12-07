package app.riba.hook

import java.lang.reflect.Member
import java.lang.reflect.Method

/** The four calls libriba.so registers in JNI_OnLoad. Nothing else is native. */
internal object NativeBridge {
    @JvmStatic external fun hook(target: Member, hooker: Any, callback: Method): Any?
    @JvmStatic external fun unhook(target: Member): Boolean
    @JvmStatic external fun deoptimize(target: Member): Boolean
    @JvmStatic external fun isReady(): Boolean
}
