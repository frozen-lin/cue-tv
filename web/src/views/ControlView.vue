<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { Loader2, Play, Search, Send } from 'lucide-vue-next'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import StatusDot from '../components/StatusDot.vue'
import { useApp } from '../stores/app'
import { SET_INPUT_EVENT } from '../lib/voiceBridge'
import type { RuntimeLevel } from '../api/types'

const {
  connected,
  task,
  searchResults,
  searchKeyword,
  searchSummary,
  searching,
  searchError,
  playback,
  sendTask,
  cancelTask,
  runSearch,
  playResult,
  playKeyword,
  playbackAction,
  stopPlayback,
  canControlDevice,
  confirmRequest,
  confirmAction,
  questionRequest,
  answerQuestion,
  dismissQuestion,
  setTab,
} = useApp()

const draft = ref('')
const keyword = ref('')
const episode = ref(1)
const answerDraft = ref('')
const showAllResults = ref(false)
const taskInput = ref<HTMLTextAreaElement | null>(null)

watch(questionRequest, (request) => {
  answerDraft.value = request?.defaultValue ?? ''
})

const quickActions = [
  { id: 'search', label: '搜索庆余年', hint: '填入搜索指令', text: '打开影视仓搜索庆余年' },
  { id: 'play', label: '播放第一集', hint: '填入播放指令', text: '播放庆余年第一集' },
  { id: 'pause', label: '暂停 / 继续', hint: '填入控制指令', text: '暂停' },
  { id: 'home', label: '回到主页', hint: '填入控制指令', text: '回到主页' },
]

function useQuickAction(text: string) {
  draft.value = text
  void nextTick(() => taskInput.value?.focus())
}

/** 接收原生手机 App 注入的语音识别文字。 */
function handleSetInput(event: Event) {
  const text = (event as CustomEvent<string>).detail?.trim()
  if (!text) {
    return
  }
  draft.value = text
  setTab('control')
  void nextTick(() => taskInput.value?.focus())
}

onMounted(() => {
  window.addEventListener(SET_INPUT_EVENT, handleSetInput)
})

onUnmounted(() => {
  window.removeEventListener(SET_INPUT_EVENT, handleSetInput)
})

const visibleResults = computed(() =>
  showAllResults.value ? searchResults.value : searchResults.value.slice(0, 3),
)

const taskLabels = {
  idle: '空闲',
  running: '执行中',
  playback: '播放中',
  cancelled: '已取消',
  done: '已完成',
  error: '失败',
} as const

const stateLabel = computed(() => taskLabels[task.value?.state ?? 'idle'])

const taskLevel = computed<RuntimeLevel>(() => {
  switch (task.value?.state) {
    case 'error':
      return 'error'
    case 'done':
      return 'ok'
    case 'cancelled':
      return 'warn'
    case 'running':
    case 'playback':
      return 'info'
    default:
      return 'info'
  }
})

const playbackLabel = computed(() => {
  switch (playback.value?.state) {
    case 'playing':
      return '正在播放'
    case 'paused':
      return '已暂停'
    case 'error':
      return '播放失败'
    default:
      return '正在准备播放'
  }
})

const playbackLevel = computed<RuntimeLevel>(() => {
  if (playback.value?.state === 'error') {
    return 'error'
  }
  if (playback.value?.state === 'paused') {
    return 'warn'
  }
  return playback.value?.state === 'playing' ? 'ok' : 'info'
})

const noResults = computed(
  () =>
    Boolean(searchKeyword.value) &&
    !searching.value &&
    !searchError.value &&
    searchResults.value.length === 0,
)

function submitTask() {
  const value = draft.value.trim()
  if (!value) {
    return
  }
  sendTask(value)
  if (connected.value) {
    draft.value = ''
  }
}

function submitSearch() {
  runSearch(keyword.value)
}

function submitAnswer() {
  answerQuestion(answerDraft.value.trim())
}
</script>

