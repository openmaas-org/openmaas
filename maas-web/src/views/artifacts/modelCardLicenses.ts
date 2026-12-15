/** 自定义许可证选项值。 */
export const CUSTOM_LICENSE = '__custom__'

/** 内部许可证。 */
export const INTERNAL_LICENSE_VALUES = ['Internal-Only', 'Proprietary'] as const

/** 公开/开源许可证。 */
export const PUBLIC_LICENSE_VALUES = [
  'Apache-2.0',
  'MIT',
  'BSD-3-Clause',
  'CC-BY-4.0',
  'Llama Community License',
  'Qwen License'
] as const

/** 许可证类型。 */
export type LicenseScope = 'internal' | 'public' | 'custom'

/** 判断是否为预置许可证。 */
export function isPresetLicense(value: string | undefined): boolean {
  return [...INTERNAL_LICENSE_VALUES, ...PUBLIC_LICENSE_VALUES].includes(
    (value || '') as (typeof INTERNAL_LICENSE_VALUES)[number] | (typeof PUBLIC_LICENSE_VALUES)[number]
  )
}

/** 许可证用途分类。 */
export function licenseScope(value: string | undefined): LicenseScope {
  if (INTERNAL_LICENSE_VALUES.includes(value as (typeof INTERNAL_LICENSE_VALUES)[number])) return 'internal'
  if (PUBLIC_LICENSE_VALUES.includes(value as (typeof PUBLIC_LICENSE_VALUES)[number])) return 'public'
  return 'custom'
}
