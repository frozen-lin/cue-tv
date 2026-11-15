import { describe, expect, it } from 'vitest'
import type {
  PlaybackStateDto,
  RuntimeStatusDto,
  SearchResultDto,
  ServerAgentStepMessage,
  ServerMessage,
} from '../api/protocol'
import {
  buildDeviceMessage,
  buildPlayMessage,
  buildRuntimeItems,
  classifyCloseEvent,
  classifyHttpError,
  describeServerMessageForLog,
  mapAgentStep,
  mapPlaybackState,
  mapSearchResult,
  mergePlaybackState,
  mergeTaskStatus,
  mediaStateText,
  nextReconnectDelay,
  taskStateFromProtocol,
} from './protocol'

const runtimeStatus: RuntimeStatusDto = {
  shizukuState: 'ready',
  accessibilityEnabled: true,
  targetAppDetected: true,
  targetAppPackageName: 'com.fongmi.android.tv',
  targetAppVersion: '3.1.2',
  targetAppActivePackageName: 'com.fongmi.android.tv',
  tvIp: '192.168.1.23',
  llmConfigured: true,
  llmMaskedApiKey: 'sk-***abcd',
  agentAvailable: true,
  taskState: 'running',
  taskDetail: '正在搜索',
  serverRunning: true,
  updatedAtMillis: 1,
}

describe('nextReconnectDelay', () => {
  it('按指数退避增长并封顶 10 秒', () => {
    expect(nextReconnectDelay(0)).toBe(500)
    expect(nextReconnectDelay(1)).toBe(1_000)
    expect(nextReconnectDelay(2)).toBe(2_000)
    expect(nextReconnectDelay(4)).toBe(8_000)
    expect(nextReconnectDelay(5)).toBe(10_000)
    expect(nextReconnectDelay(10)).toBe(10_000)
  })

  it('负数按首次重连处理', () => {
    expect(nextReconnectDelay(-3)).toBe(500)
  })
})

describe('classifyCloseEvent', () => {
  it('4401 表示会话失效且不再自动重连', () => {
    const result = classifyCloseEvent(4401, '认证失败，请重新扫码')
    expect(result.kind).toBe('auth-expired')
    expect(result.retry).toBe(false)
    expect(result.message).toContain('重新扫描')
  })

  it('1008 且已有其他设备时停止连接', () => {
    const result = classifyCloseEvent(1008, '已有其他设备正在控制电视')
    expect(result.kind).toBe('occupied')
    expect(result.retry).toBe(false)
    expect(result.message).toContain('已有其他设备')
  })

  it('其他 1008 视为未授权', () => {
    const result = classifyCloseEvent(1008, '来源站点不被允许')
    expect(result.kind).toBe('unauthorized')
    expect(result.retry).toBe(false)
  })

  it('控制权被新连接接管时停止连接', () => {
    const result = classifyCloseEvent(1008, '控制权已被同一会话的新连接接管')
    expect(result.kind).toBe('occupied')
    expect(result.retry).toBe(false)
    expect(result.message).toContain('新连接接管')
  })

  it('1001 心跳超时仍可重连', () => {
    const result = classifyCloseEvent(1001, '连接心跳超时，已关闭')
    expect(result.kind).toBe('reconnect')
    expect(result.retry).toBe(true)
    expect(result.message).toContain('心跳')
  })

  it('1013 连接数已满仍可重连', () => {
    const result = classifyCloseEvent(1013, '未认证连接数过多，请稍后再试')
    expect(result.kind).toBe('reconnect')
    expect(result.retry).toBe(true)
    expect(result.message).toContain('连接数已满')
  })

  it('普通断开进入重连', () => {
    const result = classifyCloseEvent(1006, '')
    expect(result.kind).toBe('reconnect')
    expect(result.retry).toBe(true)
  })
})

describe('classifyHttpError', () => {
  it('401 和 403 给出明确提示', () => {
    expect(classifyHttpError(401)).toContain('重新扫码')
    expect(classifyHttpError(403)).toContain('局域网')
  })

  it('429 提示频率限制', () => {
    expect(classifyHttpError(429)).toContain('过于频繁')
  })

  it('优先使用响应体中的错误信息', () => {
    expect(classifyHttpError(500, JSON.stringify({ error: '配置保存失败' }))).toBe(
      '配置保存失败',
    )
  })

  it('响应体不可解析时回退到状态码', () => {
    expect(classifyHttpError(500, 'not json')).toBe('请求失败（500）')
  })
})

