<script setup>
import { onMounted, ref } from 'vue'
import { RefreshCw, UsersRound } from 'lucide-vue-next'
import { adminGroups, errorMessage } from '../../utils/api'

const list = ref([])
const loading = ref(true)
const errorText = ref('')

async function load(force = false) {
  loading.value = true
  errorText.value = ''
  try {
    list.value = (await adminGroups(force)) || []
  } catch (error) {
    errorText.value = errorMessage(error, '加载班级/社团失败')
  } finally {
    loading.value = false
  }
}

onMounted(() => load())
</script>

<template>
  <div>
    <div class="admin-page-head">
      <div>
        <h1>班级 / 社团</h1>
        <p>学生创建的小组、成员数量与本周运动合计</p>
      </div>
      <div class="admin-actions">
        <button type="button" class="admin-btn" :disabled="loading" @click="load(true)">
          <RefreshCw :size="15" />
          刷新
        </button>
      </div>
    </div>

    <p v-if="errorText" class="admin-error">{{ errorText }}</p>

    <div v-if="loading" class="admin-loading">加载中…</div>

    <template v-else-if="list.length">
      <section class="admin-card">
        <div class="admin-card__head">
          <h2>全部小组</h2>
          <span class="admin-tag">{{ list.length }} 个</span>
        </div>
        <div class="admin-table-wrap">
          <table class="admin-table">
            <thead>
              <tr>
                <th>小组</th>
                <th>邀请码</th>
                <th>成员</th>
                <th>本周合计</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="group in list" :key="group.id">
                <td>{{ group.name }}</td>
                <td class="num">{{ group.inviteCode }}</td>
                <td class="num">{{ group.memberCount }} 人</td>
                <td class="num">{{ group.weekMinutes }} 分钟</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>

    <div v-else class="admin-card admin-empty">
      <UsersRound :size="26" />
      <strong>还没有创建小组</strong>
      <span>学生在用户端创建班级/社团后会显示在这里</span>
    </div>
  </div>
</template>
