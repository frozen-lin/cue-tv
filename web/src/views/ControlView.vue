<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { Send } from 'lucide-vue-next'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import PluginZone from '../components/PluginZone.vue'
import StatusDot from '../components/StatusDot.vue'
import { useApp } from '../stores/app'
import { SEND_INPUT_EVENT, SET_INPUT_EVENT } from '../lib/voiceBridge'
import type { RuntimeLevel } from '../api/types'

const {
  connected,
  task,
  playback,
  sendTask,
  cancelTask,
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
const answerDraft = ref('')
const taskInput = ref<HTMLTextAreaElement | null>(null)

watch(questionRequest, (request) => {
  answerDraft.value = request?.defaultValue ?? ''
})

/**
 * 常用指令只是输入示例，不代表具体应用；卡片直接展示真实命令文本，
 * 不再用“填入搜索指令”这类元描述；具体能力由插件区块承载。
 */
const quickActions = [
  { id: 'search', text: '搜索庆余年' },
  { id: 'play', text: '播放庆余年第一集' },
  { id: 'pause', text: '暂停' },
  { id: 'home', text: '回到主页' },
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
/** 原生语音识别后直接发送，不再回填输入框。 */
function handleSendInput(event: Event) {
  const text = (event as CustomEvent<string>).detail?.trim()
  if (!text) {
    return
  }
  draft.value = text
  setTab('control')
  void nextTick(() => submitTask())
}

onMounted(() => {
  window.addEventListener(SET_INPUT_EVENT, handleSetInput)
  window.addEventListener(SEND_INPUT_EVENT, handleSendInput)
})

onUnmounted(() => {
  window.removeEventListener(SET_INPUT_EVENT, handleSetInput)
  window.removeEventListener(SEND_INPUT_EVENT, handleSendInput)
})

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

function submitAnswer() {
  answerQuestion(answerDraft.value.trim())
}
</script>

<template>
  <div>
    <div class="mb-4">
      <h1 class="text-[20px] font-semibold">控制</h1>
      <p class="mt-1 text-[14px] text-muted">说一句话，电视会去做</p>
    </div>

    <section class="rounded-card bg-surface p-4">
      <label for="task-input" class="text-[12px] text-faint">对电视说</label>
      <textarea
        id="task-input"
        ref="taskInput"
        v-model="draft"
        rows="2"
        maxlength="1000"
        placeholder="例如：搜索庆余年并播放第一集"
        class="mt-2 w-full resize-none bg-transparent text-[16px] leading-relaxed text-ink placeholder:text-faint focus:outline-none"
        @keydown.meta.enter="submitTask"
        @keydown.ctrl.enter="submitTask"
      />
      <div class="mt-2 flex items-center justify-between gap-3">
        <p class="text-[12px] leading-relaxed text-muted">点输入框用手机键盘的语音键，或安装 Cue App 点麦克风说话</p>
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

    <!-- 插件特性区块：仅在激活插件时存在；未激活插件不渲染，而不是禁用。 -->
    <PluginZone />

    <section v-if="task" class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-start justify-between gap-3">
        <div class="min-w-0">
          <div class="flex items-center gap-2">
            <StatusDot :level="taskLevel" />
            <span class="text-[12px] text-muted">{{ stateLabel }}</span>
          </div>
          <p class="mt-1 text-[16px] font-medium">{{ task.text }}</p>
          <p class="mt-1 text-[12px] text-faint">{{ task.detail }}</p>
        </div>
        <button
          v-if="task.state === 'running'"
          type="button"
          class="shrink-0 text-[14px] text-muted hover:text-ink"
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
            <p v-if="step.detail" class="mt-0.5 whitespace-pre-line text-[12px] text-faint">
              {{ step.detail }}
            </p>
          </div>
        </li>
      </ol>
    </section>

    <section v-if="playback" class="mt-4 rounded-card bg-active p-4">
      <div class="flex items-center justify-between gap-3">
        <div class="min-w-0">
          <div class="flex items-center gap-2">
            <StatusDot :level="playbackLevel" />
            <span class="text-[12px]" :class="playback.state === 'error' ? 'text-negative' : 'text-accent'">
              {{ playbackLabel }}
            </span>
          </div>
          <p v-if="playback.title" class="mt-1 truncate text-[16px] font-medium">
            {{ playback.title }}
          </p>
          <p v-if="playback.episode || playback.source" class="mt-0.5 text-[12px] text-faint">
            {{ [playback.episode, playback.source].filter(Boolean).join(' · ') }}
          </p>
          <p v-if="playback.error" class="mt-1 whitespace-pre-line text-[12px] text-negative">
            {{ playback.error }}
          </p>
          <p v-else-if="playback.detail" class="mt-1 text-[12px] text-faint">
            {{ playback.detail }}
          </p>
        </div>
      </div>

      <div class="mt-3 grid grid-cols-3 gap-2">
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="playbackAction('play_pause')"
        >
          暂停 / 继续
        </button>
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="playbackAction('volume_up')"
        >
          音量加
        </button>
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="playbackAction('volume_down')"
        >
          音量减
        </button>
        <button
          type="button"
          class="h-10 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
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
          class="h-10 rounded-control border border-control text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="stopPlayback"
        >
          退出全屏
        </button>
      </div>
    </section>

    <section v-if="!task && !playback" class="mt-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[14px] font-medium text-muted">常用指令</h2>
        <span class="text-[12px] text-faint">点一下填入输入框</span>
      </div>
      <div class="mt-3 grid grid-cols-2 gap-2">
        <button
          v-for="action in quickActions"
          :key="action.id"
          type="button"
          class="rounded-card bg-surface px-3 py-3 text-left transition-colors hover:bg-hover"
          @click="useQuickAction(action.text)"
        >
          <span class="block truncate text-[14px] text-ink">{{ action.text }}</span>
        </button>
      </div>
    </section>

    <p v-if="!connected" class="mt-4 text-[12px] text-faint">
      连接建立后才能发送指令；激活插件的搜索与播放需要连接。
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
            class="mt-3 h-10 w-full rounded-control border border-control bg-transparent px-3 text-[16px] focus:outline-none"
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
