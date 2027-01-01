# How it works

| Module | What is in it |
| --- | --- |
| `:app` | The Compose UI, the Room database, image loading, downloads |
| `:source` | Built-in sources and shared networking |
| `:baselineprofile` | Records the startup profile |

## Sources

`source/Catalog.kt` is the one interface the app reads from. `SourceCatalog` adapts anything with the Mihon source API: built-in
sources, extensions, LNReader plugins and sites added by address. `ParserCatalog` adapts the kotatsu parser
library, `LocalCatalog` files on the device. `Catalogs` merges them, drops duplicates, and remembers which are switched on.

Parsers come from `ActiveParsers`, which starts with the set compiled into the app and may swap in a newer, signed
one while running (`source/live`). Nothing else may ask the parser library directly. How updates are published is in [SOURCES.md](SOURCES.md).

## Extensions

`extension/Stores.kt` reads stores. `Extensions.kt` keeps extension packages in the app's own storage and loads
them with a class loader that looks in the extension first. Nothing is loaded unless its signature belongs to a store the
person added, or they trusted it by hand. `Plugins.kt` runs novel plugins in QuickJS, which has no
access to Android.

Extensions call into the app by name, so `source/consumer-rules.pro` keeps those packages whole. Loosening these rules
breaks extensions in release builds only; test there.

## Data

`data/Library.kt` turns what sources return into database rows. The UI only ever observes the
database, so it looks the same online and offline. Schemas are in `app/schemas`; every change to a
table needs a migration.

## A page, from site to screen

1. `ReaderViewModel.pump` picks what to load: the page on screen, then the following ones. A slow
   connection gets fewer transfers at once and a deeper buffer. Turning the page reorders the queue.
2. `Transport` fetches into a partial file. After an interruption it asks for the remaining bytes only,
   waits for the network to come back, and retries server errors with growing pauses.
3. While that runs, `ImageStore.preview` decodes the rows that have arrived.
4. The finished file goes into the disk cache. `ImageStore.band` decodes tall pages one screen at a time,
   so a 20,000 pixel strip never sits in memory whole.

`Net` measures speed over real transfers. Saved chapters skip steps 1 to 3.

## Updates of the app

`extension/Updater.kt` asks GitHub for the latest release, compares the SHA-256 it lists with the download, and hands the
file to Android, which accepts it only with the same signing key. Debug builds never update.

## Downloads

The queue is a database table. `DownloadWorker` takes one chapter at a time, so a restart continues
where it stopped. Files live in the app's external folder under `downloads/<title>/<chapter>/` and
disappear when the app is uninstalled. Export to CBZ to keep them.
