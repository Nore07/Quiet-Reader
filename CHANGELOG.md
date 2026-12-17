# QuietReader 更新日志 / Changelog

## [1.1.2] — 2026-12-17

### 简体中文

从 1.1.1 升级后，读到人物的新称呼时，可以在原地给已有词条添加别名。专注模式会在插画出现前提醒你，快速滚动也更容易停在想读的那一页。

#### 词条与查找

- **直接添加别名。** 在普通阅读或专注模式下，选中人物的新称呼，右键选择「添加为已有词条的别名…」。可以按本名、别名或说明筛选，双击或按回车确认。选错时，点击提示里的「撤销」即可移除刚添加的别名，原说明和其他别名都会保留。
- **一次找到所有称呼。** 在普通阅读页右键搜索已标记的词条，或双击词条列表中的条目，可按正文顺序查找本名和全部别名。搜索框会显示「含别名」。修改关键词或按 `Ctrl+F` 后恢复按原文查找。
- **小窗口搜索保留正文宽度。** 搜索框和当前结果摘要移到正文上方，按需展开列表。切换窗口宽度时保留选中的匹配项。在书架按 `Ctrl+F` 可以直接查找当前分类里的书。

#### 翻页与专注模式

- **提前提醒插画。** 专注模式会根据当前排版，在页边显示「下页有插画」，下一章首页也能识别。连续向下滚动或长按下一页键到达提醒页时会停住。停滚约 0.3 秒再滚，或松开按键再按一次，即可查看插画。
- **减少滚轮连翻。** 普通阅读和专注模式下，一次大幅滚动最多翻一页。摸鱼模式的单行和双行阅读条一次最多移动一个片段。同方向翻动至少间隔 0.3 秒，反向可以立即回看，松手后不会补翻。

#### 阅读界面与书架

- **阅读页更简洁。** 宽屏下正文按字号居中限宽，重排后以细线标出原阅读位置。窄窗下更容易看清翻页和历史跳转按钮。侧栏会记住上次手动展开或收起的选择。
- **书签更容易辨认。** 第一行显示章节名，第二行优先显示笔记，没有笔记时摘录原文。改变字号或窗口大小后仍能回到原段落。
- **书架和排版设置更适应小窗口。** 封面网格按可用宽度排列，自动生成的封面最多显示三行书名。精简空书库提示，窄窗也能调整字体、字号、行距、字距、段距和页边距。

#### 从 1.1.1 升级

沿用现有 SQLite 书库，无需迁移。新增的侧栏偏好默认展开，原有书签、词条和阅读进度继续保留。升级前请从托盘完全退出阅读器并备份整个 `data` 或自定义数据目录。安装版可在原目录升级，便携版请解压到新目录，首次启动前复制完整的旧 `data` 文件夹。两个 Windows x64 软件包均未签名。

### English

- **Term aliases.** Select a nickname in the regular reading view or Focus mode to link it to an existing note. Search by name, alias or note and undo a mistaken link from the notification. Searching from a term marker or the terms list includes all its names. Typing a query or pressing `Ctrl+F` returns to literal search.
- **Focus mode.** “Image on next page” appears in the page margin, including at chapter boundaries. Continuous scrolling or holding the next-page key pauses at the warning. Stop scrolling for about 0.3 seconds and scroll again, or release and press the key again to continue.
- **Wheel navigation.** A large wheel movement advances at most one page or one passage in the one-line and two-line Moyu layouts. Turns in the same direction are at least 300 ms apart. Reverse direction to go back immediately.
- **Reading and search.** Wide windows center the text at a comfortable line length. In narrow windows, search moves above the text and keeps the selected match in view. The sidebar remembers your last manual choice. Bookmarks show the chapter and a note or an excerpt.
- **Bookshelf and settings.** `Ctrl+F` focuses search in the current bookshelf category. The grid adapts to the available width, generated covers show up to three lines of the title, and the typography controls fit better in narrow windows.

**Upgrading from 1.1.1.** The SQLite library format is unchanged. Existing bookmarks, terms and positions are preserved. The sidebar defaults to expanded. Quit the reader from the tray and back up the entire `data` folder or your custom directory. Run Setup in the existing installation directory, or extract the portable ZIP to a new folder and copy the old `data` folder before starting. Both Windows x64 packages are unsigned.

### SHA-256

