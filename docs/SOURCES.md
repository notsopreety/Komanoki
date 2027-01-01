# Sources

Komanoki lists 777 sources, 1,110 with the ones known to be broken, and more with adult sites. That number counts entries the app can list, not sites that work today:
they come from community-kept parsers, and sites move, close and block readers constantly.

## What was tested

On 1 January 2027, every manga source in seven languages that is not already marked as broken or as adult was
walked from its listing to the first page image, on one emulator and one home connection. English sources
that timed out were tried again with more time. **133 of 590 worked.** Other languages were not tested.

| Language | Worked | Tested |
| --- | ---: | ---: |
| English | 60 | 220 |
| Portuguese | 11 | 82 |
| Spanish | 18 | 67 |
| Indonesian | 20 | 57 |
| French | 10 | 56 |
| Turkish | 4 | 67 |
| Arabic | 10 | 41 |

**English:** AquaManga, ArvenScans, Aster Scans, AsuraComic, AsuraScans.us, AsuraScansGg, AthreaScans, Atsu.moe, Atsumaru, Chikari, CloneManga, Comic Asura, ComicK, DankeFursLesen, DeathTollScans, DemonicScans, DynastyScans, EnThunderScans, EzManga, GdScans, GenzToon, GourmetScans, Grabber, GuyaCubari, KappaBeast, KdtScans, KsGroupScans, Lagoon Scans, Lua Comic, MangaDex, Mangadotnet, MangaEclipse, MangaFire (English), MangaHere, MangaHubIO, Mangakakalot, MangaKatana, MangaRead, MangaSushi, Mangataro, Mangatellers, MangaTown, MGRead (LikeManga), Mist Scans, Mkissa, QToon (English), RackusReads, ReadOnePiece, Seinagi, SetsuScans, ShojoScans, StoneScape, Twokinds, VioletScans, Webtoons, Webtoons English, WeebCentral, Yaksha Scans, YakshaComics, ZinManga.net.

**Portuguese:** BorutoExplorer, DuoScanlators, Geass Comics, HeckScans, LeitorKamisama, Ler999, MaidScan, NinjaComics, QToon (Portuguese), Tsundoku, WolfScanBr.

**Spanish:** AnzMangasHd, ApollComics, AsiaLotuss, CerberusSeries, DatgarScanlation, MangaFire (Spanish), MangaFire Spanish (Latin), MangaOni, MangaTv, Marmota, Menudo Fansub, OlimpoScans, Platinum Lily Scan, QToon (Spanish), RagnarokScanlation, RichtoScan, Uchuujin Mangas, Webtoons Spanish.

**Indonesian:** BacaKomik, DoujinDesu, DoujinDesu Manhwa, Ikiru, Kiryuu, KomikAPK, KomikLokal, KomikStation, Komiku, MaidId, MgKomik, NgamenKomik, Noromax, Sasangeyou, SekteKomik, ShiyuraSub, Thrive, Voratoon, Webtoons Indonesia, WestManga.

**French:** FmTeam, FuryoSociety, HniScantrad, LelManga, MangaFire (French), Mangas Kaï, MangaScantrad, QToon (French), ScanVf, Webtoons French.

**Turkish:** DiamondFansub, ShadowCeviri, TortugaCeviri, TrMangaOku.

**Arabic:** LekManga, LekManga.org, LekMangaCom, Like-Manga.net, LonerTranslations, Manga Swat, Manga-Starz, MangaAiLand, TeamXNovel, XsanoManga.

The others refused the connection, no longer exist, answered too slowly or listed nothing readable.
A site that refuses this connection may well accept yours, so none of them were removed.

## On from the start

MangaDex, WeebCentral, Webtoons, Mangakakalot, Atsumaru, ComicK, Comic Asura, Yaksha Scans and Aster Scans.

Everything else is one tap away in Browse. Sources marked as broken are hidden there
until you ask for them, and adult sources until you allow them in Settings.

## Novels

Eleven novel sources are built in. On the same day four worked from listing to text and are on from the start: Baka-Tsuki, WuxiaClick,
Wuxia Box and NovelFull. FreeWebNovel, Wuxiaworld, NovelCool, MVLEMPYR, Novel Bin, NovelBuddy and NovelFire
refused or did not answer, and are off.

## Extensions and plugins

Komanoki ships without a store. We tried a few extensions from a public one: Weeb Central, MangaDex and MangaFire worked,
MangaPill was refused by its site, and Asura Scans asked for a refresh of its chapter list. Of three LNReader plugins, Royal Road worked;
Novel Updates and Scribble Hub listed nothing.

To repeat the test, see [CONTRIBUTING.md](../CONTRIBUTING.md).

## Fixes between app versions

Most sources come from [kotatsu-parsers-redo](https://github.com/Kotatsu-Redo/kotatsu-parsers-redo). Komanoki
can replace the copy it was built with by a newer one, without a new app version:

1. The maintainer runs the *Publish sources* workflow with the full id of a commit of that library.
2. The workflow tests and builds it, signs it with Komanoki's source key and uploads it to the release called `sources`.
3. The app looks there now and then. It takes an update only if the signature and checksum are right and it fits the app.
4. If the new sources crash the app, it goes back to the ones it was built with and never loads that version again.

What is published runs on every phone that has *Keep sources working* on, so read the changes of the library since
the last published commit first. The private key is the repository secret `SOURCES_SIGNING_KEY`; the public
half is `komanoki.sourcesKey` in `gradle.properties`. A fork needs a pair of its own.
