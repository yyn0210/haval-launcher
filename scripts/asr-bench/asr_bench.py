#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""ASR L1 基准（XingChenASR-V3.2-Ultra）。

一条命令跑完 10 条录音，输出：
  - 整句延迟 p50 / p95（契约 v1.1 §5：p50 ≤ 1200ms、p95 ≤ 2000ms）
  - 首字可用时间（L1 非流式，等于整句返回 = total；TTFB 单列，仅作网络对照）
  - 空识别率
  - 空调 / 车窗 / 导航 / 点歌 四类车控词的关键词命中率与精确匹配率
  - 一份 markdown 报告（默认落仓库根 docs/analysis/）

用法（PowerShell）：
  $env:SILICONFLOW_API_KEY = "sk-..."
  python scripts/asr-bench/asr_bench.py

先校验录音与清单（不联网）：
  python scripts/asr-bench/asr_bench.py --dry-run

只依赖 Python 标准库。录音规格：16kHz / 16bit / 单声道 WAV；
只有确实需要转码时才导入 audioop（Python 3.13 已移除该模块，届时请先自行转码）。
"""

import argparse
import datetime
import http.client
import json
import math
import os
import sys
import time
import uuid
import wave
from urllib.parse import urlparse

DEFAULT_BASE = "https://api.siliconflow.cn/v1"
DEFAULT_MODEL = "XingChenAGI/XingChenASR-V3.2-Ultra"
DEFAULT_KEY_ENV = "SILICONFLOW_API_KEY"
CATEGORY_ORDER = ["空调", "车窗", "导航", "点歌"]
TARGET_P50_MS = 1200.0
TARGET_P95_MS = 2000.0
SAMPLE_RATE = 16000
EXPECTED_SAMPLES = 10
MIN_SAMPLE_MS = 1000
MAX_SAMPLE_MS = 10000


class Entry(object):
    def __init__(self, index, path, category, expected, keywords):
        self.index = index
        self.path = path
        self.category = category
        self.expected = expected
        self.keywords = keywords


class Result(object):
    def __init__(self, entry):
        self.entry = entry
        self.text = ""
        self.http = 0
        self.ttfb_ms = None
        self.total_ms = None
        self.error = ""
        self.trace = ""
        self.converted = ""

    @property
    def ok(self):
        return 200 <= self.http < 300 and not self.error

    @property
    def empty(self):
        return not self.text.strip()

    @property
    def keyword_hit(self):
        return hit_keywords(self.text, self.entry.keywords)

    @property
    def exact(self):
        return norm(self.text) == norm(self.entry.expected)


def norm(text):
    """归一化：去空白与中英文标点，用于精确匹配。"""
    if not text:
        return ""
    drop = set(" \t\r\n，。！？、；：,.!?;:\"'“”‘’（）()【】[]《》<>—-_/\\")
    return "".join(ch for ch in text if ch not in drop)


def hit_keywords(text, keywords):
    t = norm(text)
    if not keywords:
        return False
    return all(norm(k) in t for k in keywords)


def load_manifest(path):
    if not os.path.isfile(path):
        raise SystemExit("清单不存在: %s（参考 manifest.tsv）" % path)
    base = os.path.dirname(os.path.abspath(path))
    entries = []
    with open(path, "r", encoding="utf-8") as f:
        for lineno, raw in enumerate(f, 1):
            line = raw.rstrip("\n").rstrip("\r")
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            cols = [c.strip() for c in line.split("\t")]
            if len(cols) < 4:
                raise SystemExit("清单第 %d 行需要 4 列（file/category/expected/keywords）: %s"
                                 % (lineno, line))
            name, category, expected, kws = cols[0], cols[1], cols[2], cols[3]
            if category not in CATEGORY_ORDER:
                raise SystemExit("清单第 %d 行类别未知: %s（可选: %s）"
                                 % (lineno, category, "/".join(CATEGORY_ORDER)))
            keywords = [k for k in kws.split("|") if k.strip()]
            full = name if os.path.isabs(name) else os.path.join(base, name)
            entries.append(Entry(len(entries) + 1, full, category, expected, keywords))
    if not entries:
        raise SystemExit("清单为空: %s" % path)
    return entries


def _audioop():
    """仅在真正需要转码时导入；Python 3.13+ 已移除该模块。"""
    try:
        import audioop  # noqa: F401
        return audioop
    except ImportError:
        raise IOError("录音需要转码，但当前 Python 已移除 audioop（3.13+）；"
                      "请先用 ffmpeg 转成 16kHz/16bit/单声道 WAV")


def prepare_wav(path):
    """返回 (wav_bytes, info)。统一成 16k/16bit/单声道；合规文件不碰 audioop。"""
    if not os.path.isfile(path):
        raise IOError("录音不存在: %s" % path)
    with wave.open(path, "rb") as w:
        channels = w.getnchannels()
        width = w.getsampwidth()
        rate = w.getframerate()
        frames = w.readframes(w.getnframes())
    original = "%dHz/%dch/%dbit" % (rate, channels, width * 8)
    converted = []

    need_convert = channels != 1 or width != 2 or rate != SAMPLE_RATE
    if not need_convert:
        info = {
            "original": original,
            "converted": "",
            "duration_ms": int(len(frames) * 1000 / (SAMPLE_RATE * 2)),
        }
        return io_bytes(frames, SAMPLE_RATE, 2, 1), info

    audioop = _audioop()
    if channels == 2:
        frames = audioop.tomono(frames, width, 0.5, 0.5)
        converted.append("mono")
        channels = 1
    elif channels != 1:
        raise IOError("不支持的声道数: %d（%s）" % (channels, path))
    if width == 2:
        pass
    elif width == 1:
        # 8-bit WAV 是无符号，lin2lin 按有符号处理会削波，先平移 128
        frames = audioop.bias(frames, 1, 128)
        frames = audioop.lin2lin(frames, 1, 2)
        converted.append("16bit")
        width = 2
    elif width in (3, 4):
        frames = audioop.lin2lin(frames, width, 2)
        converted.append("16bit")
        width = 2
    else:
        raise IOError("不支持的位深: %d（%s）" % (width * 8, path))
    if rate != SAMPLE_RATE:
        frames, _ = audioop.ratecv(frames, width, 1, rate, SAMPLE_RATE, None)
        converted.append("%d->%dHz" % (rate, SAMPLE_RATE))
        rate = SAMPLE_RATE
    info = {
        "original": original,
        "converted": ",".join(converted),
        "duration_ms": int(len(frames) * 1000 / (SAMPLE_RATE * 2)),
    }
    return io_bytes(frames, rate, width, 1), info


def io_bytes(frames, rate, width, channels):
    import io
    out = io.BytesIO()
    with wave.open(out, "wb") as w:
        w.setnchannels(channels)
        w.setsampwidth(width)
        w.setframerate(rate)
        w.writeframes(frames)
    return out.getvalue()


def build_multipart(wav, model):
    boundary = "----h6bench" + uuid.uuid4().hex
    parts = []
    parts.append(("--" + boundary + "\r\n"
                  'Content-Disposition: form-data; name="model"\r\n\r\n'
                  + model + "\r\n").encode("utf-8"))
    parts.append(("--" + boundary + "\r\n"
                  'Content-Disposition: form-data; name="file"; filename="speech.wav"\r\n'
                  "Content-Type: audio/wav\r\n\r\n").encode("utf-8"))
    parts.append(wav)
    parts.append(("\r\n--" + boundary + "--\r\n").encode("utf-8"))
    body = b"".join(parts)
    content_type = "multipart/form-data; boundary=" + boundary
    return body, content_type


def call_asr(base, model, key, wav, timeout_s):
    url = urlparse(base.rstrip("/") + "/audio/transcriptions")
    path = url.path or "/"
    host = url.hostname
    if url.scheme == "https":
        conn = http.client.HTTPSConnection(host, url.port or 443, timeout=timeout_s)
    else:
        conn = http.client.HTTPConnection(host, url.port or 80, timeout=timeout_s)
    body, ctype = build_multipart(wav, model)
    headers = {
        "Authorization": "Bearer " + key,
        "Content-Type": ctype,
        "Content-Length": str(len(body)),
        "Accept-Encoding": "identity",
    }
    start = time.perf_counter()
    try:
        conn.request("POST", path, body=body, headers=headers)
        resp = conn.getresponse()
        ttfb = (time.perf_counter() - start) * 1000.0
        raw = resp.read()
        total = (time.perf_counter() - start) * 1000.0
        code = resp.status
        trace = resp.getheader("x-siliconcloud-trace-id") or ""
    finally:
        try:
            conn.close()
        except Exception:
            pass
    text = ""
    error = ""
    payload = raw.decode("utf-8", "replace")
    try:
        data = json.loads(payload)
    except ValueError:
        data = None
    if not (200 <= code < 300):
        if isinstance(data, dict):
            error = "HTTP %d code=%s %s" % (code, data.get("code", ""), data.get("message", ""))
        else:
            error = "HTTP %d %s" % (code, payload[:120])
    elif isinstance(data, dict):
        text = (data.get("text") or "").strip()
        if not text:
            nested = data.get("data")
            if isinstance(nested, dict):
                text = (nested.get("text") or "").strip()
        if not text and data.get("code") not in (None, "", 0):
            error = "HTTP %d code=%s %s" % (code, data.get("code"), data.get("message", ""))
    else:
        error = "响应不是 JSON: " + payload[:120]
    return text, code, ttfb, total, trace, error


def percentile(values, p):
    if not values:
        return None
    data = sorted(values)
    if len(data) == 1:
        return data[0]
    k = (len(data) - 1) * (p / 100.0)
    lo = int(math.floor(k))
    hi = int(math.ceil(k))
    if lo == hi:
        return data[lo]
    return data[lo] * (hi - k) + data[hi] * (k - lo)


def fmt_ms(v):
    return "-" if v is None else "%.0f" % v


def fmt_pct(v):
    return "-" if v is None else "%.1f%%" % (v * 100.0)


def success_results(results):
    return [r for r in results if r.ok]


def write_report(path, args, entries, results, audio_info):
    now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    ok = success_results(results)
    totals = [r.total_ms for r in ok if r.total_ms is not None]
    ttfbs = [r.ttfb_ms for r in ok if r.ttfb_ms is not None]
    p50 = percentile(totals, 50)
    p95 = percentile(totals, 95)
    empty_rate = (sum(1 for r in ok if r.empty) / float(len(ok))) if ok else None
    exact_rate = (sum(1 for r in results if r.exact) / float(len(results))) if results else None
    keyword_rate = (sum(1 for r in results if r.keyword_hit) / float(len(results))) if results else None
    durations = [i["duration_ms"] for i in audio_info if i]
    conversions = sorted(set(i["converted"] for i in audio_info if i and i["converted"]))

    lines = []
    lines.append("# ASR L1 基准报告（XingChenASR-V3.2-Ultra）")
    lines.append("")
    lines.append("- 时间：%s" % now)
    lines.append("- 端点：`%s/audio/transcriptions`" % args.base.rstrip("/"))
    lines.append("- 模型：`%s`" % args.model)
    lines.append("- 样本：%d 条；音频总时长 %.1fs（单条 %.1f–%.1fs）"
                 % (len(entries),
                    sum(durations) / 1000.0 if durations else 0.0,
                    (min(durations) / 1000.0) if durations else 0.0,
                    (max(durations) / 1000.0) if durations else 0.0))
    lines.append("- 请求字段：`model` + `file`（契约 v1.1 §2，不发 language）")
    if conversions:
        lines.append("- 本机转码：%s" % "、".join(conversions))
    lines.append("")
    lines.append("## 汇总")
    lines.append("")
    lines.append("| 指标 | 实测 | 契约目标 | 判定 |")
    lines.append("| --- | --- | --- | --- |")
    lines.append("| 成功样本（2xx） | %d / %d | - | - |" % (len(ok), len(results)))
    lines.append("| 首字可用 p50（=整句返回） | %s ms | ≤ %d ms | %s |"
                 % (fmt_ms(p50), TARGET_P50_MS,
                    "-" if p50 is None else ("达标" if p50 <= TARGET_P50_MS else "未达标")))
    lines.append("| 首字可用 p95（=整句返回） | %s ms | ≤ %d ms | %s |"
                 % (fmt_ms(p95), TARGET_P95_MS,
                    "-" if p95 is None else ("达标" if p95 <= TARGET_P95_MS else "未达标")))
    lines.append("| TTFB p50（仅网络对照） | %s ms | - | - |"
                 % fmt_ms(percentile(ttfbs, 50)))
    lines.append("| 空识别率 | %s | 越低越好 | - |" % fmt_pct(empty_rate))
    lines.append("| 精确匹配率 | %s | 参考 | - |" % fmt_pct(exact_rate))
    lines.append("| 关键词命中率（全部样本） | %s | 参考 | - |" % fmt_pct(keyword_rate))
    lines.append("")
    lines.append("> p50/p95 **只统计 2xx 成功样本**；失败/超时不计入延迟分位数，"
                 "尾部延迟会偏乐观。**失败耗时未展示**（失败行延迟列为 `-`），"
                 "重试/熔断后的真实耗时不在本基准内。")
    lines.append("")
    lines.append("## 四类车控词")
    lines.append("")
    lines.append("| 类别 | 样本 | 关键词命中 | 精确匹配 | 空识别 | p50 | p95 |")
    lines.append("| --- | --- | --- | --- | --- | --- | --- |")
    for cat in CATEGORY_ORDER:
        group = [r for r in results if r.entry.category == cat]
        if not group:
            lines.append("| %s | 0 | - | - | - | - | - |" % cat)
            continue
        gok = [r for r in group if r.ok]
        gt = [r.total_ms for r in gok if r.total_ms is not None]
        gl = len(group)
        lines.append("| %s | %d | %d/%d | %d/%d | %d/%d | %s | %s |" % (
            cat, gl,
            sum(1 for r in group if r.keyword_hit), gl,
            sum(1 for r in group if r.exact), gl,
            sum(1 for r in gok if r.empty), len(gok),
            fmt_ms(percentile(gt, 50)), fmt_ms(percentile(gt, 95))))
    lines.append("")
    lines.append("> 说明：「空识别」「p50/p95」的分母是 **2xx 成功样本**，与「样本」总数不同；"
                 "「关键词命中」「精确匹配」列按全部样本统计（含失败样本）。")
    lines.append("")
    lines.append("## 明细")
    lines.append("")
    lines.append("| # | 文件 | 类别 | 期望 | 识别结果 | 命中 | 首字可用 ms | TTFB ms | HTTP | Trace ID | 备注 |")
    lines.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |")
    for r in results:
        name = os.path.basename(r.entry.path)
        note = r.error or r.converted or ""
        # 失败行延迟置 -，避免把错误响应的 1ms 当成有效延迟
        total = r.total_ms if r.ok else None
        ttfb = r.ttfb_ms if r.ok else None
        lines.append("| %d | %s | %s | %s | %s | %s | %s | %s | %d | %s | %s |" % (
            r.entry.index, name, r.entry.category,
            r.entry.expected.replace("|", "\\|"),
            (r.text or "（空）").replace("|", "\\|"),
            "✓" if r.keyword_hit else "✗",
            fmt_ms(total), fmt_ms(ttfb), r.http,
            (r.trace or "-").replace("|", "\\|"),
            note.replace("|", "\\|")))
    lines.append("")
    lines.append("## 结论")
    lines.append("")
    verdict = []
    if p50 is not None:
        verdict.append("首字可用 p50 %s %s 1200ms"
                       % (fmt_ms(p50), "≤" if p50 <= TARGET_P50_MS else ">"))
    if p95 is not None:
        verdict.append("p95 %s %s 2000ms"
                       % (fmt_ms(p95), "≤" if p95 <= TARGET_P95_MS else ">"))
    if empty_rate is not None:
        verdict.append("空识别 %s" % fmt_pct(empty_rate))
    lines.append("；".join(verdict) if verdict else "无成功样本，无法判定。")
    lines.append("")
    lines.append("> 说明：L1 为非流式接口，没有 partial；「首字可用」即整句返回（total），"
                 "TTFB 是响应头到达时刻，两者差值即 JSON 下载耗时。")
    lines.append("> 报告不含 API Key、不含音频；识别文本属于测试录音内容，分享前请自行确认。")

    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    return p50, p95, empty_rate


def main(argv=None):
    parser = argparse.ArgumentParser(description="ASR L1 基准（XingChenASR-V3.2-Ultra）")
    here = os.path.dirname(os.path.abspath(__file__))
    repo_root = os.path.dirname(os.path.dirname(here))
    parser.add_argument("--manifest", default=os.path.join(here, "manifest.tsv"))
    parser.add_argument("--base", default=DEFAULT_BASE)
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--key-env", default=DEFAULT_KEY_ENV)
    parser.add_argument("--timeout", type=float, default=20.0)
    parser.add_argument("--out", default=None,
                        help="报告路径，默认 <repo>/docs/analysis/asr-bench-<时间>.md")
    parser.add_argument("--dry-run", action="store_true", help="只校验录音与清单，不联网")
    args = parser.parse_args(argv)

    entries = load_manifest(args.manifest)

    prepared = []
    missing = []
    for e in entries:
        try:
            wav, info = prepare_wav(e.path)
            prepared.append((e, wav, info))
        except IOError as ex:
            missing.append(str(ex))
    if missing:
        print("录音校验失败，缺少或格式不支持：")
        for m in missing:
            print("  - " + m)
        print("请按 manifest.tsv 命名放好 10 条 16kHz/16bit/单声道 WAV 后重跑。")
        return 3

    warnings = []
    if len(prepared) != EXPECTED_SAMPLES:
        warnings.append("清单 %d 条，契约要求 %d 条" % (len(prepared), EXPECTED_SAMPLES))
    for e, wav, info in prepared:
        ms = info["duration_ms"]
        if ms < MIN_SAMPLE_MS or ms > MAX_SAMPLE_MS:
            warnings.append("%s 时长 %.1fs，建议 1–10s"
                            % (os.path.basename(e.path), ms / 1000.0))
    for w in warnings:
        print("警告：" + w)

    if args.dry_run:
        print("清单 OK：%d 条；音频格式均可读。" % len(prepared))
        for e, wav, info in prepared:
            print("  %2d %-12s %-6s %s -> %s%s" % (
                e.index, os.path.basename(e.path), e.category,
                info["original"], "转码 " + info["converted"] if info["converted"] else "原样",
                "  %.1fs" % (info["duration_ms"] / 1000.0)))
        print("dry-run 完成，未联网、未写报告。%s"
              % ("（有警告，见上）" if warnings else ""))
        return 0

    key = os.environ.get(args.key_env, "").strip()
    if not key:
        print("缺少 API Key。请先设置环境变量 %s，例如 PowerShell：" % args.key_env)
        print('  $env:%s = "sk-..."' % args.key_env)
        print("（契约 §8：Key 与额度需要人类提供；不要写进仓库或脚本。）")
        return 2

    out = args.out
    if not out:
        stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M")
        out = os.path.join(repo_root, "docs", "analysis", "asr-bench-%s.md" % stamp)

    results = []
    audio_info = []
    print("开始基准：%d 条 -> %s" % (len(prepared), out))
    for e, wav, info in prepared:
        audio_info.append(info)
        r = Result(e)
        r.converted = info["converted"]
        try:
            text, code, ttfb, total, trace, error = call_asr(
                args.base, args.model, key, wav, args.timeout)
            r.text, r.http, r.trace, r.error = text, code, trace, error
            if r.ok:
                r.ttfb_ms, r.total_ms = ttfb, total
            else:
                # 失败行不给延迟，避免误读
                r.ttfb_ms, r.total_ms = None, None
        except Exception as ex:  # 网络/超时：如实记失败，不悄悄重试
            r.error = "%s: %s" % (type(ex).__name__, ex)
            r.http = 0
        results.append(r)
        print("  %2d %-28s %s%-6s %6s ms  %s" % (
            e.index, os.path.basename(e.path), "✓" if r.keyword_hit else "✗",
            e.category, fmt_ms(r.total_ms),
            r.error if r.error else (r.text[:24] or "（空）")))

    p50, p95, empty_rate = write_report(out, args, entries, results, audio_info)
    ok = len(success_results(results))
    print("完成：成功 %d/%d，首字可用 p50 %s ms，p95 %s ms，空识别 %s"
          % (ok, len(results), fmt_ms(p50), fmt_ms(p95), fmt_pct(empty_rate)))
    print("报告：%s" % out)
    return 0 if ok == len(results) else 4


if __name__ == "__main__":
    sys.exit(main())
