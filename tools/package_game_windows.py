#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""一键把 ScreenWolf 打包成免安装的 Windows 可执行程序。

流程：
    1. 读取 screenwolf/pom.xml 中的项目版本号
    2. 用 Maven 构建主程序并收集运行时依赖
    3. 确认主程序 jar 清单带有 Implementation-Version（保证程序内显示真实版本号）
    4. 由 images/icon.png 生成 exe 图标
    5. 调用 JDK 自带的 jpackage 生成 app-image（免安装目录，含内嵌 JRE）
    6. 把整个目录压缩成可直接分发的 zip

数据目录说明：
    打包后的程序由 jpackage 启动器运行时，优先把数据放在程序目录旁的 data（免安装、
    可整体拷贝迁移）；程序目录只读时自动改用 %LOCALAPPDATA%\\ScreenWolf\\data，
    避免以任意工作目录启动或权限不足时无法创建 entities/save/logs 而导致实体加载失败。
    仍可用 --data 参数、-Dscreenwolf.data 或 SCREENWOLF_DATA 覆盖。

用法：
    python tools/package_game_windows.py
    python tools/package_game_windows.py --skip-build --no-zip
    python tools/package_game_windows.py --console
"""

from __future__ import annotations

import argparse
import os
import platform
import re
import shutil
import stat
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

# 项目根目录（tools 的上一级）
ROOT = Path(__file__).resolve().parents[1]
# Maven 聚合工程目录
PROJECT_DIR = ROOT / "screenwolf"
# 聚合 pom
MAIN_POM = PROJECT_DIR / "pom.xml"
# 主程序模块目录
APP_MODULE_DIR = PROJECT_DIR / "screenwolf-app"
# 主程序 jar 名（由 pom 的 finalName 决定）
MAIN_JAR_NAME = "screenwolf.jar"
# 主类
MAIN_CLASS = "com.pinkcandy.screenwolf.Launcher"
# 应用名，决定输出目录与 exe 文件名
APP_NAME = "ScreenWolf"
# 应用开发商与描述，写入 exe 属性
APP_VENDOR = "pinkcandyzhou"
APP_DESCRIPTION = "ScreenWolf - a desktop pet game by pinkcandyzhou"
# 程序图标源文件
ICON_PNG = APP_MODULE_DIR / "src" / "main" / "resources" / "images" / "icon.png"
# 运行时镜像需要的最小 JDK 模块集合（由 jdeps 分析主程序与依赖得出）
RUNTIME_MODULES = ("java.base", "java.desktop", "java.logging", "jdk.jfr")
# 打包中间产物目录（已被 .gitignore 忽略）
WORK_DIR = ROOT / "build" / "package-windows"
# 最终产物目录（已被 .gitignore 忽略）
ARTIFACT_DIR = ROOT / "artifacts"


def log(message: str) -> None:
    """打印带统一前缀的进度信息。"""
    print(f"[package] {message}", flush=True)


def fail(message: str):
    """打印错误并以非零状态退出。"""
    print(f"[package] 错误：{message}", file=sys.stderr, flush=True)
    raise SystemExit(1)


def run(command: list, *, cwd: Path | None = None, env: dict | None = None) -> None:
    """执行外部命令，失败时抛出带退出码的异常。"""
    printable = subprocess.list2cmdline([str(part) for part in command])
    log(f"执行：{printable}")
    result = subprocess.run([str(part) for part in command], cwd=str(cwd) if cwd else None, env=env)
    if result.returncode != 0:
        raise SystemExit(f"[package] 错误：命令执行失败（退出码 {result.returncode}）：{printable}")


def remove_tree(path: Path) -> None:
    """删除目录树，自动去掉只读属性（jpackage 生成的 exe 带只读位）。"""
    if not path.exists():
        return

    def clear_readonly(function, target, _error):
        # 只读文件在 Windows 上无法直接删除，先去掉只读位再重试
        os.chmod(target, stat.S_IWRITE)
        function(target)

    if sys.version_info >= (3, 12):
        shutil.rmtree(path, onexc=clear_readonly)
    else:
        shutil.rmtree(path, onerror=clear_readonly)


def delete_old_app_image(app_image: Path) -> None:
    """删除上一次生成的程序目录，若文件仍被占用则给出明确提示。"""
    try:
        remove_tree(app_image)
    except PermissionError as error:
        fail(f"无法清理旧的打包目录 {app_image}：{error}。请先关闭正在运行的 {APP_NAME}.exe 后重试")


def read_project_version() -> str:
    """从聚合 pom 读取项目版本号，例如 2026.12_1。"""
    try:
        root = ET.parse(MAIN_POM).getroot()
    except (OSError, ET.ParseError) as error:
        fail(f"无法解析 {MAIN_POM}：{error}")
    version = (root.findtext("{*}version") or "").strip()
    if not version or "${" in version:
        fail(f"无法从 {MAIN_POM} 读取项目版本号")
    return version


def to_dotted_version(version: str) -> str:
    """转换成 jpackage 接受的纯数字点分版本号，如 2026.12_1 -> 2026.12.1。"""
    parts = [str(int(part)) for part in re.findall(r"\d+", version)]
    if not parts:
        fail(f"项目版本号 {version!r} 无法转换成 jpackage 可用的数字版本号")
    return ".".join(parts)


def find_jpackage() -> Path:
    """优先在 JAVA_HOME 中查找 jpackage，其次查找 PATH。"""
    exe_name = "jpackage.exe" if os.name == "nt" else "jpackage"
    java_home = os.environ.get("JAVA_HOME", "").strip()
    if java_home:
        candidate = Path(java_home) / "bin" / exe_name
        if candidate.is_file():
            return candidate
    found = shutil.which(exe_name)
    if found:
        return Path(found)
    fail("找不到 jpackage，请安装 JDK 25 并把它加入 PATH，或设置 JAVA_HOME")


def find_maven() -> Path:
    """优先在 MAVEN_HOME/M2_HOME 中查找 mvn，其次查找 PATH。"""
    names = ("mvn.cmd", "mvn.bat", "mvn") if os.name == "nt" else ("mvn",)
    for variable in ("MAVEN_HOME", "M2_HOME"):
        home = os.environ.get(variable, "").strip()
        if not home:
            continue
        for name in names:
            candidate = Path(home) / "bin" / name
            if candidate.is_file():
                return candidate
    for name in names:
        found = shutil.which(name)
        if found:
            return Path(found)
    fail("找不到 Maven，请安装 Maven 3.9 并把它加入 PATH，或设置 MAVEN_HOME")


def tool_environment(jpackage: Path) -> dict:
    """构造子进程环境：让 Maven 与 jpackage 使用同一个 JDK。"""
    env = os.environ.copy()
    # jpackage 位于 <jdk>/bin，父目录即本次打包使用的 JDK
    java_home = jpackage.parent.parent
    env["JAVA_HOME"] = str(java_home)
    env["PATH"] = str(jpackage.parent) + os.pathsep + env.get("PATH", "")
    return env


def build_project(mvn: Path, env: dict, skip_build: bool, stage_input: Path) -> None:
    """构建项目并把运行时依赖收集到 jpackage 输入目录。"""
    if not skip_build:
        run(
            [mvn, "-B", "-ntp", "-f", MAIN_POM, "clean", "install", "-DskipTests"],
            cwd=ROOT,
            env=env,
        )
    else:
        log("跳过 Maven 构建，复用 target 下已有产物")
    main_jar = APP_MODULE_DIR / "target" / MAIN_JAR_NAME
    if not main_jar.is_file():
        fail(f"找不到主程序 jar：{main_jar}，请先完成一次完整构建")
    # 收集 screenwolf-app 的运行时依赖（含 screenwolf-api、JavaFX、JNativeHook）
    run(
        [
            mvn, "-B", "-ntp", "-f", MAIN_POM, "-pl", "screenwolf-app",
            "dependency:copy-dependencies",
            "-DincludeScope=runtime",
            f"-DoutputDirectory={stage_input}",
        ],
        cwd=ROOT,
        env=env,
    )
    shutil.copy2(main_jar, stage_input / MAIN_JAR_NAME)


def ensure_manifest_version(jar_path: Path, version: str) -> None:
    """兜底保证主程序 jar 清单带有正确的 Implementation-Version。

    正常情况下 screenwolf-app/pom.xml 已把项目版本写入清单，这里再校验一次；
    若清单缺失或版本不一致就重写清单，避免打包后界面显示 development。
    """
    manifest_name = "META-INF/MANIFEST.MF"
    with zipfile.ZipFile(jar_path) as jar:
        try:
            manifest = jar.read(manifest_name).decode("utf-8", errors="replace")
        except KeyError:
            manifest = "Manifest-Version: 1.0\r\n"
    pattern = re.compile(r"^Implementation-Version:\s*(.*)$", re.MULTILINE)
    match = pattern.search(manifest)
    if match and match.group(1).strip() == version:
        log(f"主程序清单版本号已确认：{version}")
        return
    log(f"修正主程序清单 Implementation-Version -> {version}")
    lines = manifest.replace("\r\n", "\n").replace("\r", "\n").rstrip("\n").split("\n")
    lines = [line for line in lines if not line.startswith("Implementation-Version:")]
    lines.append(f"Implementation-Version: {version}")
    new_manifest = ("\r\n".join(lines) + "\r\n\r\n").encode("utf-8")
    temp_jar = jar_path.with_name(jar_path.name + ".tmp")
    with zipfile.ZipFile(jar_path) as source, zipfile.ZipFile(temp_jar, "w") as target:
        target.writestr(manifest_name, new_manifest)
        for info in source.infolist():
            if info.filename.upper() == manifest_name.upper():
                continue
            target.writestr(info, source.read(info.filename))
    os.replace(temp_jar, jar_path)


def build_icon(png_path: Path, ico_path: Path) -> None:
    """把 256x256 的 PNG 图标封装成单帧 ICO 供 jpackage 使用。

    纯标准库实现，不依赖 Pillow：ICO 允许直接存放 PNG 数据，Windows Vista 及以上支持。
    """
    data = png_path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        fail(f"图标文件不是有效的 PNG：{png_path}")
    width = int.from_bytes(data[16:20], "big")
    height = int.from_bytes(data[20:24], "big")
    if not (0 < width <= 256 and 0 < height <= 256):
        fail(f"图标尺寸必须不超过 256x256，当前为 {width}x{height}：{png_path}")
    # ICONDIR：保留位 0、类型 1（图标）、图像数量 1
    header = struct.pack("<HHH", 0, 1, 1)
    # ICONDIRENTRY：宽高（256 用 0 表示）、调色板 0、保留 0、平面 1、位深 32、数据长度、偏移
    entry = struct.pack(
        "<BBBBHHII",
        width & 0xFF,
        height & 0xFF,
        0,
        0,
        1,
        32,
        len(data),
        len(header) + 16,
    )
    ico_path.parent.mkdir(parents=True, exist_ok=True)
    ico_path.write_bytes(header + entry + data)
    log(f"已生成图标：{ico_path}")


def package_app(
    jpackage: Path,
    env: dict,
    stage_input: Path,
    icon: Path,
    app_version: str,
    console: bool,
) -> Path:
    """调用 jpackage 生成免安装的 app-image 目录。"""
    command = [
        jpackage,
        "--type", "app-image",
        "--name", APP_NAME,
        "--dest", ARTIFACT_DIR,
        "--input", stage_input,
        "--main-jar", MAIN_JAR_NAME,
        "--main-class", MAIN_CLASS,
        "--icon", icon,
        "--app-version", app_version,
        "--vendor", APP_VENDOR,
        "--description", APP_DESCRIPTION,
        "--add-modules", ",".join(RUNTIME_MODULES),
        # 与开发启动参数保持一致，避免 JavaFX/JNativeHook 加载本地库时被新版 JDK 限制
        "--java-options", "--enable-native-access=ALL-UNNAMED",
    ]
    if console:
        command.append("--win-console")
    run(command, cwd=ROOT, env=env)
    app_image = ARTIFACT_DIR / APP_NAME
    exe = app_image / f"{APP_NAME}.exe"
    if not exe.is_file():
        fail(f"jpackage 未生成预期的可执行文件：{exe}")
    return app_image


def directory_size(path: Path) -> int:
    """统计目录内所有文件的总字节数。"""
    return sum(item.stat().st_size for item in path.rglob("*") if item.is_file())


def zip_app_image(app_image: Path, zip_path: Path) -> None:
    """把 app-image 目录压缩成 zip，压缩包内保留顶层 ScreenWolf 目录。"""
    zip_path.unlink(missing_ok=True)
    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        for item in sorted(app_image.rglob("*")):
            relative = item.relative_to(app_image).as_posix()
            arcname = f"{APP_NAME}/{relative}"
            if item.is_dir():
                archive.writestr(arcname + "/", b"")
            else:
                archive.write(item, arcname)


def parse_args() -> argparse.Namespace:
    """解析命令行参数。"""
    parser = argparse.ArgumentParser(
        description="一键把 ScreenWolf 打包成免安装的 Windows 可执行程序（jpackage app-image）"
    )
    parser.add_argument(
        "--skip-build",
        action="store_true",
        help="跳过 Maven clean install，复用 target 下已有产物（此前需至少完整打包过一次）",
    )
    parser.add_argument("--no-zip", action="store_true", help="不生成分发的 zip 压缩包")
    parser.add_argument("--console", action="store_true", help="保留控制台窗口，便于排查启动问题")
    return parser.parse_args()


def main() -> None:
    """脚本入口。"""
    args = parse_args()
    if os.name != "nt":
        fail("本脚本只支持在 Windows 上打包 Windows 可执行程序")
    started_at = time.monotonic()

    version = read_project_version()
    jpackage_version = to_dotted_version(version)
    jpackage = find_jpackage()
    mvn = find_maven()
    env = tool_environment(jpackage)
    log(f"项目版本：{version}（jpackage 版本号：{jpackage_version}）")
    log(f"jpackage：{jpackage}")
    log(f"Maven：{mvn}")

    # 每次打包都从干净的输入目录与旧产物开始，避免残留文件混入
    stage_input = WORK_DIR / "input"
    remove_tree(WORK_DIR)
    stage_input.mkdir(parents=True)
    ARTIFACT_DIR.mkdir(parents=True, exist_ok=True)
    delete_old_app_image(ARTIFACT_DIR / APP_NAME)

    log("[1/4] 构建项目并收集运行时依赖")
    build_project(mvn, env, args.skip_build, stage_input)
    ensure_manifest_version(stage_input / MAIN_JAR_NAME, version)

    log("[2/4] 生成应用图标")
    icon = WORK_DIR / f"{APP_NAME}.ico"
    build_icon(ICON_PNG, icon)

    log("[3/4] 调用 jpackage 生成免安装程序目录")
    app_image = package_app(jpackage, env, stage_input, icon, jpackage_version, args.console)
    size_mb = directory_size(app_image) / (1024 * 1024)
    log(f"程序目录：{app_image}（{size_mb:.1f} MB）")

    log("[4/4] 生成分发压缩包")
    if args.no_zip:
        log("已跳过 zip 压缩")
    else:
        arch = platform.machine().lower()
        arch = {"amd64": "x64", "aarch64": "arm64"}.get(arch, arch)
        zip_path = ARTIFACT_DIR / f"{APP_NAME}-{version}-windows-{arch}.zip"
        zip_app_image(app_image, zip_path)
        zip_mb = zip_path.stat().st_size / (1024 * 1024)
        log(f"分发压缩包：{zip_path}（{zip_mb:.1f} MB）")

    elapsed = time.monotonic() - started_at
    log("打包完成！")
    log(f"启动程序：{app_image / (APP_NAME + '.exe')}")
    log(f"打包后默认数据目录：{app_image / 'data'}（程序目录只读时改用 %LOCALAPPDATA%\\{APP_NAME}\\data）")
    log(f"总耗时：{elapsed:.1f} 秒")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\n[package] 已取消", file=sys.stderr)
        raise SystemExit(130)