| 文件 / File | SHA-256 |
| --- | --- |
| `QuietReader-1.1.2-Windows-x64.zip` | `a3db919334922e172ace8a9c4e6f6beb95184e9ebed04f5340a956f951b21fb7` |
| `QuietReader-Setup-1.1.2-x64.exe` | `52569be4f00ca6c32ebf7697ef4d63a4fa22b12527684d20da5490347a908069` |

## [1.1.1] — 2026-12-17

### 简体中文

修复部分 EPUB 因章节中个别标签格式异常而整本无法打开的问题。

- 兼容没有填写 `alt` 值的图片和带有空 `font-size:` 属性的行内文字。保留插图顺序、加粗、链接和章节定位。
- 优先读取原始内容。仅在遇到特定解析错误时，在内存中处理相关标签并重新校验一次。原书文件保持不变。其他无法解析的章节仍会报错。

沿用 1.1.0 的 SQLite 书库格式，无需再次迁移。旧 JSON 书库仍会在首次启动时自动迁移。升级前请完全退出程序并备份整个数据目录。两个 Windows x64 软件包均未签名。

### English

Fixed an issue where a malformed tag in one chapter could prevent an entire EPUB from opening.

- The reader now handles images with a missing `alt` value and inline text with a stray empty `font-size:` attribute. It preserves image order, bold text, links and reading locations.
- The original markup is parsed first. For specific errors, QuietReader adjusts the affected tags in memory and validates the result once more. Book files stay unchanged. Other invalid chapters still produce an error.

The 1.1.0 SQLite format is unchanged. Older JSON libraries still migrate on first launch. Quit the reader and back up the entire data directory before upgrading. Both Windows x64 packages are unsigned.

### SHA-256

| 文件 / File | SHA-256 |
| --- | --- |
| `QuietReader-1.1.1-Windows-x64.zip` | `330e90f1e980bab2d0bea44996028994611869f5d6613dbdfd3e6069199db3bb` |
| `QuietReader-Setup-1.1.1-x64.exe` | `dd3f071d9541a39c1fe3b24c3cbbd56eecef28b66a7adec56843847133a33da3` |

## [1.1.0] — 2026-12-17

### 简体中文

QuietReader 1.1.0 将本地书库迁入 SQLite。书籍文件继续保存在原书架目录。

- 首次打开旧书库时，自动迁移书籍记录、阅读进度、书签和笔记、词条及别名、阅读历史和设置。程序会重新打开临时数据库核对内容，通过后才启用新库。旧 JSON 会保留。
- 进度和标注变更在同一事务中保存。保存进度时跳过未变化的词条。数据库快照保存在 `quietreader.backup.sqlite3`，快照可能稍早于主库。
- 迁移时发现无法匹配的词条文件、数据被占用或来源发生变化，会停止写入并提示重试。主库损坏或丢失时，有可用的数据库备份就只读打开备份。
- 迁移旧目录或搬动便携书库时沿用原书籍 ID，同名书籍可保留各自的进度和标注。「配置 → 数据与存储」显示数据库路径和迁移状态。

升级前请完全退出程序并备份整个 `data` 或自定义数据目录。安装版可原地升级。便携版请解压到新目录，在首次启动前复制完整的旧 `data`。新记录只写入 SQLite，请勿再用旧版本打开同一目录。两个 Windows x64 软件包均未签名。

### English

QuietReader 1.1.0 moves the local library to SQLite. Book files stay in the bookshelf folder.

- The first launch migrates book records, positions, bookmarks and notes, terms and aliases, navigation history and preferences. QuietReader reopens the temporary database and checks its contents before switching over. Original JSON files are retained.
- Changes to progress and annotations commit in one transaction. Progress saves skip unchanged term notes. The snapshot in `quietreader.backup.sqlite3` may lag behind the live database.
- If source files change during conversion, are locked or cannot be matched, the reader stops writing and prompts you to retry. A usable database backup opens read-only if the live database is missing or damaged.
- Relocating a library keeps book IDs and their associated progress and notes. Configuration → Data & storage shows the database path and migration status.

Quit completely and back up the entire `data` folder or custom directory before upgrading. Setup can upgrade in place. For portable upgrades, extract to a new folder and copy the complete old `data` directory before the first launch. New changes go to SQLite only. Do not open the upgraded directory with an older version. Both Windows x64 packages are unsigned.

### SHA-256

