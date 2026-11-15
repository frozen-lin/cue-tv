<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ChevronLeft, Loader2 } from 'lucide-vue-next'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import StatusDot from '../components/StatusDot.vue'
import ModelPicker from './ModelPicker.vue'
import { testConnection } from '../api/profiles'
import { presetById } from '../lib/providers'
import {
  planModelCatalogRequest,
} from '../lib/model-catalog'
import { endpointAuthority, isLocalEndpoint, isValidEndpoint } from '../lib/models'
import {
  isProfileFormDirty,
  profileFormSnapshot,
  validateProfileForm,
  type ProfileFormContext,
  type ProfileFormValues,
} from '../lib/profile-form'
import { useProfiles } from '../stores/profiles'
import type { ConnectionTestResult, LlmProfile, ProviderPreset } from '../api/types'

const props = defineProps<{
  preset: ProviderPreset | null
  profileId: string | null
}>()

const emit = defineEmits<{
  back: []
  saved: [profile: LlmProfile]
  delete: [profile: LlmProfile]
}>()

const { profiles, save } = useProfiles()

const existing = computed(
  () => (props.profileId ? profiles.value.find((item) => item.id === props.profileId) ?? null : null),
)
const isEdit = computed(() => Boolean(existing.value))

const providerId = ref<string | null>(null)
const name = ref('')
const endpoint = ref('')
const apiKey = ref('')
const model = ref('')
const savedEndpoint = ref<string | null>(null)
const initialSnapshot = ref('')
const saving = ref(false)
const testing = ref(false)
const testResult = ref<ConnectionTestResult | null>(null)
const errors = ref<Record<string, string>>({})
const showDiscard = ref(false)

/**
 * 端点 authority 仍与所选预设一致时才保留 providerId。
 * 用户把端点改到其他主机后，让服务端按 host 重新推断厂商策略。
 */
const effectiveProviderId = computed(() => {
  if (!providerId.value) {
    return null
  }
  const preset = presetById(providerId.value)
  if (!preset?.endpoint) {
    return null
  }
  return endpointAuthority(endpoint.value) === endpointAuthority(preset.endpoint)
    ? providerId.value
    : null
})

const effectivePreset = computed(() => presetById(effectiveProviderId.value))
const providerName = computed(() => effectivePreset.value?.name ?? '自定义端点')
const local = computed(() => isLocalEndpoint(endpoint.value))
const endpointChanged = computed(
  () =>
    isValidEndpoint(endpoint.value) &&
    isEdit.value &&
    savedEndpoint.value !== null &&
    endpointAuthority(endpoint.value) !== endpointAuthority(savedEndpoint.value),
)
const keyPlaceholder = computed(() => {
  if (existing.value?.hasApiKey) {
    return `已保存：${existing.value.maskedApiKey}（留空保留）`
  }
  return local.value ? '本地端点可留空' : 'sk-...'
})
const keyHint = computed(() =>
  existing.value?.hasApiKey
    ? '只写不读，界面只显示掩码；留空表示保留已保存的 Key'
    : '只写不读，界面只显示掩码',
)
const recommendedModel = computed(() => effectivePreset.value?.recommendedModel ?? '')

const formValues = computed<ProfileFormValues>(() => ({
  name: name.value,
  endpoint: endpoint.value,
  apiKey: apiKey.value,
  model: model.value,
}))

const formContext = computed<ProfileFormContext>(() => ({
  isEdit: isEdit.value,
  hasSavedKey: Boolean(existing.value?.hasApiKey),
  savedEndpoint: existing.value?.endpoint ?? null,
}))

const dirty = computed(() => isProfileFormDirty(formValues.value, initialSnapshot.value))

onMounted(() => {
  const profile = existing.value
  if (profile) {
    providerId.value = profile.providerId
    name.value = profile.name
    endpoint.value = profile.endpoint
    model.value = profile.model
    savedEndpoint.value = profile.endpoint
  } else if (props.preset) {
    providerId.value = props.preset.id === 'custom' ? null : props.preset.id
    name.value = props.preset.name
    endpoint.value = props.preset.endpoint
    savedEndpoint.value = null
  }
  initialSnapshot.value = profileFormSnapshot(formValues.value)
  window.addEventListener('beforeunload', handleBeforeUnload)
})

onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', handleBeforeUnload)
})

/** 浏览器刷新或关闭页面时，未保存改动会触发原生确认。 */
function handleBeforeUnload(event: BeforeUnloadEvent) {
  if (!dirty.value) {
    return
  }
  event.preventDefault()
  event.returnValue = ''
}

function messageOf(cause: unknown, fallback: string) {
  return cause instanceof Error ? cause.message : fallback
}

function goBack() {
  if (dirty.value) {
    showDiscard.value = true
    return
  }
  emit('back')
}

function discard() {
  showDiscard.value = false
  emit('back')
}

function validate(requireModel: boolean): boolean {
  errors.value = validateProfileForm(formValues.value, formContext.value, { requireModel })
  return Object.keys(errors.value).length === 0
}

async function runTest() {
  if (!validate(false)) {
    return
  }
  testing.value = true
  testResult.value = null
  try {
    const plan = planModelCatalogRequest({
      profileId: existing.value?.id ?? null,
      savedEndpoint: existing.value?.endpoint ?? null,
      providerId: effectiveProviderId.value,
      endpoint: endpoint.value,
      apiKey: apiKey.value,
      refresh: true,
    })
    if (!plan.request) {
      testResult.value = { success: false, message: plan.blockedReason }
      return
    }
    testResult.value = await testConnection(plan.request)
  } catch (cause) {
    testResult.value = {
      success: false,
      message: messageOf(cause, '连接测试失败，请重试'),
    }
  } finally {
    testing.value = false
  }
}

async function submit() {
  if (!validate(true)) {
    return
  }
  saving.value = true
  try {
    const saved = await save({
      id: existing.value?.id,
      name: name.value,
      providerId: effectiveProviderId.value,
      endpoint: endpoint.value,
      apiKey: apiKey.value,
      model: model.value,
    })
    emit('saved', saved)
  } catch (cause) {
    // 保存失败时保留全部输入，只展示错误文案。
    errors.value = {
      form: messageOf(cause, '保存失败，请重试'),
    }
  } finally {
    saving.value = false
  }
}

/** 删除确认由配置页统一处理，避免连续弹出两次确认框。 */
function requestDelete() {
  if (existing.value) {
    emit('delete', existing.value)
  }
}
</script>

