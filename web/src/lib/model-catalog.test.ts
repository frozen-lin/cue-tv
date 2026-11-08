import { describe, expect, it } from 'vitest'
import {
  connectionResultFromCatalog,
  friendlyModelCatalogMessage,
  planModelCatalogRequest,
} from './model-catalog'
import type { ModelCatalogResult } from '../api/types'

const result = (overrides: Partial<ModelCatalogResult> = {}): ModelCatalogResult => ({
  models: [],
  cached: false,
  stale: false,
  fetchedAtMillis: 0,
  manualInput: false,
  code: null,
  message: '',
  ...overrides,
})

describe('planModelCatalogRequest', () => {
  it('未改端点且 Key 留空时使用已保存档案', () => {
    const plan = planModelCatalogRequest({
      profileId: 'p-1',
      savedEndpoint: 'https://api.deepseek.com',
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com',
      apiKey: '',
      refresh: true,
    })
    expect(plan.blockedReason).toBe('')
    expect(plan.request).toEqual({
      profileId: 'p-1',
      providerId: 'deepseek',
      endpoint: '',
      apiKey: '',
      refresh: true,
    })
  })

  it('填写新 Key 时使用临时端点与 Key', () => {
    const plan = planModelCatalogRequest({
      profileId: 'p-1',
      savedEndpoint: 'https://api.deepseek.com',
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com/v1',
      apiKey: ' sk-new ',
      refresh: false,
    })
    expect(plan.blockedReason).toBe('')
    expect(plan.request).toEqual({
      profileId: null,
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com/v1',
      apiKey: 'sk-new',
      refresh: false,
    })
  })

  it('本地端点允许空 Key', () => {
    const plan = planModelCatalogRequest({
      profileId: null,
      savedEndpoint: null,
      providerId: 'ollama',
      endpoint: 'http://192.168.1.10:11434/v1',
      apiKey: '',
      refresh: false,
    })
    expect(plan.blockedReason).toBe('')
    expect(plan.request).toEqual({
      profileId: null,
      providerId: 'ollama',
      endpoint: 'http://192.168.1.10:11434/v1',
      apiKey: '',
      refresh: false,
    })
  })

  it('云端端点缺少 Key 时阻止请求', () => {
    const plan = planModelCatalogRequest({
      profileId: null,
      savedEndpoint: null,
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com',
      apiKey: '',
      refresh: false,
    })
    expect(plan.request).toBeNull()
    expect(plan.blockedReason).toBe('请先填写 API Key')
  })

  it('已保存 Key 不能用于修改后的端点路径', () => {
    const plan = planModelCatalogRequest({
      profileId: 'p-1',
      savedEndpoint: 'https://api.deepseek.com',
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com/v1',
      apiKey: '',
      refresh: false,
    })
    expect(plan.request).toBeNull()
    expect(plan.blockedReason).toContain('端点路径')
  })

  it('非法端点阻止请求', () => {
    const plan = planModelCatalogRequest({
      profileId: null,
      savedEndpoint: null,
      providerId: null,
      endpoint: 'not-a-url',
      apiKey: 'sk-test',
      refresh: false,
    })
    expect(plan.request).toBeNull()
    expect(plan.blockedReason).toBe('请输入合法的端点地址')
  })

  it('公网 HTTP 端点阻止请求', () => {
    const plan = planModelCatalogRequest({
      profileId: null,
      savedEndpoint: null,
      providerId: null,
      endpoint: 'http://api.deepseek.com',
      apiKey: 'sk-test',
      refresh: false,
    })
    expect(plan.request).toBeNull()
    expect(plan.blockedReason).toContain('https://')
  })
})

describe('friendlyModelCatalogMessage', () => {
  it('认证失败映射为可读提示', () => {
    expect(
      friendlyModelCatalogMessage('UNAUTHORIZED', '模型目录认证失败（HTTP 401）', false),
    ).toBe('API Key 认证失败，请检查后重试')
  })

  it('超时和网络错误映射为可读提示', () => {
    expect(friendlyModelCatalogMessage('TIMEOUT', '模型目录请求超时', false)).toBe(
      '拉取模型超时，请检查网络或端点',
    )
    expect(friendlyModelCatalogMessage('NETWORK', '模型目录网络请求失败', false)).toBe(
      '无法连接端点，请检查地址和网络',
    )
  })

  it('手动输入场景保留服务端消息', () => {
    expect(
      friendlyModelCatalogMessage(
        'MANUAL_INPUT_REQUIRED',
        '智谱未提供模型列表接口，请手动输入模型名',
        false,
      ),
    ).toBe('智谱未提供模型列表接口，请手动输入模型名')
  })

  it('过期缓存提示包含缓存说明', () => {
    const message = friendlyModelCatalogMessage(
      'NETWORK',
      '模型目录网络请求失败',
      true,
    )
    expect(message).toContain('缓存')
    expect(message).toContain('无法连接端点')
  })

  it('没有错误时返回空字符串', () => {
    expect(friendlyModelCatalogMessage(null, '', false)).toBe('')
  })
})

describe('connectionResultFromCatalog', () => {
  it('拉取到模型时连接成功', () => {
    expect(
      connectionResultFromCatalog(result({ models: ['a', 'b'] })),
    ).toEqual({ success: true, message: '连接成功，已获取 2 个模型' })
  })

  it('需要手动输入时标记失败并给出原因', () => {
    expect(
      connectionResultFromCatalog(
        result({
          manualInput: true,
          code: 'MANUAL_INPUT_REQUIRED',
          message: '智谱未提供模型列表接口，请手动输入模型名',
        }),
      ),
    ).toEqual({
      success: false,
      message: '智谱未提供模型列表接口，请手动输入模型名',
    })
  })
})
