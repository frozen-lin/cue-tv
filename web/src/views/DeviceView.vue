<script setup lang="ts">
import {
  Activity,
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  Camera,
  Circle,
  CornerDownLeft,
  Home,
  ListTree,
  Pause,
  Play,
  RefreshCw,
  VolumeX,
  Volume2,
} from 'lucide-vue-next'
import StatusDot from '../components/StatusDot.vue'
import { useApp } from '../stores/app'
import { formatRelative } from '../lib/time'

const { runtimeItems, runtimeUpdatedAt, refreshing, refreshStatus, deviceAction } = useApp()

const diagnostics = [
  { id: 'launch', label: '启动影视仓', icon: Play },
  { id: 'screenshot', label: '截图', icon: Camera },
  { id: 'dump', label: 'UI dump', icon: ListTree },
  { id: 'media', label: '媒体状态', icon: Activity },
] as const
</script>

<template>
  <div>
    <div class="mb-4">
      <h1 class="text-[20px] font-semibold">设备</h1>
      <p class="mt-1 text-[14px] text-faint">查看状态，直接控制电视</p>
    </div>

    <section class="rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">运行状态</h2>
        <button
          type="button"
          class="flex h-9 items-center gap-1.5 rounded-control border border-control px-3 text-[13px] text-muted hover:text-ink"
          :disabled="refreshing"
          @click="refreshStatus"
        >
          <RefreshCw
            :size="14"
            :stroke-width="1.8"
            :class="refreshing ? 'animate-spin' : ''"
            aria-hidden="true"
          />
          重新检测
        </button>
      </div>

      <div class="mt-3 grid grid-cols-2 gap-px overflow-hidden rounded-[12px] bg-line">
        <div v-for="item in runtimeItems" :key="item.id" class="bg-surface p-3">
          <p class="text-[12px] text-faint">{{ item.label }}</p>
          <div class="mt-1 flex items-center gap-1.5">
            <StatusDot :level="item.level" />
            <span class="truncate text-[14px]">{{ item.value }}</span>
          </div>
        </div>
      </div>
      <p class="mt-2 text-[12px] text-faint">更新于 {{ formatRelative(runtimeUpdatedAt) }}</p>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <div class="flex items-center justify-between gap-3">
        <h2 class="text-[16px] font-semibold">遥控</h2>
        <span class="text-[12px] text-faint">点击即发送</span>
      </div>

      <div class="mx-auto mt-4 grid w-[204px] grid-cols-3 gap-2">
        <div />
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised"
          aria-label="方向上"
          @click="deviceAction('up')"
        >
          <ArrowUp :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>
        <div />

        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised"
          aria-label="方向左"
          @click="deviceAction('left')"
        >
          <ArrowLeft :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-ink bg-ink text-ground"
          aria-label="确认"
          @click="deviceAction('center')"
        >
          <Circle :size="16" :stroke-width="2" aria-hidden="true" />
        </button>
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised"
          aria-label="方向右"
          @click="deviceAction('right')"
        >
          <ArrowRight :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>

        <div />
        <button
          type="button"
          class="flex size-14 items-center justify-center rounded-full border border-control text-muted transition-colors hover:border-muted hover:text-ink active:bg-raised"
          aria-label="方向下"
          @click="deviceAction('down')"
        >
          <ArrowDown :size="20" :stroke-width="1.6" aria-hidden="true" />
        </button>
        <div />
      </div>

      <div class="mt-4 grid grid-cols-3 gap-2">
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink"
          @click="deviceAction('back')"
        >
          <CornerDownLeft :size="14" :stroke-width="1.8" aria-hidden="true" />
          返回
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink"
          @click="deviceAction('home')"
        >
          <Home :size="14" :stroke-width="1.8" aria-hidden="true" />
          主页
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink"
          @click="deviceAction('playpause')"
        >
          <Pause :size="14" :stroke-width="1.8" aria-hidden="true" />
          暂停
        </button>
      </div>

      <div class="mt-2 grid grid-cols-2 gap-2">
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink"
          @click="deviceAction('volup')"
        >
          <Volume2 :size="14" :stroke-width="1.8" aria-hidden="true" />
          音量加
        </button>
        <button
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink"
          @click="deviceAction('voldown')"
        >
          <VolumeX :size="14" :stroke-width="1.8" aria-hidden="true" />
          音量减
        </button>
      </div>
    </section>

    <section class="mt-4 rounded-card bg-surface p-4">
      <h2 class="text-[16px] font-semibold">诊断</h2>
      <div class="mt-3 grid grid-cols-2 gap-2">
        <button
          v-for="item in diagnostics"
          :key="item.id"
          type="button"
          class="flex h-11 items-center justify-center gap-1.5 rounded-control border border-control text-[13px] text-muted hover:text-ink"
          @click="deviceAction(item.id)"
        >
          <component :is="item.icon" :size="14" :stroke-width="1.8" aria-hidden="true" />
          {{ item.label }}
        </button>
      </div>
    </section>
  </div>
</template>
