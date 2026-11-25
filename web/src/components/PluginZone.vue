<script setup lang="ts">
import { computed, ref } from 'vue'
import { History, Loader2, Play, Search } from 'lucide-vue-next'
import StatusDot from './StatusDot.vue'
import { useApp } from '../stores/app'
import type { RuntimeLevel } from '../api/types'
import { capabilityBadges, pluginIcon } from '../lib/plugin'

const {
  connected,
  activePlugin,
  allPlugins,
  pluginLoading,
  selectedPlugin,
  selectedPluginId,
  selectedFeatures,
  defaultAppId,
  defaultAppSaving,
  searchResults,
  searchKeyword,
  searchSummary,
  searching,
  searchError,
  playback,
  runSearch,
  playResult,
  playKeyword,
  canControlDevice,
  selectPlugin,
  closePluginPanel,
  switchTargetApp,
  launchTargetApp,
  openPluginHistory,
} = useApp()

const keyword = ref('')
const episode = ref(1)
const showAllResults = ref(false)

const visibleResults = computed(() =>
  showAllResults.value ? searchResults.value : searchResults.value.slice(0, 3),
)

const noResults = computed(
  () =>
    Boolean(searchKeyword.value) &&
    !searching.value &&
    !searchError.value &&
    searchResults.value.length === 0,
)

const badges = computed(() => capabilityBadges(selectedPlugin.value?.capabilities ?? []))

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

const canSwitchDefault = computed(() =>
  Boolean(
    selectedPlugin.value?.installed &&
      selectedPlugin.value.playable &&
      selectedPlugin.value.id !== defaultAppId.value &&
      !defaultAppSaving.value,
  ),
)

function submitSearch() {
  runSearch(keyword.value)
}

async function switchTo() {
  const id = selectedPlugin.value?.id
  if (id) {
    await switchTargetApp(id)
  }
}

function launch() {
  const id = selectedPlugin.value?.id
  if (id) {
    void launchTargetApp(id)
  }
}
function openHistory() {
  const id = selectedPlugin.value?.id
  if (id) {
    openPluginHistory(id)
  }
}
</script>

