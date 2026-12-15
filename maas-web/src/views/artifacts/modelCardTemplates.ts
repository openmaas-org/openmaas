import type { ModelCard } from '@/api/artifacts'

/** 制品类型模板 key。 */
export type ModelCardTemplateKey = 'lora' | 'quantized' | 'full' | 'image' | 'speech' | 'baseCopy'

/** Model Card 模板：只填通用、可确定的内容，事实字段留给用户。 */
export interface ModelCardTemplate {
  key: ModelCardTemplateKey
  label: string
  artifactTypes: string[]
  fields: Partial<ModelCard>
}

/** 常见制品类型模板。 */
export const MODEL_CARD_TEMPLATES: ModelCardTemplate[] = [
  {
    key: 'lora',
    label: 'LoRA 微调',
    artifactTypes: ['adapter'],
    fields: {
      outOfScope: '不用于信贷审批、自动拒贷、医疗诊断或法律意见；不得在无人工复核的情况下直接对客输出。',
      limitations: '受基座模型能力、LoRA 秩和训练数据覆盖限制；领域外、长尾术语和超长上下文效果有限；可能产生幻觉。',
      license: 'Internal-Only',
      ethicalConsiderations: '输出仅作辅助建议，必须人工复核；不存储或回传用户敏感信息。'
    }
  },
  {
    key: 'quantized',
    label: '量化/剪枝',
    artifactTypes: ['quantized', 'pruned'],
    fields: {
      outOfScope: '不用于高风险自动决策、医疗诊断、法律意见或安全关键系统；不得替代人工复核。',
      limitations: '量化或剪枝可能带来精度损失，长尾输入和高难度推理任务更明显；上线前需在目标业务集复测。',
      license: 'Internal-Only',
      ethicalConsiderations: '压缩不改变原模型的责任边界；输出仍需人工复核，并保留原模型许可与归属说明。'
    }
  },
  {
    key: 'full',
    label: '全参微调/融合',
    artifactTypes: ['merged', 'fused'],
    fields: {
      outOfScope: '不用于信贷审批、自动拒贷、医疗诊断或法律意见；不得在无人工复核的情况下直接对客输出。',
      limitations: '受训练数据分布和基座模型能力限制；领域外、低资源语言和超长上下文效果有限；可能产生幻觉。',
      license: 'Internal-Only',
      ethicalConsiderations: '输出仅作辅助建议，必须人工复核；训练数据需完成授权与个人信息处理评估。'
    }
  },
  {
    key: 'image',
    label: '图像生成',
    artifactTypes: [],
    fields: {
      outOfScope: '不用于伪造身份、冒充真人、生成违法或侵权内容；不用于未经授权的商业素材、肖像或版权内容生成。',
      limitations: '可能存在风格偏差、文字渲染错误、手部或细节异常；生成结果不代表真实事实，需人工筛选。',
      license: 'Internal-Only',
      ethicalConsiderations: '生成内容需标注 AI 生成属性；涉及人物、商标或版权素材时必须获得授权并人工审核。'
    }
  },
  {
    key: 'speech',
    label: 'ASR/TTS',
    artifactTypes: [],
    fields: {
      outOfScope: '不用于声纹识别、身份认证、未授权的录音转写或声音克隆；不用于监听、欺诈或侵犯隐私的场景。',
      limitations: '对口音、噪声、远场、重叠语音和专业术语可能识别或合成效果下降；需在目标场景复测。',
      license: 'Internal-Only',
      ethicalConsiderations: '语音数据需完成授权与去标识化；合成语音必须显著标注，禁止用于冒充真人。'
    }
  },
  {
    key: 'baseCopy',
    label: '基座副本',
    artifactTypes: ['base_copy'],
    fields: {
      intendedUse: '基座模型副本，用于内部部署或作为衍生模型基线；具体业务场景由使用方定义并完成评估。',
      outOfScope: '不用于高风险自动决策、医疗诊断、法律意见或安全关键系统；不得替代人工复核。',
      trainingData: '未进行额外训练；训练数据与许可继承自基座模型，具体信息以基座模型卡为准。',
      limitations: '能力与限制继承自基座模型；未针对特定业务数据做适配，领域效果需单独评估。',
      license: 'Internal-Only',
      ethicalConsiderations: '使用方需继承基座模型的许可与使用限制，并完成业务场景的合规评估。'
    }
  }
]

/** 根据制品类型选择默认模板。 */
export function defaultTemplateKey(artifactType: string | undefined): ModelCardTemplateKey {
  const match = MODEL_CARD_TEMPLATES.find((template) => artifactType && template.artifactTypes.includes(artifactType))
  return match?.key ?? 'lora'
}
