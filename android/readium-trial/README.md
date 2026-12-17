# EPUB 选型验证 · T07

2026-12-17 在一台运行 HarmonyOS 4.2、Android API 31 的华为 ABR-AL00 上验证了 Readium Kotlin 3.1.2。仅在显式指定 `-PreadiumTrial` 时把实验宿主、依赖及设备用例编入 QA 包。测试只打开代码生成的两本中文样书。实验宿主不对外开放，未授予联网权限。

## 复测

在 `android` 目录执行以下命令。运行结束后，按上级说明重新构建和覆盖普通 QA 包即可继续回归。

```powershell
.\gradlew.bat -PreadiumTrial :app:assembleQa :app:assembleQaAndroidTest
adb -d install -r -t .\app\build\outputs\apk\qa\app-qa.apk
adb -d install -r -t .\app\build\outputs\apk\androidTest\qa\app-qa-androidTest.apk
adb -d shell am instrument -w -e class com.nore07.quietreader.ReadiumTrialTest com.nore07.quietreader.qa.test/androidx.test.runner.AndroidJUnitRunner
```

## 结果与取舍

《潮声入夜》（EPUB 2）与《云间邮局》（EPUB 3）共两项真机测试通过。验证了翻页引起定位变化、同句两次选区生成不同 Locator、提交高亮标记、按第二处 Locator 跳回后第二段可见且第一段已离屏。测试通过 DOM Range 精确创建选区，手指长按和手柄拖动仍需在实际阅读界面验证。此处没有用图像识别校验高亮像素。

| 对比项 | T01–06 的 QA 包 | 开启 Readium 试验的 QA 包 |
| --- | ---: | ---: |
| APK 大小（字节） | 12,475,002 | 21,380,575 |

Readium 能够处理这两本书。首版优先让 TXT 和 EPUB 使用相同的本地文字排版、选区和标注坐标。目录锚点及插图按书内资源处理，换取一致的排版、离线行为和更小的依赖范围。对于需要高度还原 CSS、复杂表格和固定版式的书，可另行评估启用完整渲染引擎。
