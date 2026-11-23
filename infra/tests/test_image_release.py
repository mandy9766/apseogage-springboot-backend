"""INF-007: exercise real release scripts with isolated fake Git/Docker, no deployment."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]
BASH = os.environ.get("BASH_EXE", shutil.which("bash") or "bash")
HEAD = "a" * 40


class ImageReleaseTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / "infra").mkdir()
        (self.root / "bin").mkdir()
        (self.root / "state").mkdir()
        for name in ("build-images.sh", "deploy.sh"):
            # Isolate the legacy absolute state directory too, so RED cannot touch host state.
            text = (ROOT / "infra" / name).read_text(encoding="utf-8")
            text = text.replace("/home/ubuntu/.apseogage", str(self.root / "state").replace("\\", "/"))
            (self.root / "infra" / name).write_text(text, encoding="utf-8", newline="\n")
        (self.root / ".env").write_text("IMAGE_TAG=previous\n", encoding="utf-8")
        self.env = dict(os.environ, PATH=str(self.root / "bin") + os.pathsep + os.environ["PATH"],
                        CALLS=str(self.root / "calls"), HEAD_SHA=HEAD, EXISTING="all",
                        KAKAO_CLIENT_ID="test-public-id", HEALTH_TIMEOUT="1")
        self.script("git", '''case "$*" in
          *diff-index*) [ "${DIRTY:-0}" = 0 ] ;;
          *--git-dir*) echo .git ;;
          *--short*) echo aaaaaaa ;;
          *--verify*) case "$*" in *bbbbbbb*) printf 'b%.0s' {1..40};; *) echo "$HEAD_SHA";; esac ;;
          *rev-parse*) echo "$HEAD_SHA" ;;
          *) exit 0 ;;
        esac''')
        self.script("flock", '[ "${LOCK_BUSY:-0}" = 0 ]')
        self.script("df", '''available="${FREE_KB:-52428800}"
        [ -f "$CALLS.pruned" ] && available="${FREE_AFTER_KB:-52428800}"
        printf 'Filesystem 1024-blocks Used Available Capacity Mounted on\\n'
        printf '/dev/root 324009984 1 %s 50%% /\\n' "$available"
        ''')
        self.script("docker", '''echo "$*" >> "$CALLS"
        if [ "$1 $2" = "builder prune" ]; then
          [ "${PRUNE_FAIL:-0}" = 0 ] || exit 1
          touch "$CALLS.pruned"
          exit 0
        fi
        if [ "$1 $2" = "image inspect" ]; then
          [ "${EXISTING:-none}" = all ] && exit 0
          [ "${EXISTING:-none}" = partial ] && [[ "$3" = */gateway-api:* ]] && exit 0
          exit 1
        fi
        case "$*" in
          *"ps --format"*) for i in {1..12}; do echo 'Up (healthy)'; done ;;
          *"exec -T"*) echo '{"status":"UP"}' ;;
          images*) echo apseogage/gateway-api:aaaaaaa ;;
        esac
        exit 0''')

    def script(self, name, text):
        path = self.root / "bin" / name
        path.write_text("#!/usr/bin/env bash\n" + text + "\n", encoding="utf-8", newline="\n")
        path.chmod(0o755)

    def run_script(self, name, *args):
        return subprocess.run([BASH, "-c", 'export PATH="$(cd "$(dirname "$1")/../bin" && pwd):$PATH"; bash "$@"',
                               "test", (self.root / "infra" / name).as_posix(), *args],
                              cwd=self.root, env=self.env, text=True, encoding="utf-8", capture_output=True)

    def calls(self):
        path = self.root / "calls"
        return path.read_text() if path.exists() else ""

    def test_manual_rollback_reuses_images_without_build_or_tag(self):
        result = self.run_script("deploy.sh", "bbbbbbb")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertNotIn("build ", self.calls())
        self.assertNotIn("tag ", self.calls())
        self.assertEqual((self.root / ".env").read_text().strip(), "IMAGE_TAG=bbbbbbb")

    def test_missing_rollback_image_preserves_environment(self):
        self.env["EXISTING"] = "partial"
        result = self.run_script("deploy.sh", "bbbbbbb")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("up -d", self.calls())
        self.assertEqual((self.root / ".env").read_text().strip(), "IMAGE_TAG=previous")

    def test_manual_rollback_persists_missing_tag_setting(self):
        (self.root / ".env").write_text("KAKAO_CLIENT_ID=public\n", encoding="utf-8")
        result = self.run_script("deploy.sh", "bbbbbbb")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("IMAGE_TAG=bbbbbbb", (self.root / ".env").read_text())

    def test_invalid_tag_cannot_modify_environment(self):
        result = self.run_script("deploy.sh", "invalid&tag")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.calls(), "")
        self.assertEqual((self.root / ".env").read_text().strip(), "IMAGE_TAG=previous")

    def test_build_rejects_another_commit_tag(self):
        result = self.run_script("build-images.sh", "bbbbbbb")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("build ", self.calls())

    def test_concurrent_image_publisher_cannot_build_or_retag(self):
        self.env.update(EXISTING="none", LOCK_BUSY="1")
        result = self.run_script("build-images.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.calls(), "")

    def test_existing_commit_images_are_never_overwritten(self):
        result = self.run_script("build-images.sh")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertNotIn("build ", self.calls())
        self.assertNotIn("tag ", self.calls())

    def test_partial_existing_release_is_not_overwritten(self):
        self.env["EXISTING"] = "partial"
        result = self.run_script("build-images.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("build ", self.calls())

    def test_dirty_source_is_not_published_as_commit(self):
        self.env.update(EXISTING="none", DIRTY="1")
        result = self.run_script("build-images.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("build ", self.calls())

    def test_new_clean_head_builds_all_services(self):
        self.env["EXISTING"] = "none"
        result = self.run_script("build-images.sh")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(sum(line.startswith("build ") for line in self.calls().splitlines()), 7)
        self.assertEqual(sum(line.startswith("tag ") for line in self.calls().splitlines()), 7)

    def test_low_disk_reclaims_only_build_cache_before_building(self):
        self.env.update(EXISTING="none", FREE_KB="1000000")
        result = self.run_script("build-images.sh")
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.calls().splitlines()
        prune = next(i for i, call in enumerate(calls) if call.startswith("builder prune "))
        build = next(i for i, call in enumerate(calls) if call.startswith("build "))
        self.assertLess(prune, build)
        self.assertNotIn("system prune", self.calls())
        self.assertNotIn("image prune", self.calls())
        self.assertNotIn("volume prune", self.calls())

    def test_insufficient_space_after_cleanup_stops_before_build(self):
        self.env.update(EXISTING="none", FREE_KB="1000000", FREE_AFTER_KB="2000000")
        result = self.run_script("build-images.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("build ", self.calls())
        self.assertNotIn("tag ", self.calls())

    def test_cache_cleanup_failure_stops_before_build(self):
        self.env.update(EXISTING="none", FREE_KB="1000000", PRUNE_FAIL="1")
        result = self.run_script("build-images.sh")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("build ", self.calls())

    def test_enough_space_preserves_build_cache(self):
        self.env["EXISTING"] = "none"
        result = self.run_script("build-images.sh")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertNotIn("builder prune", self.calls())


if __name__ == "__main__":
    unittest.main()
