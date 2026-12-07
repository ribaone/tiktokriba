package app.riba.core

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec

/**
 * Checks a detached OpenPGP signature (RFC 4880 / 9580, version 4, RSA) over some
 * bytes, with nothing but the platform's own crypto, so it works on every
 * Android the mod runs on (Ed25519 only arrived in Android 13; RSA is always there).
 *
 * An OpenPGP v4 signature over data D is RSA over H(D || hashed part || 0x04 0xFF
 * || length of the hashed part), where the hashed part runs from the signature's
 * version byte to the end of its hashed subpackets. `SHA256withRSA` hashes whatever
 * it is fed and checks PKCS#1 v1.5, which is what OpenPGP RSA signatures are, so
 * feeding it those three pieces in order is the whole check.
 *
 * No Android classes in here: it is tested on the JVM.
 */
object Pgp {
    class Key(val keyId: Long, internal val publicKey: java.security.PublicKey)

    /** The RSA public key in an ASCII-armoured OpenPGP public key block. */
    fun readPublicKey(armored: String): Key {
        val packets = packets(dearmor(armored, "PUBLIC KEY BLOCK"))
        val (_, body) = packets.firstOrNull { it.first == 6 } ?: error("no public key packet")
        require(body[0].toInt() == 4) { "only version 4 keys" }
        require(body[5].toInt() and 0xFF == 1 || body[5].toInt() and 0xFF == 2 || body[5].toInt() and 0xFF == 3) { "only RSA keys" }
        var at = 6
        val (n, afterN) = mpi(body, at)
        at = afterN
        val (e, _) = mpi(body, at)
        val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
        return Key(keyId(body), key)
    }

    /** Whether [armoredSignature] is a valid signature by [key] over exactly [data]. */
    fun verify(data: ByteArray, armoredSignature: String, key: Key): Boolean = runCatching {
        val (_, sig) = packets(dearmor(armoredSignature, "SIGNATURE")).firstOrNull { it.first == 2 } ?: return false
        if (sig[0].toInt() != 4) return false
        val type = sig[1].toInt() and 0xFF
        if (type != 0x00 && type != 0x01) return false // binary or text document
        if (sig[2].toInt() and 0xFF !in 1..3) return false // RSA
        val algorithm = when (sig[3].toInt() and 0xFF) {
            8 -> "SHA256withRSA"
            9 -> "SHA384withRSA"
            10 -> "SHA512withRSA"
            11 -> "SHA224withRSA"
            else -> return false
        }
        val hashedLength = u16(sig, 4)
        val hashedEnd = 6 + hashedLength
        val unhashedLength = u16(sig, hashedEnd)
        var at = hashedEnd + 2 + unhashedLength
        val issuer = issuer(sig, 6, hashedEnd) ?: issuer(sig, hashedEnd + 2, hashedEnd + 2 + unhashedLength)
        if (issuer != null && issuer != key.keyId) return false
        at += 2 // the hash's first two bytes, a quick check only
        val (value, _) = mpi(sig, at)
        val hashed = sig.copyOfRange(0, hashedEnd)
        val trailer = byteArrayOf(4, 0xFF.toByte()) + be32(hashed.size)
        val check = Signature.getInstance(algorithm)
        check.initVerify(key.publicKey)
        check.update(if (type == 0x01) canonicalText(data) else data)
        check.update(hashed)
        check.update(trailer)
        check.verify(unsigned(value, (key.publicKey as java.security.interfaces.RSAPublicKey).modulus.bitLength()))
    }.getOrDefault(false)

    // --- ASCII armour and packets ---

    private fun dearmor(text: String, kind: String): ByteArray {
        val lines = text.replace("\r", "").lines().map { it.trim() }
        val begin = lines.indexOfFirst { it == "-----BEGIN PGP $kind-----" }
        val end = lines.indexOfFirst { it == "-----END PGP $kind-----" }
        require(begin >= 0 && end > begin) { "not an armoured $kind" }
        var body = lines.subList(begin + 1, end)
        // Headers ("Comment: ...") end at the first empty line.
        val blank = body.indexOfFirst { it.isEmpty() }
        if (blank >= 0 && body.take(blank).all { it.contains(": ") }) body = body.drop(blank + 1)
        val base64 = body.filter { it.isNotEmpty() && !it.startsWith("=") }.joinToString("")
        return base64Decode(base64)
    }

