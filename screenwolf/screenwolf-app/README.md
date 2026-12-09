# screenwolf-app

ScreenWolf 的 JavaFX 宿主程序：管理窗口、设置、宠物管理、托盘、宠物 jar 加载与运行时。

## 运行

在仓库根目录：

```bash
mvn install
mvn -pl screenwolf-app javafx:run
```

## 代码结构

```
src/main/java/com/pinkcandy/screenwolf/
├── Launcher.java            入口
├── ScreenWolfApp.java       管理窗口、开始/结束、生命周期
├── AppInfo.java             名称 / 作者 / 版本
├── AppSettings.java         全局设置
├── SettingsStage.java       设置窗口
├── PetsStage.java           宠物 jar 列表 / 导入 / 删除
├── Ui.java                  统一界面组件与图标
├── Assets.java              Logo / 图标 / 托盘图标
├── TrayService.java         托盘
├── data/
│   └── DataDirectory.java   数据目录解析
├── loader/
│   ├── PetDirectory.java    扫描 / 导入 / 删除宠物 jar
│   ├── PetJarLoader.java    解析 pet.properties 与帧、创建类加载器
│   ├── PetClassLoader.java  每宠物类加载隔离
│   └── LoadedPet.java       已加载的宠物（元数据 + 帧 + 类）
└── runtime/
    ├── PetRuntime.java      多宠物生命周期与每帧推进
    ├── PetSession.java      PetContext 实现、事件派发、存档
    ├── PetWindow.java       透明窗口 + Canvas 帧动画（PetView 实现）
    ├── PetBubble.java       消息气泡
    ├── GlobalInput.java     全局键鼠统计（含降级）
    └── NativeInputHook.java JNativeHook 系统钩子
```

界面主题在 `src/main/resources/theme.css`，图标在 `src/main/resources/icons/`。

## 数据目录

默认工作目录下的 `data/`，可用 `--data` / `-Dscreenwolf.data` / `SCREENWOLF_DATA` 指定。
`mvn javafx:run` 的配置会把数据目录指向仓库根目录的 `data/`。

## 说明

- 管理窗口是宠物窗口的隐藏 owner，宠物不会在任务栏生成独立条目。
- 宠物窗口使用 `StageStyle.TRANSPARENT` + `Canvas`，整数倍最近邻缩放。
- 宠物代码只依赖 `screenwolf-api`，不依赖本模块。
