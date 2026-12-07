package app.riba.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PgpTest {
    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()
    private val key = Pgp.readPublicKey(resource("release-signing.test.pub.asc"))
    private val manifest = resource("sample-manifest.json").toByteArray()
    private val signature = resource("sample-manifest.json.asc")

    @Test fun `the test key reads with its id`() = assertEquals(0x235E3109276E6E73L, key.keyId)

    @Test fun `a signature made with gpg verifies`() = assertTrue(Pgp.verify(manifest, signature, key))

    @Test fun `a changed manifest does not`() {
        val changed = String(manifest).replace("\"mandatory\":false", "\"mandatory\":true").toByteArray()
        assertFalse(Pgp.verify(changed, signature, key))
        assertFalse(Pgp.verify(manifest + '\n'.code.toByte(), signature, key))
    }

    @Test fun `garbage is no signature`() {
        assertFalse(Pgp.verify(manifest, "not a signature", key))
        assertFalse(Pgp.verify(manifest, signature.replace("A", "B"), key))
    }

    @Test fun `the built-in TEST key is the fixture`() = assertEquals(key.keyId, Pgp.readPublicKey(ReleaseKeys.TEST).keyId)
}