describe('buildRuntimeItems', () => {
  it('把 HTTP 状态映射为设备页条目', () => {
    const items = buildRuntimeItems(runtimeStatus)
    expect(items.map((item) => item.id)).toEqual([
      'shizuku',
      'accessibility',
      'target',
      'network',
      'llm',
      'agent',
      'task',
    ])
    expect(items[0]).toMatchObject({ value: '可用', level: 'ok' })
    expect(items[1]).toMatchObject({ value: '已启用', level: 'ok' })
    expect(items[2]).toMatchObject({ value: 'com.fongmi.android.tv · 3.1.2', level: 'ok' })
    expect(items[3]).toMatchObject({ value: '192.168.1.23', level: 'ok' })
    expect(items[4]).toMatchObject({ value: '已配置 · sk-***abcd', level: 'ok' })
    expect(items[5]).toMatchObject({ value: '可用', level: 'ok' })
    expect(items[6]).toMatchObject({ value: '执行中 · 正在搜索', level: 'info' })
  })

  it('未就绪状态给出警告或错误级别', () => {
    const items = buildRuntimeItems({
      ...runtimeStatus,
      shizukuState: 'unauthorized',
      accessibilityEnabled: false,
      targetAppDetected: false,
      tvIp: null,
      llmConfigured: false,
      agentAvailable: false,
    })
    expect(items[0]).toMatchObject({ value: '未授权', level: 'warn' })
    expect(items[1]).toMatchObject({ value: '未启用', level: 'warn' })
    expect(items[2]).toMatchObject({ value: '未检测到', level: 'error' })
    expect(items[3]).toMatchObject({ value: '未获取到局域网 IP', level: 'warn' })
    expect(items[4]).toMatchObject({ value: '未配置', level: 'error' })
    expect(items[5]).toMatchObject({ value: '不可用', level: 'error' })
  })
})

describe('taskStateFromProtocol', () => {
  it('映射服务端任务状态', () => {
    expect(taskStateFromProtocol('idle')).toBe('idle')
    expect(taskStateFromProtocol('running')).toBe('running')
    expect(taskStateFromProtocol('playback')).toBe('playback')
    expect(taskStateFromProtocol('cancelled')).toBe('cancelled')
    expect(taskStateFromProtocol('done')).toBe('done')
    expect(taskStateFromProtocol('error')).toBe('error')
    expect(taskStateFromProtocol('unknown')).toBe('idle')
  })
})

describe('mapAgentStep', () => {
  const base: ServerAgentStepMessage = {
    type: 'agent_step',
    step: 2,
    tool: 'search',
    summary: '找到 4 个来源',
  }

  it('A 结果视为成功', () => {
    expect(mapAgentStep({ ...base, outcome: 'A' })).toMatchObject({
      id: 's-2',
      label: '第 2 步 · search',
      detail: '找到 4 个来源',
      state: 'success',
    })
  })

  it('B 和 C 结果视为失败', () => {
    expect(mapAgentStep({ ...base, outcome: 'B' }).state).toBe('failed')
    expect(mapAgentStep({ ...base, outcome: 'C' }).state).toBe('failed')
  })

  it('没有结果时仍在执行，并回退到思考内容', () => {
    expect(mapAgentStep({ step: 1, thought: '先打开影视仓' })).toMatchObject({
      label: '第 1 步',
      detail: '先打开影视仓',
      state: 'running',
    })
  })
})

describe('mapSearchResult', () => {
  it('映射结果卡片并生成摘要', () => {
    const dto: SearchResultDto = {
      success: true,
      keyword: '庆余年',
      resultCount: 2,
      totalSources: 4,
      cards: [
        { title: '庆余年 第二季', source: '量子资源', note: '4K', nodeId: '1.2' },
        { title: '无节点结果', source: null, note: null, nodeId: null },
      ],
      fallbackUsed: false,
      source: 'remote',
      errorCode: null,
      error: null,
      suggestion: null,
    }
    const mapped = mapSearchResult(dto)
    expect(mapped.cards).toEqual([
      {
        id: '1.2',
        title: '庆余年 第二季',
        source: '量子资源',
        note: '4K',
        nodeId: '1.2',
      },
      { id: 'card-1', title: '无节点结果', source: '', note: '', nodeId: null },
    ])
    expect(mapped.summary).toBe('搜索(2/4) · 远程接口')
    expect(mapped.error).toBe('')
  })

  it('来源总数缺失时摘要只显示结果数', () => {
    const mapped = mapSearchResult({
      success: true,
      keyword: '庆余年',
      resultCount: 2,
      totalSources: null,
      cards: [],
      fallbackUsed: false,
    })
    expect(mapped.summary).toBe('搜索(2)')
  })

  it('失败时拼接错误码和建议', () => {
    const mapped = mapSearchResult({
      success: false,
      keyword: '庆余年',
      cards: [],
      fallbackUsed: true,
      errorCode: 'TIMEOUT',
      error: '搜索超时',
      suggestion: '请稍后重试',
    })
    expect(mapped.cards).toEqual([])
    expect(mapped.summary).toContain('搜索失败')
    expect(mapped.error).toContain('搜索超时')
    expect(mapped.error).toContain('TIMEOUT')
    expect(mapped.error).toContain('请稍后重试')
  })
})

