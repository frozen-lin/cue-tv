import { describe, expect, it } from 'vitest'
import {
  endpointAuthority,
  filterModels,
  isChatModel,
  isLocalEndpoint,
  isPublicHttpEndpoint,
  isValidEndpoint,
} from './models'

describe('filterModels', () => {
  it('默认过滤非对话模型', () => {
    expect(
      filterModels(['deepseek-v4-pro', 'text-embedding-3-small', 'whisper-1'], false),
    ).toEqual(['deepseek-v4-pro'])
  })

  it('显示全部时保留所有模型', () => {
    expect(filterModels(['deepseek-v4-pro', 'text-embedding-3-small'], true)).toEqual([
      'deepseek-v4-pro',
      'text-embedding-3-small',
    ])
  })

  it('按字母排序', () => {
    expect(filterModels(['b-model', 'a-model'], true)).toEqual(['a-model', 'b-model'])
  })
})

describe('isChatModel', () => {
  it('识别 embedding 和语音模型', () => {
    expect(isChatModel('text-embedding-v3')).toBe(false)
    expect(isChatModel('whisper-1')).toBe(false)
    expect(isChatModel('qwen-plus')).toBe(true)
  })
})

describe('isLocalEndpoint', () => {
  it('识别 localhost 和私有网段', () => {
    expect(isLocalEndpoint('http://localhost:11434/v1')).toBe(true)
    expect(isLocalEndpoint('http://192.168.1.10:11434/v1')).toBe(true)
    expect(isLocalEndpoint('http://10.0.0.5:8000/v1')).toBe(true)
  })

  it('识别 .local 主机名和本机 IPv6', () => {
    expect(isLocalEndpoint('http://my-tv.local:11434/v1')).toBe(true)
    expect(isLocalEndpoint('http://[::1]:11434/v1')).toBe(true)
    expect(isLocalEndpoint('http://[fe80::1]:8000/v1')).toBe(true)
  })

  it('公网地址不是本地端点', () => {
    expect(isLocalEndpoint('https://api.deepseek.com')).toBe(false)
  })
})

describe('isValidEndpoint', () => {
  it('接受 http 和 https', () => {
    expect(isValidEndpoint('https://api.deepseek.com')).toBe(true)
    expect(isValidEndpoint('http://192.168.1.10:11434/v1')).toBe(true)
  })

  it('拒绝带查询或片段的地址', () => {
    expect(isValidEndpoint('https://api.deepseek.com?x=1')).toBe(false)
    expect(isValidEndpoint('https://api.deepseek.com#x')).toBe(false)
  })

  it('拒绝带用户信息的地址', () => {
    expect(isValidEndpoint('https://user:pass@api.deepseek.com')).toBe(false)
  })

  it('拒绝非 http 协议', () => {
    expect(isValidEndpoint('ftp://api.deepseek.com')).toBe(false)
  })
})

describe('isPublicHttpEndpoint', () => {
  it('公网 HTTP 端点需要改为 https', () => {
    expect(isPublicHttpEndpoint('http://api.deepseek.com')).toBe(true)
    expect(isPublicHttpEndpoint('https://api.deepseek.com')).toBe(false)
  })

  it('局域网 HTTP 端点允许', () => {
    expect(isPublicHttpEndpoint('http://192.168.1.10:11434/v1')).toBe(false)
  })
})

describe('endpointAuthority', () => {
  it('忽略路径但保留协议和端口', () => {
    expect(endpointAuthority('https://api.deepseek.com/v1')).toBe('https://api.deepseek.com')
    expect(endpointAuthority('http://192.168.1.10:11434/v1')).toBe(
      'http://192.168.1.10:11434',
    )
  })
})