<template>
  <div>
    <div class="mb-4">
      <h1 class="text-[20px] font-semibold">控制</h1>
      <p class="mt-1 text-[14px] text-faint">说一句话，电视会去做</p>
    </div>

    <section class="rounded-card bg-surface p-4">
      <label for="task-input" class="text-[13px] text-faint">对电视说</label>
      <textarea
        id="task-input"
        ref="taskInput"
        v-model="draft"
        rows="2"
        maxlength="1000"
        placeholder="例如：打开影视仓搜索庆余年并播放"
        class="mt-2 w-full resize-none bg-transparent text-[15px] leading-relaxed text-ink placeholder:text-faint focus:outline-none"
        @keydown.meta.enter="submitTask"
        @keydown.ctrl.enter="submitTask"
      />
      <div class="mt-2 flex items-center justify-between gap-3">
        <p class="text-[12px] leading-relaxed text-faint">点输入框用手机键盘的语音键，或安装 ohMyTV App 点麦克风说话</p>
        <button
          type="button"
          class="flex h-10 shrink-0 items-center gap-1.5 rounded-control bg-ink px-4 text-[14px] font-medium text-ground disabled:opacity-40"
          :disabled="!draft.trim() || !connected"
          @click="submitTask"
        >
          <Send :size="15" :stroke-width="1.8" aria-hidden="true" />
          发送
        </button>
      </div>
    </section>

    <section class="mt-3 rounded-card bg-surface p-2 pl-4">
      <div class="flex items-center gap-2">
        <Search :size="16" :stroke-width="1.6" class="shrink-0 text-faint" aria-hidden="true" />
        <input
          v-model="keyword"
          type="search"
          maxlength="100"
          placeholder="直接搜索影视仓"
          aria-label="搜索影视仓"
          class="h-10 min-w-0 flex-1 bg-transparent text-[14px] text-ink placeholder:text-faint focus:outline-none"
          @keydown.enter="submitSearch"
        />
        <button
          type="button"
          class="flex h-10 shrink-0 items-center rounded-control border border-control px-4 text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="searching || !keyword.trim() || !connected"
          @click="submitSearch"
        >
          <Loader2
            v-if="searching"
            :size="15"
            :stroke-width="1.8"
            class="animate-spin"
            aria-hidden="true"
          />
          <span v-else>搜索</span>
        </button>
      </div>
    </section>

    <p
      v-if="searchError"
      class="mt-3 whitespace-pre-line rounded-card bg-[#2c1a20] px-4 py-3 text-[13px] text-negative"
    >
      {{ searchError }}
    </p>

    <section v-if="searching || searchKeyword" class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">搜索结果</h2>
        <span v-if="searching" class="flex items-center gap-1.5 text-[12px] text-faint">
          <Loader2 :size="13" :stroke-width="1.8" class="animate-spin" aria-hidden="true" />
          搜索中
        </span>
        <span v-else class="text-[12px] text-faint">{{ searchSummary }}</span>
      </div>

      <p v-if="searching" class="mt-3 text-[13px] text-muted">
        正在搜索：{{ searchKeyword }}
      </p>

      <ul v-else-if="searchResults.length" class="mt-3 divide-y divide-rule">
        <li
          v-for="result in visibleResults"
          :key="result.id"
          class="flex items-center gap-3 py-3 first:pt-0 last:pb-0"
        >
          <div class="min-w-0 flex-1">
            <p class="truncate text-[14px] text-ink">{{ result.title }}</p>
            <p v-if="result.source || result.note" class="mt-0.5 truncate text-[13px] text-faint">
              {{ [result.source, result.note].filter(Boolean).join(' · ') }}
            </p>
          </div>
          <button
            type="button"
            class="flex h-9 shrink-0 items-center gap-1 rounded-control border border-control px-3 text-[13px] text-muted hover:text-ink disabled:opacity-40"
            :disabled="!canControlDevice || !result.nodeId"
            @click="playResult(result, episode)"
          >
            <Play :size="13" :stroke-width="1.8" aria-hidden="true" />
            播放
          </button>
        </li>
      </ul>

      <p v-else-if="noResults" class="mt-3 text-[13px] text-faint">没有找到相关结果。</p>

      <div v-if="searchResults.length" class="mt-3 flex flex-wrap items-center justify-between gap-2">
        <div class="flex items-center gap-3">
          <button
            type="button"
            class="text-[13px] text-muted hover:text-ink disabled:opacity-40"
            :disabled="!canControlDevice"
            @click="playKeyword(searchKeyword, episode)"
          >
            播放第一个结果
          </button>
          <label class="flex items-center gap-1.5 text-[13px] text-faint">
            集数
            <input
              v-model.number="episode"
              type="number"
              min="1"
              max="500"
              inputmode="numeric"
              aria-label="播放集数"
              class="h-8 w-14 rounded-control border border-control bg-transparent px-2 text-center text-[13px] text-ink focus:outline-none"
            />
          </label>
        </div>
        <button
          v-if="searchResults.length > 3"
          type="button"
          class="text-[13px] text-muted hover:text-ink"
          @click="showAllResults = !showAllResults"
        >
          {{ showAllResults ? '收起' : `显示其余 ${searchResults.length - 3} 个` }}
        </button>
      </div>
    </section>

    <section v-if="task" class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-start justify-between gap-3">
        <div class="min-w-0">
          <div class="flex items-center gap-2">
            <StatusDot :level="taskLevel" />
            <span class="text-[13px] text-muted">{{ stateLabel }}</span>
          </div>
          <p class="mt-1 text-[15px] font-medium">{{ task.text }}</p>
          <p class="mt-1 text-[13px] text-faint">{{ task.detail }}</p>
        </div>
        <button
          v-if="task.state === 'running'"
          type="button"
          class="shrink-0 text-[13px] text-muted hover:text-ink"
          @click="cancelTask"
        >
          取消
        </button>
      </div>

      <ol v-if="task.steps.length" class="mt-4 space-y-3">
        <li v-for="(step, index) in task.steps" :key="step.id" class="flex gap-3">
          <span
            class="mt-0.5 flex size-5 shrink-0 items-center justify-center rounded-full border border-control text-[12px] text-faint"
          >
            {{ index + 1 }}
          </span>
          <div class="min-w-0">
            <p class="text-[14px] text-ink">{{ step.label }}</p>
            <p v-if="step.detail" class="mt-0.5 whitespace-pre-line text-[13px] text-faint">
              {{ step.detail }}
            </p>
          </div>
        </li>
      </ol>
    </section>

    <section v-if="playback" class="mt-4 rounded-card bg-[#1a1a1a] p-4">
      <div class="flex items-center justify-between gap-3">
        <div class="min-w-0">
          <div class="flex items-center gap-2">
            <StatusDot :level="playbackLevel" />
            <span class="text-[12px]" :class="playback.state === 'error' ? 'text-negative' : 'text-accent'">
              {{ playbackLabel }}
            </span>
          </div>
          <p v-if="playback.title" class="mt-1 truncate text-[15px] font-medium">
            {{ playback.title }}
          </p>
          <p v-if="playback.episode || playback.source" class="mt-0.5 text-[13px] text-faint">
            {{ [playback.episode, playback.source].filter(Boolean).join(' · ') }}
          </p>
          <p v-if="playback.error" class="mt-1 whitespace-pre-line text-[13px] text-negative">
            {{ playback.error }}
          </p>
          <p v-else-if="playback.detail" class="mt-1 text-[13px] text-faint">
            {{ playback.detail }}
          </p>
        </div>
      </div>

      <div class="mt-3 grid grid-cols-3 gap-2">
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="playbackAction('play_pause')"
        >
          暂停 / 继续
        </button>
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="playbackAction('volume_up')"
        >
          音量加
        </button>
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="playbackAction('volume_down')"
        >
          音量减
        </button>
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice || playback.fastForwardSupported === false"
          @click="playbackAction('fast_forward')"
        >
          {{
            playback.fastForwardSupported === false
              ? '快进（暂不可用）'
              : playback.fastForwardSupported === null
                ? '快进（待验证）'
                : '快进'
          }}
        </button>
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[13px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="stopPlayback"
        >
          退出全屏
        </button>
      </div>
    </section>

    <section v-if="!task && !searchKeyword && !playback" class="mt-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[14px] font-medium text-muted">常用指令</h2>
        <span class="text-[13px] text-faint">点一下填入输入框</span>
      </div>
      <div class="mt-3 grid grid-cols-2 gap-2">
        <button
          v-for="action in quickActions"
          :key="action.id"
          type="button"
          class="rounded-card bg-surface p-3 text-left transition-colors hover:bg-[#181818]"
          @click="useQuickAction(action.text)"
        >
          <span class="block text-[14px] text-ink">{{ action.label }}</span>
          <span class="mt-0.5 block text-[13px] text-faint">{{ action.hint }}</span>
        </button>
      </div>
    </section>

    <p v-if="!connected" class="mt-4 text-[13px] text-warning">
      连接建立后才能发送指令、搜索和播放。
    </p>

    <ConfirmDialog
      :open="Boolean(confirmRequest)"
      title="需要确认"
      :message="
        confirmRequest
          ? `${confirmRequest.action}：${confirmRequest.reason}`
          : ''
      "
      confirm-label="允许"
      cancel-label="拒绝"
      danger
      @confirm="confirmAction(true)"
      @cancel="confirmAction(false)"
    />

    <Teleport to="body">
      <div
        v-if="questionRequest"
        class="fixed inset-0 z-50 flex items-center justify-center bg-black/70 px-6"
        @click.self="dismissQuestion"
      >
        <div
          class="w-full max-w-[340px] rounded-card bg-surface p-5"
          role="dialog"
          aria-modal="true"
          aria-label="需要补充信息"
        >
          <h2 class="text-[16px] font-semibold">需要补充信息</h2>
          <p class="mt-2 text-[14px] leading-relaxed text-muted">
            {{ questionRequest.question }}
          </p>
          <input
            v-model="answerDraft"
            type="text"
            class="mt-3 h-10 w-full rounded-control border border-control bg-transparent px-3 text-[14px] focus:outline-none"
            aria-label="回答"
            @keydown.enter.prevent="submitAnswer"
          />
          <div class="mt-4 flex justify-end gap-2">
            <button
              type="button"
              class="h-10 rounded-control border border-control px-4 text-[14px] text-muted hover:text-ink"
              @click="dismissQuestion"
            >
              稍后回答
            </button>
            <button
              type="button"
              class="h-10 rounded-control bg-ink px-4 text-[14px] font-medium text-ground"
              @click="submitAnswer"
            >
              发送
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>
