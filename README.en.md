# QuietReader · 静读 — A Lazy Library

[简体中文](README.md) · [English](README.en.md)

<p align="center"><img src="src/quietreader/assets/quietreader.png" alt="QuietReader icon" width="128"></p>

QuietReader is an offline-first desktop reader for Windows, built with Python and PySide6. It reads local TXT, EPUB, and PDF books and includes a bookshelf, navigation, bookmarks, term notes, book-wide search, live layout controls, Focus mode, and Moyu mode. Books and reading progress stay on your computer.

## Screenshots

### Reading

![The reading view before a book has been opened](docs/screenshots/reader-empty.png)

Press `Ctrl+O` to choose a local TXT, EPUB, or PDF file, or drag a file into the window. After importing, open the book from the bookshelf.

![An open EPUB with the table of contents on the left and chapter and book progress at the bottom](docs/screenshots/reader-open.png)

Use the sidebar to switch between contents, bookmarks, and book info. QuietReader remembers whether you last expanded or collapsed the sidebar with the top bar button. Narrow windows, searches, and Focus mode can temporarily change its visibility without changing your preference.

Each bookmark shows the chapter name and your note. If the note is empty, the second line shows an excerpt from the saved location. Clicking a bookmark returns to the same passage even after you change the font size or resize the window. The bottom progress bar lets you seek within the current chapter. Whole-book progress appears to the right of the page controls. Reopening a book restores your last reading position.

Each wheel movement turns at most one page in the regular reading view and Focus mode, or one passage in either the one-line or two-line Moyu strip. Scrolling in the same direction advances at most once every 0.3 seconds. Reverse direction to go back immediately.

### Term notes

![The term “电车” is marked in the text with its note visible, and the book’s terms are listed in the sidebar](docs/screenshots/term-notes.png)

Select a word in the text, right-click, and choose **Add term note** to enter a note. You can also open **Terms** in the sidebar and click **Add**. Matching terms are marked in the text. Hover over a marked term to read its note. Use the list to filter, edit, or delete notes. Double-click a term to search for it in the book, or import terms from another book.

To link a new nickname to an existing note, select it in the text, right-click, and choose **Add as an alias to an existing term…**. Search by name, alias, or note, then double-click a result or press Enter. Both names share the same note. If you chose the wrong term, click **Undo** in the notification to remove just the new alias. Both actions work in Focus mode.

### Search within a book

![The sidebar search panel showing snippets for “电车” and the current match position](docs/screenshots/book-search.png)

In the regular reading view, press `Ctrl+F` or open **Search** in the sidebar to look for the text you type. To find all names for a term, right-click its marker in the text and choose Search, or double-click it in the terms list. The **Aliases** label shows when the search includes all names. Editing the query returns to a literal search.

Use the arrows beside the search field or press `Enter` / `Shift+Enter` to move between matches. Click a result snippet to jump to it in the text. The active match is highlighted.

### Focus mode

| Blend with the background | Hold `Alt` to adjust the window |
| --- | --- |
| ![Book text blending into a sampled dark background in Focus mode](docs/screenshots/focus-blend.png) | ![Dashed outline around the Focus mode window while Alt is held](docs/screenshots/focus-adjust.png) |

Use the desktop color picker under **Configuration → Focus & window** to sample a background color. You can also set the background opacity and text color there. Press `F10` to enter Focus mode and hide the reader controls. Hold the default adjustment key, `Alt`, to drag the window or resize it from an edge. Release the key to hide the outline, or press `Esc` to return to the regular reading view.

When the next page contains an illustration, **Image on next page** appears at the edge of the current page, even across chapters. Continuous scrolling or holding the next-page key pauses on the page with the warning. Stop scrolling for about 0.3 seconds and scroll again, or release the key and press it again to see the illustration.

![The Focus popover showing automatic sampling, trigger options, an opacity cap, and the Moyu mode button](docs/screenshots/focus-popover-auto-background.png)

The Focus popover can automatically sample the color around the window and shows the sampled color and trigger mode. Use **Desktop color picker** to select a color from the screen, or press `F8` to sample again immediately. Automatic sampling can run when entering Focus mode or moving the window, or only when triggered by its shortcut. For complex backgrounds, set an opacity cap. Slider values update during dragging, while the reading page updates once after release.

### Moyu mode

![Moyu mode reduces the book text to a one-line reading strip near the bottom of the screen](docs/screenshots/moyu-mode.png)

Open a book, click the fish icon in the reading toolbar, then choose **Enter Moyu mode** in the popover. You can also toggle it with the default `F11` shortcut. Moyu mode reduces the text to a one-line strip that appears when the pointer approaches and hides after it leaves. Scroll, or press `PageDown` / `PageUp`, to move sentence by sentence. Hold the window adjustment key (default `Alt`) and drag the strip to place it near an IDE status bar. Press `F7` to switch between one and two lines. Right-click the strip to open a menu for moving to the previous or next sentence, switching line count, or exiting. Press `F11` again to exit. These shortcuts can be changed under **Configuration → Shortcuts**.

