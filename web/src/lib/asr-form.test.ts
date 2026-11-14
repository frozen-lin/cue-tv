import { describe, expect, it } from 'vitest'
import {
  ASR_MAX_SECRET_ID_LENGTH,
  ASR_MAX_SECRET_KEY_LENGTH,
  asrProviderName,
  validateAsrForm,
} from './asr-form'

describe('validateAsrForm', () => {
  it('两项都填写时通过', () => {
    expect(
      validateAsrForm({ provider: 'tencent', secretId: 'id-value', secretKey: 'key-value' }),
    ).toEqual({})
  })

  it('缺少任一密钥时阻止提交', () => {
    expect(validateAsrForm({ provider: 'tencent', secretId: '   ', secretKey: 'key' })).toEqual({
      secretId: '请填写 SecretId',
    })
    expect(validateAsrForm({ provider: 'tencent', secretId: 'id', secretKey: '' })).toEqual({
      secretKey: '请填写 SecretKey',
    })
  })

  it('超过服务端长度上限时给出明确提示', () => {
    expect(
      validateAsrForm({
        provider: 'tencent',
        secretId: 'i'.repeat(ASR_MAX_SECRET_ID_LENGTH + 1),
        secretKey: 'key',
      }).secretId,
    ).toBe('SecretId 过长')
    expect(
      validateAsrForm({
        provider: 'tencent',
        secretId: 'id',
        secretKey: 'k'.repeat(ASR_MAX_SECRET_KEY_LENGTH + 1),
      }).secretKey,
    ).toBe('SecretKey 过长')
  })
})

describe('asrProviderName', () => {
  it('腾讯云显示中文名，其他 provider 原样显示', () => {
    expect(asrProviderName('tencent')).toBe('腾讯云')
    expect(asrProviderName(' tencent ')).toBe('腾讯云')
    expect(asrProviderName('other')).toBe('other')
  })
})
