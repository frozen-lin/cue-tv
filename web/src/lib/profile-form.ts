import { endpointAuthority, isLocalEndpoint, isValidEndpoint } from './models'

export interface ProfileFormValues {
  name: string
  endpoint: string
  apiKey: string
  model: string
}

export interface ProfileFormContext {
  isEdit: boolean
  hasSavedKey: boolean
  savedEndpoint: string | null
}

export interface ProfileFormValidationOptions {
  requireModel: boolean
}

/** 表单快照用于判断是否有未保存改动，字段顺序固定。 */
export function profileFormSnapshot(values: ProfileFormValues): string {
  return JSON.stringify({
    name: values.name,
    endpoint: values.endpoint,
    apiKey: values.apiKey,
    model: values.model,
  })
}

export function isProfileFormDirty(
  values: ProfileFormValues,
  initialSnapshot: string,
): boolean {
  return profileFormSnapshot(values) !== initialSnapshot
}

/**
 * 校验档案表单。
 *
 * Key 复用规则与服务端保持一致：只有同一 scheme/host/port 下留空 Key
 * 才允许沿用旧 Key；主机或端口变化后必须重新填写。本地端点允许空 Key。
 */
export function validateProfileForm(
  values: ProfileFormValues,
  context: ProfileFormContext,
  options: ProfileFormValidationOptions,
): Record<string, string> {
  const errors: Record<string, string> = {}
  const endpoint = values.endpoint.trim()
  const apiKey = values.apiKey.trim()
  const local = isLocalEndpoint(endpoint)
  const authorityChanged =
    context.isEdit &&
    context.savedEndpoint !== null &&
    endpointAuthority(endpoint) !== endpointAuthority(context.savedEndpoint)
  const canReuseSavedKey = context.hasSavedKey && !authorityChanged

  if (!values.name.trim()) {
    errors.name = '档案名不能为空'
  }
  if (!isValidEndpoint(endpoint)) {
    errors.endpoint = '请输入合法的 http:// 或 https:// 地址'
  } else if (!local && isPublicHttpEndpoint(endpoint)) {
    // 与服务端校验保持一致：HTTP 只允许局域网或本机地址。
    errors.endpoint = '公网端点必须使用 https://，HTTP 仅允许局域网或本机地址'
  }
  if (!local && !apiKey) {
    if (authorityChanged) {
      errors.apiKey = '更换端点主机后必须重新填写 API Key'
    } else if (!canReuseSavedKey) {
      errors.apiKey = '请填写 API Key'
    }
  }
  if (options.requireModel && !values.model.trim()) {
    errors.model = '请选择一个模型'
  }
  return errors
}

function isPublicHttpEndpoint(endpoint: string): boolean {
  try {
    return new URL(endpoint).protocol === 'http:'
  } catch {
    return false
  }
}
