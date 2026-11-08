import { ref } from 'vue'
import type {
  AgentStep,
  AgentTask,
  LogDirection,
  LogEntry,
  PlaybackState,
  RuntimeItem,
  SearchResult,
  TabId,
} from '../api/types'
import * as api from '../api/mock'
import { useToast } from './toast'

const activeTab = ref<TabId>('control')
const runtimeItems = ref<RuntimeItem[]>(api.mockRuntimeItems)
const runtimeUpdatedAt = ref(Date.now())
const refreshing = ref(false)
const task = ref<AgentTask | null>(null)
const searchResults = ref<SearchResult[]>([])
const searchKeyword = ref('')
const searching = ref(false)
const searchError = ref('')
const playback = ref<PlaybackState | null>(null)
const logs = ref<LogEntry[]>(api.mockLogs)

let timers: number[] = []

function clearTimers() {
  timers.forEach((timer) => window.clearTimeout(timer))
  timers = []
}

function addLog(direction: LogDirection, text: string) {
  logs.value = [
    {
      id: `l-${Date.now()}-${Math.random().toString(16).slice(2, 8)}`,
      at: Date.now(),
      direction,
      text,
    },
    ...logs.value,
  ]
}

function addStep(label: string, detail: string, state: AgentStep['state']) {
  if (!task.value) {
    return
  }
  task.value.steps = [
    ...task.value.steps,
    {
      id: `s-${task.value.steps.length + 1}`,
      label,
      detail,
      state,
    },
  ]
}

export function useApp() {
  const toast = useToast()

  function setTab(tab: TabId) {
    activeTab.value = tab
  }

  function sendTask(text: string) {
    const value = text.trim()
    if (!value) {
      return
    }
    clearTimers()
    task.value = { text: value, state: 'running', detail: '正在理解指令', steps: [] }
    addLog('send', value)

    timers.push(
      window.setTimeout(() => {
        addStep('启动影视仓', '通过 Shizuku 启动目标应用', 'success')
        if (task.value) {
          task.value.detail = '正在搜索《庆余年》'
        }
      }, 900),
    )
    timers.push(
      window.setTimeout(() => {
        addStep('搜索《庆余年》', '找到 4 个可用来源', 'success')
        if (task.value) {
          task.value.detail = '正在起播第 1 集'
        }
      }, 1800),
    )
    timers.push(
      window.setTimeout(() => {
        addStep('起播第 1 集', '量子资源 4K，已进入全屏', 'success')
        if (task.value) {
          task.value.state = 'success'
          task.value.detail = '已开始播放《庆余年 第二季》第 1 集'
        }
        playback.value = {
          title: '庆余年 第二季',
          episode: '第 1 集',
          source: '量子资源 4K',
          state: 'playing',
        }
        addLog('recv', '已开始播放《庆余年 第二季》第 1 集')
      }, 2800),
    )
  }

  function cancelTask() {
    clearTimers()
    if (task.value?.state === 'running') {
      task.value.state = 'failed'
      task.value.detail = '已取消'
      addLog('system', '任务已取消')
    }
  }

  async function runSearch(keyword: string) {
    const value = keyword.trim()
    if (!value) {
      return
    }
    searchKeyword.value = value
    searching.value = true
    searchError.value = ''
    addLog('send', `搜索 ${value}`)
    try {
      searchResults.value = await api.searchMedia(value)
    } catch (cause) {
      searchError.value = cause instanceof Error ? cause.message : '搜索失败'
    } finally {
      searching.value = false
    }
  }

  function playResult(result: SearchResult) {
    playback.value = {
      title: result.title,
      episode: '第 1 集',
      source: `${result.source} ${result.resolution}`,
      state: 'playing',
    }
    addLog('recv', `已开始播放《${result.title}》第 1 集`)
    toast.show(`正在播放《${result.title}》`)
  }

  function stopPlayback() {
    playback.value = null
    addLog('system', '已退出全屏并返回')
  }

  async function refreshStatus() {
    refreshing.value = true
    await new Promise((resolve) => window.setTimeout(resolve, 620))
    runtimeItems.value = api.mockRuntimeItems.map((item) => ({ ...item }))
    runtimeUpdatedAt.value = Date.now()
    refreshing.value = false
    toast.show('设备状态已刷新')
  }

  function deviceAction(action: string) {
    const labels: Record<string, string> = {
      launch: '启动影视仓',
      screenshot: '截取电视画面',
      dump: '读取界面节点树',
      media: '读取媒体状态',
      back: '返回',
      home: '回到主页',
      playpause: '暂停 / 继续',
      volup: '音量加',
      voldown: '音量减',
      up: '方向 上',
      down: '方向 下',
      left: '方向 左',
      right: '方向 右',
      center: '确认',
    }
    const label = labels[action] ?? action
    addLog('send', label)
    if (action === 'screenshot') {
      toast.show('已截取电视画面')
    } else if (action === 'dump') {
      toast.show('已读取界面节点树')
    } else if (action === 'media') {
      toast.show('媒体状态：正在播放')
    } else {
      toast.show(`已发送：${label}`)
    }
  }

  return {
    activeTab,
    runtimeItems,
    runtimeUpdatedAt,
    refreshing,
    task,
    searchResults,
    searchKeyword,
    searching,
    searchError,
    playback,
    logs,
    setTab,
    sendTask,
    cancelTask,
    runSearch,
    playResult,
    stopPlayback,
    refreshStatus,
    deviceAction,
  }
}
