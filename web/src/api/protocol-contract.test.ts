import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import {
  CLIENT_MESSAGE_TYPES,
  SERVER_MESSAGE_TYPES,
  parseServerMessage,
} from './protocol'

/**
 * 读取 protocol 模块生成的 golden fixture，校验 TS 联合类型的 type 字面量
 * 与 Kotlin sealed 子类的 @SerialName 一一对应。
 */
interface ProtocolContractFixture {
  client: Record<string, unknown>
  server: Record<string, unknown>
}

const fixture = JSON.parse(
  readFileSync(
    new URL('../../../protocol/fixtures/protocol-contract.json', import.meta.url),
    'utf8',
  ),
) as ProtocolContractFixture

describe('协议契约 fixture', () => {
  it('服务端 type 集合与 TS 已知集合一一对应', () => {
    expect(Object.keys(fixture.server).sort()).toEqual([...SERVER_MESSAGE_TYPES].sort())
  })

  it('客户端 fixture 覆盖 TS 联合类型与 auth', () => {
    expect(Object.keys(fixture.client).sort()).toEqual(
      [...CLIENT_MESSAGE_TYPES, 'auth'].sort(),
    )
  })

  it('每条 fixture 的 type 字段与其键一致', () => {
    for (const section of ['client', 'server'] as const) {
      for (const [type, value] of Object.entries(fixture[section])) {
        expect((value as { type?: string }).type, `${section}.${type}`).toBe(type)
      }
    }
  })

  it('每条服务端 fixture 都能被解析并保留原值', () => {
    for (const [type, value] of Object.entries(fixture.server)) {
      expect(parseServerMessage(JSON.stringify(value)), `server.${type}`).toEqual(value)
    }
  })

  it('把已知 type 改成未知后会被拒绝', () => {
    const unknown = JSON.stringify({
      ...(fixture.server.state as Record<string, unknown>),
      type: 'not_a_real_type',
    })
    expect(parseServerMessage(unknown)).toBeNull()
  })
})
