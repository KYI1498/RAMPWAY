<script setup>
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useButtonText } from '../../composables/useButtonText'

const { t } = useI18n()
const buttonText = useButtonText()

const props = defineProps({
  page: { type: Number, default: 0 },
  totalPages: { type: Number, default: 0 },
  first: Boolean,
  last: Boolean,
})
const emit = defineEmits(['change-page'])

const pages = computed(() => {
  const start = Math.max(0, Math.min(props.page - 2, props.totalPages - 5))
  return Array.from(
    { length: Math.min(5, props.totalPages) },
    (_, index) => start + index,
  )
})

function move(page) {
  if (page >= 0 && page < props.totalPages && page !== props.page) {
    emit('change-page', page)
  }
}
</script>

<template>
  <nav
    class="pagination"
    :aria-label="t('pagination.label')"
  >
    <button
      type="button"
      :disabled="first || totalPages === 0"
      :aria-label="buttonText('firstPage', 'pagination.first')"
      @click="move(0)"
    >
      <v-icon icon="mdi-chevron-double-left" size="18" aria-hidden="true" />
    </button>
    <button
      type="button"
      :disabled="first || totalPages === 0"
      :aria-label="buttonText('previousPage', 'pagination.previous')"
      @click="move(page - 1)"
    >
      <v-icon icon="mdi-chevron-left" size="18" aria-hidden="true" />
    </button>
    <button
      v-for="item in pages"
      :key="item"
      type="button"
      :class="{ active: item === page }"
      :aria-current="item === page ? 'page' : undefined"
      @click="move(item)"
    >
      {{ item + 1 }}
    </button>
    <button
      type="button"
      :disabled="last || totalPages === 0"
      :aria-label="buttonText('nextPage', 'pagination.next')"
      @click="move(page + 1)"
    >
      <v-icon icon="mdi-chevron-right" size="18" aria-hidden="true" />
    </button>
    <button
      type="button"
      :disabled="last || totalPages === 0"
      :aria-label="buttonText('lastPage', 'pagination.last')"
      @click="move(totalPages - 1)"
    >
      <v-icon icon="mdi-chevron-double-right" size="18" aria-hidden="true" />
    </button>
  </nav>
</template>
