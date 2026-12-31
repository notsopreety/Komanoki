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

It is a free manga, manhwa and manhua reader for Android 8.0 and up, built with Jetpack Compose and
Material 3 Expressive.

<p align="center">
  <img src="docs/images/library.png" alt="Library with titles in progress" width="19%">
  <img src="docs/images/details.png" alt="Score, readers and facts about a title" width="19%">
  <img src="docs/images/reader.png" alt="Reader with controls" width="19%">
  <img src="docs/images/stats.png" alt="Reading stats, dark theme" width="19%">
  <img src="docs/images/about.png" alt="About page, dark theme" width="19%">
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

**Copes with slow internet**
- Pages appear from the top while they are still arriving.
- A dropped connection resumes in the middle of a page. Nothing is fetched twice.
- The page you are looking at always goes first. How far ahead it loads follows your measured speed.
- The slider shows what is already loaded, like the bar under a video.
- Optional data saver with smaller images.

**Works offline**
- Save the next 5, the next 25, all unread or every chapter.
- The queue survives restarts, can be paused, and can wait for Wi-Fi.
- Export saved chapters as CBZ.

**Helps you find the next one**
- 777 sources in many languages, with the ones that passed our last test marked. Search the ones you use all at once.
- Filters by genre and status, where the source has them.
- Scores, characters, staff, themes and similar titles from AniList.
- Recommendations based on your own library.

**Fits your device**
- Colours from your wallpaper, and from each cover.
- Bottom bar on phones, rail on foldables, two panes on tablets.
- Backup and restore, reading stats, incognito, new-chapter notifications.

## Install

Get the APK from [Releases](https://github.com/notsopreety/Komanoki/releases/latest) and open it.
Android asks once for permission to install from your browser or file manager.

Version 0.1 was signed with a temporary key. If you have it, uninstall it before installing 0.2.

## About the sources

Sites move, close and block readers all the time. Expect many of the 777 to fail: in our last test,
51 of 220 English sources worked from start to finish. Those are marked *tested* in the app, and nine
of them are on from the start. Add others under **Discover → the button next to search**.
What was tested, and how, is in [docs/SOURCES.md](docs/SOURCES.md).

Komanoki hosts nothing and is not affiliated with any of these sites. Please support the people who
make the stories: buy the volumes and use official services where you can.

## Privacy

No account, no ads, no analytics. The app talks to:

| Who | When | What they see |
| --- | --- | --- |
| The sources you use | Browsing, reading, checking for chapters | The pages you ask for |
| AniList | Opening a title, if *Extra details* is on (default) | The title's name |
| wsrv.nl | Only with *Adaptive* or *Data saver* images (off by default) | The image addresses |

Stats, history and downloads stay on the device. Android's own backup may include them if you use it.

## Build

You need JDK 21 and the Android SDK.

    ./gradlew :app:assembleDebug

See [CONTRIBUTING.md](CONTRIBUTING.md) for release builds, tests and the source probe.

## Licence

[GPL-3.0](LICENSE). Komanoki builds on other people's open-source work, listed in [NOTICE](NOTICE).
