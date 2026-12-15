import type { ModelCard } from '@/api/artifacts'
import { tt } from '@/utils/i18nText'

/** Model Card 字段 key。 */
export type ModelCardFieldKey = Exclude<keyof ModelCard, 'schemaVersion'>

/** 字段填写引导：解释、要点、示例。 */
export interface ModelCardFieldGuide {
  key: ModelCardFieldKey
  labelKey: string
  label: string
  required: boolean
  textarea: boolean
  hint: string
  points: string[]
  example: string
}

/** 内部 Model Card 字段引导（P0 确定性文案）。 */
export const MODEL_CARD_FIELDS: ModelCardFieldGuide[] = [
  {
    key: 'intendedUse',
    labelKey: 'modelCard.intendedUse',
    label: '预期用途',
    required: true,
    textarea: true,
    hint: '用于判断：谁在什么场景下使用、解决什么问题、是否需要人工复核。',
    points: ['目标用户或团队', '业务场景与输入输出', '部署方式与人工复核要求'],
    example: '面向银行客服坐席的问答辅助模型：根据内部知识库回答产品与流程问题，输出仅作为坐席参考，需人工确认后使用。'
  },
  {
    key: 'outOfScope',
    labelKey: 'modelCard.outOfScope',
    label: '不适用范围',
    required: true,
    textarea: true,
    hint: '明确指出不能使用的场景，避免模型被误用于高风险决策。',
    points: ['禁止的高风险决策', '不支持的行业或语言', '无人工复核时禁止对客输出'],
    example: '不用于信贷审批、自动拒贷、保险定价、医疗诊断或法律意见；不得在无人工复核的情况下直接对客输出。'
  },
  {
    key: 'trainingData',
    labelKey: 'modelCard.trainingData',
    label: '训练数据',
    required: true,
    textarea: true,
    hint: '说明数据来源、时间范围、规模、授权状态和个人信息处理方式。',
    points: ['来源与授权状态', '时间范围与数据规模', '预处理、去标识化与 PII 处理'],
    example: '内部脱敏客服对话，2026-01 至 2026-06，约 12 万条；已去除姓名、手机号、账号等个人信息，仅保留业务问题与标准答复。'
  },
  {
    key: 'limitations',
    labelKey: 'modelCard.limitations',
    label: '限制与风险',
    required: true,
    textarea: true,
    hint: '说明模型在哪些情况下效果会下降，以及已知的质量与安全风险。',
    points: ['量化或压缩带来的精度损失', '语言、领域、上下文长度限制', '幻觉、数据漂移与人工复核要求'],
    example: 'int4 量化可能带来精度损失；对长尾金融术语、超长上下文和领域外问题效果有限；回答可能产生幻觉，需人工复核。'
  },
  {
    key: 'license',
    labelKey: 'modelCard.license',
    label: '许可',
    required: true,
    textarea: false,
    hint: '内部卡默认 Internal-Only；如需对外发布，必须换成公开许可证并确认基座模型许可。',
    points: ['内部许可：Internal-Only、Proprietary', '公开许可：Apache-2.0、MIT、BSD-3-Clause、CC-BY-4.0 等', '公开前需单独确认基座模型许可证是否允许衍生分发'],
    example: 'Internal-Only'
  },
  {
    key: 'ethicalConsiderations',
    labelKey: 'modelCard.ethicalConsiderations',
    label: '伦理与合规说明',
    required: false,
    textarea: true,
    hint: '可选：说明个人信息保护、偏见评估、人工复核与审计留痕。',
    points: ['PII 保护与最小化', '偏见与公平性评估', '人工复核和审计留痕'],
    example: '输出仅作辅助建议，必须人工复核；不存储或回传用户敏感信息；定期抽样评估偏见与错误率。'
  },
  {
    key: 'contact',
    labelKey: 'modelCard.contact',
    label: '联系人',
    required: false,
    textarea: false,
    hint: '可选：填写内部责任团队或邮箱，便于问题追踪。',
    points: ['责任团队或负责人', '可用的内部邮箱'],
    example: 'ml-platform@example.com'
  }
]

/** 必填字段。 */
export const REQUIRED_MODEL_CARD_FIELDS = MODEL_CARD_FIELDS.filter((field) => field.required)

/** 无效占位内容；与后端 ModelCardSupport 保持一致。 */
const PLACEHOLDER_VALUES = new Set([
  '无', '暂无', '待补充', '待定', '未知', '不适用', '测试', '测试用', '示例',
  '同上', '略', '空', 'none', 'n/a', 'na', 'tbd', 'todo', 'test', 'testing',
  'asdf', 'xxx', 'null', 'nil', 'placeholder', 'sample', 'example'
])

/** 归一化：去首尾空白、转小写、去末尾标点。 */
export function normalizeCardText(value: string | undefined): string {
  return (value || '').trim().toLowerCase().replace(/[。.!！?？;；,，\s]+$/, '')
}

/** 是否明显占位内容。 */
export function isPlaceholderCardText(value: string | undefined): boolean {
  return PLACEHOLDER_VALUES.has(normalizeCardText(value))
}

/** 字段是否已填写且不是占位内容。 */
export function isCardFieldComplete(value: string | undefined): boolean {
  return Boolean(value?.trim()) && !isPlaceholderCardText(value)
}

/** 字段是否仍为示例文本。 */
export function isExampleCardText(key: ModelCardFieldKey, value: string | undefined): boolean {
  const field = MODEL_CARD_FIELDS.find((item) => item.key === key)
  return Boolean(field && value?.trim() === tt(`modelCardGuide.${key}.example`, field.example))
}
