package app.riba.feature.region

import java.util.Locale

/** A country the mod can present to TikTok, with a real carrier of that country. */
class Country(val iso: String, val mcc: String, val mnc: String, val carrier: String) {
    /** MCC+MNC, what TelephonyManager.getSimOperator() returns. */
    val operator: String get() = mcc + mnc

    fun displayName(locale: Locale): String = Locale("", iso).getDisplayCountry(locale)

    /** The flag emoji: two regional indicator symbols. */
    val flag: String
        get() = buildString { for (c in iso) appendCodePoint(0x1F1E6 + (c - 'A')) }
}

object Countries {
    // ISO  MCC  MNC  carrier
    private const val TABLE = """
US 310 260 T-Mobile
CA 302 720 Rogers
MX 334 020 Telcel
BR 724 06 Vivo
AR 722 07 Movistar
CL 730 02 Movistar
CO 732 101 Claro
PE 716 06 Movistar
GB 234 15 Vodafone UK
IE 272 01 Vodafone IE
DE 262 01 Telekom.de
FR 208 01 Orange F
NL 204 08 KPN
BE 206 01 Proximus
LU 270 01 POST
CH 228 01 Swisscom
AT 232 01 A1
IT 222 01 TIM
ES 214 07 Movistar
PT 268 06 MEO
PL 260 03 Orange
CZ 230 01 T-Mobile CZ
SK 231 02 Telekom SK
HU 216 30 Telekom HU
RO 226 10 Orange RO
BG 284 01 A1 BG
GR 202 01 COSMOTE
RS 220 01 Yettel
HR 219 01 HT HR
SE 240 01 Telia
NO 242 01 Telenor
DK 238 01 TDC
FI 244 05 Elisa
EE 248 01 Telia EE
LV 247 01 LMT
LT 246 01 Telia LT
UA 255 03 Kyivstar
MD 259 01 Orange MD
BY 257 01 A1
RU 250 01 MTS RUS
KZ 401 01 Beeline KZ
UZ 434 05 Ucell
KG 437 01 Beeline KG
GE 282 02 MAGTI
AM 283 10 Ucom
AZ 400 01 Azercell
TR 286 01 Turkcell
IL 425 01 Partner
AE 424 02 e&
SA 420 01 STC
EG 602 01 Orange EG
MA 604 01 IAM
NG 621 30 MTN NG
ZA 655 01 Vodacom
KE 639 02 Safaricom
JP 440 10 NTT DOCOMO
KR 450 05 SKTelecom
TW 466 92 Chunghwa
HK 454 00 csl
SG 525 01 SingTel
MY 502 12 Maxis
TH 520 03 AIS
VN 452 04 Viettel
PH 515 02 Globe
ID 510 10 Telkomsel
PK 410 01 Jazz
BD 470 01 Grameenphone
AU 505 01 Telstra
NZ 530 01 One NZ
"""

    val all: List<Country> by lazy {
        TABLE.lineSequence().map(String::trim).filter(String::isNotEmpty).map { line ->
            val (iso, mcc, mnc, carrier) = line.split(' ', limit = 4)
            Country(iso, mcc, mnc, carrier)
        }.toList()
    }

    fun byIso(iso: String): Country? = all.firstOrNull { it.iso.equals(iso, ignoreCase = true) }
}
