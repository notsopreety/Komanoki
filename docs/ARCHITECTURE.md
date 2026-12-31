# How it works

| Module | What is in it |
| --- | --- |
| `:app` | The Compose UI, the Room database, image loading, downloads |
| `:source` | Built-in sources and shared networking |
| `:baselineprofile` | Records the startup profile |

## Sources

`source/Catalog.kt` is the one interface the app reads from. Two adapters implement it:
`BuiltinCatalog` for the sources in `:source`, `ParserCatalog` for the kotatsu parser library.
`Catalogs` merges both lists, drops duplicates, and remembers which ones are switched on.
`ParserContext` gives parsers their network client, bitmaps and a hidden browser for the sites that
need JavaScript.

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

## Downloads

The queue is a database table. `DownloadWorker` takes one chapter at a time, so a restart continues
where it stopped. Files live in the app's external folder under `downloads/<title>/<chapter>/` and
disappear when the app is uninstalled. Export to CBZ to keep them.
