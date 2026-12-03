<script setup>
import { onMounted, ref } from 'vue'
import { RefreshCw, Search, Trash2, UsersRound } from 'lucide-vue-next'
import {
  adminDissolveGroup,
  adminGroupDetail,
  adminGroups,
  adminKickGroupMember,
  errorMessage
} from '../../utils/api'
import { confirmDialog, toast } from '../../utils/ui'

const list = ref([])
const loading = ref(true)
const errorText = ref('')
const query = ref('')
const dissolving = ref('')
const expandedId = ref('')
const detail = ref(null)
const detailLoading = ref(false)
const kickingMember = ref('')

async function load(force = false) {
  loading.value = true
  errorText.value = ''
  expandedId.value = ''
  detail.value = null
  try {
    list.value = (await adminGroups(query.value.trim(), force)) || []
  } catch (error) {
    errorText.value = errorMessage(error, '加载班级/社团失败')
  } finally {
    loading.value = false
  }
}

async function toggleDetail(group) {
  if (expandedId.value === group.id) {
    expandedId.value = ''
    detail.value = null
    return
  }
  expandedId.value = group.id
  detail.value = null
  detailLoading.value = true
  try {
    detail.value = await adminGroupDetail(group.id)
  } catch (error) {
    toast(errorMessage(error, '加载成员失败'))
  } finally {
    detailLoading.value = false
  }
}

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(5, 16)
}

async function kickMember(member) {
  if (kickingMember.value || !detail.value) return
  try {
    await confirmDialog({
      title: '移出成员',
      message: `确定把「${member.nickname}」移出「${detail.value.name}」吗？`,
      confirmText: '移出',
      cancelText: '取消'
    })
  } catch {
    return
  }
  kickingMember.value = member.id
  try {
    await adminKickGroupMember(detail.value.id, member.id)
    toast('已移出成员')
    detail.value = await adminGroupDetail(detail.value.id, true)
    list.value = (await adminGroups(query.value.trim(), true)) || []
  } catch (error) {
    toast(errorMessage(error, '移出失败'))
  } finally {
    kickingMember.value = ''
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
              <template v-for="group in list" :key="group.id">
                <tr>
                  <td>{{ group.name }}</td>
                  <td class="num">{{ group.inviteCode }}</td>
                  <td class="num">{{ group.memberCount }} 人</td>
                  <td class="num">{{ group.weekMinutes }} 分钟</td>
                  <td>
                    <div class="group-actions">
                      <button type="button" class="admin-btn" @click="toggleDetail(group)">
                        {{ expandedId === group.id ? '收起' : '成员' }}
                      </button>
                      <button
                        type="button"
                        class="admin-btn admin-btn--danger"
                        :disabled="dissolving === group.id"
                        @click="dissolve(group)"
                      >
                        <Trash2 :size="13" />
                        解散
                      </button>
                    </div>
                  </td>
                </tr>
                <tr v-if="expandedId === group.id" class="group-detail-row">
                  <td colspan="5">
                    <div v-if="detailLoading" class="detail-loading">加载成员中…</div>
                    <div v-else-if="detail">
                      <div class="detail-head">
                        <span>创建者：{{ detail.ownerNickname || '—' }}</span>
                        <span>成员 {{ detail.memberCount }} 人</span>
                        <span>本周合计 {{ detail.weekMinutes }} 分钟</span>
                      </div>
                      <table class="admin-table detail-table">
                        <thead>
                          <tr>
                            <th>成员</th>
                            <th>角色</th>
                            <th>本周时长</th>
                            <th>加入时间</th>
                            <th>操作</th>
                          </tr>
                        </thead>
                        <tbody>
                          <tr v-for="member in detail.members" :key="member.id">
                            <td>{{ member.nickname }}</td>
                            <td>
                              <span
                                class="admin-tag"
                                :class="{ 'admin-tag--blue': member.owner }"
                              >
                                {{ member.owner ? '创建者' : '成员' }}
                              </span>
                            </td>
                            <td class="num">{{ member.minutes }} 分钟</td>
                            <td>{{ formatTime(member.joinedAt) }}</td>
                            <td>
                              <button
                                v-if="!member.owner"
                                type="button"
                                class="admin-btn admin-btn--danger"
                                :disabled="kickingMember === member.id"
                                @click="kickMember(member)"
                              >
                                移出
                              </button>
                              <span v-else class="detail-owner">—</span>
                            </td>
                          </tr>
                        </tbody>
                      </table>
                    </div>
                  </td>
                </tr>
              </template>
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

.group-actions {
  display: flex;
  gap: 8px;
}

.group-detail-row > td {
  padding: 14px 16px;
  background: #f7f9fc;
}

.detail-loading {
  padding: 4px 0;
  color: var(--muted, #6b7280);
  font-size: 13px;
}

.detail-head {
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  margin-bottom: 10px;
  color: var(--muted, #6b7280);
  font-size: 12px;
}

.detail-table {
  overflow: hidden;
  border-radius: 10px;
  background: #fff;
}

.detail-table th,
.detail-table td {
  font-size: 12px;
}

.detail-owner {
  color: var(--muted, #6b7280);
  font-size: 12px;
}
</style>
