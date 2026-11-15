<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Loader2 } from 'lucide-vue-next'
import { useAsr } from '../stores/asr'
import { useToast } from '../stores/toast'
import { asrProviderName, validateAsrForm } from '../lib/asr-form'

const { config, loading, error, load, save } = useAsr()
const toast = useToast()

const secretId = ref('')
const secretKey = ref('')
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const providerName = computed(() => asrProviderName(config.value.provider))
const configured = computed(() => config.value.hasSecretId && config.value.hasSecretKey)

onMounted(load)

function messageOf(cause: unknown, fallback: string) {
  return cause instanceof Error ? cause.message : fallback
}

async function submit() {
  if (saving.value) {
    return
  }
  errors.value = validateAsrForm({
    provider: config.value.provider,
    secretId: secretId.value,
    secretKey: secretKey.value,
  })
  if (Object.keys(errors.value).length > 0) {
    return
  }

  saving.value = true
  try {
    await save({
      provider: config.value.provider,
      secretId: secretId.value.trim(),
      secretKey: secretKey.value.trim(),
    })
    // 密钥只写不读，保存后清空输入，界面只保留“已配置”状态。
    secretId.value = ''
    secretKey.value = ''
    toast.show('已保存语音识别配置')
  } catch (cause) {
    errors.value = { form: messageOf(cause, '保存失败，请重试') }
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="mt-6 rounded-card bg-surface p-4">
    <div class="flex items-center justify-between gap-3">
      <div>
        <h2 class="text-[16px] font-semibold">语音识别</h2>
        <p class="mt-1 text-[12px] text-faint">{{ providerName }} · 一句话识别</p>
      </div>
      <span
        class="shrink-0 rounded-control border px-2 py-0.5 text-[12px]"
        :class="configured ? 'border-positive text-positive' : 'border-control text-faint'"
      >
        {{ configured ? '已配置' : '未配置' }}
      </span>
    </div>

    <div class="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-[12px] text-faint">
      <span>SecretId：{{ config.hasSecretId ? '已保存' : '未填写' }}</span>
      <span>SecretKey：{{ config.hasSecretKey ? '已保存' : '未填写' }}</span>
    </div>

    <p class="mt-2 text-[12px] text-faint">录音经电视转发至腾讯云识别，请知悉隐私路径。</p>

    <p v-if="error" class="mt-2 text-[12px] text-negative">{{ error }}</p>

    <div class="mt-3 space-y-3">
      <div>
        <label for="asr-secret-id" class="text-[12px] text-faint">SecretId</label>
        <input
          id="asr-secret-id"
          v-model="secretId"
          type="password"
          maxlength="1024"
          autocomplete="off"
          autocapitalize="off"
          spellcheck="false"
          placeholder="腾讯云控制台获取"
          class="mt-2 h-11 w-full rounded-[12px] border border-control bg-surface px-3 text-[16px] text-ink placeholder:text-faint focus:border-muted focus:outline-none"
        />
        <p v-if="errors.secretId" class="mt-1 text-[12px] text-negative">{{ errors.secretId }}</p>
      </div>

      <div>
        <label for="asr-secret-key" class="text-[12px] text-faint">SecretKey</label>
        <input
          id="asr-secret-key"
          v-model="secretKey"
          type="password"
          maxlength="4096"
          autocomplete="off"
          autocapitalize="off"
          spellcheck="false"
          placeholder="只写不读，保存后不显示明文"
          class="mt-2 h-11 w-full rounded-[12px] border border-control bg-surface px-3 text-[16px] text-ink placeholder:text-faint focus:border-muted focus:outline-none"
        />
        <p v-if="errors.secretKey" class="mt-1 text-[12px] text-negative">{{ errors.secretKey }}</p>
      </div>
    </div>

    <p v-if="errors.form" class="mt-2 text-[12px] text-negative">{{ errors.form }}</p>

    <div class="mt-4 flex items-center justify-between gap-3 border-t border-rule pt-3">
      <span class="text-[12px] text-faint">密钥在电视本地加密保存，接口只返回状态</span>
      <button
        type="button"
        :disabled="saving || loading"
        class="flex h-10 shrink-0 items-center gap-1.5 rounded-control bg-ink px-4 text-[14px] font-medium text-ground disabled:opacity-50"
        @click="submit"
      >
        <Loader2
          v-if="saving"
          :size="15"
          :stroke-width="2"
          class="animate-spin"
          aria-hidden="true"
        />
        {{ saving ? '保存中…' : '保存' }}
      </button>
    </div>
  </section>
</template>
