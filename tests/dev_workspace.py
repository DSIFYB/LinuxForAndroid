"""Tests for the offline Pocket developer workspace and opt-in installers."""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

TOOL = Path("engine/develop").resolve()


class Workspace(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.home = self.root / "guest home"
        self.home.mkdir()
        self.env = dict(os.environ, HOME=str(self.home))

    def tool(self, action, *, input="", check=True):
        return subprocess.run(["/bin/bash", str(TOOL), action], env=self.env,
                              input=input, text=True, capture_output=True,
                              check=check, timeout=30)

    def test_python_project_is_offline_and_non_overwriting(self):
        self.tool("dev-python")
        (first,) = (self.home / "Projects").iterdir()
        fixture = first / "main.py"
        self.assertIn('if __name__', fixture.read_text())
        cmd = [sys.executable, "-B"]
        self.assertIn("Привет, Debian!", subprocess.check_output(
            [*cmd, "main.py"], cwd=first, text=True))
        subprocess.run([*cmd, "-m", "unittest", "-q"], cwd=first, check=True)
        fixture.write_text("# пользовательские изменения\n")
        self.tool("dev-python")
        self.assertEqual(len(list((self.home / "Projects").iterdir())), 2)
        self.assertEqual(fixture.read_text(), "# пользовательские изменения\n")

    def test_c_project_and_smoke_test(self):
        self.tool("dev-c")
        (folder,) = (self.home / "Projects").iterdir()
        self.assertIn("add_test", (folder / "CMakeLists.txt").read_text())
        self.assertTrue((folder / "README.md").is_file())
        if shutil.which("cc") is None:
            return
        subprocess.run(["cc", "-Wall", "-Wextra", "-Werror", "main.c", "-o", "pocket"],
                       cwd=folder, check=True)
        self.assertIn("Pocket C smoke test", subprocess.check_output(
            ["./pocket", "--self-test"], cwd=folder, text=True))

    def test_refuses_link_instead_of_projects(self):
        (self.home / "Projects").symlink_to(self.root, target_is_directory=True)
        result = self.tool("dev-python", check=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(list(self.root.iterdir()), [self.home])

    def test_installed_code_opens_projects_without_changing_user_files(self):
        bin_dir = self.root / "bin"
        bin_dir.mkdir()
        (bin_dir / "mkdir").symlink_to(shutil.which("mkdir"))
        self.env["PATH"] = str(bin_dir)
        log = self.root / "code.log"
        self.env["POCKET_CODE_LOG"] = str(log)
        code = bin_dir / "code"
        code.write_text('#!/bin/bash\nprintf "%s\\n" "$@" >"$POCKET_CODE_LOG"\n')
        code.chmod(0o755)
        home_projects = self.home / "Projects"
        home_projects.mkdir()
        keep = home_projects / "keep.txt"
        keep.write_text("test data")
        self.tool("dev-code")
        self.assertEqual(log.read_text().splitlines(), ["--disable-gpu", str(home_projects)])
        self.assertEqual(keep.read_text(), "test data")

    def test_missing_code_opens_instructions_without_apt_or_download(self):
        bin_dir = self.root / "bin"
        bin_dir.mkdir()
        self.env["PATH"] = str(bin_dir)
        terminal = bin_dir / "xterm"
        # Only the terminal is available, so any attempted install/download fails.
        terminal.write_text(
            '#!/bin/bash\nwhile [[ "$1" != -e ]]; do shift; done\nshift\nexec "$@"\n')
        terminal.chmod(0o755)
        result = self.tool("dev-code")
        self.assertIn("не установлен", result.stdout)
        self.assertIn("https://code.visualstudio.com/docs/setup/linux", result.stdout)
        self.assertFalse((self.home / "Projects").exists())

    def test_package_install_waits_for_explicit_confirmation(self):
        bin_dir = self.root / "bin"
        bin_dir.mkdir()
        self.env["PATH"] = str(bin_dir) + ":" + self.env["PATH"]
        self.env["POCKET_APT_LOG"] = str(self.root / "apt.log")
        for program in ("sudo", "apt-get"):
            stub = bin_dir / program
            stub.write_text(f'#!/bin/bash\nprintf "{program} %s\\n" "$*" >>"$POCKET_APT_LOG"\n')
            stub.chmod(0o755)
        log = Path(self.env["POCKET_APT_LOG"])
        self.tool("dev-git", input="n\n")
        self.assertFalse(log.exists())
        self.tool("dev-git", input="y\nn\n")
        self.assertEqual(log.read_text().splitlines(), [
            "sudo apt-get -o APT::Update::Error-Mode=any update",
            "apt-get -s install --no-install-recommends git geany",
        ])
        self.tool("dev-build", input="y\ny\n")
        self.assertEqual(log.read_text().splitlines()[-1],
                         "sudo apt-get install --no-install-recommends build-essential cmake")


if __name__ == "__main__":
    unittest.main()
