<script setup>
// 1. 화면 구성 요소 · UiButton
defineProps({ variant: { type: String, default: 'primary' }, disabled: Boolean })
defineEmits(['click'])
</script>

<template>
  <button
    class="ui-button"
    :class="`ui-button--${variant}`"
    :disabled="disabled"
    @click="$emit('click', $event)"
  >
    <slot />
  </button>
</template>
