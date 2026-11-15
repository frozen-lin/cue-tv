import { computed, ref } from 'vue'
import type {
  DeviceStatusDto,
  MediaStateDto,
  ObservationDto,
  RuntimeStatusDto,
  ScreenshotDto,
} from '../../api/protocol'
import type {
  AgentTask,
  LogDirection,
  LogEntry,
  PlaybackState,
  RuntimeItem,
  RuntimeLevel,
  SearchResult,
} from '../../api/types'
import type { ConnectionPhase } from '../../api/ws'
import { EMPTY_CAPABILITIES } from '../../lib/actions'
import { mediaStateText } from '../../lib/protocol'
import { useToast } from '../toast'

export const MAX_LOG_ENTRIES = 200
export const MAX_TEXT_LENGTH = 1_000
export const MAX_SEARCH_LENGTH = 100
export const RUNTIME_STATUS_POLL_MS = 15_000
/** 连续重连失败超过此次数后，网页提供回到配对面板的入口。 */
export const REPAIR_AFTER_RETRIES = 5

export interface PendingConfirm {
  id: string
  action: string
  reason: string
}

export interface PendingQuestion {
  id: string
  question: string
  defaultValue: string
}

export interface ActionNotice {
  text: string
  level: RuntimeLevel
}

/** 跨消息处理与用户动作共享的可变状态。 */
export const shared = {
  playPending: false,
  lastPlaybackAction: '',
}

export const toast = useToast()

export const phase = ref<ConnectionPhase>('idle')
export const connectionMessage = ref('正在连接电视')
export const retryCount = ref(0)
export const nextRetryMs = ref<number | null>(null)

export const logs = ref<LogEntry[]>([])
export const task = ref<AgentTask | null>(null)
export const lastTaskText = ref('')
export const searchResults = ref<SearchResult[]>([])
export const searchKeyword = ref('')
export const searchSummary = ref('')
export const searching = ref(false)
export const searchError = ref('')
export const playback = ref<PlaybackState | null>(null)

export const deviceStatus = ref<DeviceStatusDto | null>(null)
export const runtimeStatus = ref<RuntimeStatusDto | null>(null)
export const runtimeItems = ref<RuntimeItem[]>([])
export const runtimeUpdatedAt = ref(0)
export const runtimeLoading = ref(false)
export const runtimeError = ref('')

export const screenshot = ref<ScreenshotDto | null>(null)
export const observation = ref<ObservationDto | null>(null)
export const mediaState = ref<MediaStateDto | null>(null)
export const actionNotice = ref<ActionNotice | null>(null)
export const accessibilityNotice = ref<ActionNotice | null>(null)
export const confirmRequest = ref<PendingConfirm | null>(null)
export const questionRequest = ref<PendingQuestion | null>(null)

export const connected = computed(() => phase.value === 'connected')
export const deviceAvailable = computed(() => deviceStatus.value?.available ?? false)
export const capabilities = computed(() => deviceStatus.value?.capabilities ?? EMPTY_CAPABILITIES)
export const agentRunning = computed(() => task.value?.state === 'running')
export const canControlDevice = computed(
  () => connected.value && deviceAvailable.value && !agentRunning.value,
)
export const mediaText = computed(() => (mediaState.value ? mediaStateText(mediaState.value) : ''))

let logSequence = 0

export function addLog(direction: LogDirection, text: string): void {
  const value = text.trim()
  if (!value) {
    return
  }
  logSequence += 1
  logs.value = [
    {
      id: `l-${Date.now()}-${logSequence}`,
      at: Date.now(),
      direction,
      text: value,
    },
    ...logs.value,
  ].slice(0, MAX_LOG_ENTRIES)
}
