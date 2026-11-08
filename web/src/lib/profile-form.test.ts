import { describe, expect, it } from 'vitest'
import {
  isProfileFormDirty,
  profileFormSnapshot,
  validateProfileForm,
} from './profile-form'

const base = {
  name: '测试档案',
  endpoint: 'https://api.deepseek.com',
  apiKey: 'sk-test',
  model: 'deepseek-chat',
}

const newProfile = {
  isEdit: false,
  hasSavedKey: false,
  savedEndpoint: null,
}

const savedProfile = {
  isEdit: true,
  hasSavedKey: true,
  savedEndpoint: 'https://api.deepseek.com',
}

describe('validateProfileForm', () => {
  it('云端端点缺少 Key 时报错', () => {
    const errors = validateProfileForm(
      { ...base, apiKey: '' },
      newProfile,
      { requireModel: true },
    )
    expect(errors.apiKey).toBe('请填写 API Key')
  })

  it('本地端点允许空 Key', () => {
    const errors = validateProfileForm(
      { ...base, endpoint: 'http://192.168.1.10:11434/v1', apiKey: '' },
      newProfile,
      { requireModel: true },
    )
    expect(errors.apiKey).toBeUndefined()
  })

  it('同一主机下留空 Key 沿用已保存 Key', () => {
    const errors = validateProfileForm(
      { ...base, apiKey: '', endpoint: 'https://api.deepseek.com/v1' },
      savedProfile,
      { requireModel: true },
    )
    expect(errors.apiKey).toBeUndefined()
  })

  it('主机变化后必须重新填写 Key', () => {
    const errors = validateProfileForm(
      { ...base, apiKey: '', endpoint: 'https://api.other.com' },
      savedProfile,
      { requireModel: true },
    )
    expect(errors.apiKey).toBe('更换端点主机后必须重新填写 API Key')
  })

  it('端口变化后也必须重新填写 Key', () => {
    const errors = validateProfileForm(
      { ...base, apiKey: '', endpoint: 'https://api.deepseek.com:8443' },
      savedProfile,
      { requireModel: true },
    )
    expect(errors.apiKey).toBe('更换端点主机后必须重新填写 API Key')
  })

  it('协议变化后也必须重新填写 Key', () => {
    const errors = validateProfileForm(
      { ...base, apiKey: '', endpoint: 'http://api.deepseek.com' },
      savedProfile,
      { requireModel: true },
    )
    expect(errors.apiKey).toBe('更换端点主机后必须重新填写 API Key')
  })

  it('端点非法时只提示端点错误，不叠加更换主机提示', () => {
    const errors = validateProfileForm(
      { ...base, apiKey: '', endpoint: 'https://' },
      savedProfile,
      { requireModel: false },
    )
    expect(errors.endpoint).toBeDefined()
    expect(errors.apiKey).toBeUndefined()
  })

  it('本地端点主机变化不要求 Key', () => {
    const errors = validateProfileForm(
      { ...base, apiKey: '', endpoint: 'http://10.0.0.8:11434/v1' },
      {
        isEdit: true,
        hasSavedKey: true,
        savedEndpoint: 'http://192.168.1.10:11434/v1',
      },
      { requireModel: true },
    )
    expect(errors.apiKey).toBeUndefined()
  })

  it('公网 HTTP 端点被拒绝', () => {
    const errors = validateProfileForm(
      { ...base, endpoint: 'http://api.example.com', apiKey: 'sk-test' },
      newProfile,
      { requireModel: true },
    )
    expect(errors.endpoint).toContain('https://')
  })

  it('局域网 HTTP 端点允许', () => {
    const errors = validateProfileForm(
      { ...base, endpoint: 'http://192.168.1.10:11434/v1', apiKey: '' },
      newProfile,
      { requireModel: true },
    )
    expect(errors.endpoint).toBeUndefined()
  })

  it('名称、端点和模型分别校验', () => {
    const errors = validateProfileForm(
      { name: ' ', endpoint: 'ftp://example.com', apiKey: 'sk-test', model: '' },
      newProfile,
      { requireModel: true },
    )
    expect(errors.name).toBe('档案名不能为空')
    expect(errors.endpoint).toBe('请输入合法的 http:// 或 https:// 地址')
    expect(errors.model).toBe('请选择一个模型')
  })

  it('不要求模型时不校验模型', () => {
    const errors = validateProfileForm(
      { ...base, model: '' },
      newProfile,
      { requireModel: false },
    )
    expect(errors.model).toBeUndefined()
  })
})

describe('未保存判定', () => {
  it('字段未变化时不脏', () => {
    const initial = profileFormSnapshot(base)
    expect(isProfileFormDirty(base, initial)).toBe(false)
  })

  it('任一字段变化后标记为脏', () => {
    const initial = profileFormSnapshot(base)
    expect(isProfileFormDirty({ ...base, name: '改过的名字' }, initial)).toBe(true)
    expect(isProfileFormDirty({ ...base, endpoint: 'https://api.other.com' }, initial)).toBe(true)
    expect(isProfileFormDirty({ ...base, apiKey: '' }, initial)).toBe(true)
    expect(isProfileFormDirty({ ...base, model: 'deepseek-reasoner' }, initial)).toBe(true)
  })
})
