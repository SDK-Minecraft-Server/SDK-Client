"""离线校验 CurseForge 的版本分类和上传参数。"""

import json
import os
import unittest
from pathlib import Path
from unittest.mock import patch

import publish


class CurseForgeTest(unittest.TestCase):
    def setUp(self):
        self.types = [
            {"id": 1, "slug": "minecraft_1.21"},
            {"id": 2, "slug": "minecraft-26-1"},
            {"id": 3, "slug": "modloader"},
            {"id": 4, "slug": "environment"},
            {"id": 5, "slug": "addons"},
            {"id": 6, "slug": "minecraft-26-1-snapshot"},
        ]
        self.tags = [
            {"id": 10, "name": "1.21", "gameVersionTypeID": 1},
            {"id": 20, "name": "26.1", "gameVersionTypeID": 2},
            {"id": 30, "name": "Fabric", "gameVersionTypeID": 3},
            {"id": 40, "name": "Client", "gameVersionTypeID": 4},
        ]

    def test_same_name_in_other_categories(self):
        tags = self.tags + [
            {"id": 50, "name": "1.21", "gameVersionTypeID": 5},
            {"id": 60, "name": "26.1", "gameVersionTypeID": 99},
            {"id": 70, "name": "Fabric", "gameVersionTypeID": 4},
            {"id": 80, "name": "Client", "gameVersionTypeID": 3},
            {"id": 90, "name": "26.1", "gameVersionTypeID": 6},
        ]
        for order in (tags, tags[::-1]):
            ids = publish.curseforge_version_ids(["1.21", "26.1"], order, self.types)
            self.assertEqual(ids, [10, 20, 30, 40])

    def test_missing_or_wrong_category(self):
        for tag in self.tags:
            with self.subTest(tag=tag["name"]), self.assertRaisesRegex(ValueError, tag["name"]):
                tags = [entry for entry in self.tags if entry != tag]
                tags.append({**tag, "gameVersionTypeID": 5})
                publish.curseforge_version_ids(["1.21", "26.1"], tags, self.types)

    def test_ambiguous_version(self):
        self.tags.append({**self.tags[0], "id": 11})
        with self.assertRaisesRegex(ValueError, "多个 ID"):
            publish.curseforge_version_ids(["1.21"], self.tags, self.types)

    @patch.dict(os.environ, TOKEN="test")
    @patch.object(publish, "request")
    def test_all_supported_versions(self, request):
        versions = json.loads(Path("settings.json").read_text())["versions"]
        tags = [{"id": i, "name": v, "gameVersionTypeID": 1 if v.startswith("1.") else 2}
                for i, v in enumerate(versions, 100)]
        request.side_effect = [tags + self.tags[2:], self.types, {"id": 1}]
        publish.publish_curseforge("123", "sdk-client.jar", "0.1.0", versions,
                                  "release", "notes", None)
        args = request.call_args.args
        self.assertEqual(args[0], f"{publish.CURSEFORGE}/projects/123/upload-file")
        metadata = json.loads(args[3].removeprefix("metadata="))
        self.assertEqual(metadata["gameVersions"], [tag["id"] for tag in tags] + [30, 40])
