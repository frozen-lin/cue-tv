<script setup lang="ts">
import { Loader2 } from 'lucide-vue-next'
import BrandMark from './BrandMark.vue'
import { MAX_DEVICE_NAME_LENGTH } from '../lib/pairing'
import { usePairing } from '../stores/pairing'

const { token, deviceName, submitting, error, submit } = usePairing()
</script>

<template>
  <div class="min-h-dvh bg-ground">
    <header class="border-b border-line bg-ground">
      <div class="mx-auto flex h-12 max-w-[480px] items-center gap-2.5 px-4">
        <BrandMark class="size-6 shrink-0 text-accent" />
        <div class="leading-tight">
          <p class="text-[16px] font-semibold">Cue</p>
          <p class="text-[12px] text-faint">手机遥控 · 局域网</p>
        </div>
      </div>
    </header>

    <main class="mx-auto w-full max-w-[480px] px-4 pt-6">
      <section class="rounded-card bg-surface p-4">
        <h1 class="text-[20px] font-semibold">配对这台手机</h1>

        <template v-if="token">
          <p class="mt-2 text-[14px] text-muted">
            给这台手机起个名字。电视上的占用提示和移除列表都会显示它。
          </p>
          <div class="mt-4">
            <label for="pair-device-name" class="text-[12px] text-faint">设备名</label>
            <input
              id="pair-device-name"
              v-model="deviceName"
              type="text"
              :maxlength="MAX_DEVICE_NAME_LENGTH"
              autocomplete="off"
              autocapitalize="off"
              spellcheck="false"
              class="mt-2 h-11 w-full rounded-[12px] border border-control bg-surface px-3 text-[16px] text-ink placeholder:text-faint focus:border-muted focus:outline-none"
            />
          </div>
          <p v-if="error" class="mt-2 text-[14px] text-negative">{{ error }}</p>
          <button
            type="button"
            :disabled="submitting"
            class="mt-4 flex h-11 w-full items-center justify-center gap-1.5 rounded-control bg-ink text-[15px] font-medium text-ground disabled:opacity-50"
            @click="submit"
          >
            <Loader2
              v-if="submitting"
              :size="15"
              :stroke-width="2"
              class="animate-spin"
              aria-hidden="true"
            />
            {{ submitting ? '正在配对…' : '完成配对' }}
          </button>
        </template>

        <p v-else class="mt-2 text-[14px] text-muted">
          本机配对已清除，请扫描电视上的二维码重新配对。
        </p>
      </section>
    </main>
  </div>
</template>
