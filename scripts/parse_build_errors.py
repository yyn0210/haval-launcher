# -*- coding: utf-8 -*-
"""解析 gradle build_out.txt 的 javac 错误摘要。"""
import io, re, collections, sys

data = io.open(r'D:/workspaces_agents/haval-h6-launcher/build_out.txt', 'rb').read()
try:
    txt = data.decode('utf-8')
except UnicodeDecodeError:
    txt = data.decode('gbk', errors='replace')
lines = txt.splitlines()
errs = [l for l in lines if '.java:' in l and ('error' in l or '错误' in l)]
c = collections.Counter()
sym_ctx = {}
for i, e in enumerate(errs):
    m = re.search(r'launcher.(.+?\.java):(\d+)', e)
    kind = e.split(':')[-1].strip()
    if m:
        c[(m.group(1), kind[:46])] += 1
        sym = lines[lines.index(e) + 1].strip() if (lines.index(e) + 1) < len(lines) else ''
        sym_ctx.setdefault((m.group(1), kind[:46]), sym[:80])
for k, v in c.most_common(60):
    print(v, '|', k[0], '|', k[1], '|', sym_ctx.get(k, ''))
print('total error lines:', len(errs))
