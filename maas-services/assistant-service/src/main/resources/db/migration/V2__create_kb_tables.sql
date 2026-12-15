-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V2：智伴系统知识库（条目 + 多语种正文）与 zh-CN 初始种子

CREATE TABLE kb_entry (
  id           BIGINT       PRIMARY KEY,
  module       VARCHAR(32)  NOT NULL,
  sub_module   VARCHAR(64)  NOT NULL,
  slug         VARCHAR(64)  NOT NULL,
  tags         JSONB,
  related_ids  JSONB,
  status       VARCHAR(16)  NOT NULL DEFAULT 'active',
  sort_no      INT          NOT NULL DEFAULT 0,
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version      INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  kb_entry              IS '智伴知识库条目（模块/子模块/标签）';
COMMENT ON COLUMN kb_entry.id           IS '主键，雪花 ID（种子为小整数）';
COMMENT ON COLUMN kb_entry.module       IS '模块：training/inference/gpu/dataset/quota/assistant/platform';
COMMENT ON COLUMN kb_entry.sub_module   IS '子模块标识';
COMMENT ON COLUMN kb_entry.slug         IS '条目短标识（模块内唯一）';
COMMENT ON COLUMN kb_entry.tags         IS '标签 JSON 数组（检索用）';
COMMENT ON COLUMN kb_entry.related_ids  IS '关联条目 ID JSON 数组';
COMMENT ON COLUMN kb_entry.status       IS '状态：active/archived';
COMMENT ON COLUMN kb_entry.sort_no      IS '排序权重（小在前）';
CREATE UNIQUE INDEX uk_kb_entry_module_slug ON kb_entry (module, sub_module, slug);
CREATE INDEX idx_kb_entry_module ON kb_entry (module, status);

CREATE TABLE kb_entry_i18n (
  id         BIGINT       PRIMARY KEY,
  entry_id   BIGINT       NOT NULL,
  locale     VARCHAR(16)  NOT NULL,
  title      VARCHAR(255) NOT NULL,
  content    TEXT         NOT NULL,
  updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  kb_entry_i18n            IS '知识库条目多语种正文';
COMMENT ON COLUMN kb_entry_i18n.entry_id   IS '条目 ID';
COMMENT ON COLUMN kb_entry_i18n.locale     IS '语言：zh-CN/zh-TW/en-US/...';
COMMENT ON COLUMN kb_entry_i18n.title      IS '标题';
COMMENT ON COLUMN kb_entry_i18n.content    IS '正文';
CREATE UNIQUE INDEX uk_kb_entry_i18n ON kb_entry_i18n (entry_id, locale);
CREATE INDEX idx_kb_entry_i18n_locale ON kb_entry_i18n (locale);

-- 种子（zh-CN，后续分批补其余 17 语种）
INSERT INTO kb_entry (id, module, sub_module, slug, tags, related_ids, status, sort_no) VALUES
 (1,'training','create','training-create','["训练","创建"]','[2,3]','active',10),
 (2,'training','lora','training-lora','["训练","LoRA","微调"]','[3,4]','active',20),
 (3,'training','hyperparams','training-hyperparams','["训练","超参","学习率"]','[2]','active',30),
 (4,'training','full-ft','training-full-ft','["训练","全参"]','[2]','active',40),
 (5,'training','loss','training-loss','["训练","Loss","收敛"]','[3]','active',50),
 (6,'training','checkpoint','training-checkpoint','["训练","Checkpoint"]','[]','active',60),
 (7,'training','vram','training-vram','["训练","显存"]','[2]','active',70),
 (8,'inference','create','inference-create','["推理","创建"]','[9]','active',10),
 (9,'inference','gpu-mem','inference-gpu-mem','["推理","显存利用率"]','[7]','active',20),
 (10,'inference','cold','inference-cold','["推理","cold","休眠"]','[11,12]','active',30),
 (11,'inference','wake','inference-wake','["推理","唤醒"]','[10]','active',40),
 (12,'inference','release','inference-release','["推理","释放"]','[10]','active',50),
 (13,'gpu','overview','gpu-overview','["GPU","总览"]','[14,15]','active',10),
 (14,'gpu','igpu','gpu-igpu','["GPU","iGPU","统一内存"]','[13]','active',20),
 (15,'gpu','alloc','gpu-alloc','["GPU","显存分配"]','[13]','active',30),
 (16,'gpu','hostname','gpu-hostname','["GPU","主机名","IP"]','[13]','active',40),
 (17,'dataset','format','dataset-format','["数据集","格式","alpaca"]','[18]','active',10),
 (18,'dataset','sharegpt','dataset-sharegpt','["数据集","ShareGPT"]','[17]','active',20),
 (19,'dataset','preprocess','dataset-preprocess','["数据集","预处理"]','[17]','active',30),
 (20,'quota','usage','quota-usage','["配额","用量"]','[21]','active',10),
 (21,'quota','alert','quota-alert','["配额","告警"]','[20]','active',20),
 (22,'quota','raise','quota-raise','["配额","提额"]','[21]','active',30),
 (23,'assistant','usage','assistant-usage','["智伴","使用"]','[24]','active',10),
 (24,'assistant','context','assistant-context','["智伴","上下文"]','[23]','active',20),
 (25,'assistant','privacy','assistant-privacy','["智伴","隐私"]','[23]','active',30),
 (26,'platform','architecture','platform-architecture','["平台","架构"]','[]','active',10),
 (27,'platform','glossary','platform-glossary','["平台","术语"]','[]','active',20);

INSERT INTO kb_entry_i18n (id, entry_id, locale, title, content) VALUES
 (1001,1,'zh-CN','创建训练任务','在「训练任务 → 新建」选择基模与数据集，设置微调方法（LoRA/全参）、精度与超参后创建。任务先排队（pending/queued），由运行时加载训练，可在详情页查看实时 step/loss。'),
 (2001,2,'zh-CN','LoRA 微调','LoRA 通过低秩矩阵减少可训练参数，适合 7B 以下模型与消费级显存。常用配置：learning_rate=2e-4、lora_rank=8、alpha=16、epochs=3；rank 越大容量越强但显存与过拟合风险上升。'),
 (3001,3,'zh-CN','训练超参说明','learning_rate 过高会震荡/发散，过低收敛慢（LoRA 常用 1e-4~3e-4）；batch_size 越大越稳定但更耗显存；warmup 缓解初期不稳定；配合梯度累积可用小显存模拟大 batch。'),
 (4001,4,'zh-CN','全参微调 vs LoRA','全参微调更新全部权重，效果上限高但显存与成本大、易灾难性遗忘；LoRA 仅训练适配器，显存低、可多 LoRA 并存、便于回滚。资源有限时优先 LoRA。'),
 (5001,5,'zh-CN','Loss 解读与收敛','Loss 应整体下降并逐渐平稳；短期波动正常。若持续不降可检查学习率、数据格式与标签；若 loss 上升/为 NaN 常见于学习率过大或数据异常。小数据集上 loss 下降不代表泛化好。'),
 (6001,6,'zh-CN','Checkpoint 保存与续跑','训练过程会按步保存 checkpoint；详情页可「手动保存检查点」。需要续跑时以该 checkpoint 为起点创建新任务，并保持相同的基模与超参，避免精度/格式不一致。'),
 (7001,7,'zh-CN','训练显存估算','显存 ≈ 权重 + 梯度/优化器状态 + 激活。全参约需 16×参数量（fp32）或 4~8×（混合精度）；LoRA 通常 2~6GB（0.6B~7B）。显存不足可降 batch、用梯度累积或梯度检查点。'),
 (8001,8,'zh-CN','创建推理端点','在「推理服务 → 新建」选择基模与可选 LoRA 制品，设置后端（vLLM/transformers）、精度与设备；保存后运行时加载并回写端点地址。'),
 (9001,9,'zh-CN','显存利用率 gpu_memory_utilization','vLLM 会按该比例预分配显存（默认 0.8）。iGPU 统一内存下过高会导致抢占系统 RAM；小模型（如 0.6B）建议 0.1~0.2，并配合较小的 max_model_len 以避免 KV cache 不足。'),
 (10001,10,'zh-CN','Cold 状态（已休眠）','端点长时间空闲会卸载模型、释放显存，实例变为 stopped 且对应 GPU 分配 released(reason=idle_ttl)，此时界面显示「已休眠（cold）」；配置与历史保留，可随时唤醒。'),
 (11001,11,'zh-CN','唤醒端点','对 cold 端点点击「唤醒」：后端异步加载（约 60~90s），状态 creating→running；请求到达 cold 端点时会提示先唤醒（除非管理员开启请求自动唤醒）。'),
 (12001,12,'zh-CN','手动释放显存','运行中的推理端点可「释放显存」：停止运行时并置 stopped（保留记录，可再唤醒）。GPU 分配标记 released(manual)；训练任务默认不可释放，需在训练详情暂停。'),
 (13001,13,'zh-CN','GPU 资源总览','「GPU 资源」展示各节点物理卡：显存总量/已用、利用率、温度、功率、状态与占用任务。节点标题显示主机名与 IP；状态含使用中/空闲/未加载/离线/已休眠。'),
 (14001,14,'zh-CN','iGPU 统一内存','AMD iGPU（如 Radeon 8060S）使用统一内存，显存与系统 RAM 共享，因此「显存占用」会显著影响可用的系统内存；调低显存利用率或限制上下文可缓解。'),
 (15001,15,'zh-CN','显存分配与原因','任务级分配记录包含运行时、任务、节点、GPU、已用显存与状态。释放原因：manual（手动）、manual-unconfirmed（下发未确认）、idle_ttl（空闲超时卸载）、not_reported（任务不再上报）。'),
 (16001,16,'zh-CN','节点主机名与 IP','GPU 节点展示主机名（主）与 IP（辅）；IP 由 gpu-agent 上报（容器内可能为出口 IP）。若未上报 IP 则隐藏，节点标识仍可见。'),
 (17001,17,'zh-CN','数据集格式（Alpaca）','推荐 Alpaca JSON：每条含 instruction/input/output，适合指令微调；字段缺失会导致训练报错。也可用 JSONL 逐行存储。'),
 (18001,18,'zh-CN','ShareGPT 格式','ShareGPT 使用 conversations 多轮结构（from/value 或 role/content），适合多轮对话微调；与 Alpaca 单轮格式不同，导入前请确认转换。'),
 (19001,19,'zh-CN','数据预处理','清理空样本/超长样本、统一编码与字段名；训练前可先少量样本试跑验证格式。Parquet/CSV 会被平台转换，但推荐直接提供 JSON/JSONL。'),
 (20001,20,'zh-CN','用量计算','「计量与配额」按模块统计：智伴调用/Token、训练时长、GPU 小时，并乘以系统设置中的单价（price.*_yuan）得到成本（元）；每日自动汇总，可手动刷新。'),
 (21001,21,'zh-CN','配额告警解读','当本月用量达到配额的 80%/100% 会生成告警（按指标）。告警仅提示，不阻断推理/训练；可在页面按指标分组确认。'),
 (22001,22,'zh-CN','如何提高配额','配额由管理员在租户维度设置（成本/Token/GPU 小时）。如需提高，请联系平台管理员调整；默认配额可在设置页统一配置。'),
 (23001,23,'zh-CN','智伴使用指南','智伴是平台内嵌助手：右下角悬浮球或 Ctrl+Shift+H 展开；支持流式回答、历史会话、复制/导出 Markdown。它会感知当前页面上下文并结合知识库作答。'),
 (24001,24,'zh-CN','上下文感知','进入不同页面时智伴会采集页面关键信息（如 GPU 显存占比、训练 step/loss），提问时随请求携带，使回答贴合当前功能；可在引导区一键提问。'),
 (25001,25,'zh-CN','隐私与脱敏','发送给大模型前会脱敏 api_key/password/token 等敏感字段；对话分租户隔离。仍建议不要在提问中粘贴密钥等机密信息。'),
 (26001,26,'zh-CN','平台架构概述','平台由网关、管理面（租户/用户/角色/审计）、业务服务（基模/数据集/训练/推理/评测/压缩）、调度（GPU）、运行时（puller/trainer/server/compressor/gpu-agent/assistant）组成，统一经网关访问。'),
 (27001,27,'zh-CN','术语表','基模：预训练模型；制品：训练产物（LoRA/merged）；端点：可调用的推理服务；cold：已卸载可唤醒；统一内存：iGPU 显存与系统 RAM 共享。');
