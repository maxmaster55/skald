/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Site tables generated from lnreader-plugins 'multisrc/*/sources.json' (MIT).
// The generator read a local plugin checkout and is not kept; edit entries here.

package com.skald.data.source.html

import com.skald.data.source.SiteConfig

/** 6 sites served by the `fictioneer` template. */
val FICTIONEER_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "daoistquest", name = "Daoist Quest", baseUrl = "https://daoist.quest", lang = "English", options = mapOf("browsePage" to "collection/novels")),
    SiteConfig(id = "novelib", name = "NovelLib", baseUrl = "https://novelib.com", lang = "English", options = mapOf("browsePage" to "browse")),
    SiteConfig(id = "lilyonthevalley", name = "Lily on the Valley", baseUrl = "https://lilyonthevalley.com", lang = "English", options = mapOf("browsePage" to "stories")),
    SiteConfig(id = "penguinsquad", name = "Penguin Squad", baseUrl = "https://penguin-squad.com", lang = "English", options = mapOf("browsePage" to "novels")),
    SiteConfig(id = "prizmatranslation", name = "Prizma", baseUrl = "https://prizmatranslation.com", lang = "English", options = mapOf("browsePage" to "home/all-novels")),
    SiteConfig(id = "cherrymistcafe", name = "Cherry Mist Cafe", baseUrl = "https://cherrymist.cafe/", lang = "English", options = mapOf("browsePage" to "stories"))
)

/** 2 sites served by the `hotnovelpub` template. */
val HOTNOVELPUB_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "hotnovelpub", name = "HotNovelPub", baseUrl = "https://hotnovelpub.com", lang = "English"),
    SiteConfig(id = "eznovels", name = "EzNovels", baseUrl = "https://eznovels.com", lang = "ru")
)

/** 2 sites served by the `ifreedom` template. */
val IFREEDOM_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "ifreedom", name = "Свободный Мир Ранобэ", baseUrl = "https://ifreedom.su", lang = "English"),
    SiteConfig(id = "bookhamster", name = "Bookhamster", baseUrl = "https://bookhamster.ru", lang = "English")
)

