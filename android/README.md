# 静读 · Android

这是独立的 Kotlin / Jetpack Compose 工程。Android 8.0 起可用，开发环境使用 JDK 17、Android SDK 36 和仓库里的 Gradle Wrapper。电脑端的 Python 环境、书库及设置不参与构建。

当前内测版为 0.5.0。已实现本地书架、三种格式的阅读、字词标注和阅读记录备份。设备范围、实测数据、复测步骤和待验收项见 [Android 内测记录](验收记录.md)。本期暂不包含专注模式、摸鱼模式、在线书源或同步服务。

## 本地运行

在本目录打开 PowerShell，配置好 JAVA_HOME 和 ANDROID_HOME 后运行以下命令。

```powershell
.\gradlew.bat :app:assembleDebug
adb -d install -r .\app\build\outputs\apk\debug\app-debug.apk
```

包名后缀 `.dev` 的「静读」供内部试读，使用本机 Android 调试签名。首次打开可读内置的《渡口来信》，也可使用系统文件选择器导入 TXT、EPUB 或 PDF。点屏幕两侧或横向滑动翻页，点中间调出菜单。手机弹出安装确认时请在设备上完成。保留同一个签名和包名以便覆盖升级。

EPUB 2/3 支持可重排正文、嵌套目录、书内链接和常见位图。混排书中的固定页面按图文顺序显示。暂不还原出版社 CSS、复杂表格和交互内容，整本固定排版、加密文件不入架。外链和脚本不会执行。TXT 和 EPUB 单本导入上限 24 MiB，EPUB 展开上限 128 MiB，单个正文资源上限 2 MiB。详见 [Readium 选型记录](readium-trial/README.md)。

PDF 使用系统 PdfRenderer 按页显示原稿，单本最多 128 MiB、3000 页。双指缩放，放大后拖动查看，点底栏复位。书签和进度保存到页码。扫描页也可显示，暂不提供 OCR、文本重排、搜索和词条。密码保护或系统无法解析的文件不能导入。验证包的 PDF 测试需要 Android 设备，锁定样本是用 PDFBox 生成的一页空白文档。

## 数据与验证

- 点击书架右上角搜索书名或作者。长按书封或点书名下的菜单可改显示名、填入分类或移出书架。移出后副本和阅读记录仍留在本机，重新导入相同内容即可恢复。
- 阅读时轻点中央，底栏可拖动本章进度、切换章节、查看书签和全文搜索结果。搜索结果可在正文下方逐条切换。顶部箭头用于后退和前进，普通翻页不写入跳转历史。
- 每本书可以保存 200 个书签，笔记可留空。排版面板可选择主题、字体、字号、行距、字距、段距和边距。字体实际字形取决于系统提供的字库。夜读背景为中性暗灰 `#202020`，菜单为 `#282828`，插图与 PDF 页面保留原色。
- 在 TXT 或 EPUB 上长按并调整选区，底栏可以建词条、给已有词条加别名、搜索或加书签。点带下划线的称呼查看说明，点「查全书」联查主名和别名。手动修改查询后只按新文字查找。若同一处有多个称呼，长词优先。
- 在「词条」面板可编辑名称、说明和别名，也可从另一本书勾选词条继承。主名和别名在同一本书里不能重名，大小写视为相同。跨书复制会跳过冲突项，复制后两本书独立。每本最多 500 条，每条主名、别名各不超过 60 个 UTF-16 单元，说明上限 1000 个。

书籍副本和 Room 数据库保存在应用私有目录。按原文件内容的 SHA-256 区分书籍，重命名不影响去重。阅读位置按资源路径、章节、UTF-16 偏移和短引文保存。TXT 支持 UTF-8、UTF-16、GBK 和 GB18030。应用没有网络和公共存储权限，无需账号。请保留原件，卸载会清除应用数据。

## 换机与备份

1. 打开书架的「设置」，点「导出备份」，在系统选择器中保存 JSON 文件。备份包含进度、编码、书签位置、笔记、词条、别名和排版偏好。**文件是明文**，请保管好。原书、自动摘录、封面、显示书名、分类和跳转历史不随文件迁移。
2. 在另一台设备先导入相同版本的原书，再到「设置」选择「恢复备份」。内容完全相同的文件改名后也能匹配。同名不同内容、未导入或已移出书架的书会跳过。可单独选择是否恢复排版与主题。
3. 核对匹配数、跳过数和已有标注的书籍数。再次确认后会替换匹配书籍的记录并清空其跳转历史，保留本机的显示书名、分类和原文件。建议先备份当前设备。若验证或写入失败，本次事务会回滚。

单份备份限 12 MiB、5000 本书，书签和词条合计最多 30000 条。文件的 SHA-256 用于检查完整性，恢复时还会核对本机书籍副本。仅导入自己信任的文件。当前格式只供 Android 版使用。

## 运行验证

```powershell
.\gradlew.bat :app:testQaUnitTest :app:lintDebug :app:assembleQa :app:assembleQaAndroidTest
adb -d install -r -t .\app\build\outputs\apk\qa\app-qa.apk
adb -d install -r -t .\app\build\outputs\apk\androidTest\qa\app-qa-androidTest.apk
adb -d shell am instrument -w com.nore07.quietreader.qa.test/androidx.test.runner.AndroidJUnitRunner
```

`testQaUnitTest` 在电脑上运行纯逻辑测试，并通过 Robolectric 运行共享流程和小屏场景。首次解析测试依赖需要联网。手机端「静读验证」使用独立的 `.qa` 包和试验数据。仅在传入 `-e evidence true` 时将验证应用窗口的截图写入其私有缓存，不读取桌面或其他应用。

「设置」底部提供版本号与[开源许可](app/src/main/res/raw/third_party_notices.txt)。依赖变更时可用 `.\gradlew.bat :app:dependencies --configuration debugRuntimeClasspath` 核对内测包使用的组件。仅供代码选型的 Readium 试验不进入试读包。
