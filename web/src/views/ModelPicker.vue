<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Loader2, RefreshCw, Search } from 'lucide-vue-next'
import ModelChip from '../components/ModelChip.vue'
import { fetchModelCatalog } from '../api/profiles'
import {
  friendlyModelCatalogMessage,
  planModelCatalogRequest,
} from '../lib/model-catalog'
import { filterModels, isLocalEndpoint } from '../lib/models'
import { formatRelative } from '../lib/time'

const props = defineProps<{
  providerId: string | null
  endpoint: string
  apiKey: string
  profileId: string | null
  savedEndpoint: string | null
  recommendedModel: string
  modelValue: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: string]
}>()

const models = ref<string[]>([])
const fetching = ref(false)
const fetchError = ref('')
const fetched = ref(false)
const cached = ref(false)
const stale = ref(false)
const fetchedAt = ref(0)
const showAll = ref(false)
const query = ref('')
const usingManual = ref(false)

let timer: number | undefined
let sequence = 0

const local = computed(() => isLocalEndpoint(props.endpoint))

function planFor(refresh: boolean) {
  return planModelCatalogRequest({
    profileId: props.profileId,
    savedEndpoint: props.savedEndpoint,
    providerId: props.providerId,
    endpoint: props.endpoint,
    apiKey: props.apiKey,
    refresh,
  })
}

const canFetch = computed(() => planFor(false).request !== null)

const filteredModels = computed(() => {
  const list = filterModels(models.value, showAll.value)
  const keyword = query.value.trim().toLowerCase()
  return keyword ? list.filter((model) => model.toLowerCase().includes(keyword)) : list
})

const extraSelected = computed(
  () =>
    props.modelValue && !models.value.includes(props.modelValue) ? props.modelValue : '',
)

const sourceHint = computed(() => {
  if (fetching.value) {
    return '正在拉取模型…'
  }
  if (models.value.length) {
    const label = stale.value ? '过期缓存' : cached.value ? '缓存' : '已拉取'
    const time = fetchedAt.value ? ` · ${formatRelative(fetchedAt.value)}` : ''
    return `${label} ${models.value.length} 个模型${time}`
  }
  const plan = planFor(false)
  if (plan.blockedReason) {
    if (plan.blockedReason === '请先填写 API Key' && !props.profileId) {
      return '填写 Key 后自动拉取'
    }
    if (plan.blockedReason.includes('端点路径')) {
      return '端点路径已修改，保存后可继续使用已保存的 Key'
    }
    return plan.blockedReason
  }
  if (local.value) {
    return '本地端点无需 Key，可直接拉取'
  }
  if (props.profileId && !props.apiKey.trim()) {
    return '将使用已保存的 API Key 拉取模型'
  }
  return '填写 Key 后自动拉取'
})

async function loadModels(refresh = false) {
  // 手动刷新优先于待执行的自动拉取，避免缓存请求覆盖刷新结果。
  if (timer) {
    window.clearTimeout(timer)
    timer = undefined
  }
  const plan = planFor(refresh)
  if (!plan.request) {
    if (refresh) {
      fetchError.value = plan.blockedReason
    }
    return
  }
  const current = ++sequence
  fetching.value = true
  fetchError.value = ''
  try {
    const result = await fetchModelCatalog(plan.request)
    if (current !== sequence) {
      return
    }
    models.value = result.models
    fetched.value = true
    cached.value = result.cached
    stale.value = result.stale
    fetchedAt.value = result.fetchedAtMillis
    if (result.manualInput) {
      // 上游失败仍返回 HTTP 200，必须按 manualInput 回退手输。
      usingManual.value = true
      fetchError.value = friendlyModelCatalogMessage(
        result.code,
        result.message,
        result.stale,
      )
      return
    }
    fetchError.value = ''
    if (!props.modelValue) {
      if (props.recommendedModel && result.models.includes(props.recommendedModel)) {
        emit('update:modelValue', props.recommendedModel)
      } else if (result.models.length === 1) {
        emit('update:modelValue', result.models[0])
      }
    }
  } catch (cause) {
    if (current !== sequence) {
      return
    }
    fetchError.value = cause instanceof Error ? cause.message : '拉取模型失败'
    usingManual.value = true
  } finally {
    if (current === sequence) {
      fetching.value = false
    }
  }
}

function scheduleLoad() {
  if (timer) {
    window.clearTimeout(timer)
  }
  // 立即让旧请求失效，避免旧端点或旧 Key 的响应覆盖新输入。
  sequence += 1
  fetching.value = false
  if (!canFetch.value) {
    fetchError.value = ''
    return
  }
  timer = window.setTimeout(() => loadModels(false), 500)
}

