<script setup lang="ts">
import { useApp } from '../stores/app'
import { formatTime } from '../lib/time'
import type { LogDirection } from '../api/types'

const { logs, phase, connectionMessage } = useApp()

const labels: Record<LogDirection, string> = {
  send: '发送',
  recv: '接收',
  system: '系统',
}

const colors: Record<LogDirection, string> = {
  send: 'text-muted',
  recv: 'text-accent',
  system: 'text-faint',
}
</script>

<template>
  <div>
    <div class="flex items-center justify-between gap-3">
      <h1 class="text-[20px] font-semibold">消息记录</h1>
      <span class="text-[12px] tabular-nums text-faint">{{ logs.length }} 条</span>
    </div>

    <p
      v-if="phase !== 'connected'"
      class="mt-3 rounded-card bg-warning-tint px-4 py-3 text-[14px] text-warning"
    >
      {{ connectionMessage }}
    </p>

    <ul v-if="logs.length" class="mt-4 space-y-2">
      <li v-for="entry in logs" :key="entry.id" class="rounded-card bg-surface p-3">
        <div class="flex items-center justify-between gap-2">
          <span class="text-[12px]" :class="colors[entry.direction]">
            {{ labels[entry.direction] }}
          </span>
          <span class="text-[12px] tabular-nums text-faint">{{ formatTime(entry.at) }}</span>
        </div>
        <p class="mt-1 whitespace-pre-line break-words text-[14px] leading-relaxed text-ink">
          {{ entry.text }}
        </p>
      </li>
    </ul>

    <section
      v-else
      class="mt-4 rounded-card border border-dashed border-control p-5 text-center"
    >
      <p class="text-[14px] text-muted">还没有消息</p>
      <p class="mt-1 text-[12px] text-faint">连接电视并发送指令后，这里会记录往来消息</p>
    </section>
  </div>
</template>
