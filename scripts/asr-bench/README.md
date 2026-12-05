# ASR L1 基准（一条命令）

对照 ASR 契约 v1.1 §5：验证 `XingChenASR-V3.2-Ultra` 的整句延迟、空识别率与车控词准确率。

## 1. 准备 10 条录音

放到 `scripts/asr-bench/samples/`（**已 gitignore，不会误提交**），文件名与 `manifest.tsv` 一致（想改名就同步改清单）。规格：

- 16kHz / 16bit / 单声道 WAV
- 单条 1–10s，安静环境、正常语速；空调/车窗/导航/点歌各 2–3 条
- 合规文件（16k/16bit/mono）不依赖 `audioop`，Python 3.13 也能直接跑
- 其它采样率/立体声会在本机自动转码；**只有需要转码时**才要求 `audioop`（3.13 起已移除，届时先用 ffmpeg 转码）

## 2. 跑

PowerShell：

```powershell
$env:SILICONFLOW_API_KEY = "sk-..."
python scripts\asr-bench\asr_bench.py
```

git bash / macOS / Linux：

```bash
SILICONFLOW_API_KEY=sk-... python3 scripts/asr-bench/asr_bench.py
```

先校验录音、不联网：

```powershell
python scripts\asr-bench\asr_bench.py --dry-run
```

`--dry-run` 会检查文件是否存在、格式能否读取，并对「不是 10 条」「单条不在 1–10s」给出 warning（不中断）。

常用参数：`--manifest`、`--base`、`--model`、`--out`、`--timeout`、`--key-env`。

## 3. 输出

默认写到**仓库根** `docs/analysis/asr-bench-<时间>.md`，包含：

- 汇总：首字可用 p50 / p95（= 整句返回 total，对比 1200/2000ms）、TTFB p50（仅网络对照）、空识别率、精确匹配率、关键词命中率
- 四类车控词分组：关键词命中 / 精确匹配 / 空识别 / 分组 p50/p95
- 明细：期望、识别结果、命中、首字可用、TTFB、HTTP、**Trace ID**、备注
- 结论：自动对比契约 §5 目标

退出码：`0` 全部成功（2xx）；`2` 缺 Key；`3` 录音缺失/格式不支持；`4` 有请求失败。

## 4. 口径

- **首字可用**：L1 是非流式接口，没有 partial，用户可见文本就是整句返回，因此等于 `total_ms`；TTFB 只是响应头到达时间，单独一行，用来区分“网络慢”还是“服务端慢”，**不参与 1200/2000ms 判定**。
- **p50/p95 只统计 2xx 成功样本**：失败/超时的耗时不计入分位数，尾部延迟会偏乐观；报告里已注明，失败行的延迟列显示 `-`。
- **关键词命中**：清单第 4 列写死关键词，全部出现才算该条命中；比文本相似度更贴近“这条指令能不能被执行”。
- **空识别率**：2xx 但 `text` 为空，不计服务错误，但会直接变成“没听清”。
- 脚本不重试、不复用连接池，测的是单次请求的真实体验；生产链路的重试/熔断不在本基准范围内。

## 5. 注意

- 报告里有识别文本（测试录音内容），分享前自行确认是否含敏感信息。
- 脚本不会写 Key，也不会把 Key 打进报告；只从环境变量读。
- `samples/` 已被 `.gitignore` 忽略；请勿用 `git add -f` 强推车内录音。
