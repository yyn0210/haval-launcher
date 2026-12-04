# ASR L1 基准（一条命令）

对照 ASR 契约 v1.0 §5：验证 `XingChenASR-V3.2-Ultra` 的整句延迟、空识别率与车控词准确率。

## 1. 准备 10 条录音

放到 `scripts/asr-bench/samples/`，文件名与 `manifest.tsv` 一致（想改名就同步改清单）。规格：

- 16kHz / 16bit / 单声道 WAV
- 单条 1–10s，安静环境、正常语速；空调/车窗/导航/点歌各 2–3 条
- 其它采样率或立体声会在本机自动转码（依赖 `audioop`；Python 3.13 起需先自行转码）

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

常用参数：`--manifest`、`--base`、`--model`、`--out`、`--timeout`、`--key-env`。

## 3. 输出

默认写到 `docs/analysis/asr-bench-<时间>.md`，包含：

- 汇总：p50 / p95（目标 ≤1200 / ≤2000ms）、首字可用（L1 即整句返回，另附 TTFB）、空识别率、精确匹配率、关键词命中率
- 四类车控词分组：关键词命中 / 精确匹配 / 空识别 / 分组延迟
- 明细：每条录音的期望、识别结果、命中与否、延迟、HTTP 状态
- 结论：自动对比契约 §5 目标

退出码：`0` 全部成功；`2` 缺 Key；`3` 录音缺失/格式不支持；`4` 有请求失败。

## 4. 口径

- **首字可用**：L1 是非流式接口，没有 partial，用户可见文本就是整句返回，因此等于总耗时；TTFB 只是响应头到达时间，用来区分"网络慢"还是"服务端慢"。
- **关键词命中**：清单第 4 列写死关键词，全部出现才算该条命中；比文本相似度更贴近"这条指令能不能被执行"。
- **空识别率**：HTTP 200 但 `text` 为空，不计服务错误，但会直接变成"没听清"。
- 脚本不重试、不复用连接池，测的是单次请求的真实体验；生产链路的重试/熔断不在本基准范围内。

## 5. 注意

- 报告里有识别文本（测试录音内容），分享前自行确认是否含敏感信息。
- 脚本不会写 Key，也不会把 Key 打进报告；只从环境变量读。