| 文件 / File | SHA-256 |
| --- | --- |
| `QuietReader-1.1.0-Windows-x64.zip` | `650db50d3b7207732cf9ac05c188741e17ebf77343a33e8204294f4749eeb957` |
| `QuietReader-Setup-1.1.0-x64.exe` | `60c284c39c4eeb52b2d0e9448f58a5b448453a6af257c3a6a8eba4b441fd7d4e` |

## [1.0.1] — 2026-12-16

### 简体中文

QuietReader 1.0.1 是 Windows x64 稳定性维护版，重点修复书架变更、数据保存和同时启动时的问题。

- 新增书籍使用独立 ID 和内容摘要，**同名异书不再共用书签和词条**。移动书籍、重命名或删除分类时，保存失败会尝试回滚，启动时会检查未完成的操作。
- **书架可保留超过 500 本书**。主状态和词条文件分别在写入前检查 16 MiB 上限。进度保存会跳过未变化的词条，清空从备份恢复的词条后也能正确保存。
- 调整字号或窗口大小后，**当前阅读位置保持可见**。修复了专注模式 0% 背景接近不透明、EPUB 长章节标识导致书签丢失，以及复制数据目录后前进和后退历史失效的问题。
- **批量导入可在后台运行并随时取消**。复制前检查文件大小和磁盘空间。第二次启动会把本地书籍转交给已有窗口，并等待确认。补齐源码版的 PDF 依赖，缺少 PDF 组件时仍可阅读 TXT 和 EPUB。
- 「配置 → 数据与存储」增加备份说明和**「复制诊断摘要」**，摘要不包含路径、书名、书签内容或词条正文。

升级前请完全退出阅读器并备份整个 `data` 或自定义数据目录。安装版可从 1.0.0 原地升级。便携版请解压到新文件夹，再复制原数据目录。旧版已从列表中移除的书籍副本需手动重新添加。请勿用旧版覆盖已由新版写入的数据。两个软件包均未签名。

### English

QuietReader 1.0.1 is a Windows x64 maintenance release focused on reliable library updates, saves and startup.

- New imports receive a persistent ID and a content hash. Different books with the same filename keep separate annotations. Failed library changes can roll back, and startup checks for interrupted operations.
- The state and term-note files each have a 16 MiB limit checked before writing. The catalog keeps books beyond the first 500. Saving progress skips unchanged notes, and clearing notes restored from a backup now persists.
- Fixed position drift after reflow, near-opaque backgrounds at 0% opacity in Focus mode, lost bookmarks for long EPUB section IDs, and broken Back and Forward history after copying a library.
- Batch imports run in the background and can be cancelled. Copies check file size and available space. A second launch waits for the running reader to acknowledge local book requests. Source installs include PDF support. TXT and EPUB remain available if the PDF component is missing.
- Configuration → Data & storage now explains backups. Copy diagnostics omits paths, book titles, bookmark contents and term notes.

Quit the reader and back up the entire `data` folder or custom data directory before upgrading. Setup supports in-place upgrades from 1.0.0. For the portable package, extract to a new directory and copy the old data folder. Re-add any copies that disappeared from the old catalog. Avoid writing to upgraded data with older versions. Both packages are unsigned.

#### Windows x64 软件包与校验 / Packages and checksums

| 文件 / File | SHA-256 |
| --- | --- |
| `QuietReader-1.0.1-Windows-x64.zip` | `dfa93ffd6551d2f21a91883dc1b745782a84a2f9b400685265803a68c2cc13fe` |
| `QuietReader-Setup-1.0.1-x64.exe` | `bb0c89f2eb9641e5bc65040ca4f5600e9ccc9bf84739212cc1ae97814728dcf3` |

## [1.0.0] — 2026-12-02

### 简体中文

QuietReader 1.0.0 是首个正式稳定版，提供本地离线的 TXT、EPUB 和 PDF 阅读，以及书架、搜索、书签、专注模式和摸鱼模式。

#### 下载与升级

- 便携版：[QuietReader-1.0.0-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-1.0.0-Windows-x64.zip)。
- SHA-256：`f135ecc7f154ffa84ae6d2918e35a554f4e784355216b616c134b8dcea504b39`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-1.0.0-Windows-x64.zip.sha256)。
- 安装升级包：[QuietReader-Setup-1.0.0-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-Setup-1.0.0-x64.exe)。
- SHA-256：`6f66d7a2756521f2c9a18028ad1a56c0b76e9a10828268de5d0a6f773e8648d9`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-Setup-1.0.0-x64.exe.sha256)。
- 从 0.1.10 原目录升级会保留 `data` 中的配置、书籍、书签和阅读进度。便携包不含个人数据；发行包未进行代码签名。

