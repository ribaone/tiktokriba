package app.riba.patcher

import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig
import java.io.File
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate

/**
 * Signs (and zip-aligns) the result. The same key must sign every release, or
 * Android refuses to update one TikTok Riba with the next; so the keystore is
 * made once and kept, outside git.
 */
class Signer(private val keystore: File, private val password: String) {
    private val alias = "riba"

    fun sign(unsigned: File, out: File, minSdk: Int) {
        ensureKeystore()
        val ks = KeyStore.getInstance("PKCS12").apply { keystore.inputStream().use { load(it, password.toCharArray()) } }
        val key = ks.getKey(alias, password.toCharArray()) as PrivateKey
        val chain = ks.getCertificateChain(alias).map { it as X509Certificate }
        ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder("RIBA", KeyConfig.Jca(key), chain).build()))
            .setInputApk(unsigned)
            .setOutputApk(out)
            .setMinSdkVersion(minSdk)
            .setV1SigningEnabled(minSdk < 24)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setOtherSignersSignaturesPreserved(false)
            .build()
            .sign()
    }

    private fun ensureKeystore() {
        if (keystore.exists()) return
        keystore.parentFile?.mkdirs()
        Say.info("no keystore yet, creating ${keystore.path}; keep it, every update needs the same key")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val process = ProcessBuilder(
            keytool, "-genkeypair", "-noprompt",
            "-keystore", keystore.path, "-storetype", "PKCS12",
            "-storepass", password, "-keypass", password,
            "-alias", alias, "-keyalg", "RSA", "-keysize", "4096", "-validity", "10000",
            "-dname", "CN=TikTok Riba",
        ).inheritIO().start()
        if (process.waitFor() != 0) throw PatchException("keytool could not create the keystore")
    }
}
