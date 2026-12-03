<script setup>
import { onMounted, ref } from 'vue'
import { RefreshCw, Search, Trash2, UsersRound } from 'lucide-vue-next'
import { adminDissolveGroup, adminGroups, errorMessage } from '../../utils/api'
import { confirmDialog, toast } from '../../utils/ui'

const list = ref([])
const loading = ref(true)
const errorText = ref('')
const query = ref('')
const dissolving = ref('')

async function load(force = false) {
  loading.value = true
  errorText.value = ''
  try {
    list.value = (await adminGroups(query.value.trim(), force)) || []
  } catch (error) {
    errorText.value = errorMessage(error, '加载班级/社团失败')
  } finally {
    loading.value = false
  }
}

async function dissolve(group) {
  if (dissolving.value) return
  try {
    await confirmDialog({
      title: '解散小组',
      message: `确定解散「${group.name}」吗？组内 ${group.memberCount} 位成员会被移出，操作不可恢复。`,
      confirmText: '解散',
      cancelText: '取消'
    })
  } catch {
    return
  }
  dissolving.value = group.id
  try {
    await adminDissolveGroup(group.id)
    toast('小组已解散')
    await load(true)
  } catch (error) {
    toast(errorMessage(error, '解散失败'))
  } finally {
    dissolving.value = ''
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

    <div class="admin-toolbar">
      <div class="admin-chips">
        <label class="group-search">
          <Search :size="14" />
          <input
            v-model="query"
            type="search"
            placeholder="搜索名称或邀请码"
            @keyup.enter="load(true)"
          />
        </label>
        <button type="button" class="admin-chip active" @click="load(true)">搜索</button>
      </div>
      <div class="admin-toolbar__spacer"></div>
      <span class="admin-tag">{{ list.length }} 个小组</span>
    </div>

    <p v-if="errorText" class="admin-error">{{ errorText }}</p>

    <div v-if="loading" class="admin-loading">加载中…</div>

    <template v-else-if="list.length">
      <section class="admin-card">
        <div class="admin-card__head">
          <h2>全部小组</h2>
          <span class="admin-tag">按本周时长排序</span>
        </div>
        <div class="admin-table-wrap">
          <table class="admin-table">
            <thead>
              <tr>
                <th>小组</th>
                <th>邀请码</th>
                <th>成员</th>
                <th>本周合计</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="group in list" :key="group.id">
                <td>{{ group.name }}</td>
                <td class="num">{{ group.inviteCode }}</td>
                <td class="num">{{ group.memberCount }} 人</td>
                <td class="num">{{ group.weekMinutes }} 分钟</td>
                <td>
                  <button
                    type="button"
                    class="admin-btn admin-btn--danger"
                    :disabled="dissolving === group.id"
                    @click="dissolve(group)"
                  >
                    <Trash2 :size="13" />
                    解散
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>

    <div v-else class="admin-card admin-empty">
      <UsersRound :size="26" />
      <strong>{{ query ? '没有匹配的小组' : '还没有创建小组' }}</strong>
      <span>{{ query ? '换个名称或邀请码试试' : '学生在用户端创建班级/社团后会显示在这里' }}</span>
    </div>
  </div>
</template>

<style scoped>
.group-search {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 10px;
  border: 1px solid var(--line-2, #e1e5eb);
  border-radius: 8px;
  background: #fff;
  color: var(--muted, #6b7280);
}

.group-search input {
  width: 180px;
  border: 0;
  outline: none;
  background: transparent;
  color: var(--text, #111827);
  font-size: 13px;
}

.admin-btn--danger {
  color: #ef4444;
  border-color: #fecaca;
}
</style>
