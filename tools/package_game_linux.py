#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""ScreenWolf Linux 打包脚本

用途：调用 Maven 与 jpackage 生成免安装的 Linux 可执行程序。
用法：
    python3 tools/package_game_linux.py
    python3 tools/package_game_linux.py --skip-build --no-archive
"""

from __future__ import annotations

import argparse
import os
import platform
import re
import shutil
import stat
import subprocess
import sys
import tarfile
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
WORK_DIR = ROOT / "build" / "package-linux"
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
        try:
            os.chmod(target, stat.S_IWUSR | stat.S_IRUSR | stat.S_IXUSR)
        except OSError:
            pass
        function(target)

    if sys.version_info >= (3, 12):
        shutil.rmtree(path, onexc=clear_readonly)
    else:
        shutil.rmtree(path, onerror=clear_readonly)


def delete_old_app_image(app_image: Path) -> None:
    try:
        remove_tree(app_image)
    except PermissionError as error:
        fail(f"无法清理旧的打包目录 {app_image}：{error}。请先关闭正在运行的 {APP_NAME} 后重试")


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
    java_home = os.environ.get("JAVA_HOME", "").strip()
    if java_home:
        candidate = Path(java_home) / "bin" / "jpackage"
        if candidate.is_file():
            return candidate
    found = shutil.which("jpackage")
    if found:
        return Path(found)
    fail("找不到 jpackage，请安装 JDK 25 并把它加入 PATH，或设置 JAVA_HOME")


def find_maven() -> Path:
    for variable in ("MAVEN_HOME", "M2_HOME"):
        home = os.environ.get(variable, "").strip()
        if not home:
            continue
        candidate = Path(home) / "bin" / "mvn"
        if candidate.is_file():
            return candidate
    found = shutil.which("mvn")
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


def check_icon(png_path: Path) -> None:
    if not png_path.is_file():
        fail(f"找不到图标文件：{png_path}")
    data = png_path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        fail(f"图标文件不是有效的 PNG：{png_path}")
    width = int.from_bytes(data[16:20], "big")
    height = int.from_bytes(data[20:24], "big")
    if not (0 < width <= 512 and 0 < height <= 512):
        fail(f"图标尺寸必须不超过 512x512，当前为 {width}x{height}：{png_path}")
    log(f"使用图标：{png_path}（{width}x{height}）")


def package_app(
    jpackage: Path,
    env: dict,
    stage_input: Path,
    icon: Path,
    app_version: str,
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
    run(command, cwd=ROOT, env=env)
    app_image = ARTIFACT_DIR / APP_NAME
    launcher = app_image / "bin" / APP_NAME
    if not launcher.is_file():
        fail(f"jpackage 未生成预期的可执行文件：{launcher}")
    try:
        launcher.chmod(launcher.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    except OSError:
        pass
    return app_image


def directory_size(path: Path) -> int:
    return sum(item.stat().st_size for item in path.rglob("*") if item.is_file())


def archive_app_image(app_image: Path, archive_path: Path) -> None:
    archive_path.unlink(missing_ok=True)
    with tarfile.open(archive_path, "w:gz") as archive:
        archive.add(app_image, arcname=APP_NAME)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="一键把 ScreenWolf 打包成免安装的 Linux 可执行程序（jpackage app-image）"
    )
    parser.add_argument(
        "--skip-build",
        action="store_true",
        help="跳过 Maven clean install，复用 target 下已有产物（此前需至少完整打包过一次）",
    )
    parser.add_argument("--no-archive", action="store_true", help="不生成分发的 tar.gz 压缩包")
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    if not sys.platform.startswith("linux"):
        fail("本脚本只支持在 Linux 上打包 Linux 可执行程序")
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

    log("[2/4] 检查应用图标")
    check_icon(ICON_PNG)

    log("[3/4] 调用 jpackage 生成免安装程序目录")
    app_image = package_app(jpackage, env, stage_input, ICON_PNG, jpackage_version)
    size_mb = directory_size(app_image) / (1024 * 1024)
    log(f"程序目录：{app_image}（{size_mb:.1f} MB）")

    log("[4/4] 生成分发压缩包")
    if args.no_archive:
        log("已跳过 tar.gz 压缩")
    else:
        arch = platform.machine().lower()
        arch = {"amd64": "x64", "x86_64": "x64", "aarch64": "arm64", "arm64": "arm64"}.get(arch, arch)
        archive_path = ARTIFACT_DIR / f"{APP_NAME}-{version}-linux-{arch}.tar.gz"
        archive_app_image(app_image, archive_path)
        archive_mb = archive_path.stat().st_size / (1024 * 1024)
        log(f"分发压缩包：{archive_path}（{archive_mb:.1f} MB）")

    elapsed = time.monotonic() - started_at
    log("打包完成！")
    log(f"启动程序：{app_image / 'bin' / APP_NAME}")
    log(f"打包后默认数据目录：{app_image / 'data'}（程序目录只读时改用 ~/.local/share/{APP_NAME}/data）")
    log(f"总耗时：{elapsed:.1f} 秒")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\n[package] 已取消", file=sys.stderr)
        raise SystemExit(130)
