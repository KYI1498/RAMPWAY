<script setup>
defineProps({
  columns: { type: Array, required: true },
  rows: { type: Array, default: () => [] },
  emptyText: { type: String, default: '조회 결과가 없습니다.' },
})
</script>
<template>
  <div class="ui-table-wrap">
    <table class="ui-table">
      <thead>
        <tr>
          <th
            v-for="column in columns"
            :key="column.key"
            :class="{ 'is-numeric': column.numeric }"
          >
            {{ column.label }}
          </th>
        </tr>
      </thead>
      <tbody>
        <tr v-if="!rows.length">
          <td
            :colspan="columns.length"
            class="ui-table__empty"
          >
            {{ emptyText }}
          </td>
        </tr>
        <tr
          v-for="(row, index) in rows"
          v-else
          :key="row.id ?? index"
        >
          <td
            v-for="column in columns"
            :key="column.key"
            :class="{ 'is-numeric': column.numeric }"
          >
            <slot
              :name="`cell-${column.key}`"
              :row="row"
              :value="row[column.key]"
              >{{ row[column.key] }}</slot
            >
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