#### 本次改进

- **多译名词条**：一个词条说明可对应主名和多个别名。别名用英文分号分隔输入，全角分号会自动转换；修改主名时，旧名称会自动保留为别名。
- **别名匹配与继承**：正文标记、词条筛选、跨书导入和继承均识别别名；遇到名称同时匹配多个词条时会安全跳过并报告。
- **悬浮说明**：正文命中别名时，卡片显示“别名（主名）”和共用说明；普通阅读与摸鱼模式一致。
- **置顶词条窗口**：专注模式的阅读窗口置顶时，添加词条对话框也保持在前。

词条标注数据格式更新为版本 2；旧版版本 0/1 数据仍可读取，原有设置、书籍和阅读进度不受影响。

### English

QuietReader 1.0.0 is the first stable release. It provides local, offline reading for TXT, EPUB, and PDF, with a bookshelf, search, bookmarks, Focus mode, and Moyu mode.

#### Downloads and upgrade

- Portable package: [QuietReader-1.0.0-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-1.0.0-Windows-x64.zip).
- SHA-256: `f135ecc7f154ffa84ae6d2918e35a554f4e784355216b616c134b8dcea504b39`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-1.0.0-Windows-x64.zip.sha256).
- Setup and upgrade package: [QuietReader-Setup-1.0.0-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-Setup-1.0.0-x64.exe).
- SHA-256: `6f66d7a2756521f2c9a18028ad1a56c0b76e9a10828268de5d0a6f773e8648d9`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v1.0.0/QuietReader-Setup-1.0.0-x64.exe.sha256).
- An in-place upgrade from 0.1.10 preserves settings, books, bookmarks, and reading progress in `data`. The portable package excludes personal data; the packages are unsigned.

#### Improvements

- **Multiple term names**: one note can cover a primary name and multiple aliases. Enter aliases separated by semicolons; full-width semicolons are converted automatically. Renaming a primary term keeps its old name as an alias.
- **Alias matching and inheritance**: body matching, term filtering, and importing or inheriting notes across books recognize aliases. Ambiguous matches are skipped and reported.
- **Hover notes**: when an alias is matched, the card shows “alias (primary name)” with the shared note in regular reading and Moyu mode.
- **Topmost term dialog**: the add-term dialog stays above the reader when Focus mode is pinned on top.

Term-note data is now version 2. Version 0 and 1 data remain readable; existing settings, books, and reading progress are preserved.

[完整变更 / Full changelog](https://github.com/Nore07/Quiet-Reader/compare/v0.1.10...v1.0.0)

## [0.1.10] — 2026-11-27

### 简体中文

QuietReader 0.1.10 是 Windows x64 维护版本，修复阅读重排和设置页交互问题。

#### 下载与升级

- 便携版：[QuietReader-0.1.10-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-0.1.10-Windows-x64.zip)。
- SHA-256：`0108966f3231658ef1064f081de3f0926dd83b9b35664daf7792775a4c2bb139`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-0.1.10-Windows-x64.zip.sha256)。
- 安装升级包：[QuietReader-Setup-0.1.10-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-Setup-0.1.10-x64.exe)。
- SHA-256：`f775c018ca8b962dfbe260290d4ef7c88c141690ec88840ed42d7a22e574aae9`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-Setup-0.1.10-x64.exe.sha256)。
- 从 0.1.9 原目录升级会保留 `data` 中的配置、书籍、书签和阅读进度。便携包不含个人数据，软件包未进行代码签名。

#### 本次修复

- **阅读重排**：重排时从源文本重建正文文档，并重新挂接图片资源、保留文本选区，修复调整专注窗口或排版后正文显示异常的问题。
- **设置页滚动范围**：按当前打开的设置模块计算页面高度，滚动范围限制在该模块内容内。
- **排版默认值同步**：首次点击应用默认排版选项时立即同步阅读页和设置控件，避免界面数值与实际排版不一致。

本版本不改变设置或数据格式；升级后继续使用原有 `data`。

### English

QuietReader 0.1.10 is a Windows x64 maintenance release that fixes reader reflow and settings-page interactions.

#### Downloads and upgrade

