<p align="center"><img src="art/banner.png" alt="Komanoki. Every panel is a leaf." width="100%"></p>

<p align="center">
  <a href="https://github.com/notsopreety/Komanoki/releases/latest"><b>Download</b></a> ·
  <a href="docs/GUIDE.md">Guide</a> ·
  <a href="docs/ARCHITECTURE.md">How it works</a> ·
  <a href="CHANGELOG.md">Changes</a>
</p>

# Komanoki

**Komanoki** (コマの木) joins *koma*, a manga panel, with *no ki*, "tree of". Every panel is a leaf,
every series a branch, and your library is the tree that grows as you read. Sit down, pick a branch,
and continue where you left off.

It is a free reader for manga, manhwa, manhua and novels on Android 8.0 and up, built with Jetpack Compose and
Material 3 Expressive.

<p align="center">
  <img src="docs/images/library.png" alt="Library with unread counts" width="19%">
  <img src="docs/images/details.png" alt="A title, tinted from its cover" width="19%">
  <img src="docs/images/reader.png" alt="Manga reader with controls" width="19%">
  <img src="docs/images/novel.png" alt="Novel reader" width="19%">
  <img src="docs/images/you.png" alt="Your page, dark theme" width="19%">
  <br><br>
  <img src="docs/images/tablet.png" alt="Library and title side by side on a tablet" width="97%">
</p>

<p align="center"><sub>The titles in these pictures are invented and drawn by a script.</sub></p>

## What it does

**Reads without stopping**
- The next chapter joins the end of this one before you get there.
- Long strip, left to right or right to left. Auto picks from the genre.
- Two-page spreads on wide windows, self-scrolling, dimming, and warm, grey or inverted pages.
- Your place survives rotation, folding and the app being closed.
- Each title in a window of its own, if you like, and zoom buttons for one hand.
- Your own 3 × 3 tap grid, page overview, page bookmarks, hidden credit pages and help for e-ink screens.

**Copes with slow internet**
- Pages appear from the top while they are still arriving.
- A dropped connection resumes in the middle of a page. Nothing is fetched twice.
- The page you are looking at always goes first. How far ahead it loads follows your measured speed.
- The slider shows what is already loaded, like the bar under a video.
- Optional data saver with smaller images.

**Reads novels too**
- Fonts, sizes, paper colours, and your own word swaps for names that change with every translator.
- Narration with the current sentence highlighted, and translation in place.
- Opens EPUB and plain text files, and makes EPUBs or text files from saved chapters.
- Self-scrolling, bookmarks, quotes, and search inside a book.
- Browse and download from OPDS catalogues: Calibre, Kavita, Komga or Project Gutenberg.

**Takes extensions**
- Add a Mihon or Tachiyomi store or an LNReader plugin list, and install the sources you want.
- Code runs only if it is signed by a store you added, or if you allowed it yourself.

**Works offline**
- Save the next 5, the next 25, all unread or every chapter.
- The queue survives restarts, can be paused, and can wait for Wi-Fi.
- Export saved chapters as CBZ, or keep a copy of each in a folder of yours.
- Open your own CBZ, ZIP, PDF and EPUB files, or watch a folder for them.

**Helps you find the next one**
- 778 sources in many languages, with the ones that passed our last test marked. Search the ones you use all at once.
- Genres list what the source itself files under them, from one source or from all of yours.
- Charts, new finds and "not interested", which the suggestions remember.
- Links to a title on a source's website open in the app.
- Sources get fixes by themselves between app versions, signed with Komanoki's own key.
- Filters by genre and status, or the source's own, and searches you can save.
- Move a title to another source and keep your place.
- Scores, characters, staff, themes and similar titles from AniList.
- Recommendations based on your own library.

**Fits your device**
- Colours from your wallpaper, and from each cover.
- Floating dock on phones, rail on foldables, two panes on tablets.
- Choose what sits in the dock. Shelves, notes, scores, favourites and home screen widgets.
- Reading stats with charts, and your year as a story to share.
- New-chapter notifications and a calendar of expected ones.
- Trackers: AniList, MyAnimeList, Kitsu, MangaUpdates, Bangumi, Shikimori, MangaBaka,
  Hardcover and ComicK. Bring a list in, or put your library on one.
- Backups on a schedule, sync through your own folder or a Kotatsu sync server, and import from Mihon,
  Tachiyomi and Kotatsu backups.
- Shows what you read on Discord, through the Discord app on your device.
- App lock, incognito for everything or one title, screenshot rules, secure DNS, proxy, and updates from inside the app.

## Install

Get the APK from [Releases](https://github.com/notsopreety/Komanoki/releases/latest) and open it.
Android asks once for permission to install from your browser or file manager.

From 0.3 on, Komanoki finds new versions itself. Version 0.2 updates to 0.3 with your library intact.
Version 0.1 was signed with a temporary key and has to be uninstalled first.

## About the sources

Sites move, close and block readers all the time. Expect many of them to fail: in our last test,
133 of 590 worked from start to finish, 60 of them in English. Those are marked *tested* in the app, and nine
of them are on from the start. Add others under **Browse**.
What was tested, and how, is in [docs/SOURCES.md](docs/SOURCES.md).

Komanoki hosts nothing and is not affiliated with any of these sites. Please support the people who
make the stories: buy the volumes and use official services where you can.

## Privacy

No account, no ads, no analytics. The app talks to:

| Who | When | What they see |
| --- | --- | --- |
| The sources you use | Browsing, reading, checking for chapters | The pages you ask for |
| AniList | Opening a title, if *Extra details* is on (default) | The title's name |
| GitHub | Checking for a new version and for source fixes, each if on (default) | That someone asked |
| Stores and plugin lists | Only ones you add | That someone asked |
| Trackers | Only ones you sign in to | Your progress and scores |
| A translation service | Only when you translate a chapter | The text of that chapter |
| News sites | Opening News, or Home with news on it | That someone asked, and the articles you see |
| wsrv.nl, or the image service you choose | Only with smaller images (off by default) | The image addresses |
| Discord | Only if you turn it on and have its app installed | What you read, unless you leave out the title. Never adult or incognito titles |
| Your voice input app | Only when you search by voice | What you say |
| Book catalogues | Only when you open one | What you browse and download |
| Telegram | Only if you set up backups through your own bot | The backup file |
| A Kotatsu sync server | Only if you sign in to one | Your library and history |

Stats, history and downloads stay on the device. Folder sync writes to the folder you choose and nowhere else. Android's own backup may include them if you use it.

## Build

You need JDK 21 and the Android SDK.

    ./gradlew :app:assembleDebug

See [CONTRIBUTING.md](CONTRIBUTING.md) for release builds, tests and the source probe.

## Licence

[GPL-3.0](LICENSE). Komanoki builds on other people's open-source work, listed in [NOTICE](NOTICE).
