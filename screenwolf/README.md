# 屏幕有狼（JavaFX 原型）

Java 25 + JavaFX 25 + Maven 的桌宠原型。管理窗口、设置、宠物管理、关于、桌宠和托盘都保持最小实现。

设计说明：[JavaFX 最简原型](../screenwolf-docs/JavaFX最简原型.md)。

## 功能

- **管理窗口**：Logo 作为标题内容，窗口可缩放；按钮为「开始游戏 / 结束游戏」「设置」「宠物」「关于」「退出」。
- **开始/结束**：开始后管理窗口保持显示，其它按钮禁用，开始按钮变为结束游戏；结束后销毁所有宠物窗口并恢复按钮。
- **设置**：全局设置（宠物大小、动画速度、始终置顶）。大小和速度都支持滑块拖拽与键盘输入。
- **宠物**：宠物列表带图标和文字信息，可添加/删除宠物目录。
- **关于**：Logo、版本、简介。
- **桌宠**：只有帧动画和左键拖拽，没有右键菜单。
- **托盘**：只有「显示窗口」「结束进程」，菜单使用 JavaFX 渲染，中文正常显示。

## 运行

需要 JDK 25。JavaFX 由 Maven 自动下载。

```bash
cd screenwolf2
mvn javafx:run
```

首次运行需要联网下载 JavaFX 25 与 `javafx-maven-plugin`。

打包：

```bash
mvn clean package
```

`target/screenwolf-javafx-0.1.0.jar` 不包含 JavaFX 运行时，推荐用 `mvn javafx:run` 启动；发布可用 `jpackage`。

自定义数据目录：

```bash
mvn javafx:run -Dscreenwolf.data=D:/ScreenWolfData
```

## 数据目录

默认是运行目录下的 `data/`：

```
data/
├── settings.properties
└── pets/
    └── demo_wolf/
        ├── pet.properties
        ├── icon.png          # 可选，宠物列表图标
        └── frames/
            ├── default_0001.png
            └── ...
```

`settings.properties` 默认值：

- 宠物大小：`4` 倍（Demo 帧 64×64，显示为 256×256）
- 动画速度：`1.0x`
- 始终置顶：`true`

旧版的 `scale=3.845` 这类小数会自动四舍五入迁移为整数倍（4）。

### 宠物格式

`pet.properties`（UTF-8）：

```properties
name=小灰狼
fps=8
frames=frames
```

- `frames` 中的 `.png/.jpg/.jpeg/.gif` 按文件名自然排序。
- 所有帧应保持同一尺寸；第一帧尺寸作为基准。
- 可选 `icon.png` 作为宠物列表图标，没有则使用第一帧。
- 添加宠物时在「宠物」窗口选择包含 `pet.properties` 的文件夹，程序会复制到 `data/pets/<文件夹名>`；删除会移除整个文件夹。

项目自带示例宠物 `data/pets/demo_wolf`。

## 像素清晰度

- 宠物大小使用整数倍（1–8 倍）。
- `ImageView.setSmooth(false)`，关闭插值。
- 窗口尺寸 = 帧尺寸 × 整数倍，避免小数缩放。
- 旧版模糊的原因是小数倍缩放 + 平滑插值。

## 任务栏

宠物窗口以管理窗口为 `owner`（`Stage.initOwner`），因此不会在任务栏生成独立条目。
游戏运行期间管理窗口保持显示，关闭请求会被忽略，避免 owner 隐藏导致宠物窗口异常。

## 托盘中文

AWT 原生 `PopupMenu` 在 Windows 上会把中文渲染成方块，因此托盘菜单改为 JavaFX `ContextMenu`。
`ContextMenu` 需要一个可见 owner：每次弹出时创建一个离屏、1×1、几乎透明的 `StageStyle.UTILITY`
owner，菜单关闭后销毁；该 owner 带 `WS_EX_TOOLWINDOW`，不会出现在任务栏。

## 代码结构

```
screenwolf2/
├── pom.xml
├── data/pets/demo_wolf/
└── src/main/java/com/pinkcandy/screenwolf/
    ├── Launcher.java         入口
    ├── ScreenWolfApp.java    管理窗口、开始/结束、生命周期
    ├── SettingsStage.java    设置（滑块 + 键盘输入）
    ├── PetsStage.java        宠物管理（图标列表、添加/删除）
    ├── AboutStage.java       关于
    ├── PetStage.java         桌宠透明窗口（帧动画/拖拽/owner/像素缩放）
    ├── PetRepository.java    宠物目录扫描/复制/删除
    ├── PetDefinition.java    宠物元数据 + 帧 + 图标
    ├── AppSettings.java      设置读写与旧版迁移
    ├── Assets.java           Logo/图标/托盘图标
    └── TrayService.java      托盘图标 + JavaFX 菜单
```

## 验证情况

- `mvn clean package`：构建成功（JDK 25，JavaFX 25.0.5）。
- `SmokeApp`：设置/宠物/关于窗口构造、9 帧动画播放，输出 `PET SMOKE OK frames=9`。
- `StartSmoke`：管理窗口 Logo/图标/可缩放、5 个按钮、开始后禁用其它按钮、宠物窗口 owner、关闭平滑、整数缩放、结束游戏恢复按钮，输出 `START SMOKE OK`。
- 托盘菜单中文已用截图确认（JavaFX ContextMenu），AWT 原生菜单对照确认会显示方块。
- 未验证：多显示器/DPI 实机、托盘点击的人工操作、非 Windows 平台。

## 已知限制

- 宠物位置不持久化，重启回到默认位置。
- 只按主屏摆放/限制，没有多显示器适配。
- 设置中增删宠物后需要重新开始游戏才刷新当前画面。
- 没有代码插件，宠物是纯数据目录。
- 只在 Windows 上验证。