/** 28 sites served by the `lightnovelwp` template. */
val LIGHTNOVELWP_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "lightnovelfr", name = "Ligh Novel FR", baseUrl = "https://lightnovelfr.com/", lang = "French", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "kolnovel", name = "Kol Novel", baseUrl = "https://kolnovel.com/", lang = "Arabic", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "freekolnovel", name = "Free Kol Novel", baseUrl = "https://free.kolnovel.com/", lang = "Arabic", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "knoxt", name = "KnoxT", baseUrl = "https://knoxt.space/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "bacalightnovel", name = "Baca Light Novel", baseUrl = "https://bacalightnovel.co/", lang = "Indonesian", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "daotranslate", name = "DaoTranslate", baseUrl = "https://daotranslate.com/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "novelsparadise", name = "Novels Paradise", baseUrl = "https://novelsparadise.site/", lang = "Arabic", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "universalnovel", name = "Universal Novel", baseUrl = "https://universalnovel.com/", lang = "English", options = mapOf("reverseChapters" to "false")),
    SiteConfig(id = "noveltr", name = "NovelTR", baseUrl = "https://noveltr.com/", lang = "Turkish"),
    SiteConfig(id = "noblemtl", name = "NobleMTL", baseUrl = "https://noblemtl.com/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "novelsknight", name = "NovelsKnight", baseUrl = "https://novelsknight.punchmanga.online/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "centralnovel", name = "Central Novel", baseUrl = "https://centralnovel.com/", lang = "Portuguese", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "whitemoonlightnovels", name = "White Moonlight Novels", baseUrl = "https://whitemoonlightnovels.com/", lang = "English", options = mapOf("reverseChapters" to "false")),
    SiteConfig(id = "sektenovel", name = "Sekte Novel", baseUrl = "https://sektenovel.web.id/", lang = "Indonesian", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "systemtranslation", name = "System Translation", baseUrl = "https://systemtranslation.com/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "lightnovelbrasil", name = "Light Novel Brasil", baseUrl = "https://lightnovelbrasil.com/", lang = "Portuguese", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "ippotranslations", name = "Ippotranslations", baseUrl = "https://ippotranslations.com/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "requiemtls", name = "Requiem Translations", baseUrl = "https://requiemtls.com/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "arcane", name = "Arcane Translations", baseUrl = "https://arcanetranslations.com/", lang = "English", options = mapOf("hasLocked" to "true", "reverseChapters" to "true")),
    SiteConfig(id = "namevt", name = "Namevt", baseUrl = "https://namevt.com/", lang = "Turkish", options = mapOf("reverseChapters" to "true", "seriesPath" to "seri")),
    SiteConfig(id = "kodekslibrary", name = "Kodeks Library", baseUrl = "https://www.kodekslibrary.com/", lang = "Turkish", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "vandytranslate", name = "Vandy Translate", baseUrl = "https://vandytranslate.com", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "lazygirltranslations", name = "Lazy Girl Translations", baseUrl = "https://lazygirltranslations.com", lang = "English", options = mapOf("reverseChapters" to "false")),
    SiteConfig(id = "TCSega", name = "TC & Sega", baseUrl = "https://teamchmantranslations.com", lang = "Spanish", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "transweaver", name = "Translation Weaver", baseUrl = "https://transweaver.com/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "kdtnovels", name = "KDT Novels", baseUrl = "https://kdtnovels.net/", lang = "English", options = mapOf("reverseChapters" to "true")),
    SiteConfig(id = "hyacinthbloom", name = "Hyacinth in Bloom", baseUrl = "https://hyacinthbloom.com/", lang = "English", options = mapOf("hasLocked" to "true", "reverseChapters" to "true")),
    SiteConfig(id = "blumeverse", name = "BlumeVerse", baseUrl = "https://blume-verse.com/", lang = "English", options = mapOf("hasLocked" to "true", "reverseChapters" to "true"))
)

/** 57 sites served by the `madara` template. */
val MADARA_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "lunarletters", name = "LunarLetters", baseUrl = "https://lunarletters.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "sleeptTLS", name = "SleepyTranslations", baseUrl = "https://sleepytranslations.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "1stkissnovel", name = "FirstKissNovel", baseUrl = "https://1stkissnovel.org/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "mostnovel", name = "MostNovel", baseUrl = "https://mostnovel.com/", lang = "English"),
    SiteConfig(id = "novelmultiverse", name = "NovelMultiverse", baseUrl = "https://www.novelmultiverse.com/", lang = "English"),
    SiteConfig(id = "lnheaven", name = "LightNovelHeaven", baseUrl = "https://lightnovelheaven.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "arnovel", name = "ArNovel", baseUrl = "https://ar-no.com/", lang = "Arabic", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "meionovel", name = "MeioNovel", baseUrl = "https://meionovels.com/", lang = "Indonesian", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "wbnovel", name = "WBNovel", baseUrl = "https://wbnovel.com/", lang = "Indonesian"),
    SiteConfig(id = "wuxiaworld.site", name = "WuxiaWorld.Site", baseUrl = "https://wuxiaworld.site/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "mysticalmerries", name = "MysticalSeries", baseUrl = "https://mysticalmerries.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "morenovel", name = "Vanovel", baseUrl = "https://vanovel.com/", lang = "Indonesian", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "hizomanga", name = "HizoManga", baseUrl = "https://hizomanga.net/", lang = "Arabic", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "riwyat", name = "Riwyat", baseUrl = "https://cenele.com/", lang = "Arabic", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "turkcelightnovels", name = "TurkceLightNovels", baseUrl = "https://turkcelightnovels.com/", lang = "Turkish"),
    SiteConfig(id = "sonicmtl", name = "SonicMTL", baseUrl = "https://www.sonicmtl.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "neosekaiTLS", name = "NeoSekai Translations", baseUrl = "https://www.neosekaitranslations.com/", lang = "English"),
    SiteConfig(id = "zetroTL", name = "Zetro Translation", baseUrl = "https://zetrotranslation.com/", lang = "English", options = mapOf("hasLocked" to "true")),
    SiteConfig(id = "webnoveloku", name = "WebNovelOku", baseUrl = "https://www.webnoveloku.com/", lang = "Turkish"),
    SiteConfig(id = "foxaholic", name = "Foxaholic", baseUrl = "https://www.foxaholic.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "nitromanga", name = "Nitro Manga", baseUrl = "https://nitromanga.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "panchotranslations", name = "Pancho Translations", baseUrl = "https://panchotranslations.com/", lang = "Spanish", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "salmonlatte", name = "Salmon Latte", baseUrl = "https://salmonlatte.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "asuralightnovel", name = "Srank Manga", baseUrl = "https://srankmanga.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "novel-lucky", name = "Novel Lucky", baseUrl = "https://novel-lucky.com/", lang = "Thai", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "fanstranslations", name = "Fans Translations", baseUrl = "https://fanstranslations.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "worldnovel", name = "WorldNovel", baseUrl = "https://world-novel.fr/", lang = "French", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "hiraethtranslation", name = "Hiraeth Translation", baseUrl = "https://hiraethtranslation.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "novelpdf", name = "Novel PDF", baseUrl = "https://novelpdf.xyz/", lang = "Thai", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "azora", name = "Azora", baseUrl = "https://azoramoon.com/", lang = "Arabic", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "translatinotaku", name = "TranslatinOtaku", baseUrl = "https://translatinotaku.net/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "dragontea", name = "Dragon Tea", baseUrl = "https://dragontea.ink/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "novelbookid", name = "NovelBookID", baseUrl = "https://www.novelbook.id/", lang = "Indonesian", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "wordexcerpt", name = "WordExcerpt", baseUrl = "https://wordexcerpt.com/", lang = "English"),
    SiteConfig(id = "citrusaurora", name = "Citrus Aurora", baseUrl = "https://citrusaurora.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "duskblossoms", name = "Dusk Blossoms", baseUrl = "https://duskblossoms.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "traducciones", name = "Traducciones Amistosas", baseUrl = "https://traduccionesamistosas.topmanhuas.org/", lang = "Spanish", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "pasteltales", name = "Pastel Tales", baseUrl = "https://pasteltales.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "azraznovel", name = "Araz Novel", baseUrl = "https://araznovel.com/", lang = "Turkish", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "ekitaplar", name = "E-KİTAPLAR", baseUrl = "https://e-kitaplar.com/", lang = "Turkish", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "wooksteahouse", name = "Wook's Teahouse", baseUrl = "https://wooksteahouse.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "eternalune", name = "Eternalune", baseUrl = "https://eternalune.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "fortuneeternal", name = "Fortune Eternal", baseUrl = "https://www.fortuneeternal.com", lang = "Korean", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "ragnarscans", name = "Ragnar Scans", baseUrl = "https://ragnarscans.com/", lang = "Turkish", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "readfanfic", name = "Read Fanfic", baseUrl = "https://readfanfic.com/", lang = "English"),
    SiteConfig(id = "WebNovelTraslation", name = "Web Novel Translation", baseUrl = "https://webnoveltranslations.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "Kakikata", name = "kakikata", baseUrl = "https://kakikata.com.tr/", lang = "Turkish", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "ranovel", name = "Ranovel", baseUrl = "https://ranovel.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "dragonholic", name = "Dragonholic", baseUrl = "https://dragonholic.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "etudetranslations", name = "Etude Translations", baseUrl = "https://etudetranslations.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "massnovel", name = "MassNovel", baseUrl = "https://massnovel.fr/", lang = "French", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "noicetranslations", name = "Noice Translations", baseUrl = "https://noicetranslations.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "novelninja", name = "Novel Ninja", baseUrl = "https://novelninja.xyz/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "lullobox", name = "LulloBox", baseUrl = "https://lullobox.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "boxnovel", name = "BoxNovel", baseUrl = "https://novelnice.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "novelnice", name = "Novel Nice", baseUrl = "https://novelnice.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true")),
    SiteConfig(id = "novelshort", name = "Novel Short", baseUrl = "https://novel-short.com/", lang = "English", options = mapOf("useNewChapterEndpoint" to "true"))
)

/** 6 sites served by the `mtlnovel` template. */
val MTLNOVEL_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "mtlnovel", name = "MTL Novel", baseUrl = "https://www.mtlnovels.com/", lang = "English"),
    SiteConfig(id = "mtlnovel-fr", name = "MTL Novel (FR)", baseUrl = "https://fr.mtlnovels.com/", lang = "French"),
    SiteConfig(id = "mtlnovel-es", name = "MTL Novel (ES)", baseUrl = "https://es.mtlnovels.com/", lang = "Spanish"),
    SiteConfig(id = "mtlnovel-id", name = "MTL Novel (ID)", baseUrl = "https://id.mtlnovels.com/", lang = "Indonesian"),
    SiteConfig(id = "mtlnovel-pt", name = "MTL Novel (PT)", baseUrl = "https://pt.mtlnovels.com/", lang = "Portuguese"),
    SiteConfig(id = "mtlnovel-ru", name = "MTL Novel (RU)", baseUrl = "https://ru.mtlnovels.com/", lang = "Russian")
)

/** 2 sites served by the `novelcool` template. */
val NOVELCOOL_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "novelcool", name = "NovelCool", baseUrl = "https://www.novelcool.com", lang = "English", options = mapOf("langCode" to "en")),
    SiteConfig(id = "novelcool-ru", name = "NovelCool (RU)", baseUrl = "https://ru.novelcool.com", lang = "Russian", options = mapOf("langCode" to "ru"))
)

/** 2 sites served by the `novelfire` template. */
val NOVELFIRE_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "novelfire", name = "Novel Fire", baseUrl = "https://novelfire.net/", lang = "English", options = mapOf("minorVer" to "4", "versionIncrement" to "3")),
    SiteConfig(id = "novelphoenix", name = "Novel Phoenix", baseUrl = "https://novelphoenix.com/", lang = "English", options = mapOf("versionIncrement" to "1"))
)

/** 2 sites served by the `ranobes` template. */
val RANOBES_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "ranobes", name = "Ranobes", baseUrl = "https://ranobes.top", lang = "English", options = mapOf("path" to "novels")),
    SiteConfig(id = "ranobes-ru", name = "Ranobes (RU)", baseUrl = "https://ranobes.com", lang = "Russian", options = mapOf("path" to "ranobe"))
)