<template>
  <div class="fixed inset-0 z-40 flex h-dvh flex-col bg-ground">
    <header class="shrink-0 border-b border-line">
      <div class="mx-auto flex h-12 max-w-[480px] items-center gap-2 px-2">
        <button
          type="button"
          class="flex size-10 items-center justify-center rounded-full text-muted hover:text-ink"
          aria-label="返回"
          @click="goBack"
        >
          <ChevronLeft :size="20" :stroke-width="1.8" aria-hidden="true" />
        </button>
        <h1 class="text-[16px] font-semibold">{{ isEdit ? '编辑档案' : '新增档案' }}</h1>
      </div>
    </header>

    <main class="min-h-0 flex-1 overflow-y-auto">
      <div class="mx-auto w-full max-w-[480px] px-4 pt-4 pb-6">
        <section class="mt-4">
          <label for="profile-name" class="text-[12px] text-faint">档案名</label>
          <input
            id="profile-name"
            v-model="name"
            type="text"
            maxlength="60"
            autocomplete="off"
            spellcheck="false"
            class="mt-2 h-11 w-full rounded-[12px] border border-control bg-surface px-3 text-[16px] text-ink placeholder:text-faint focus:border-muted focus:outline-none"
          />
          <p v-if="errors.name" class="mt-1 text-[12px] text-negative">{{ errors.name }}</p>
          <div class="mt-2 flex flex-wrap items-center gap-2 text-[12px] text-faint">
            <span class="rounded-control border border-control px-2 py-0.5">
              {{ providerName }}
            </span>
            <a
              v-if="effectivePreset?.keyUrl && !isEdit"
              :href="effectivePreset.keyUrl"
              target="_blank"
              rel="noreferrer"
              class="text-accent hover:underline"
            >
              申请 API Key
            </a>
          </div>
        </section>

        <section class="mt-6">
          <label for="profile-endpoint" class="text-[12px] text-faint">端点 base_url</label>
          <input
            id="profile-endpoint"
            v-model="endpoint"
            type="url"
            maxlength="2048"
            autocomplete="off"
            autocapitalize="off"
            spellcheck="false"
            placeholder="https://api.deepseek.com/v1"
            class="mt-2 h-11 w-full rounded-[12px] border border-control bg-surface px-3 text-[16px] text-ink placeholder:text-faint focus:border-muted focus:outline-none"
          />
          <p v-if="errors.endpoint" class="mt-1 text-[12px] text-negative">
            {{ errors.endpoint }}
          </p>
          <p v-else class="mt-1 text-[12px] text-faint">
            OpenAI 兼容地址，按厂商文档填写
          </p>

          <label for="profile-key" class="mt-4 block text-[12px] text-faint">API Key</label>
          <input
            id="profile-key"
            v-model="apiKey"
            type="password"
            maxlength="4096"
            autocomplete="off"
            autocapitalize="off"
            spellcheck="false"
            :placeholder="keyPlaceholder"
            class="mt-2 h-11 w-full rounded-[12px] border border-control bg-surface px-3 text-[16px] text-ink placeholder:text-faint focus:border-muted focus:outline-none"
          />
          <p v-if="errors.apiKey" class="mt-1 text-[12px] text-negative">
            {{ errors.apiKey }}
          </p>
          <p v-else-if="endpointChanged" class="mt-1 text-[12px] text-warning">
            端点主机已变化，需要重新填写 API Key
          </p>
          <p v-else class="mt-1 text-[12px] text-faint">
            {{ keyHint }}
          </p>
        </section>

        <div class="mt-6">
          <ModelPicker
            v-model="model"
            :provider-id="effectiveProviderId"
            :endpoint="endpoint"
            :api-key="apiKey"
            :profile-id="existing?.id ?? null"
            :saved-endpoint="existing?.endpoint ?? null"
            :recommended-model="recommendedModel"
          />
          <p v-if="errors.model" class="mt-2 text-[12px] text-negative">{{ errors.model }}</p>
        </div>

        <section class="mt-6">
          <div class="flex items-center justify-between gap-3">
            <h2 class="text-[14px] font-medium text-muted">连接测试</h2>
            <button
              type="button"
              class="flex h-9 items-center gap-1.5 rounded-control border border-control px-3 text-[14px] text-muted hover:text-ink disabled:opacity-40"
              :disabled="testing"
              @click="runTest"
            >
              <Loader2
                v-if="testing"
                :size="14"
                :stroke-width="1.8"
                class="animate-spin"
                aria-hidden="true"
              />
              {{ testing ? '测试中…' : '测试连接' }}
            </button>
          </div>
          <p
            v-if="testResult"
            class="mt-2 flex items-center gap-2 text-[14px]"
            :class="testResult.success ? 'text-positive' : 'text-negative'"
          >
            <StatusDot :level="testResult.success ? 'ok' : 'error'" />
            {{ testResult.message }}
          </p>
        </section>

        <section v-if="isEdit" class="mt-8 border-t border-rule pt-4">
          <button
            type="button"
            class="text-[14px] text-negative hover:underline"
            @click="requestDelete"
          >
            删除这份档案
          </button>
        </section>
      </div>
    </main>

    <footer class="safe-bottom shrink-0 border-t border-line bg-ground">
      <div class="mx-auto w-full max-w-[480px] px-4 py-3">
        <p
          v-if="errors.form"
          role="alert"
          class="mb-2 rounded-card bg-negative-tint px-3 py-2 text-[14px] text-negative"
        >
          {{ errors.form }}
        </p>
        <button
          type="button"
          class="h-11 w-full rounded-control bg-ink text-[14px] font-medium text-ground disabled:opacity-40"
          :disabled="saving"
          @click="submit"
        >
          {{ saving ? '保存中…' : '保存并启用' }}
        </button>
      </div>
    </footer>

    <ConfirmDialog
      :open="showDiscard"
      title="放弃未保存的改动？"
      message="离开后，这次修改不会保存。"
      confirm-label="放弃"
      cancel-label="继续编辑"
      danger
      @confirm="discard"
      @cancel="showDiscard = false"
    />
  </div>
</template>
