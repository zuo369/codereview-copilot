# 训练（PEFT / LoRA 微调）

C2-6 骨架：训练入口与配置就绪，**真实训练待 GPU 环境**（当前默认干跑校验）。

## 当前状态

| 项 | 状态 |
| --- | --- |
| 配置文件 `lora_config.yaml` | 就绪（基座模型、LoRA 超参、训练超参） |
| 训练入口 `train_lora.py` | 就绪（干跑校验：配置 / 数据集 / 依赖） |
| 真实训练 `run_training()` | 占位（`--execute` 提示未实现） |
| GPU 环境（torch/transformers/peft/trl） | 未搭建 |

## 流程

```
evaluation/build_dataset.py 产出 train/val 划分
        │
        ▼
python -m training.train_lora          # 干跑校验（默认，不发请求、不下模型）
        │
        ▼
python -m training.train_lora --execute  # 真实训练（接入 GPU 环境后实现）
        │
        ▼
training/outputs/ 产出 LoRA 权重 → 接入推理配置复测（evaluation/）
```

## 干跑校验内容

- 配置必填项：`base_model`、`lora.{r,alpha,target_modules}`、`training.output_dir`
- 数据集：`dataset.dir` 下 train/val JSONL 的样本数（为空时提示先构建数据集）
- 依赖：torch / transformers / peft / trl 的安装状态（缺失时给出安装提示）

运行命令（在 agent-service 目录下）：

```powershell
& ".\.venv\Scripts\python.exe" -m training.train_lora
```

## 环境要求（真实训练时）

- GPU：建议 ≥ 16GB 显存（7B 基座 + LoRA + 4bit 量化可按需降低）
- 依赖单独安装：`pip install torch transformers peft trl`（体积大，勿装进开发 venv）
- 基座模型首次运行需下载权重（数 GB），确认磁盘空间

## 产物管理

- LoRA 权重（`*.safetensors` / `*.ckpt`）**不入库**，由 `.gitignore` 忽略
- `adapter_config.json` 等小体积配置随实验记录归档
- 每次训练的配置、数据集清单版本、指标与结论记录在 `evaluation/experiments/`
