"""只发布已通过构建校验的 Fabric 通用包。"""

import json
import os
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile

MODRINTH = "https://api.modrinth.com/v2"
CURSEFORGE = "https://minecraft.curseforge.com/api"


def request(url, header, *fields):
    # 通过标准输入传递令牌，不放入命令行或构建日志。
    args = ["curl", "--silent", "--show-error", "--fail-with-body", "--max-time", "120",
            "--user-agent", f"{os.environ['GITHUB_REPOSITORY']}/release", "--header", "@-"]
    if not fields:
        args.extend(["--retry", "3"])
    result = subprocess.run([*args, *fields, url], input=header + "\n", text=True,
                            stdout=subprocess.PIPE)
    if result.returncode:
        raise RuntimeError(f"请求 {url} 失败，curl {result.returncode}: {result.stdout[:500]}")
    return json.loads(result.stdout)


def require_versions(versions, available):
    missing = [v for v in versions if v not in available]
    if missing:
        raise ValueError("平台尚未提供以下版本或标签，已停止上传：" + ", ".join(missing))


def publish_modrinth(project, jar, version, versions, channel, notes, quickshulker):
    if not re.fullmatch(r"[A-Za-z0-9]+", project):
        raise ValueError("请使用 Modrinth 项目 ID")
    header = "Authorization: " + os.environ["TOKEN"]
    tags = request(f"{MODRINTH}/tag/game_version", header)
    require_versions(versions, {tag["version"] for tag in tags})

    # Fabric API、MaLiLib 必需，Litematica 和指定的 QuickShulker 分支可选。
    dependencies = {"P7dR8mSH": "required", "GcWjdA9I": "required", "bEpr0Arc": "optional"}
    if quickshulker:
        dependencies[quickshulker] = "optional"
    data = {
        "project_id": project, "name": f"SDK Client {version} (Fabric)",
        "version_number": version, "version_type": channel, "changelog": notes,
        "game_versions": versions, "loaders": ["fabric"], "environment": "client_only",
        "featured": False,
        "dependencies": [{"project_id": key, "dependency_type": kind}
                         for key, kind in dependencies.items()],
        "file_parts": ["file"], "primary_file": "file",
    }
    return request(f"{MODRINTH}/version", header,
                   "--form-string", "data=" + json.dumps(data, ensure_ascii=False),
                   "--form", f"file=@{jar};type=application/java-archive")


def curseforge_version_ids(versions, tags, types):
    # 模组、Bukkit 插件和附加包可能有同名版本，必须先匹配分类。
    slugs = {item["id"]: item["slug"] for item in types}
    expected = dict.fromkeys(versions, "minecraft")
    expected.update(Fabric="modloader", Client="environment")
    ids = {}
    for tag in tags:
        name = tag["name"]
        if name not in expected:
            continue
        type_id = tag["gameVersionTypeID"]
        slug = slugs.get(type_id, "")
        # 只匹配正式版分类，如 minecraft_1.21、minecraft-26-1。
        category = "minecraft" if re.fullmatch(r"minecraft[-_]\d+(?:[-.]\d+)*", slug) else slug
        if category != expected[name]:
            print(f"忽略 CurseForge 同名项 {name}，ID {tag['id']}，分类 {slug or type_id}")
            continue
        if name in ids and ids[name] != tag["id"]:
            raise ValueError(f"CurseForge 的 {name} 匹配到多个 ID，{ids[name]} 和 {tag['id']}")
        ids[name] = tag["id"]

    require_versions(expected, ids)
    print("CurseForge 版本映射", {name: ids[name] for name in expected}, flush=True)
    return [ids[name] for name in expected]


def publish_curseforge(project, jar, version, versions, channel, notes, quickshulker):
    if not project.isdecimal():
        raise ValueError("请使用 CurseForge 数字项目 ID")
    header = "X-Api-Token: " + os.environ["TOKEN"]
    tags = request(f"{CURSEFORGE}/game/versions", header)
    types = request(f"{CURSEFORGE}/game/version-types", header)

    dependencies = {"fabric-api": "requiredDependency", "malilib": "requiredDependency",
                    "litematica": "optionalDependency"}
    if quickshulker:
        dependencies[quickshulker] = "optionalDependency"
    metadata = {
        "displayName": f"SDK Client {version} (Fabric)", "releaseType": channel,
        "changelog": notes, "changelogType": "markdown",
        "gameVersions": curseforge_version_ids(versions, tags, types),
        "relations": {"projects": [{"slug": slug, "type": kind}
                                   for slug, kind in dependencies.items()]},
    }
    return request(f"{CURSEFORGE}/projects/{project}/upload-file", header,
                   "--form-string", "metadata=" + json.dumps(metadata, ensure_ascii=False),
                   "--form", f"file=@{jar};type=application/java-archive")


def main():
    platform = os.environ["PLATFORM"]
    for key in ("PROJECT_ID", "TOKEN"):
        if not os.getenv(key):
            raise ValueError(f"请配置 {platform}_{key}")

    # 手动补发读取已发布的 Release，正常发布读取事件载荷。
    if release_file := os.getenv("RELEASE_FILE"):
        release = json.loads(Path(release_file).read_text())
    else:
        release = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())["release"]
    jar, = Path("dist").glob("*.jar")
    with ZipFile(jar) as archive:
        meta = json.loads(archive.read("fabric.mod.json"))
    version = meta["version"]
    if meta["id"] != "sdk-client-wrapper" or release["tag_name"].removeprefix("v") != version:
        raise ValueError("通用包与 Release 标签不符")

    channel = "beta" if release["prerelease"] else "release"
    if re.search(r"-alpha(?:\b|\d)", version, re.I):
        channel = "alpha"
    elif re.search(r"-(beta|rc)(?:\b|\d)", version, re.I):
        channel = "beta"
    notes = release.get("body") or release["html_url"]
    publish = {"MODRINTH": publish_modrinth, "CURSEFORGE": publish_curseforge}[platform]
    result = publish(os.environ["PROJECT_ID"], jar, version, meta["depends"]["minecraft"],
                     channel, notes, os.getenv("QUICKSHULKER"))
    print(f"{platform} 已发布 {jar.name}，文件或版本 ID 为 {result['id']}")


if __name__ == "__main__":
    main()
