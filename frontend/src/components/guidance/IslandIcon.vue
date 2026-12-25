<script setup>
import { computed } from 'vue'

const props = defineProps({
  portId: {
    type: [Number, String],
    default: null,
  },

  portName: {
    type: String,
    default: '',
  },

  status: {
    type: String,
    default: 'pending',
  },
})

const islandPaths = {
  1: `
    M 13 25
    L 27 20 32 8 44 17
    L 57 12 64 26 75 34
    L 61 47 63 66 48 61
    L 35 73 25 58 11 56 18 42
    Z
  `,

  2: `
    M 6 28
    Q 13 13 23 25
    T 45 30
    L 64 24 69 39 77 55
    Q 72 69 57 62
    L 38 52 17 56 9 44
    Z
  `,

  3: `
    M 3 50
    L 13 34 32 32 48 25
    L 65 19 74 30 68 45
    L 53 50 35 57 14 60
    Z
  `,

  4: `
    M 6 18
    L 21 23 30 37 47 32
    L 60 23 63 38 74 48
    L 60 61 49 57 35 66
    L 23 55 18 40
    Z
  `,

  5: `
    M 5 47
    Q 16 33 28 33
    L 44 23 59 31 71 42
    L 76 55 62 62 45 53
    L 25 57 12 54
    Z
  `,
}

const portIds = {
  인천: 1,
  자월: 2,
  자월도: 2,
  승봉: 3,
  승봉도: 3,
  대이작: 4,
  대이작도: 4,
  소이작: 5,
  소이작도: 5,
}

const islandPath = computed(() => {
  const id =
    props.portId ??
    portIds[props.portName]

  return islandPaths[id] ?? null
})
</script>

<template>
  <svg
    class="island-icon"
    :class="`is-${status}`"
    viewBox="0 0 80 80"
    aria-hidden="true"
  >
    <path
      v-if="islandPath"
      :d="islandPath"
      class="island-shape"
    />

    <circle
      v-else
      cx="40"
      cy="40"
      r="18"
      class="island-shape"
    />
  </svg>
</template>

<style scoped>
.island-icon {
  display: block;

  width: 76px;
  height: 76px;

  overflow: visible;
}

.island-shape {
  fill: rgba(var(--v-theme-secondary), 0.09);
  stroke: rgb(var(--v-theme-sky));
  stroke-width: 2.5;
  stroke-linejoin: round;

  transition:
    fill 250ms ease,
    stroke 250ms ease;
}

.is-current .island-shape {
  fill: rgba(var(--v-theme-secondary), 0.25);
  stroke: rgb(var(--v-theme-secondary));
}

.is-next .island-shape {
  fill: rgba(var(--v-theme-accent), 0.25);
  stroke: rgb(var(--v-theme-accent));
}

.is-completed .island-shape {
  fill: rgb(var(--v-theme-secondary));
  stroke: rgb(var(--v-theme-secondary));
}

.is-pending .island-shape {
  fill: rgba(var(--v-theme-secondary), 0.07);
  stroke: rgb(var(--v-theme-sky));
}
</style>