<template>
  <section v-if="allPlugins.length" class="mt-4 rounded-card bg-surface p-4" @click="closePluginPanel()">
    <div class="flex items-center justify-between gap-3">
      <div class="flex items-center gap-2">
        <h2 class="text-[16px] font-semibold">目标应用</h2>
        <Loader2
          v-if="pluginLoading"
          :size="14"
          :stroke-width="1.8"
          class="shrink-0 animate-spin text-faint"
          aria-hidden="true"
        />
      </div>
      <span v-if="activePlugin" class="truncate text-[12px] text-faint">
        当前默认应用：{{ activePlugin.displayName }}
      </span>
    </div>

    <ul class="mt-3 flex flex-wrap gap-2" aria-label="目标应用列表">
      <li v-for="plugin in allPlugins" :key="plugin.id">
        <button
          type="button"
          :aria-label="`查看${plugin.displayName}`"
          :aria-expanded="selectedPluginId === plugin.id"
          class="flex min-w-[68px] flex-col items-center gap-1 rounded-control border px-2 py-2 text-center"
          :class="[
            selectedPluginId === plugin.id
              ? 'border-accent bg-active text-accent'
              : 'border-control text-muted hover:text-ink',
            !plugin.installed && 'opacity-40',
          ]"
          @click.stop="selectPlugin(plugin.id)"
        >
          <component
            :is="pluginIcon(plugin.icon)"
            :size="18"
            :stroke-width="1.8"
            aria-hidden="true"
          />
          <span class="w-full truncate text-[11px]">{{ plugin.displayName }}</span>
          <span v-if="!plugin.installed" class="text-[10px] text-faint">未安装</span>
          <span v-else-if="!plugin.playable" class="text-[10px] text-faint">不可起播</span>
        </button>
      </li>
    </ul>

    <div v-if="selectedPlugin" class="mt-4 rounded-card bg-ground p-3" @click.stop>
      <div class="flex items-center justify-between gap-2">
        <div class="flex min-w-0 items-center gap-2">
          <span class="flex size-6 shrink-0 items-center justify-center rounded-[8px] bg-raised text-accent">
            <component
              :is="pluginIcon(selectedPlugin.icon)"
              :size="15"
              :stroke-width="1.8"
              aria-hidden="true"
            />
          </span>
          <h3 class="truncate text-[15px] font-semibold">{{ selectedPlugin.displayName }}</h3>
        </div>
        <button
          type="button"
          class="shrink-0 text-[12px] text-muted hover:text-ink"
          @click.stop="closePluginPanel()"
        >
          收起
        </button>
      </div>

      <p v-if="!selectedPlugin.installed" class="mt-3 text-[12px] text-faint">
        电视上还没有安装这个应用，无法在这里使用。
      </p>

      <template v-else>
        <ul v-if="badges.length" class="mt-3 flex flex-wrap gap-1.5">
          <li
            v-for="badge in badges"
            :key="badge.id"
            class="flex items-center gap-1 rounded-control border border-control px-2 py-1 text-[12px] text-faint"
          >
            <component :is="badge.icon" :size="12" :stroke-width="1.8" aria-hidden="true" />
            {{ badge.label }}
          </li>
        </ul>

        <div v-if="selectedFeatures.includes('search')" class="mt-4 flex items-center gap-2 rounded-card bg-surface px-3">
          <Search :size="16" :stroke-width="1.6" class="shrink-0 text-faint" aria-hidden="true" />
          <input
            v-model="keyword"
            type="search"
            maxlength="100"
            :placeholder="`在${selectedPlugin.displayName}中搜索`"
            :aria-label="`在${selectedPlugin.displayName}中搜索`"
            class="h-10 min-w-0 flex-1 bg-transparent text-[16px] text-ink placeholder:text-faint focus:outline-none"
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

        <p
          v-if="searchError"
          class="mt-3 whitespace-pre-line rounded-card bg-negative-tint px-4 py-3 text-[14px] text-negative"
        >
          {{ searchError }}
        </p>

        <div v-if="searching || searchKeyword" class="mt-4">
          <div class="flex items-center justify-between gap-3">
            <h4 class="text-[14px] font-medium">搜索结果</h4>
            <span v-if="searching" class="flex items-center gap-1.5 text-[12px] text-faint">
              <Loader2 :size="13" :stroke-width="1.8" class="animate-spin" aria-hidden="true" />
              搜索中
            </span>
            <span v-else class="text-[12px] text-faint">{{ searchSummary }}</span>
          </div>

          <p v-if="searching" class="mt-3 text-[12px] text-muted">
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
                <p v-if="result.source || result.note" class="mt-0.5 truncate text-[12px] text-faint">
                  {{ [result.source, result.note].filter(Boolean).join(' · ') }}
                </p>
              </div>
              <button
                v-if="selectedFeatures.includes('play')"
                type="button"
                class="flex h-9 shrink-0 items-center gap-1 rounded-control border border-control px-3 text-[14px] text-muted hover:text-ink disabled:opacity-40"
                :disabled="!canControlDevice || !result.nodeId"
                @click="playResult(result, episode)"
              >
                <Play :size="13" :stroke-width="1.8" aria-hidden="true" />
                播放
              </button>
            </li>
          </ul>

          <p v-else-if="noResults" class="mt-3 text-[12px] text-faint">没有找到相关结果。</p>

          <div v-if="searchResults.length" class="mt-3 flex flex-wrap items-center justify-between gap-2">
            <div class="flex items-center gap-3">
              <button
                v-if="selectedFeatures.includes('play')"
                type="button"
                class="text-[14px] text-muted hover:text-ink disabled:opacity-40"
                :disabled="!canControlDevice"
                @click="playKeyword(searchKeyword, episode)"
              >
                播放第一个结果
              </button>
              <label class="flex items-center gap-1.5 text-[12px] text-faint">
                集数
                <input
                  v-model.number="episode"
                  type="number"
                  min="1"
                  max="500"
                  inputmode="numeric"
                  aria-label="播放集数"
                  class="h-8 w-14 rounded-control border border-control bg-transparent px-2 text-center text-[16px] tabular-nums text-ink focus:outline-none"
                />
              </label>
            </div>
            <button
              v-if="searchResults.length > 3"
              type="button"
              class="text-[14px] text-muted hover:text-ink"
              @click="showAllResults = !showAllResults"
            >
              {{ showAllResults ? '收起' : `显示其余 ${searchResults.length - 3} 个` }}
            </button>
          </div>
        </div>

        <button
          v-if="selectedFeatures.includes('launch')"
          type="button"
          class="mt-4 h-9 rounded-control border border-control px-4 text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="launch()"
        >
          启动应用
        </button>

        <button
          v-if="selectedFeatures.includes('history')"
          type="button"
          class="mt-4 flex h-9 items-center gap-1 rounded-control border border-control px-4 text-[14px] text-muted hover:text-ink disabled:opacity-40"
          :disabled="!canControlDevice"
          @click="openHistory()"
        >
          <History :size="14" :stroke-width="1.8" aria-hidden="true" />
          历史记录
        </button>
        <button
          v-if="canSwitchDefault"
          type="button"
          class="mt-4 h-9 rounded-control bg-ink px-4 text-[14px] font-medium text-ground disabled:opacity-40"
          :disabled="defaultAppSaving"
          @click="switchTo()"
        >
          {{ defaultAppSaving ? '切换中…' : '设为默认应用' }}
        </button>
        <p v-else-if="!selectedPlugin.playable" class="mt-3 text-[12px] text-faint">
          该应用没有确定性起播编排，不能设为默认应用。
        </p>
      </template>

      <div v-if="playback" class="mt-4 rounded-card bg-active p-3">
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
        <p v-if="playback.error" class="mt-1 whitespace-pre-line text-[14px] text-negative">
          {{ playback.error }}
        </p>
        <p v-else-if="playback.detail" class="mt-1 text-[12px] text-faint">
          {{ playback.detail }}
        </p>
      </div>
    </div>
  </section>
</template>