- Portable package: [QuietReader-0.1.10-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-0.1.10-Windows-x64.zip).
- SHA-256: `0108966f3231658ef1064f081de3f0926dd83b9b35664daf7792775a4c2bb139`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-0.1.10-Windows-x64.zip.sha256).
- Setup and upgrade package: [QuietReader-Setup-0.1.10-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-Setup-0.1.10-x64.exe).
- SHA-256: `f775c018ca8b962dfbe260290d4ef7c88c141690ec88840ed42d7a22e574aae9`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.10/QuietReader-Setup-0.1.10-x64.exe.sha256).
- An in-place upgrade from 0.1.9 preserves settings, books, bookmarks, and reading progress in `data`. The portable package excludes personal data. The packages are unsigned.

#### Fixes

- **Reader reflow** rebuilds the body document from source text, reattaches image resources, and preserves text selection, fixing display issues after reflow or Focus window resizing.
- **Settings-page scrolling** sizes the page from the active section and keeps scrolling within that section's content.
- **Typography defaults** now synchronize the reader page and settings controls on the first click, keeping displayed values in sync with the applied layout.

This release does not change the settings or data format; existing `data` is preserved.

[完整变更 / Full changelog](https://github.com/Nore07/Quiet-Reader/compare/v0.1.9...v0.1.10)

## [0.1.9] — 2026-11-26

### 简体中文

QuietReader 0.1.9 是 Windows x64 功能版本，基于 0.1.8 增加 PDF 阅读、词条标注、全书搜索与摸鱼模式，并改进 TXT 解析和阅读导航。

#### 下载与升级

- 便携版：[QuietReader-0.1.9-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-0.1.9-Windows-x64.zip)。
- SHA-256：`b6123bab6a1f931e4825ebd167c87f21f5ada90e0a09b40f16b64d98810c366d`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-0.1.9-Windows-x64.zip.sha256)。
- 安装升级包：[QuietReader-Setup-0.1.9-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-Setup-0.1.9-x64.exe)。
- SHA-256：`1cf958c9c9e16c501fc39022c42134ae9023b3500b913ccc5f31dc5bec6d7b38`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-Setup-0.1.9-x64.exe.sha256)。
- 从 0.1.8 原目录升级会保留 `data`。词条标注保存在新文件 `data/term_notes.json`，并自动保留备份；原有配置、书籍、书签和阅读进度继续使用。便携包不含个人数据，软件包未进行代码签名。

#### 相较 0.1.8 的改动

- **新增 PDF 阅读**：逐页提取可读取文字并按正文排版；扫描页以页面图像显示，不进行 OCR。支持不超过 64 MiB、4096 页的 PDF；密码保护文件暂不支持。
- **新增全书搜索与跳转历史**：可在侧栏搜索当前书籍，查看上下文片段和命中高亮；搜索结果及目录跳转后可按顺序返回之前的位置。
- **新增词条标注**：选中正文后可添加词条和备注，也可从侧栏管理；正文中的词条会自动标记，悬停可查看备注，并可从其他书籍导入词条。
- **新增摸鱼模式**：把正文缩为可自动显隐的一行或两行阅读条；滚轮、`PageUp` / `PageDown` 可逐句阅读，按住窗口调整键可移动阅读条，快捷键可切换模式和行数。
- **改进 TXT 导入**：更宽容地处理控制字符和异常文本，优化章节识别，并提升大文件解析效率。
- **改进阅读导航与窗口适配**：加入滚轮翻页，修正窄窗口、窗口缩放和阅读位置锚点相关的分页问题；更新中英文 README 与功能截图。

本版本新增 PDF 运行依赖及词条标注数据文件；不更改现有设置格式。原 `data` 数据会保留。

### English

QuietReader 0.1.9 is a Windows x64 feature release. Since 0.1.8, it adds PDF reading, term notes, book-wide search, and Moyu mode, with improvements to TXT parsing and reader navigation.

#### Download and upgrade

- Portable package: [QuietReader-0.1.9-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-0.1.9-Windows-x64.zip).
- SHA-256: `b6123bab6a1f931e4825ebd167c87f21f5ada90e0a09b40f16b64d98810c366d`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-0.1.9-Windows-x64.zip.sha256).
- Setup and upgrade package: [QuietReader-Setup-0.1.9-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-Setup-0.1.9-x64.exe).
- SHA-256: `1cf958c9c9e16c501fc39022c42134ae9023b3500b913ccc5f31dc5bec6d7b38`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.9/QuietReader-Setup-0.1.9-x64.exe.sha256).
- An in-place upgrade from 0.1.8 preserves `data`. Term notes use the new `data/term_notes.json` file with an automatic backup; existing settings, books, bookmarks, and reading progress remain in place. The portable package excludes personal data. The packages are unsigned.

