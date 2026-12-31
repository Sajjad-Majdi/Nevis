package com.sm.nevis

import android.content.Context
import android.content.res.Resources
import android.telephony.TelephonyManager
import android.view.inputmethod.InputMethodManager
import java.util.Locale
import java.util.TimeZone

/** One file of the recognizer; many hold several languages. [wire] bytes travel (gzip, [sha]), [size] lie on the phone. */
class Pack(val name: String, val wire: Long, val size: Long, val sha: String, val langs: List<String>)

/** A language to speak in: its [code] in the recognizer, its [name] in itself; [early] = it still makes many mistakes. */
class Tongue(val code: String, val name: String, val early: Boolean) {
    /** What Android calls it. */
    val tag get() = when (code) {
        "ku-Kurmanji" -> "ku"; "ku-Sorani" -> "ckb"; "no-Bokmål" -> "nb"; "no-Nynorsk" -> "nn"
        "ar-Levantine", "ar-Gulf" -> "ar"; "uz-Latin-Russian" -> "uz-Latn"
        else -> code.replace('_', '-')
    }
    val rtl get() = code == "fa" || code == "he" || code == "ur" || code == "ku-Sorani" || code.startsWith("ar")
    /** Written without spaces between words. */
    val tight get() = code.substringBefore('-') in setOf("zh", "yue", "ja", "th", "lo", "km", "my")
    /** Two letters for the small mark beside the button. */
    val short get() = when (code) { "fa" -> "فا"; "ku-Sorani" -> "کو"; "ur" -> "ار"; "he" -> "עב"; else -> if (rtl) "عر" else code.take(2).uppercase(Locale.ROOT) }
    /** Its name in the language of the page. */
    fun called(l: Locale): String = Locale.forLanguageTag(tag).getDisplayName(l)
    /** All that a search may look for. */
    val words by lazy { "$name ${called(Locale.ENGLISH)} ${called(Locale("fa"))} $code".lowercase(Locale.ROOT).replace('ي', 'ی').replace('ك', 'ک') }
}

/**
 * The languages and their packs. Made and checked by tools/packs.py from the headers of the files themselves (the codes) and
 * the repository's file list at the fixed revision (sizes, SHA-256). A language in two packs belongs to the first one here,
 * unless the other one is already on the phone.
 */
