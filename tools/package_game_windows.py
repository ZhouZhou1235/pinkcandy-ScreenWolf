#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""ScreenWolf Windows 打包脚本

用途：调用 Maven 与 jpackage 生成免安装的 Windows 可执行程序。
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

ROOT = Path(__file__).resolve().parents[1]
PROJECT_DIR = ROOT / "screenwolf"
MAIN_POM = PROJECT_DIR / "pom.xml"
APP_MODULE_DIR = PROJECT_DIR / "screenwolf-app"
MAIN_JAR_NAME = "screenwolf.jar"
MAIN_CLASS = "com.pinkcandy.screenwolf.Launcher"
APP_NAME = "ScreenWolf"
APP_VENDOR = "pinkcandyzhou"
APP_DESCRIPTION = "ScreenWolf - a desktop pet game by pinkcandyzhou"
ICON_PNG = APP_MODULE_DIR / "src" / "main" / "resources" / "images" / "icon.png"
RUNTIME_MODULES = ("java.base", "java.desktop", "java.logging", "jdk.jfr")
WORK_DIR = ROOT / "build" / "package-windows"
ARTIFACT_DIR = ROOT / "artifacts"


def log(message: str) -> None:
    print(f"[package] {message}", flush=True)


def fail(message: str):
    print(f"[package] 错误：{message}", file=sys.stderr, flush=True)
    raise SystemExit(1)


def run(command: list, *, cwd: Path | None = None, env: dict | None = None) -> None:
    printable = subprocess.list2cmdline([str(part) for part in command])
    log(f"执行：{printable}")
    result = subprocess.run([str(part) for part in command], cwd=str(cwd) if cwd else None, env=env)
    if result.returncode != 0:
        raise SystemExit(f"[package] 错误：命令执行失败（退出码 {result.returncode}）：{printable}")


def remove_tree(path: Path) -> None:
    if not path.exists():
        return

    def clear_readonly(function, target, _error):
        os.chmod(target, stat.S_IWRITE)
        function(target)

    if sys.version_info >= (3, 12):
        shutil.rmtree(path, onexc=clear_readonly)
    else:
        shutil.rmtree(path, onerror=clear_readonly)


def delete_old_app_image(app_image: Path) -> None:
    try:
        remove_tree(app_image)
    except PermissionError as error:
        fail(f"无法清理旧的打包目录 {app_image}：{error}。请先关闭正在运行的 {APP_NAME}.exe 后重试")


def read_project_version() -> str:
    try:
        root = ET.parse(MAIN_POM).getroot()
    except (OSError, ET.ParseError) as error:
        fail(f"无法解析 {MAIN_POM}：{error}")
    version = (root.findtext("{*}version") or "").strip()
    if not version or "${" in version:
        fail(f"无法从 {MAIN_POM} 读取项目版本号")
    return version


def to_dotted_version(version: str) -> str:
    parts = [str(int(part)) for part in re.findall(r"\d+", version)]
    if not parts:
        fail(f"项目版本号 {version!r} 无法转换成 jpackage 可用的数字版本号")
    return ".".join(parts)


def find_jpackage() -> Path:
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
    env = os.environ.copy()
    java_home = jpackage.parent.parent
    env["JAVA_HOME"] = str(java_home)
    env["PATH"] = str(jpackage.parent) + os.pathsep + env.get("PATH", "")
    return env


def build_project(mvn: Path, env: dict, skip_build: bool, stage_input: Path) -> None:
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
    data = png_path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        fail(f"图标文件不是有效的 PNG：{png_path}")
    width = int.from_bytes(data[16:20], "big")
    height = int.from_bytes(data[20:24], "big")
    if not (0 < width <= 256 and 0 < height <= 256):
        fail(f"图标尺寸必须不超过 256x256，当前为 {width}x{height}：{png_path}")
    header = struct.pack("<HHH", 0, 1, 1)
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
    return sum(item.stat().st_size for item in path.rglob("*") if item.is_file())


def zip_app_image(app_image: Path, zip_path: Path) -> None:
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