    /** (tag, body) of each packet, old or new format headers. */
    private fun packets(bytes: ByteArray): List<Pair<Int, ByteArray>> {
        val out = mutableListOf<Pair<Int, ByteArray>>()
        var at = 0
        while (at < bytes.size) {
            val head = bytes[at].toInt() and 0xFF
            require(head and 0x80 != 0) { "bad packet header" }
            at++
            val tag: Int
            val length: Int
            if (head and 0x40 != 0) {
                tag = head and 0x3F
                val first = bytes[at].toInt() and 0xFF
                when {
                    first < 192 -> { length = first; at += 1 }
                    first < 224 -> { length = ((first - 192) shl 8) + (bytes[at + 1].toInt() and 0xFF) + 192; at += 2 }
                    first == 255 -> { length = be32read(bytes, at + 1); at += 5 }
                    else -> error("partial lengths are not supported")
                }
            } else {
                tag = (head shr 2) and 0x0F
                when (head and 3) {
                    0 -> { length = bytes[at].toInt() and 0xFF; at += 1 }
                    1 -> { length = u16(bytes, at); at += 2 }
                    2 -> { length = be32read(bytes, at); at += 4 }
                    else -> { length = bytes.size - at }
                }
            }
            out += tag to bytes.copyOfRange(at, at + length)
            at += length
        }
        return out
    }

    /** The issuer key id from subpackets in [from, to) (subpacket 16), if any. */
    private fun issuer(sig: ByteArray, from: Int, to: Int): Long? {
        var at = from
        while (at < to) {
            val first = sig[at].toInt() and 0xFF
            val length: Int
            when {
                first < 192 -> { length = first; at += 1 }
                first < 255 -> { length = ((first - 192) shl 8) + (sig[at + 1].toInt() and 0xFF) + 192; at += 2 }
                else -> { length = be32read(sig, at + 1); at += 5 }
            }
            val type = sig[at].toInt() and 0x7F
            if (type == 16 && length == 9) return BigInteger(1, sig.copyOfRange(at + 1, at + 9)).toLong()
            if (type == 33 && length == 22) return BigInteger(1, sig.copyOfRange(at + 14, at + 22)).toLong() // v4 fingerprint's last 8 bytes
            at += length
        }
        return null
    }

    /** A v4 key's id: the last 64 bits of SHA-1 over 0x99, the body's length and the body. */
    private fun keyId(body: ByteArray): Long {
        val sha1 = java.security.MessageDigest.getInstance("SHA-1")
        sha1.update(0x99.toByte())
        sha1.update(byteArrayOf((body.size shr 8).toByte(), body.size.toByte()))
        sha1.update(body)
        val digest = sha1.digest()
        return BigInteger(1, digest.copyOfRange(12, 20)).toLong()
    }

    private fun mpi(bytes: ByteArray, at: Int): Pair<BigInteger, Int> {
        val bits = u16(bytes, at)
        val length = (bits + 7) / 8
        return BigInteger(1, bytes.copyOfRange(at + 2, at + 2 + length)) to at + 2 + length
    }

    /** The signature value padded to the modulus length, as RSA expects. */
    private fun unsigned(value: BigInteger, bits: Int): ByteArray {
        val size = (bits + 7) / 8
        val raw = value.toByteArray().let { if (it.size > size) it.copyOfRange(it.size - size, it.size) else it }
        return ByteArray(size - raw.size) + raw
    }

    /** OpenPGP text signatures hash lines ending in CR LF. */
    private fun canonicalText(data: ByteArray): ByteArray {
        val text = String(data, Charsets.UTF_8).replace("\r\n", "\n").replace("\n", "\r\n")
        return text.toByteArray(Charsets.UTF_8)
    }

    private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
    private fun be32read(b: ByteArray, at: Int) =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
    private fun be32(n: Int) = byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte())

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** Standard base64 (android.util.Base64 is not on the JVM, java.util.Base64 not before Android 8). */
    private fun base64Decode(text: String): ByteArray {
        val out = ByteArrayOutputStream(text.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (c in text) {
            if (c == '=') break
            val v = ALPHABET.indexOf(c)
            require(v >= 0) { "bad base64" }
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
