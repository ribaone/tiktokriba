package app.riba.core

import app.riba.BuildConfig

/**
 * The public halves of the keys that sign releases (OpenPGP, RSA). The mod trusts
 * an update only if its manifest is signed by the key for this build: dev builds
 * the TEST key (its private half is in the server repo's test fixtures), release
 * builds the real one. Without a real key a release build shows no updates.
 */
object ReleaseKeys {
    /** "TikTok Riba releases (TEST ONLY)", 235E3109276E6E73. Never for real releases. */
    const val TEST = """
-----BEGIN PGP PUBLIC KEY BLOCK-----

mQGNBGsMQWMBDACbBAHZZDHbew/gVGOKSTnxNFoHIQzZiuLjojXPNeGzfW1vjUQO
6ewT63De4sypp+b93tOMDQx2yP2B7XQR5Y4viBatsnYS53XHR0xtMriaAaeuMJNH
qjlY2YA4leGMxJXRZv2yHq/1cKvEBvLN/5YKgZPxQdPX4hgpNG8qmIdT+qYvj1nm
CmPvr5FeT4edTJTGDhFcGPO8rUv/2oRbGawmSN7vHmxRytBEMfY9SS8cengslhMA
0CiujJx0X9A8VZZr1J0/KKvLstToffgqcizWOJIsc/mcR8nqFd0/CcBwODu+v6eG
X2kKKSC2NvduPe2YYel8ld4udQDAeiDR1vdQVHZ9lp6n5C0iSdNTbd3YyTI6TKEm
OO8p0QeAzr1K5nCdoUTWIjOZ6VpNe1a5Pvo1rVflVSVNOFlND10o5g4vKaYTmssY
+Dg1kNp65d4rkCazJ3IoGBJ0HTvudTaTIC3LGbqJBYF1Q4lXtZizgDoyxh2SSHy3
lcy1gBosQ81FI2kAEQEAAbQ5VGlrVG9rIFJpYmEgcmVsZWFzZXMgKFRFU1QgT05M
WSkgPHRlc3QtcmVsZWFzZXNAcmliYS5vbmU+iQHOBBMBCgA4FiEEglc5tIk2vTQ6
3UFJI14xCSdubnMFAmsMQWMCGwMFCwkIBwIGFQoJCAsCBBYCAwECHgECF4AACgkQ
I14xCSdubnNubgv9FBCMF4zQf9aVIRX2ufwBsoHnp9NfbqjRYSlLFDA/YaeNdP/J
DW/WhnSUmuZKh6o0ZdweJjLmNllBVfPKpBRU6DIcpo+9+pTscpfM+BnfB6/cDqum
Jstp3riSnbwxX4Tnx8Bw4/KRLG4gIUSBvCG0NVN/GLgBXKfLbBtPIN8e/N4GnjyO
K7I5+mtgzfe6BB99GhoCjA0/J1VejJRoTGMFrDpIPmg6FZ3vSOCL4qR+uVf87vIh
eTK43h9ZENFr7b/JsldfdvKx2GNNB2M6xSL1H8gEN14bUbChUBJZLlX8IvHjCh0l
D3RxPWe6PtWZiQmjYmrXtkow2pk9Ipfi8bXynTxhzLdqF8izPn+Au/MkQjwCWGeK
MlKxQvfLwEL9y6Ry9a7F6aGgUSF39u7SzZHZUvfhCG+GT78jCN7A/IkVIyQ/zA8m
FBt5ux+nLYS/GuMDQRqO1Icbmv2u9beFbm8DsOIk3sKfSRshrL1ArrDqxAv7WWfb
XdRLTlEFq3HbZN08
=lzn+
-----END PGP PUBLIC KEY BLOCK-----
"""

    /** The real release key, from mod/release-signing.pub.asc at build time (tools/release.sh keys makes it). */
    val RELEASE: String? = BuildConfig.RELEASE_KEY.ifEmpty { null }

    val current: String? get() = if (BuildConfig.DEV) TEST else RELEASE
}