/** 8 sites served by the `readnovelfull` template. */
val READNOVELFULL_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "readnovelfull", name = "ReadNovelFull", baseUrl = "https://readnovelfull.com/", lang = "English", options = mapOf("latestPage" to "novel-list/latest-release-novel", "searchPage" to "novel-list/search")),
    SiteConfig(id = "allnovel", name = "AllNovel", baseUrl = "https://novelfull.com/", lang = "English", options = mapOf("chapterListing" to "ajax-chapter-option", "latestPage" to "latest-release-novel", "searchPage" to "search")),
    SiteConfig(id = "lightnovelplus", name = "LightNovelPlus", baseUrl = "https://lightnovelplus.com/", lang = "English", options = mapOf("chapterListing" to "get_chapter_list", "chapterParam" to "bookId", "langParam" to "language", "latestPage" to "last_release", "novelListing" to "book/bookclass.html", "pageParam" to "page_num", "searchPage" to "book/search.html", "urlLangCode" to "en")),
    SiteConfig(id = "novelfull", name = "NovelFull", baseUrl = "https://novelfull.com/", lang = "English", options = mapOf("chapterListing" to "ajax-chapter-option", "latestPage" to "latest-release-novel", "searchPage" to "search")),
    SiteConfig(id = "libread", name = "Lib Read", baseUrl = "https://libread.com/", lang = "English", options = mapOf("chapterListing" to "api/chapterlist.php", "chapterParam" to "aid", "latestPage" to "sort/latest-novels", "noAjax" to "true", "pageAsPath" to "true", "postSearch" to "true", "searchKey" to "searchkey", "searchPage" to "search")),
    SiteConfig(id = "anf.net", name = "AllNovelFull", baseUrl = "https://novgo.net/", lang = "English", options = mapOf("chapterListing" to "ajax-chapter-option", "latestPage" to "latest-release-novel", "searchPage" to "search")),
    SiteConfig(id = "novelbin", name = "Novel Bin", baseUrl = "https://novelbin.com/", lang = "English", options = mapOf("latestPage" to "sort/latest", "searchPage" to "search")),
    SiteConfig(id = "FWN.com", name = "Free Web Novel", baseUrl = "https://freewebnovel.com/", lang = "English", options = mapOf("chapterListing" to "api/chapterlist.php", "chapterParam" to "aid", "latestPage" to "sort/latest-release", "noAjax" to "true", "pageAsPath" to "true", "postSearch" to "false", "searchPage" to "search"))
)

