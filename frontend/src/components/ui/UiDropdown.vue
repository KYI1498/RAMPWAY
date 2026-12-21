<script setup>
import { ref } from 'vue'
defineProps({
  label: { type: String, default: '' },
  options: { type: Array, default: () => [] },
  disabled: { type: Boolean, default: false },
  modelValue: { type: [String, Number], default: '' },
})
const emit = defineEmits(['update:modelValue'])
const isOpen = ref(false)
const trigger = ref(null)

function closeAndFocus() {
  if (!isOpen.value) return

  isOpen.value = false
  trigger.value?.focus()
}

function closeWhenFocusLeaves(event) {
  if (!event.currentTarget.contains(event.relatedTarget)) {
    isOpen.value = false
  }
}

function select(option) {
  if (option.disabled) return

  emit('update:modelValue', option.value)
  closeAndFocus()
}
</script>
<template>
  <div class="ui-dropdown" @focusout="closeWhenFocusLeaves" @keydown.esc="closeAndFocus">
    <button
      type="button"
      ref="trigger"
      class="ui-field ui-dropdown__trigger"
      :aria-expanded="isOpen"
      :disabled="disabled"
      @click="isOpen = !isOpen"
    >
      <span>{{ label }}</span>
      <span aria-hidden="true">{{ isOpen ? '▴' : '▾' }}</span>
    </button>
    <ul
      v-if="isOpen"
      class="ui-dropdown__menu"
    >
      <li
        v-for="option in options"
        :key="option.value"
      >
        <button
          type="button"
          :disabled="option.disabled"
          @click="select(option)"
        >
          {{ option.label }}
        </button>
      </li>
    </ul>
  </div>
</template>