#### Changes since 0.1.8

- **PDF reading** extracts readable text and lays it out as reader text; scanned pages appear as page images without OCR. PDFs up to 64 MiB and 4,096 pages are supported. Password-protected files are not supported yet.
- **Book-wide search and jump history** let readers search the current book in the sidebar, review contextual snippets and highlighted matches, and return through earlier positions after search or table-of-contents navigation.
- **Term notes** can be added from selected text or managed in the sidebar. Matching terms are marked in the book, notes appear on hover, and notes can be imported from another book.
- **Moyu mode** condenses text into an auto-hiding one-line or two-line reading strip. The mouse wheel and `PageUp` / `PageDown` move sentence by sentence; the window control key moves the strip, and shortcuts switch the mode and line count.
- **TXT import** handles control characters and malformed text more robustly, improves chapter detection, and parses large files faster.
- **Reader navigation and resizing** now include wheel paging and fixes for pagination, reading-position anchors, and narrow windows. The Chinese and English READMEs and feature screenshots were updated.

This release adds the PDF runtime dependency and a term-note data file. It does not change the existing settings format, and existing `data` is preserved.

[完整变更 / Full changelog](https://github.com/Nore07/Quiet-Reader/compare/v0.1.8...v0.1.9)

## [0.1.8] — 2026-11-24

### 简体中文

QuietReader 0.1.8 修复设置滑块和专注模式窗口调整时的交互问题，提供 Windows x64 便携版与安装升级包。

#### 下载与升级

- 便携版：[QuietReader-0.1.8-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-0.1.8-Windows-x64.zip)。
- SHA-256：`e36496bf5ba7f92a20f0a9bb524bbd409348cabd7e51f807612ccaaa33a0e127`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-0.1.8-Windows-x64.zip.sha256)。
- 安装升级包：[QuietReader-Setup-0.1.8-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-Setup-0.1.8-x64.exe)。
- SHA-256：`64df52e0afac75183bdf27a9c1a70a1a7e89ac36f5dddc7102a48fc9980206a3`；[校验文件](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-Setup-0.1.8-x64.exe.sha256)。
- 更新时保留原来的 `data` 文件夹；安装程序原地升级会保留现有数据。便携包不包含个人书籍或配置，且软件包未进行代码签名。

#### 本次改进

- 「配置 → 专注与窗口」和「配置 → 阅读与排版」的滑动条不再响应鼠标滚轮，避免误调数值。
- 「排版外观」与「专注模式」浮窗中的滑动条在拖动时只更新数值，松开鼠标后才应用到阅读页面；配置页隐藏阅读内容时延后排版重排，减少拖动卡顿。
- 修复专注模式下按住 `Alt` 拖动或缩放窗口时误选中正文的问题。
- 更新中英文 README，增加专注浮窗截图与说明，并让下载入口自动指向最新正式版。

本版本不改变配置格式；升级后保留配置、阅读进度、书签和书籍数据。

### English

QuietReader 0.1.8 is a Windows x64 maintenance release with smoother settings sliders and improved Focus window adjustment.

#### Download and upgrade

- Portable package: [QuietReader-0.1.8-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-0.1.8-Windows-x64.zip).
- SHA-256: `e36496bf5ba7f92a20f0a9bb524bbd409348cabd7e51f807612ccaaa33a0e127`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-0.1.8-Windows-x64.zip.sha256).
- Setup and upgrade package: [QuietReader-Setup-0.1.8-x64.exe](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-Setup-0.1.8-x64.exe).
- SHA-256: `64df52e0afac75183bdf27a9c1a70a1a7e89ac36f5dddc7102a48fc9980206a3`; [checksum file](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.8/QuietReader-Setup-0.1.8-x64.exe.sha256).
- Keep the existing `data` folder when updating. Setup preserves it during an in-place upgrade. The portable package excludes personal books and settings. The packages are unsigned.

#### Changes

- Mouse-wheel input no longer changes sliders in Configuration → Focus & window or Reading & typography.
- Typography and Focus popover sliders update their values while dragging and apply the reading-page change once on release. The settings page defers reader reflow while the reader is hidden, reducing drag lag.
- Fixed accidental text selection when holding `Alt` to move or resize the Focus window.
- Updated the Chinese and English READMEs with a Focus popover screenshot and a link to the latest stable release.

