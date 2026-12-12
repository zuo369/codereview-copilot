# 实验记录（Experiments）

每次微调 / 评测在此目录建一份记录：`YYYYMMDD-<主题>.md`（如 `20270115-lora-r8-ernie-对比.md`）。

## 记录模板

```markdown
# <实验主题>

- 日期：
- 负责人：
- 类型：微调 / 评测 / 对比

## 配置
- 基座模型：
- LoRA 超参：（r / alpha / target_modules / lr / epochs）
- 训练/推理环境：（GPU 型号、显存）

## 数据集
- manifest 版本：（evaluation/datasets/manifests/manifest.json 的 version）
- 划分规模：train / val / test 样本数

## 指标
- finding 级评测：P / R / F1（记录 evaluate.py 输出）
- SWE-bench Lite（如适用）：解决率 %

## 结论
- 效果对比与原因分析
- 下一步计划

## 附件
- 权重路径（本地/网盘）、日志文件（*.log 不入库）
```

## 已有基线（中期报告）

| 日期 | 阶段 | SWE-bench Lite | 备注 |
| --- | --- | --- | --- |
| 原型阶段 | 基线 | 21.33% | 原始 prompt |
| 原型阶段 | 修复信息不对称 | 23.00% | 补全缺失上下文 |
| 原型阶段 | 结合上下文增强模块 | 26.67% | 引入上下文构建 |

> 本表为历史基线快照；新实验完成后在本文档与独立记录文件中同步更新。
