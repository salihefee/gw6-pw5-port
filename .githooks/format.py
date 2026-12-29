#!/usr/bin/env python3
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""The project's code format, one standard formatter per language.

    C, C++, Java   clang-format   Android's style (.clang-format)
    Python         ruff format    Black's style, its defaults
    Shell          shfmt          Google's Shell Style Guide: 2 spaces, indented case branches
    TOML           taplo          its defaults
    Kotlin         ktlint         Android's Kotlin style

usage: .githooks/format.py [--fix] [file ...]      without files: everything in git
The pre-commit hook uses check() and refuses code that is not formatted.
"""

import os
import subprocess
import sys

INSTALL = "sudo pacman -S clang ruff shfmt taplo-cli ktlint"


def command(name, content):
    """The formatter for a file (text on stdin, formatted text on stdout), or None."""
    ext = os.path.splitext(name)[1]
    first = content.split(b"\n", 1)[0]
    if ext in (".c", ".h", ".cpp", ".java"):
        return ["clang-format", "--assume-filename=" + name]
    if ext == ".py" or (first.startswith(b"#!") and b"python" in first):
        return [
            "ruff",
            "format",
            "--isolated",
            "--stdin-filename",
            name + ("" if ext else ".py"),
            "-",
        ]
    if ext == ".sh":
        # Android's shell is mksh; those scripts run on the watch
        watch = b"/system/bin/sh" in first or name.startswith("targets/")
        return ["shfmt", "-ln", "mksh" if watch else "bash", "-i", "2", "-ci", "-bn"]
    if ext == ".toml":
        return ["taplo", "format", "-"]
    if ext in (".kt", ".kts"):
        return [
            "ktlint",
            "--stdin",
            "-F",
            "--log-level=none",
            "--editorconfig=src/bezel_app/.editorconfig",
        ]
    return None


def formatted(name, content):
    """The content as it should be; None if there is no standard for this kind of file."""
    cmd = command(name, content)
    if not cmd:
        return None
    try:
        r = subprocess.run(cmd, input=content, capture_output=True)
    except FileNotFoundError:
        raise RuntimeError(f"{cmd[0]} is not installed: {INSTALL}") from None
    if r.returncode:
        raise RuntimeError(
            f"{cmd[0]} can't read it: {r.stderr.decode(errors='replace')[:200]}"
        )
    return r.stdout


def check(name, content):
    """What is wrong with the format of a file, or None."""
    try:
        new = formatted(name, content)
    except RuntimeError as e:
        return str(e)
    if new is not None and new != content:
        return "not formatted, run .githooks/format.py --fix"
    return None


def main():
    args = sys.argv[1:]
    fix = "--fix" in args
    git = ["git", "ls-files", "-z"]
    names = [a for a in args if a != "--fix"]
    if not names:
        os.chdir(
            subprocess.check_output(
                ["git", "rev-parse", "--show-toplevel"], text=True
            ).strip()
        )
        names = [
            n
            for n in subprocess.check_output(git, text=True).split("\0")
            if os.path.isfile(n)
        ]
    bad = 0
    for n in names:
        with open(n, "rb") as f:
            old = f.read()
        if fix:
            try:
                new = formatted(n, old)
            except RuntimeError as e:
                print(f"{n}: {e}")
                bad += 1
                continue
            if new is not None and new != old:
                with open(n, "wb") as f:  # keeps the file's mode
                    f.write(new)
                print("formatted", n)
        elif problem := check(n, old):
            print(f"{n}: {problem}")
            bad += 1
    sys.exit(bool(bad))


if __name__ == "__main__":
    main()
