# 小灰狼示例宠物（demo）

这是一个完整的 ScreenWolf 桌宠示例：资产全部在 jar 内，代码只依赖 `screenwolf-api`。

## 目录

```
demo/
├── pom.xml
└── src/main/
    ├── java/com/pinkcandy/screenwolf/demo/wolf/WolfPet.java
    └── resources/
        ├── pet.properties
        ├── icon.png
        └── assets/animations/
            ├── default/  focus/  press/  dizzy/
            └── touch/    rest/   move/   sad/  special/
```

## 构建

在仓库根目录：

```bash
mvn -pl demo -am package
```

产物是 `demo/target/demo_wolf.jar`，并会自动复制到 `data/pets/demo_wolf.jar`。
也可以直接运行 `mvn package` 构建全部模块。

## 运行

```bash
# 先安装 API 到本地 Maven 仓库，再启动主程序
mvn install
mvn -pl screenwolf-app javafx:run
```

程序默认读取仓库根目录的 `data/`，构建 demo 时已经把 `demo_wolf.jar` 复制到 `data/pets/`。
也可以把 `demo/target/demo_wolf.jar` 复制到任意数据目录的 `pets/` 下，再用 `--data` 指定。

## 修改示例

- 动画名映射、帧率、摇晃/休息阈值都在 `src/main/resources/pet.properties`。
- 行为扩展在 `WolfPet`：重写 `onKeyActivity`、`onWheel`、`onShaken` 等钩子，
  或重写 `animationIdle()` / `desiredAnimation()`。
- 宠物入口类由 `pet.properties` 的 `main` 指定；删除 `main` 会退化为 `BasicPet` 纯数据宠物。