describe('mapPlaybackState', () => {
  it('播放中显示标题、集数和最终来源', () => {
    const dto: PlaybackStateDto = {
      step: 'done',
      success: true,
      title: '庆余年 第二季',
      episode: 1,
      source: '量子资源',
      finalSource: '量子资源 4K',
      fullscreen: true,
      mediaState: { playbackState: 'playing', positionMs: 65_000, durationMs: 2_700_000 },
      attemptedSources: [],
    }
    expect(mapPlaybackState(dto)).toMatchObject({
      title: '庆余年 第二季',
      episode: '第 1 集',
      source: '量子资源 4K',
      state: 'playing',
      error: '',
    })
  })

  it('媒体暂停时展示暂停状态', () => {
    const state = mapPlaybackState({
      step: 'control',
      success: true,
      fullscreen: true,
      mediaState: { playbackState: 'paused' },
      attemptedSources: [],
    })
    expect(state.state).toBe('paused')
  })

  it('准备阶段显示加载状态', () => {
    const state = mapPlaybackState({
      step: 'searching',
      success: true,
      fullscreen: true,
      attemptedSources: [],
    })
    expect(state.state).toBe('loading')
  })

  it('失败时拼接错误码和建议', () => {
    const state = mapPlaybackState({
      step: 'verifying',
      success: false,
      fullscreen: false,
      errorCode: 'BLACK_SCREEN',
      error: '播放黑屏',
      suggestion: '尝试换源',
      attemptedSources: [],
    })
    expect(state.state).toBe('error')
    expect(state.error).toContain('播放黑屏')
    expect(state.error).toContain('BLACK_SCREEN')
    expect(state.error).toContain('尝试换源')
  })
})

describe('mergePlaybackState', () => {
  const previous = {
    title: '庆余年',
    episode: '第 1 集',
    source: '量子资源',
    state: 'paused' as const,
    detail: '',
    error: '',
    fastForwardSupported: null,
  }

  it('播放控制回执缺少媒体状态时保留原状态和展示字段', () => {
    const next = mergePlaybackState(previous, {
      step: 'control',
      success: true,
      fullscreen: true,
      attemptedSources: [],
    })
    expect(next).toMatchObject({
      state: 'paused',
      title: '庆余年',
      episode: '第 1 集',
      source: '量子资源',
    })
  })

  it('播放控制回执带媒体状态时更新状态但保留展示字段', () => {
    const next = mergePlaybackState(previous, {
      step: 'control',
      success: true,
      fullscreen: true,
      mediaState: { playbackState: 'playing' },
      attemptedSources: [],
    })
    expect(next).toMatchObject({
      state: 'playing',
      title: '庆余年',
      episode: '第 1 集',
      source: '量子资源',
    })
  })

  it('没有原状态时按新回执处理', () => {
    const next = mergePlaybackState(null, {
      step: 'control',
      success: true,
      fullscreen: true,
      attemptedSources: [],
    })
    expect(next.state).toBe('loading')
  })
})

describe('mergeTaskStatus', () => {
  const current = {
    text: '播放庆余年',
    state: 'running' as const,
    detail: '正在执行',
    steps: [
      { id: 's-1', label: '第 1 步', detail: '', state: 'success' as const },
    ],
  }

  it('idle 且没有详情时清空旧任务', () => {
    expect(mergeTaskStatus(current, 'idle', '', '回退文本')).toBeNull()
  })

  it('没有当前任务时创建任务卡片', () => {
    expect(mergeTaskStatus(null, 'running', 'Agent 正在执行', '回退文本')).toMatchObject({
      text: '回退文本',
      state: 'running',
      detail: 'Agent 正在执行',
      steps: [],
    })
  })

  it('完成任务时保留原文本和步骤', () => {
    expect(mergeTaskStatus(current, 'done', '已开始播放', '回退文本')).toMatchObject({
      text: '播放庆余年',
      state: 'done',
      detail: '已开始播放',
      steps: current.steps,
    })
  })

  it('取消任务时更新状态', () => {
    expect(mergeTaskStatus(current, 'cancelled', '任务已取消', '回退文本')).toMatchObject({
      state: 'cancelled',
      detail: '任务已取消',
    })
  })
})

describe('mediaStateText', () => {
  it('拼接播放位置、时长和音量', () => {
    expect(
      mediaStateText({
        playbackState: 'playing',
        positionMs: 65_000,
        durationMs: 2_700_000,
        volume: 30,
      }),
    ).toBe('播放状态：播放中 · 位置：1:05 · 时长：45:00 · 音量：30')
  })
})

