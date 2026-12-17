#!/usr/bin/env python3
"""Offline, disposable Git/Python/CMake smoke benchmark for Debian in Linux Pocket."""
import argparse
import hashlib
import os
from pathlib import Path
import platform
import random
import shutil
import statistics
import subprocess
import sys
import tempfile
import time


def run(argv, cwd, env=None):
    """Time one command; keep normal output quiet but preserve diagnostics."""
    start = time.perf_counter()
    result = subprocess.run(argv, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, errors="replace", timeout=180, check=True)
    return time.perf_counter() - start, result.stdout


def record(label, seconds):
    values = ", ".join(f"{value:.3f}" for value in seconds)
    print(f"PASS {label}: {values} s; median {statistics.median(seconds):.3f} s", flush=True)


def python_case(root, args, _previous):
    script = root / "case_py.py"
    if not script.exists():
        script.write_text(
            "import hashlib, unittest\n"
            "class Check(unittest.TestCase):\n"
            "    def test_digest(self):\n"
            "        data = bytes(range(256)) * 32768\n"
            "        self.assertEqual(hashlib.sha256(data).hexdigest(), "
            f"{hashlib.sha256(bytes(range(256)) * 32768).hexdigest()!r})\n",
            encoding="utf-8",
        )
    elapsed, _ = run([sys.executable, "-B", "-m", "unittest", "-q", "case_py"], root)
    return {"Python: запуск + unittest + SHA-256 8 МиБ": elapsed}


def git_case(root, args, index):
    src = root / f"git-{index}"
    dst = root / f"clone-{index}"
    src.mkdir()
    random_source = random.Random(37)
    for n in range(32):
        (src / f"f{n:02d}.bin").write_bytes(random_source.randbytes(32 * 1024))
    # Stay offline, disregard user Git configuration, hooks and ambient repo selectors.
    env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
    env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull,
               GIT_ALLOW_PROTOCOL="file", GIT_TERMINAL_PROMPT="0")
    git = ["git", "-c", f"core.hooksPath={os.devnull}"]
    init, _ = run(git + ["init", "-q", "--template="], src, env)
    add, _ = run(git + ["add", "."], src, env)
    commit, _ = run(git + ["-c", "user.name=Pocket Benchmark",
                           "-c", "user.email=benchmark@example.invalid",
                           "commit", "-qm", "Synthetic fixture"], src, env)
    clone, _ = run(git + ["clone", "-q", "--no-local", str(src), str(dst)], root, env)
    for original in src.glob("f*.bin"):
        if (dst / original.name).read_bytes() != original.read_bytes():
            raise ValueError(f"Git clone content mismatch: {original.name}")
    return {"Git: init/add/commit 1 МиБ": init + add + commit, "Git: локальный clone": clone}


def cmake_case(root, args, index):
    src = root / "c-source"
    if not src.exists():
        src.mkdir()
        (src / "CMakeLists.txt").write_text(
            "cmake_minimum_required(VERSION 3.16)\n"
            "project(PocketBench C)\n"
            "enable_testing()\n"
            "file(GLOB sources CONFIGURE_DEPENDS unit*.c)\n"
            "add_executable(pocket_check main.c ${sources})\n"
            "add_test(NAME smoke COMMAND pocket_check)\n", encoding="utf-8",
        )
        count = 24
        definitions = "".join(f"int unit{i}(void);\n" for i in range(count))
        total = " + ".join(f"unit{i}()" for i in range(count))
        (src / "main.c").write_text(
            definitions + f"int main(void) {{ return ({total}) != {sum(range(count))}; }}\n",
            encoding="utf-8",
        )
        for n in range(count):
            (src / f"unit{n:02d}.c").write_text(
                f"int unit{n}(void) {{ return {n}; }}\n", encoding="utf-8",
            )
    build = root / f"build-{index}"
    conf, _ = run(["cmake", "-S", str(src), "-B", str(build), "-G", "Unix Makefiles",
                   f"-DCMAKE_C_COMPILER={shutil.which('cc')}", "-DCMAKE_BUILD_TYPE=Release"], root)
    compile_, _ = run(["cmake", "--build", str(build), "--parallel", str(args.jobs)], root)
    test, _ = run(["ctest", "--test-dir", str(build), "--output-on-failure"], root)
    return {"CMake: configure": conf, "CMake: C build (25 файлов)": compile_, "CMake: ctest": test}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runs", type=int, choices=range(1, 6), default=3)
    parser.add_argument("--jobs", type=int, choices=(1, 2), default=1)
    args = parser.parse_args()
    machine = platform.machine()
    print(f"Guest: {machine}, {os.cpu_count()} CPU, Python {platform.python_version()}, jobs={args.jobs}")
    if machine not in ("aarch64", "arm64"):
        print("NOTE: не ARM64; результаты не сравнивать с телефоном.")
    with Path("/proc/meminfo").open(encoding="utf-8") as mem:
        print("; ".join(line.strip() for line in mem
                        if line.startswith(("MemTotal:", "MemAvailable:"))))
    free = shutil.disk_usage(Path.home()).free / (1024 * 1024)
    print(f"Свободно на диске домашней папки: {free:.0f} МиБ")
    failed = False
    cases = (
        ("Python", (), python_case),
        ("Git", ("git",), git_case),
        ("CMake", ("cmake", "ctest", "cc", "make"), cmake_case),
    )
    try:
        # Put the fixture on the guest's data disk, not a tmpfs under /tmp.
        with tempfile.TemporaryDirectory(prefix=".pocket-bench-", dir=Path.home()) as folder:
            for name, commands, fn in cases:
                missing = [command for command in commands if shutil.which(command) is None]
                if missing:
                    print(f"SKIP {name}: нет {', '.join(missing)}")
                    continue
                try:
                    samples = {}
                    for i in range(args.runs):
                        for label, sec in fn(Path(folder), args, i).items():
                            samples.setdefault(label, []).append(sec)
                    for label, times in samples.items():
                        record(label, times)
                except (OSError, ValueError, subprocess.SubprocessError) as err:
                    failed = True
                    print(f"FAIL {name}: {err}", file=sys.stderr)
                    if isinstance(err, subprocess.CalledProcessError) and err.output:
                        print(err.output[-2000:], file=sys.stderr)
    except OSError as err:
        print(f"FAIL временная папка: {err}", file=sys.stderr)
        failed = True
    return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())
