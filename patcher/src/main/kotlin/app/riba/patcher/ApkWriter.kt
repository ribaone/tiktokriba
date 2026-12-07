package app.riba.patcher

import org.apache.commons.compress.archivers.zip.Zip64Mode
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File
import java.util.zip.CRC32

/**
 * Writes the base apk with a set of changes. Untouched entries are copied raw,
 * still compressed exactly as they arrived; TikTok's resource table and its
 * 50-odd dex files are never decompressed or rebuilt.
 */
class ApkEdits {
    /** Entries whose bytes change; each keeps its original compression method. */
    val replace = LinkedHashMap<String, ByteArray>()

    /** New entries and whether to deflate them. */
    val add = LinkedHashMap<String, Pair<ByteArray, Boolean>>()

    /** Entries to leave out, such as the old signature. */
    var drop: (String) -> Boolean = { false }
}

object ApkWriter {
    fun write(base: File, edits: ApkEdits, out: File) {
        val unused = edits.replace.keys.toMutableSet()
        ZipFile.builder().setFile(base).get().use { zip ->
            ZipArchiveOutputStream(out).use { zos ->
                zos.setUseZip64(Zip64Mode.AsNeeded)
                for (entry in zip.entriesInPhysicalOrder) {
                    val name = entry.name
                    if (edits.drop(name)) continue
                    val bytes = edits.replace[name]
                    if (bytes != null) {
                        unused -= name
                        put(zos, name, bytes, deflate = entry.method != ZipArchiveEntry.STORED)
                    } else {
                        zos.addRawArchiveEntry(entry, zip.getRawInputStream(entry))
                    }
                }
                for ((name, value) in edits.add) {
                    if (zip.getEntry(name) != null) throw PatchException("$name is already in the apk")
                    put(zos, name, value.first, value.second)
                }
            }
        }
        if (unused.isNotEmpty()) throw PatchException("not in the apk: ${unused.joinToString()}")
    }

    private fun put(zos: ZipArchiveOutputStream, name: String, bytes: ByteArray, deflate: Boolean) {
        val entry = ZipArchiveEntry(name)
        if (deflate) {
            entry.method = ZipArchiveEntry.DEFLATED
        } else {
            entry.method = ZipArchiveEntry.STORED
            entry.size = bytes.size.toLong()
            entry.compressedSize = bytes.size.toLong()
            entry.crc = CRC32().apply { update(bytes) }.value
        }
        entry.time = 315532800000L // 1980-01-01, as reproducible builds do
        zos.putArchiveEntry(entry)
        zos.write(bytes)
        zos.closeArchiveEntry()
    }
}