function selectModel(model: string) {
  emit('update:modelValue', model)
  usingManual.value = false
}

function onManualInput(event: Event) {
  emit('update:modelValue', (event.target as HTMLInputElement).value)
}

watch(
  () => [props.endpoint, props.apiKey, props.profileId, props.savedEndpoint],
  () => {
    if (fetched.value) {
      models.value = []
      fetched.value = false
      cached.value = false
      stale.value = false
      fetchedAt.value = 0
    }
    scheduleLoad()
  },
)

onMounted(() => loadModels(false))

onBeforeUnmount(() => {
  if (timer) {
    window.clearTimeout(timer)
  }
  sequence += 1
})
</script>

<template>
  <section>
    <div class="flex items-center justify-between gap-3">
      <div>
        <h2 class="text-[14px] font-medium text-muted">模型</h2>
        <p class="mt-0.5 text-[12px] text-faint">
          {{ sourceHint }}
        </p>
      </div>
      <button
        type="button"
        class="flex h-9 shrink-0 items-center gap-1.5 rounded-control border border-control px-3 text-[14px] text-muted hover:text-ink disabled:opacity-40"
        :disabled="fetching || !canFetch"
        @click="loadModels(true)"
      >
        <Loader2
          v-if="fetching"
          :size="14"
          :stroke-width="1.8"
          class="animate-spin"
          aria-hidden="true"
        />
        <RefreshCw v-else :size="14" :stroke-width="1.8" aria-hidden="true" />
        {{ fetched ? '刷新' : '拉取模型' }}
      </button>
    </div>

    <p
      v-if="fetchError"
      class="mt-3 rounded-card bg-negative-tint px-3 py-2 text-[14px] text-negative"
    >
      {{ fetchError }}
    </p>

    <p v-if="fetching && !models.length" class="mt-3 text-[12px] text-faint">正在拉取模型…</p>

    <p
      v-else-if="!models.length && !fetchError"
      class="mt-3 text-[12px] text-faint"
    >
      {{ canFetch ? '还没有模型，点右上角拉取' : '端点或 Key 准备好后会自动拉取' }}
    </p>

    <template v-if="models.length">
      <div v-if="models.length > 8" class="mt-3 flex h-10 items-center gap-2 rounded-[12px] border border-control px-3">
        <Search :size="14" :stroke-width="1.8" class="shrink-0 text-faint" aria-hidden="true" />
        <input
          v-model="query"
          type="search"
          placeholder="筛选模型"
          aria-label="筛选模型"
          class="h-full min-w-0 flex-1 bg-transparent text-[16px] text-ink placeholder:text-faint focus:outline-none"
        />
      </div>

      <div class="mt-3 flex flex-wrap gap-2">
        <ModelChip
          v-if="extraSelected"
          :model="extraSelected"
          :selected="true"
          @select="selectModel(extraSelected)"
        />
        <ModelChip
          v-for="model in filteredModels"
          :key="model"
          :model="model"
          :selected="model === modelValue"
          :recommended="model === recommendedModel"
          :local="local"
          @select="selectModel(model)"
        />
      </div>

      <p v-if="!filteredModels.length" class="mt-3 text-[12px] text-faint">
        没有匹配的模型
      </p>

      <div class="mt-3 flex items-center justify-between gap-3">
        <div>
          <p class="text-[14px] text-muted">显示全部模型</p>
          <p class="mt-0.5 text-[12px] text-faint">包含向量、语音等非对话模型</p>
        </div>
        <button
          type="button"
          role="switch"
          :aria-checked="showAll"
          class="relative h-5 w-9 shrink-0 rounded-control transition-colors"
          :class="showAll ? 'bg-positive' : 'bg-control'"
          aria-label="显示全部模型"
          @click="showAll = !showAll"
        >
          <span
            class="absolute top-0.5 size-4 rounded-full bg-ink transition-transform"
            :class="showAll ? 'translate-x-4' : 'translate-x-0.5'"
          />
        </button>
      </div>
    </template>

    <div class="mt-3">
      <button
        v-if="!usingManual"
        type="button"
        class="text-[14px] text-muted hover:text-ink"
        @click="usingManual = true"
      >
        手动输入模型名
      </button>
      <div v-else>
        <label for="manual-model" class="text-[12px] text-faint">模型名</label>
        <input
          id="manual-model"
          :value="modelValue"
          type="text"
          placeholder="例如：deepseek-chat"
          maxlength="200"
          class="mt-2 h-11 w-full rounded-[12px] border border-control bg-surface px-3 text-[16px] text-ink placeholder:text-faint focus:border-muted focus:outline-none"
          @input="onManualInput"
        />
      </div>
    </div>
  </section>
</template>
