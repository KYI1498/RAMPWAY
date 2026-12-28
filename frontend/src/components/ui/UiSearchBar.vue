<script setup>
// 1. 화면 구성 요소 · UiSearchBar
defineProps({
  modelValue: { type: String, default: '' },
  placeholder: { type: String, default: '검색어 입력' },
  buttonLabel: { type: String, default: '검색' },
})
const emit = defineEmits(['update:modelValue', 'search'])
</script>

<template>
  <form
    class="ui-search"
    role="search"
    @submit.prevent="emit('search')"
  >
    <v-icon icon="mdi-magnify" />
    <input
      :value="modelValue"
      :placeholder="placeholder"
      :aria-label="placeholder"
      @input="emit('update:modelValue', $event.target.value)"
    />
    <button type="submit">{{ buttonLabel }}</button>
  </form>
</template>
