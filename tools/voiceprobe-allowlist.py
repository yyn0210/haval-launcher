#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""重新生成 VoiceProbe 调用白名单（app/src/test/resources/voiceprobe-allowlist.txt）。

任何 VoiceProbe.log / VoiceProbe.channel 调用都必须出现在白名单里，否则
VoiceProbeLogAuditTest 失败。新增调用前请确认参数不含用户原文 / 识别文本 /
歌名 / 目的地 / 工具参数等隐私内容；确认后用本脚本重新生成并单独评审 diff。

用法（仓库根目录）：
  python tools/voiceprobe-allowlist.py
"""

import hashlib
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MAIN = os.path.join(ROOT, "app", "src", "main", "java")
OUT = os.path.join(ROOT, "app", "src", "test", "resources", "voiceprobe-allowlist.txt")
PAT = re.compile(r"VoiceProbe\.(log|channel)\s*\(")


def extract(src, start):
    i = src.index("(", start)
    depth = 0
    j = i
    n = len(src)
    in_str = in_char = in_line = in_block = False
    while j < n:
        c = src[j]
        nx = src[j + 1] if j + 1 < n else ""
        if in_line:
            if c == "\n":
                in_line = False
            j += 1
            continue
        if in_block:
            if c == "*" and nx == "/":
                in_block = False
                j += 2
                continue
            j += 1
            continue
        if in_str:
            if c == "\\":
                j += 2
                continue
            if c == '"':
                in_str = False
            j += 1
            continue
        if in_char:
            if c == "\\":
                j += 2
                continue
            if c == "'":
                in_char = False
            j += 1
            continue
        if c == "/" and nx == "/":
            in_line = True
            j += 2
            continue
        if c == "/" and nx == "*":
            in_block = True
            j += 2
            continue
        if c == '"':
            in_str = True
            j += 1
            continue
        if c == "'":
            in_char = True
            j += 1
            continue
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                j += 1
                break
        j += 1
    return src[start:j]


def main():
    rows = []
    for dirpath, _, files in os.walk(MAIN):
        for fn in files:
            if not fn.endswith(".java"):
                continue
            path = os.path.join(dirpath, fn)
            rel = os.path.relpath(path, MAIN).replace("\\", "/")
            src = open(path, encoding="utf-8", errors="replace").read()
            for m in PAT.finditer(src):
                call = extract(src, m.start())
                norm = re.sub(r"\s+", " ", call).strip()
                rows.append("%s\t%s\t%s" % (
                    hashlib.sha1(norm.encode("utf-8")).hexdigest(), rel, norm[:160]))
    rows.sort()
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(rows) + "\n")
    print("wrote %s (%d calls)" % (OUT, len(rows)))


if __name__ == "__main__":
    main()
