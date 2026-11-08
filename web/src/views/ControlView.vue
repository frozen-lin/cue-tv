<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { Loader2, Play, Search, Send } from 'lucide-vue-next'
import { useApp } from '../stores/app'
import StatusDot from '../components/StatusDot.vue'

const {
  task,
  searchResults,
  searching,
  searchError,
  playback,
  sendTask,
  cancelTask,
  runSearch,
  playResult,
  stopPlayback,
} = useApp()

const draft = ref('')
const keyword = ref('')
const showAllResults = ref(false)
const taskInput = ref<HTMLTextAreaElement | null>(null)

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

const visibleResults = computed(() =>
  showAllResults.value ? searchResults.value : searchResults.value.slice(0, 3),
)

const stateLabel = computed(
  () =>
    ({
      idle: '空闲',
      running: '执行中',
      success: '已完成',
      failed: '失败',
    })[task.value?.state ?? 'idle'],
)

function submitTask() {
  sendTask(draft.value)
  draft.value = ''
}

function submitSearch() {
  runSearch(keyword.value)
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
        <p class="text-[12px] leading-relaxed text-faint">手机键盘的语音键可以把话转成文字</p>
        <button
          type="button"
          class="flex h-10 shrink-0 items-center gap-1.5 rounded-control bg-ink px-4 text-[14px] font-medium text-ground disabled:opacity-40"
          :disabled="!draft.trim()"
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
          :disabled="searching || !keyword.trim()"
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
      class="mt-3 rounded-card bg-[#2c1a20] px-4 py-3 text-[13px] text-negative"
    >
      {{ searchError }}
    </p>

    <section v-if="task" class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-start justify-between gap-3">
        <div class="min-w-0">
          <div class="flex items-center gap-2">
            <StatusDot
              :level="
                task.state === 'failed' ? 'error' : task.state === 'success' ? 'ok' : 'info'
              "
            />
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
            <p class="mt-0.5 text-[13px] text-faint">{{ step.detail }}</p>
          </div>
        </li>
      </ol>
    </section>

    <section v-if="searchResults.length" class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">搜索结果</h2>
        <span class="text-[12px] text-faint">{{ searchResults.length }} 个来源</span>
      </div>
      <ul class="mt-3 divide-y divide-rule">
        <li
          v-for="result in visibleResults"
          :key="result.id"
          class="flex items-center gap-3 py-3 first:pt-0 last:pb-0"
        >
          <div class="min-w-0 flex-1">
            <p class="truncate text-[14px] text-ink">{{ result.title }}</p>
            <p class="mt-0.5 truncate text-[13px] text-faint">
              {{ result.source }} · {{ result.resolution }} · {{ result.episode }}
            </p>
          </div>
          <button
            type="button"
            class="flex h-9 shrink-0 items-center gap-1 rounded-control border border-control px-3 text-[13px] text-muted hover:text-ink"
            @click="playResult(result)"
          >
            <Play :size="13" :stroke-width="1.8" aria-hidden="true" />
            播放
          </button>
        </li>
      </ul>
      <button
        v-if="searchResults.length > 3"
        type="button"
        class="mt-3 text-[13px] text-muted hover:text-ink"
        @click="showAllResults = !showAllResults"
      >
        {{ showAllResults ? '收起' : `显示其余 ${searchResults.length - 3} 个` }}
      </button>
    </section>

    <section v-if="playback" class="mt-4 rounded-card bg-[#1a1a1a] p-4">
      <div class="flex items-center justify-between gap-3">
        <div class="min-w-0">
          <div class="flex items-center gap-2">
            <StatusDot level="ok" />
            <span class="text-[12px] text-accent">正在播放</span>
          </div>
          <p class="mt-1 truncate text-[15px] font-medium">{{ playback.title }}</p>
          <p class="mt-0.5 text-[13px] text-faint">
            {{ playback.episode }} · {{ playback.source }}
          </p>
        </div>
        <button
          type="button"
          class="shrink-0 rounded-control border border-control px-3 py-2 text-[13px] text-muted hover:text-ink"
          @click="stopPlayback"
        >
          退出全屏
        </button>
      </div>
    </section>

    <section v-if="!task && !searchResults.length && !playback" class="mt-4">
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
  </div>
</template>