object Langs {
    private const val PACKS = """
fa 35815690 40114515 88dce8f9af55e337f325834222808017fe5764a35e5a8ac52375b4779808e71f fa
en-ru-uk 33400935 38257705 5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53 en,ru,uk
en-es-it-pt 32201841 36923569 7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20 en,es,it,pt
bn 35834382 40115488 acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791 bn
am 36730123 41182851 51a75b6df8bdc1b1d220015c5a9849499dfe63b8e1c59b7e9d4fa5777f6bb827 am
ar 31288180 47732701 ab77dcb6a17fd2b4b0d0ecf1534f6b1147ab28dbabcd6e5a4c4340bdd5eeb4e3 ar,ar-EG,ar-Levantine,ar-Gulf,ar-IQ,ar-MA,ar-DZ,ar-TN,ar-LY,ar-SD,ar-YE,ar-MR
be 36771925 41182431 550c75a2e67f7d9a8f9a294a30d174ea3d4e6823035ce7905581f034c406f744 be
bg-sr-hr-bs-sl-mk 36792910 41178617 5a0818f88129b4ca15a6e5684901329a056661d9b8b8025d69ac8bb242d9d189 bg,sr,sr_latn,hr,bs,sl,mk
el 35845004 40113843 d3f8672c1908d2bcc34c92ee33b32ea89deea0c0e94559b923d5b4a7f3cc2361 el
en-km 30127841 34618350 3c967ecf85208ef859f8610084df306b844f01a82f072aeda1413f960774d590 en,km
fr-de 32274593 37013290 bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226 fr,de
gu-bn-pa-si-or-as 38290793 42788832 5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d gu,bn,pa,si,or,as
he 37799563 42249722 dcda824d137c690816796803af6dfccaab82beb3a1d9387e446803b12aa2d365 he
hi-mr-ur 31845582 42916681 e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed hi-Deva,mr-Deva,ur
hu-fi-et 37774766 42240304 1a9748a89206e1dd0d34111d36e9c26e6ce81118da9258287601adcaaebca353 hu,fi,et
id-ms 31307736 37020915 5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac id,ms
ja 38764152 43302166 a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7 ja,ja-Hira,ja-Kana
ka-hy 36813389 41183471 28977ea8f4dae34968e1bc8f717dc8c34773fdbad97e5991c4fa369e22e5d73b ka,hy
kk-ky 37766858 42249763 9af0bc3bb49824d7c5e02a9f81118b19d5d8984af75479a8ab18e8e0ccc7bd12 kk,ky
ko 37771646 42241406 90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0 ko
ku 36787158 41178347 142e1985f19571e75761fecd7d40d27d67f6c21090e4245cdebbb28205b08ae8 ku-Kurmanji,ku-Sorani
lt-lv 36807639 41175992 908d833e27a77289c20ff114b9567e45836d33eb7b79af037df649906b7d6991 lt,lv
mn 36715471 41184009 4ad0c074a4996f2e7de27a96504b5967fb53dc218b1c701c7c7b34d87f50f295 mn
my 35838550 40117529 d0deec7b8c745e5f66424c3b98e745d300b0c5f881372a040216dfcbdffda7ce my
nl-sv-no-da-is-af 38278216 42774575 f3953e13b986071c11fc333ae6d9ca973fc0a67e9364fb5203e4ac7082e8d234 nl,sv,no-Bokmål,no-Nynorsk,da,is,af
pl-cs-sk 31813763 39697123 66ecf9a7b787e9dc77e8b1eb56357e38f309101ea8c531825b34961f8da891fd pl,cs,sk
ro-sq 36809390 41175750 3ded1e7a2330cf38ebabbf1521d90f91ab6f3c32fbf01be009910fc190546d91 ro,sq
ta-te-kn-ml 38749394 43324246 650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853 ta,te,kn,ml
tg 36742394 41182427 362f72d70df36b7c7dfeb78b440165d2c3035468dcb39eed0997aa371ebe2f69 tg
th-lo 36804870 41183271 0293cfe94a3a344c308365e348570427d6436f7bcc737da961d69eedc4c2b7d8 th,lo
tk 36778359 41178490 17c8a03f92f6a80f3d20536fea81b685b8fe801f7b2226c767cf0f27fb27c967 tk
tr-az 31313496 37020527 8c24de3262e4615cb0734a32be7ebf9e48eaddf60d9a9bfd4f95d16bb0691a78 tr,az
tt-ba 37754681 42248672 3417ec872ce7cd9fff0935534a01d788d05b66d5c3e1b6c84f2b46d020442052 tt,ba
uz 34192838 39151265 28593eb4d94907077162a508c3953913e25ee1ae7e1c49888812e86e4a955546 en,uz-Latn,uz-Latin-Russian,uz-Cyrl
vi 36794068 41179177 57435cb0ccc03aabd571b15fe550dcb5474f7abc75d4e7f541aaa7d5cf6d25fe vi
yue 39728127 44359429 8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e yue
zh 37248428 49852403 533cd1ccf30fc6f4e0308dfa81f80f0323bacc51a927c1850a24e7a8e176bb59 zh-Hans,zh-Hant
"""
    private const val NAMES =
        "en English|fa فارسی|ar العربية|es Español|fr Français|de Deutsch|it Italiano|pt Português|" +
        "ru Русский|uk Українська|tr Türkçe|az Azərbaycanca|ku-Sorani! کوردی (سۆرانی)|ku-Kurmanji! Kurdî (Kurmancî)|ur اردو|hi-Deva हिन्दी|" +
        "mr-Deva मराठी|bn বাংলা|gu ગુજરાતી|pa ਪੰਜਾਬੀ|or! ଓଡ଼ିଆ|as অসমীয়া|si! සිංහල|ta! தமிழ்|" +
        "te! తెలుగు|kn ಕನ್ನಡ|ml! മലയാളം|zh-Hans 简体中文|zh-Hant 繁體中文|yue 粵語|ja 日本語|ja-Hira にほんご (ひらがな)|" +
        "ja-Kana ニホンゴ (カタカナ)|ko 한국어|vi Tiếng Việt|th ไทย|lo ລາວ|km ខ្មែរ|my မြန်မာ|id Bahasa Indonesia|" +
        "ms Bahasa Melayu|nl Nederlands|af Afrikaans|sv Svenska|no-Bokmål Norsk bokmål|no-Nynorsk! Norsk nynorsk|da Dansk|is Íslenska|" +
        "fi Suomi|et Eesti|hu Magyar|pl Polski|cs Čeština|sk Slovenčina|sl Slovenščina|hr Hrvatski|" +
        "bs Bosanski|sr Српски|sr_latn Srpski|mk Македонски|bg Български|ro Română|sq Shqip|el Ελληνικά|" +
        "he! עברית|lt Lietuvių|lv Latviešu|be Беларуская|kk Қазақша|ky Кыргызча|tg Тоҷикӣ|tk Türkmençe|" +
        "tt Татарча|ba Башҡортса|uz-Latn Oʻzbekcha|uz-Cyrl Ўзбекча|uz-Latin-Russian Oʻzbekcha + русский|mn Монгол|ka ქართული|hy Հայերեն|" +
        "am! አማርኛ|ar-EG! العربية (مصر)|ar-Levantine! العربية (الشام)|ar-Gulf! العربية (الخليج)|ar-IQ! العربية (العراق)|ar-MA! العربية (المغرب)|ar-DZ! العربية (الجزائر)|ar-TN! العربية (تونس)|" +
        "ar-LY! العربية (ليبيا)|ar-SD! العربية (السودان)|ar-YE! العربية (اليمن)|ar-MR! العربية (موريتانيا)"