### Bookshelf

![Bookshelf cover grid with Recently read, All books, and custom categories on the left](docs/screenshots/bookshelf.png)

Use the left pane to browse recently read books, all books, or a category. Press `Ctrl+F` on the bookshelf to search the current view by title or author. You can sort by last read, title, or reading progress, and switch between the cover grid and list views. Import books with **Add books** or by dragging local files into the window. Drag selected books onto a category to move them, or use a book's **···** menu to change its displayed title.

### Appearance and layout

![Appearance and layout popover opened from the Aa button in the reading toolbar](docs/screenshots/appearance-popover.png)

Click `Aa` in the reading toolbar to change the theme, font, font size, line height, letter spacing, paragraph spacing, or page padding. Changes take effect immediately. Select **More settings** to open the full configuration page.

### Configuration

Click the gear or press `Ctrl+,` to open Configuration. Use the left pane to switch between sections. Changes are saved automatically. **Data & storage** shows the current data directory and SQLite database path.

<details>
<summary>Show configuration screenshots</summary>

#### Appearance & language

![Theme cards and interface language choices in Appearance & language](docs/screenshots/settings-appearance.png)

Choose a reading theme and use the system language, Simplified Chinese, or English for the interface.

#### Reading & layout

![Font selector and typography sliders in Reading & layout](docs/screenshots/settings-typography.png)

Select a font and use the sliders or the plus and minus buttons to fine-tune text size, spacing, and page padding.

#### Focus & window

![Color picker, opacity, window adjustment key, and tray settings in Focus & window](docs/screenshots/settings-focus.png)

Set the Focus mode background and text colors, background opacity, and window adjustment key. This page also includes always-on-top and close-to-tray settings.

#### Shortcuts

![Global shortcut toggle and bindings for paging, chapter navigation, and Focus mode](docs/screenshots/settings-shortcuts.png)

Click a binding to record a new shortcut. With global shortcuts enabled, you can show or hide QuietReader while another app is active. Emergency exit is also available globally while the reader window is visible.

</details>

## Features

- **TXT reading** with automatic detection for common encodings and manual encoding selection when text looks garbled.
- **EPUB reading** for common EPUB 2/3 reflowable books, including navigation, internal links, page lists, covers, metadata, text formatting, and embedded illustrations.
- **PDF reading** that reflows extractable text and renders pages without extractable text as images for scanned PDFs.
- **Local bookshelf** with recent books, all books, and custom categories. Adding a book copies it into the QuietReader library; moving it to a category moves that managed copy and leaves the original file untouched.
- **Reading tools** including a table of contents, bookmarks and notes, term notes, book-wide search, book information, saved positions, and a collapsible sidebar.
- **Live typography controls** for font size, font family, line height, letter spacing, paragraph spacing, and page padding.
- **Themes and languages** with system, paper, sepia, and night themes, plus Simplified Chinese, English, or the system language.
- **Focus mode** hides reader controls and shows the book text, with configurable background opacity, desktop color sampling, text color, and always-on-top behavior. Hold the adjustment key to move or resize the window; only a fully transparent background is temporarily raised to 1% for mouse input, while other opacity levels remain unchanged.
- **Moyu mode** reduces the book text to a reading strip that can appear and hide automatically, with sentence-by-sentence navigation and one-line / two-line layouts.
- **Keyboard controls** for paging, chapter navigation, Focus and Moyu modes, window visibility, and emergency exit. Hold the configured adjustment key to move or resize the window in Focus mode.
- **Offline by design**: no account or online book source is required; books, positions, and preferences stay local.

## Keyboard shortcuts

These are the defaults. Shortcuts can be changed in Configuration, except for a small set reserved for application actions.

| Action | Default |
| --- | --- |
| Next / previous page (sentence in Moyu mode) | `PageDown` / `PageUp` |
| Next / previous chapter | `Ctrl+PageDown` / `Ctrl+PageUp` |
| Toggle Focus mode / exit Focus mode | `F10` / `Esc` |
| Resample the Focus mode background | `F8` |
| Toggle Focus mode opacity (0% / 100%) | `F9` |
| Toggle Moyu mode / switch one or two lines | `F11` / `F7` |
| Add books / Configuration | `Ctrl+O` / `Ctrl+,` |
| Show / hide the window | `Ctrl+Alt+R` |
| Emergency exit | `Ctrl+Alt+Q` |

Enable global shortcuts under Configuration → Shortcuts. While the window is visible, Show / Hide and Emergency Exit work even when another app is active. When the window is hidden or minimized, only Show / Hide remains active so you can bring the window back. The default Focus mode window adjustment key is `Alt`. Moyu mode shortcuts also remain active while its strip is automatically hidden.

## Download and run

