"""构建全部版本，校验通用包与独立包一致。"""

import json
import os
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile


def verify(version):
    versions = json.loads(Path("settings.json").read_text())["versions"]
    if not versions or len(versions) != len(set(versions)):
        raise ValueError("settings.json 中的游戏版本为空或重复")

    wrapper = Path(f"ModWrapper/build/libs/sdk-client-{version}.jar")
    jars = {f"sdk-client-mc{mc}-{version}.jar": mc for mc in versions}
    if set(wrapper.parent.glob("*.jar")) != {wrapper}:
        raise ValueError(f"通用包缺失或存在其他版本，请检查 {wrapper.parent}")
    if {p.name for p in Path("build/libs").glob("*.jar")} != jars.keys():
        raise ValueError("独立包列表与 settings.json 不一致")

    with ZipFile(wrapper) as archive:
        meta = json.loads(archive.read("fabric.mod.json"))
        if (meta["id"] != "sdk-client-wrapper" or meta["version"] != version
                or meta["depends"]["minecraft"] != versions):
            raise ValueError("通用包的模组版本或游戏版本不匹配")
        if [item["file"] for item in meta["jars"]] != [f"META-INF/jars/{name}" for name in jars]:
            raise ValueError("通用包的嵌套 JAR 清单不匹配")

        for name, mc in jars.items():
            path = Path("build/libs") / name
            if archive.read(f"META-INF/jars/{name}") != path.read_bytes():
                raise ValueError(f"通用包中的 {name} 与独立包不一致")
            with ZipFile(path) as jar:
                mod = json.loads(jar.read("fabric.mod.json"))
                if (mod["id"], mod["version"], mod["depends"]["minecraft"]) != (
                    "sdk-client", f"{version}+mc{mc}", mc
                ):
                    raise ValueError(f"{name} 的 Fabric 元数据不匹配")
    print(f"已校验 {wrapper.name} 和 {len(jars)} 个独立包")


def main():
    # 发布时让标签同时决定文件名、外层版本和所有子包版本。
    tag = os.getenv("RELEASE_TAG")
    if tag:
        version = tag.removeprefix("v")
        if not re.fullmatch(r"\d+(?:\.\d+)*(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?", version):
            raise ValueError("Release 标签应为 v1.2.3、1.2.3 或 v1.2.3-beta.1 等版本号")
    else:
        properties = Path("gradle.properties").read_text().splitlines()
        version = next(line.split("=", 1)[1].strip() for line in properties
                       if line.startswith("mod_version="))

    subprocess.run(["./gradlew", "--no-daemon", "--console=plain", f"-Pmod_version={version}",
                    "build", "collectJars"], check=True)
    verify(version)


if __name__ == "__main__":
    main()