describe('describeServerMessageForLog', () => {
  const message = (value: ServerMessage) => describeServerMessageForLog(value)

  it('记录连接、回执、搜索和 Agent 步骤', () => {
    expect(message({ type: 'state', state: 'connected' })).toBe('已连接电视')
    expect(message({ type: 'state', state: 'received', detail: '打开影视仓' })).toBe(
      '电视已收到：打开影视仓',
    )
    expect(message({ type: 'state', state: 'searching', detail: '庆余年' })).toBe(
      '正在搜索：庆余年',
    )
    expect(
      message({ type: 'agent_step', step: 1, tool: 'search', summary: '找到 4 个来源' }),
    ).toBe('第 1 步 · search · 找到 4 个来源')
  })

  it('记录确认与提问', () => {
    expect(
      message({ type: 'confirm_request', id: 'c1', action: '安装应用', reason: '危险操作' }),
    ).toBe('等待确认：安装应用')
    expect(message({ type: 'question_request', id: 'q1', question: '看哪一季？' })).toBe(
      '等待回答：看哪一季？',
    )
    expect(
      message({
        type: 'confirm_result',
        id: 'c1',
        result: 'approved',
        approved: true,
        action: '安装应用',
      }),
    ).toBe('已允许：安装应用')
  })

  it('记录错误、完成、动作与播放状态', () => {
    expect(message({ type: 'error', message: 'LLM 未配置' })).toBe('LLM 未配置')
    expect(message({ type: 'task_done', summary: '已开始播放' })).toBe('已开始播放')
    expect(
      message({ type: 'action_result', action: 'press_key', success: false, error: '用户拒绝' }),
    ).toBe('操作失败：用户拒绝')
    expect(
      message({
        type: 'playback_state',
        state: {
          step: 'playing',
          success: true,
          title: '庆余年',
          episode: 1,
          fullscreen: true,
          attemptedSources: [],
        },
      }),
    ).toBe('播放中 · 《庆余年》第 1 集')
  })

  it('高频状态消息不写入日志', () => {
    expect(
      message({
        type: 'device_status',
        status: { channel: 'accessibility', available: true, capabilities: emptyCapabilities() },
      }),
    ).toBeNull()
    expect(
      message({
        type: 'media_state',
        mediaState: { playbackState: 'playing' },
      }),
    ).toBeNull()
  })
})

describe('buildPlayMessage', () => {
  it('卡片播放携带节点和展示字段', () => {
    expect(
      buildPlayMessage({
        card: {
          id: '1.2',
          title: '庆余年',
          source: '量子资源',
          note: '',
          nodeId: '1.2',
        },
      }),
    ).toEqual({
      type: 'play',
      cardNodeId: '1.2',
      cardTitle: '庆余年',
      cardSource: '量子资源',
      episode: 1,
      fullscreen: true,
    })
  })

  it('缺少节点时拒绝卡片播放', () => {
    expect(
      buildPlayMessage({
        card: { id: 'card-0', title: '无节点', source: '', note: '', nodeId: null },
      }),
    ).toBeNull()
  })

  it('关键词播放会去掉首尾空白', () => {
    expect(buildPlayMessage({ keyword: '  庆余年  ' })).toEqual({
      type: 'play',
      keyword: '庆余年',
      episode: 1,
      fullscreen: true,
    })
  })

  it('没有关键词和卡片时返回 null', () => {
    expect(buildPlayMessage({})).toBeNull()
  })

  it('集数收敛到 1..500', () => {
    expect(buildPlayMessage({ keyword: '庆余年', episode: 7 })?.episode).toBe(7)
    expect(buildPlayMessage({ keyword: '庆余年', episode: 0 })?.episode).toBe(1)
    expect(buildPlayMessage({ keyword: '庆余年', episode: 900 })?.episode).toBe(500)
    expect(buildPlayMessage({ keyword: '庆余年', episode: Number.NaN })?.episode).toBe(1)
  })
})

describe('buildDeviceMessage', () => {
  it('合并动作与附加参数', () => {
    expect(buildDeviceMessage('press_key', { key: 'DPAD_UP' })).toEqual({
      type: 'device',
      action: 'press_key',
      key: 'DPAD_UP',
    })
    expect(buildDeviceMessage('launch_app', { packageName: 'com.fongmi.android.tv' })).toEqual({
      type: 'device',
      action: 'launch_app',
      packageName: 'com.fongmi.android.tv',
    })
  })
})

function emptyCapabilities() {
  return {
    observe: false,
    tap: false,
    setText: false,
    pressKey: false,
    launchApp: false,
    screenshot: false,
    mediaState: false,
    dumpUi: false,
    swipe: false,
  }
}