    val packs = PACKS.trim().lines().map { l -> l.split(' ').let { Pack(it[0], it[1].toLong(), it[2].toLong(), it[3], it[4].split(',')) } }
    val all = NAMES.split('|').map { s -> val c = s.substringBefore(' '); Tongue(c.removeSuffix("!"), s.substringAfter(' '), c.endsWith("!")) }
    private val by = all.associateBy { it.code }
    operator fun get(code: String): Tongue = by[code] ?: by.getValue("en")

    /** The pack that is fetched for a language. */
    fun pack(code: String) = packs.first { code in it.langs }

    /** The language of a phone's locale, or null when no pack has it. */
    fun of(l: Locale): String? = when (l.language) {
        "en" -> "en"
        "zh" -> if (l.script == "Hant" || l.country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
        "ckb" -> "ku-Sorani"; "ku", "kmr" -> "ku-Kurmanji"; "nb", "no" -> "no-Bokmål"; "nn" -> "no-Nynorsk"
        "iw" -> "he"; "in" -> "id"
        "uz" -> if (l.script == "Cyrl") "uz-Cyrl" else "uz-Latn"
        "hi" -> "hi-Deva"; "mr" -> "mr-Deva"
        "sr" -> if (l.script == "Latn") "sr_latn" else "sr"
        else -> all.firstOrNull { it.code == l.language }?.code
    }

    /**
     * The languages this person most likely speaks, the likeliest first. Many Iranians use their phone in English: any sign of
     * Iran or of Persian (a language or a keyboard, the SIM card, the network, the clock) puts Persian on top. No permission.
     */
    fun likely(c: Context): List<String> {
        val phone = Resources.getSystem().configuration.locales.let { l -> (0 until l.size()).map { l[it] } }
        val keys = runCatching {
            val m = c.getSystemService(InputMethodManager::class.java)
            m.enabledInputMethodList.flatMap { i -> m.getEnabledInputMethodSubtypeList(i, true).map { s -> Locale.forLanguageTag(s.languageTag.ifEmpty { @Suppress("DEPRECATION") s.locale.replace('_', '-') }) } }
        }.getOrDefault(emptyList())
        val net = runCatching { c.getSystemService(TelephonyManager::class.java).let { listOf(it.simCountryIso, it.networkCountryIso) } }.getOrDefault(emptyList())
        val said = (phone + keys).mapNotNull(::of)
        val iran = "fa" in said || net.any { it.equals("ir", true) } || TimeZone.getDefault().id == "Asia/Tehran" || phone.any { it.country == "IR" }
        return ((if (iran) listOf("fa") else emptyList()) + said + "en").distinct().take(4)
    }
}
