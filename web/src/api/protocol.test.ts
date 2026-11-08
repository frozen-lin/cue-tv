import { describe, expect, it } from 'vitest'
import { parseServerMessage } from './protocol'

describe('parseServerMessage', () => {
  it('解析带 type 的 JSON 消息', () => {
    expect(parseServerMessage('{"type":"state","state":"connected"}')).toEqual({
      type: 'state',
      state: 'connected',
    })
  })

  it('拒绝非法 JSON', () => {
    expect(parseServerMessage('{')).toBeNull()
  })

  it('拒绝缺少 type 的对象', () => {
    expect(parseServerMessage('{"state":"connected"}')).toBeNull()
  })

  it('拒绝非对象 JSON', () => {
    expect(parseServerMessage('[]')).toBeNull()
    expect(parseServerMessage('"text"')).toBeNull()
  })
})
