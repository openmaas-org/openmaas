-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V7：镜像规约（ImageSpec）知识库种子（module=image, sub_module=spec）

-- 幂等：先清理本模块（含失败重试残留），再写入固定 ID
DELETE FROM kb_entry_i18n WHERE entry_id IN (3001,3002,3003,3004,3005,3006);
DELETE FROM kb_entry WHERE module = 'image' AND sub_module = 'spec';

INSERT INTO kb_entry (id, module, sub_module, slug, tags, related_ids, status, sort_no) VALUES
 (3001,'image','spec','spec-overview','["镜像","规约","ImageSpec"]','[3002,3006]','active',10),
 (3002,'image','spec','spec-fields','["镜像","规约","字段"]','[3001]','active',20),
 (3003,'image','spec','spec-frameworks','["镜像","框架","量化"]','[3004]','active',30),
 (3004,'image','spec','spec-compat','["镜像","兼容","CUDA","ROCm"]','[3003]','active',40),
 (3005,'image','spec','spec-errors','["镜像","错误","修复"]','[3002]','active',50),
 (3006,'image','spec','spec-examples','["镜像","示例","模板"]','[3001]','active',60)
ON CONFLICT (module, sub_module, slug) DO NOTHING;

INSERT INTO kb_entry_i18n (id, entry_id, locale, title, content) VALUES
 (93001,3001,'zh-CN','镜像规约总览',
  $c$ImageSpec（apiVersion=image.maas.io/v1，kind=ImageSpec）用声明式 JSON/YAML 描述构建：metadata.name 唯一；spec.baseImage 为 repo[:tag] 或 repo@digest；spec.platforms 取 linux/amd64 或 linux/arm64；spec.build.mode 为 structured 或 dockerfile。结构化模式由系统生成 Dockerfile；dockerfile 模式直通 inline/path。$c$),
 (93002,3002,'zh-CN','ImageSpec 字段字典',
  $c$spec.build：systemPackages[]、python{version,packageManager(pip|conda),channels[],indexUrl,requirements[]}、frameworks[]{name,version,source,installOptions,method}、pip[]{name,version}、files[]{source|content,dest,mode}、env{}、entrypoint[]、cmd[]、dockerfile{inline|path}。spec 级：postBuild[]{command|shell}、healthcheck{test[],interval,timeout,retries,startPeriod}、output、security{rootless,network,egressAllow}、resources、tags[]、license、source。files.dest 必须绝对路径。$c$),
 (93003,3003,'zh-CN','框架与安装方式',
  $c$frameworks 用于声明 torch/deepspeed/transformers 等；method 缺省取 python.packageManager。pip 可用 source 指定 index-url（如 PyTorch 官方 wheel），installOptions 传额外参数（如 flash-attn 需 --no-build-isolation 且需 ninja）。conda 通过 channels 指定源。量化不在规约内声明，由模型/推理配置决定。$c$),
 (93004,3004,'zh-CN','框架与基础镜像兼容性',
  $c$框架版本后缀必须与 baseImage 加速器一致：CUDA 基础镜像只能装 +cuXXX；ROCm 基础镜像只能装 +rocmX.Y；CPU 镜像用 +cpu。基础镜像后缀示例：-cu124/-rocm6.2/-cpu。torch 2.4 支持 CUDA 12.1/12.4 与 ROCm 6.1/6.2。不一致会被语义校验拒绝。$c$),
 (93005,3005,'zh-CN','常见错误与修复',
  $c$1) JSON/YAML 解析失败：检查缩进/引号/逗号。2) baseImage 非法：需 repo[:tag] 或 repo@sha256:<64hex>。3) frameworks 加速器不匹配：改框架后缀或换基础镜像。4) files 缺 source/content 或 dest 非绝对路径。5) postBuild 同时给 command 与 shell。6) healthcheck.test 未以 CMD/CMD-SHELL/NONE 开头。$c$),
 (93006,3006,'zh-CN','三档示例与模板',
  $c$最小：baseImage + python + frameworks(torch/flask)。典型：加 systemPackages/frameworks 矩阵/postBuild/healthcheck。完整：再加 conda、files 内联、entrypoint/cmd、output/security/resources。平台内置模板见「模板库」（deploy/images/spec-templates）。$c$)
ON CONFLICT (entry_id, locale) DO NOTHING;
