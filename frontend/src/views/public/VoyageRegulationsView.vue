<script setup>
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
const laws = [
  { name: '해운법', summary: '내항 여객운송사업과 여객선 운항관리규정에 관한 사항을 정합니다.' },
  { name: '선박안전법', summary: '선박 검사와 설비 기준 등 선박 안전에 관한 사항을 정합니다.' },
  { name: '해상교통안전법', summary: '선박의 항법과 해상교통 안전관리에 관한 사항을 정합니다.' },
]
</script>

<template>
  <div class="fare-page">
    <div class="shell fare-shell">
      <nav class="fare-breadcrumb" :aria-label="t('submenu.regulations')">
        <RouterLink :to="{ name: 'home' }">{{ t('fare.home') }}</RouterLink>
        <span aria-hidden="true">›</span><span>{{ t('nav.schedule') }}</span>
        <span aria-hidden="true">›</span><span aria-current="page">{{ t('submenu.regulations') }}</span>
      </nav>
      <h1>{{ t('submenu.regulations') }}</h1>
      <p class="fare-intro">여객선 운항과 안전에 적용되는 법령을 확인할 수 있습니다.</p>
      <section class="fare-section" aria-labelledby="voyage-laws-title">
        <header class="fare-section-heading">
          <h2 id="voyage-laws-title">여객선 운항 법령</h2><span>국가법령정보센터</span>
        </header>
        <div class="ui-table-wrap">
          <table class="ui-table voyage-laws">
            <thead><tr><th scope="col">법령</th><th scope="col">주요 내용</th></tr></thead>
            <tbody>
              <tr v-for="law in laws" :key="law.name">
                <th scope="row"><a :href="'https://www.law.go.kr/법령/' + law.name">{{ law.name }}</a></th>
                <td>{{ law.summary }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.voyage-laws th:first-child { width: 24%; }
.voyage-laws a { text-decoration: underline; text-underline-offset: 0.2em; }
.voyage-laws td { white-space: normal; line-height: 1.6; border-inline-start: 1px solid rgb(var(--v-theme-border)); }
</style>