This release does not change the settings format. Existing preferences, reading progress, bookmarks, and books are preserved.

[完整变更 / Full changelog](https://github.com/Nore07/Quiet-Reader/compare/v0.1.7...v0.1.8)

## [0.1.6] — 2026-11-19

### 简体中文

本版本提供 Windows x64 便携软件包，包含近期阅读进度、主题配色和界面改进，并提升了含有大量插图引用的 EPUB 兼容性。

#### 下载与运行

- 下载：[QuietReader-0.1.6-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.6/QuietReader-0.1.6-Windows-x64.zip)。
- SHA-256：`46fc4378c3d716bb05e5c4d7ff11db90f4df845e7a62d7c048b7dc3db7637957`；校验文件：[QuietReader-0.1.6-Windows-x64.zip.sha256](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.6/QuietReader-0.1.6-Windows-x64.zip.sha256)。
- 解压后运行 `QuietReader.exe`，并保留程序目录中的所有文件。
- 软件包包含应用程序、运行时依赖、Apache-2.0 许可文本和第三方许可信息；不包含仓库源码、开发脚本、测试内容、个人设置或书籍。
- 当前 Windows 软件包未进行代码签名。

#### 本次改进

- 阅读页进度条显示当前章节进度，全书进度显示在左侧栏；书架列表显示当前章节和全书百分比。
- 重复启动程序时会唤醒已有窗口，避免打开多个实例。
- 修复夜读主题下托盘菜单和书籍资料页文字对比度不足的问题。
- 暖纸主题改用协调的暖米色、砂岩色和咖啡棕配色；更新书架分类下拉选择器样式。
- EPUB 插图引用支持上限提高至 4096，并避免重复读取时重复校验同一图片资源。

#### 配置与书籍位置

- 配置、阅读进度和书签：`data\state.json`。
- 导入的书籍副本：`data\bookshelf\uncategorized\` 或 `data\bookshelf\<分类名>\`。
- `data` 位于阅读器根目录；Release 版中，它与 `QuietReader.exe` 同级。磁盘目录使用英文名称 `bookshelf` 和 `uncategorized`，界面名称由语言设置翻译。
- 更新软件时保留原来的 `data` 文件夹；若解压到新目录，请把旧 `data` 复制到新 `QuietReader.exe` 旁边。

### English

This release provides a portable Windows x64 package with recent reading-progress, theme, and interface improvements, plus better compatibility with EPUBs containing many image references.

#### Download and run

- Download: [QuietReader-0.1.6-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.6/QuietReader-0.1.6-Windows-x64.zip).
- SHA-256: `46fc4378c3d716bb05e5c4d7ff11db90f4df845e7a62d7c048b7dc3db7637957`; checksum file: [QuietReader-0.1.6-Windows-x64.zip.sha256](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.6/QuietReader-0.1.6-Windows-x64.zip.sha256).
- Extract the archive, run `QuietReader.exe`, and keep every file in the application directory.
- The package contains the application, runtime dependencies, the Apache-2.0 license, and third-party notices. It excludes repository source, developer scripts, tests, personal settings, and books.
- This Windows package is not code-signed.

#### Changes

- The reader progress bar now tracks the current chapter; whole-book progress appears in the sidebar, and shelf entries show the current chapter and whole-book percentage.
- Repeated launches now bring the existing window forward instead of opening another instance.
- Fixed low text contrast in the tray menu and book details under the Night theme.
- Updated the Sepia theme with coordinated warm-paper, sandstone, and coffee-brown colors; refreshed the bookshelf category selectors.
- Raised the EPUB image-reference limit to 4,096 while avoiding repeated validation of the same image resource.

#### Settings and books

- Settings, reading positions, and bookmarks: `data\state.json`.
- Imported book copies: `data\bookshelf\uncategorized\` or `data\bookshelf\<category>\`.
- `data` is under the reader root; in the release package it sits beside `QuietReader.exe`. On-disk folder names are `bookshelf` and `uncategorized`; the interface translates their labels according to the selected language.
- Keep the existing `data` folder when updating. If you extract into a new location, copy the old `data` folder beside the new `QuietReader.exe`.

## [0.1.5] — 2026-11-18

### 简体中文

本版本提供 Windows x64 便携软件包，适合直接解压运行。程序包含 TXT 与 EPUB 本地阅读、书架、目录和书签、排版偏好、专注模式等功能。具体支持范围见 [中文 README](README.md)。

#### 下载与运行

- 下载：[QuietReader-0.1.5-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.5/QuietReader-0.1.5-Windows-x64.zip)。
- SHA-256：`db34a63c31b847501ec2504e94c9ae96272efa27ef6ca91a9c877e21f022fc9b`；校验文件：[QuietReader-0.1.5-Windows-x64.zip.sha256](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.5/QuietReader-0.1.5-Windows-x64.zip.sha256)。
- 解压后运行 `QuietReader.exe`，并保留程序目录中的所有文件。
- 软件包包含应用程序、运行时依赖、Apache-2.0 许可文本和第三方许可信息（包括 CPython、Qt for Python、PyInstaller 及其他运行依赖）；不包含仓库源码、开发脚本、测试内容、个人设置或书籍。
- 当前 Windows 软件包未进行代码签名。

#### 配置与书籍位置

- 配置、阅读进度和书签：`data\state.json`。
- 书籍文件：`data\bookshelf\uncategorized\` 或 `data\bookshelf\<分类名>\`。
- `data` 位于阅读器根目录：源码运行时在仓库根目录下，Release 版在 `QuietReader.exe` 旁边。磁盘目录使用英文名称 `bookshelf` 和 `uncategorized`，界面名称由语言设置翻译。
- 源码版和 Release 版的数据目录相互独立；需要共享时，启动两者时使用相同的 `--data-dir <目录>`。
- 首次启动时，如果目标 `data` 为空，程序会把旧版 `%LOCALAPPDATA%\QuietReader\QuietReader\` 中的配置和书架副本迁移到新位置；旧目录会保留。
- 更新软件时保留原来的 `data` 文件夹。若解压到新目录，将旧目录中的 `data` 复制到新 `QuietReader.exe` 旁边。

#### 本次调整

- 改进窄窗口下的阅读翻页控件与书签操作按钮布局。
- 将配置和书架数据改为保存在应用根目录的 `data` 文件夹，并在默认路径首次启用时迁移旧数据。
- 书架与未分类文件夹在磁盘上使用稳定的英文名称，同时保留界面的中英文显示。

### English

This release provides a portable Windows x64 package. It includes local TXT and EPUB reading, a bookshelf, table of contents and bookmarks, reading layout preferences, and Focus Mode. See the [English README](README.en.md) for supported formats and features.

#### Download and run

- Download: [QuietReader-0.1.5-Windows-x64.zip](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.5/QuietReader-0.1.5-Windows-x64.zip).
- SHA-256: `db34a63c31b847501ec2504e94c9ae96272efa27ef6ca91a9c877e21f022fc9b`; checksum file: [QuietReader-0.1.5-Windows-x64.zip.sha256](https://github.com/Nore07/Quiet-Reader/releases/download/v0.1.5/QuietReader-0.1.5-Windows-x64.zip.sha256).
- Extract the archive, run `QuietReader.exe`, and keep every file in the application directory.
- The package contains the application, runtime dependencies, the Apache-2.0 license, and third-party notices for CPython, Qt for Python, PyInstaller, and other runtime dependencies. It excludes repository source, developer scripts, tests, personal settings, and books.
- This Windows package is not code-signed.

#### Settings and books

- Settings, reading positions, and bookmarks: `data\state.json`.
- Book files: `data\bookshelf\uncategorized\` or `data\bookshelf\<category>\`.
- `data` is under the reader root: under the repository root when run from source, and beside `QuietReader.exe` in a release. On-disk folder names are `bookshelf` and `uncategorized`; the interface translates their labels according to the selected language.
- Source and release builds keep separate data directories. To share data, launch both with the same `--data-dir <directory>`.
- On first launch, if the target `data` directory is empty, the app copies settings and bookshelf files from the previous `%LOCALAPPDATA%\QuietReader\QuietReader\` location. The old directory is retained.
- Keep the existing `data` folder when updating. If you extract into a new location, copy the old `data` folder beside the new `QuietReader.exe`.

#### Changes

- Improved reader navigation and bookmark action layouts in narrow windows.
- Moved settings and bookshelf data to the application-root `data` folder, with first-run migration from the previous default location.
- Standardized on-disk bookshelf folder names in English while keeping translated interface labels.
