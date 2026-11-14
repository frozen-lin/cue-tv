export interface AsrFormValues {
  provider: string
  secretId: string
  secretKey: string
}

/** 与服务端 AsrSettingsValidator 的长度上限保持一致。 */
export const ASR_MAX_SECRET_ID_LENGTH = 1_024
export const ASR_MAX_SECRET_KEY_LENGTH = 4_096

/**
 * 校验语音识别表单。
 *
 * 服务端只写不读，界面拿不到已保存的密钥，因此两项都必须重新填写；
 * 空值表示未配置，不提供“留空保留”的语义。
 */
export function validateAsrForm(values: AsrFormValues): Record<string, string> {
  const errors: Record<string, string> = {}
  const secretId = values.secretId.trim()
  const secretKey = values.secretKey.trim()

  if (!secretId) {
    errors.secretId = '请填写 SecretId'
  } else if (secretId.length > ASR_MAX_SECRET_ID_LENGTH) {
    errors.secretId = 'SecretId 过长'
  }

  if (!secretKey) {
    errors.secretKey = '请填写 SecretKey'
  } else if (secretKey.length > ASR_MAX_SECRET_KEY_LENGTH) {
    errors.secretKey = 'SecretKey 过长'
  }

  return errors
}

/** v1 只支持腾讯云；其他 provider 原样显示，便于后续扩展。 */
export function asrProviderName(provider: string): string {
  const normalized = provider.trim()
  return normalized === 'tencent' ? '腾讯云' : normalized
}