/** 5 sites served by the `readwn` template. */
val READWN_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "wuxiap", name = "Wuxiabox", baseUrl = "https://www.wuxiabox.com", lang = "English"),
    SiteConfig(id = "ltnovel", name = "Ltnovel", baseUrl = "https://www.ltnovels.com", lang = "English"),
    SiteConfig(id = "wuxiamtl", name = "Fans MTL", baseUrl = "https://www.fanmtl.com", lang = "English"),
    SiteConfig(id = "fannovel", name = "FanNovel", baseUrl = "https://www.fanmtl.com", lang = "English"),
    SiteConfig(id = "wuxiaspace", name = "Wuxia Space", baseUrl = "https://www.wuxiaspot.com", lang = "English")
)

/** 3 sites served by the `rulate` template. */
val RULATE_SITES: List<SiteConfig> = listOf(
    SiteConfig(id = "rulate-api", name = "Rulate", baseUrl = "https://tl.rulate.ru", lang = "English"),
    SiteConfig(id = "erolate-api", name = "Erolate", baseUrl = "https://erolate.com", lang = "English"),
    SiteConfig(id = "bllate-api", name = "Bllate", baseUrl = "https://bllate.org", lang = "English")
)

/** 0 sites served by the `webnovelworld` template. */
val WEBNOVELWORLD_SITES: List<SiteConfig> = listOf(

)