**Download the latest release:** [Open the latest GitHub Release](https://github.com/Nore07/Quiet-Reader/releases/latest) to choose the Windows x64 portable ZIP or installer; matching SHA-256 checksum files are listed on the same page. This link follows the latest published release, so the README does not need a version number update. The archive does not include personal settings or books. After extraction, run `QuietReader.exe`; it creates a `data\` folder beside the executable. Keep all files in the extracted directory while running the app.

**Use the installer**

Run `QuietReader-Setup-<version>-x64.exe` and follow the wizard. Setup defaults to `%LOCALAPPDATA%\Programs\QuietReader` for the current user, requires no administrator privileges, and offers an optional desktop shortcut.

- **Upgrade in place.** Exit QuietReader, then run the newer installer. If Setup detects an existing installation, it displays the upgrade destination and reuses that directory, keeping the books, bookmarks, reading progress, and settings in `data`.
- **Change the installation directory.** Back up the entire `data` folder from the old directory, uninstall the old version through Windows **Installed apps**, then install to the new directory. Clear **Launch QuietReader** on the final page, copy the backed-up `data` folder beside the new `QuietReader.exe`, and then open the reader. If you use `--data-dir`, keep that custom directory as well.
- **Switch from the portable build.** If QuietReader is not already installed, select the folder containing the portable `QuietReader.exe` in the wizard to keep using that folder's `data`.

**Run from source** with Python 3.12 or newer. The dependencies include PySide6 Essentials and PySide6-Pdf from the 6.12 series. Run these commands in PowerShell from the repository root.

```powershell
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe run.py
```

To open a local book directly:

```powershell
.\.venv\Scripts\python.exe run.py "D:\Books\sample.epub"
```

## Formats and local data

QuietReader supports TXT, unencrypted reflowable EPUB and PDF up to 64 MiB per file. PDFs may have up to 4,096 pages. Password-protected PDFs and files the bundled Qt PDF engine cannot read are unsupported. Each PDF page is extracted as text or rendered as an image. Scanned pages are not OCR-processed.

Starting with 1.1.1, QuietReader can open some nonstandard EPUBs produced by conversion tools. It handles missing image `alt` values and stray empty font-size attributes on inline text in memory, then validates the markup again. Images and formatting are preserved. Source files remain unchanged. Other unreadable chapters still produce an error.

### Library storage and upgrades

Starting with 1.1.0, `data\quietreader.sqlite3` stores the catalog, preferences, reading positions, bookmarks, navigation history, term notes and aliases. Imported books remain in `data\bookshelf\uncategorized\` or `data\bookshelf\<category>\`. The database snapshot `quietreader.backup.sqlite3` can lag behind the live database and does not contain book files.

1. **Before updating**, quit the reader completely, including the system tray, and back up the entire `data` folder or custom data directory. The default folder is under the repository root for source runs and beside `QuietReader.exe` for packaged builds.
2. **Setup** can upgrade in place. For a **portable** upgrade, extract to a new folder and copy the entire old `data` folder next to the new executable before launching. If you use `--data-dir <directory>`, keep using the same directory.
3. **On first launch**, QuietReader reads the old `state.json`, embedded notes and `term_notes.json`. It builds a temporary database, reopens it and checks the records before switching to SQLite. The original books and JSON files remain in place. Future changes go to SQLite only. Do not reopen the upgraded library with an older reader.
4. **Check the migration** under Configuration → Data & storage. Open the most recently read book and check the position, bookmarks and term notes. If the reader reports that it used a backup, recent changes may be missing from that snapshot.

When a legacy JSON file is missing or has invalid syntax, the reader tries its backup and reports when it uses that copy. If a legacy file uses an unsupported version, a single JSON file exceeds 64 MiB, or migration cannot finish safely, the reader preserves the originals and opens in read-only mode. Quit, check that all files have finished copying, check write permissions and free space, then restart. If the database is missing or damaged, the reader can display a usable backup in read-only mode. Save a separate copy of the entire directory before attempting recovery to avoid replacing newer progress with older data.

On first use of an empty default directory the reader can still copy data from `%LOCALAPPDATA%\QuietReader\QuietReader\`, preserving the original directory. After relocation, QuietReader updates paths for matching books and retains their original IDs. Missing books keep their records. Re-add copies removed from the catalog by older versions from the bookshelf folder.

The database, old JSON files and backups are unencrypted and may contain book titles, paths and notes. When reporting an issue, use Copy diagnostics in Configuration → Data & storage to avoid sharing private reading data.

As of 1.0.1 the catalog is no longer limited to 500 books. Batch imports can be cancelled. Moving a book or renaming a category keeps its reading data together. If a known copy has changed, restore the original or import the new book from another folder to avoid mixing notes.

## Contributing

Report bugs and suggest improvements through [GitHub Issues](https://github.com/Nore07/Quiet-Reader/issues). See the [contribution guide](CONTRIBUTING.md) for branch, commit, and pull request workflow.

## License

QuietReader source code is licensed under the [Apache License 2.0](LICENSE) (SPDX: `Apache-2.0`). See [`docs/third-party.md`](docs/third-party.md) for third-party dependency and distribution notes.
