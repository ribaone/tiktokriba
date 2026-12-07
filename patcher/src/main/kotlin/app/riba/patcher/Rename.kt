package app.riba.patcher

/**
 * Gives the app another package name, so it installs beside the official
 * TikTok instead of over it.
 *
 * Android refuses two apps that declare the same content provider authority or
 * the same permission, so besides <manifest package> those are renamed too:
 * a name under the old package keeps its tail ("com.zhiliaoapp.musically.fileprovider"
 * becomes "<new>.fileprovider"), anything else is put under the new package.
 * Task affinities under the old package follow, so the two apps never share
 * a task. Class names are never touched: the code is still TikTok's.
 *
 * What TikTok's code still asks for by the old names is answered at runtime
 * by the mod (feature/alias): the mapping made here is written to
 * assets/riba/target.properties for it.
 */
class Rename(private val from: String, private val to: String) {
    /** Old name to new name, for every authority and permission that changed. */
    val authorities = linkedMapOf<String, String>()
    val permissions = linkedMapOf<String, String>()

    fun apply(manifest: ByteArray): ByteArray {
        val xml = Axml(manifest)
        val declaresPermission = setOf("permission", "permission-group", "permission-tree")

        // First the declarations, so their uses can follow them.
        for (a in xml.attributes) {
            val value = a.value ?: continue
            if (a.element in declaresPermission && a.resId == NAME) permissions[value] = under(value)
        }
        for (a in xml.attributes) {
            val value = a.value ?: continue
            when {
                a.element == "manifest" && a.name == "package" -> {
                    if (value != from) throw PatchException("the manifest says package $value, expected $from")
                    a.set(to)
                }
                a.element == "provider" && a.resId == AUTHORITIES -> {
                    val renamed = value.split(';').joinToString(";") { auth ->
                        under(auth).also { authorities[auth] = it }
                    }
                    a.set(renamed)
                }
                a.resId in PERMISSION_ATTRS && value in permissions -> a.set(permissions.getValue(value))
                a.resId == TASK_AFFINITY && (value == from || value.startsWith("$from.")) -> a.set(under(value))
            }
        }
        Say.info("package $from -> $to, ${authorities.size} authorities, ${permissions.size} permissions")
        return xml.toByteArray()
    }

    private fun under(name: String): String = when {
        name == from -> to
        name.startsWith("$from.") -> to + name.substring(from.length)
        else -> "$to.$name"
    }

    companion object {
        private const val NAME = 0x01010003
        private const val AUTHORITIES = 0x01010018
        private const val TASK_AFFINITY = 0x01010012
        // name (uses-permission & co), permission, readPermission, writePermission, permissionGroup
        private val PERMISSION_ATTRS = setOf(NAME, 0x01010006, 0x01010007, 0x01010008, 0x0101000a)

        private val VALID = Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+""")

        fun check(name: String) {
            if (!VALID.matches(name)) throw PatchException("'$name' is not a valid package name")
        }
    }
}
