#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""维护 VoiceProbe 调用白名单（app/src/test/resources/voiceprobe-allowlist.txt）。

任何 VoiceProbe.log / VoiceProbe.channel 调用都必须出现在白名单里，否则
VoiceProbeLogAuditTest 失败。新增调用前请确认参数不含用户原文 / 识别文本 /
唤醒词 / 歌名 / 目的地 / 工具参数等隐私内容。

用法（仓库根目录）：
  python tools/voiceprobe-allowlist.py           # 重新生成
  python tools/voiceprobe-allowlist.py --check   # 只校验，不一致退出 1
"""

import argparse
import hashlib
import os
import re
import sys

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


def scan():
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
                rows.append((hashlib.sha1(norm.encode("utf-8")).hexdigest(), rel, norm[:160]))
    rows.sort()
    return rows


def load_hashes(path):
    out = set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            out.add(line.split("\t", 1)[0])
    return out


def main():
    parser = argparse.ArgumentParser(description="维护 VoiceProbe 调用白名单")
    parser.add_argument("--check", action="store_true", help="只校验，不一致退出 1")
    args = parser.parse_args()

    rows = scan()
    if not args.check:
        os.makedirs(os.path.dirname(OUT), exist_ok=True)
        with open(OUT, "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join("%s\t%s\t%s" % r for r in rows) + "\n")
        print("wrote %s (%d calls)" % (OUT, len(rows)))
        return 0

    if not os.path.isfile(OUT):
        print("缺少白名单: %s" % OUT)
        return 1
    allowed = load_hashes(OUT)
    current = set(r[0] for r in rows)
    missing = current - allowed
    stale = allowed - current
    if missing or stale:
        print("白名单与源码不一致：新增/修改 %d 条，失效 %d 条" % (len(missing), len(stale)))
        for h, rel, call in rows:
            if h in missing:
                print("  + %s  %s" % (rel, call))
        for h in sorted(stale):
            print("  - %s（已不存在）" % h)
        print("确认新调用不含隐私后运行：python tools/voiceprobe-allowlist.py")
        return 1
    print("白名单一致（%d calls）" % len(rows))
    return 0


if __name__ == "__main__":
    sys.exit(main())
