<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowLeft,
  Copy,
  LogOut,
  Plus,
  RefreshCw,
  Share2,
  Trophy,
  Users
} from 'lucide-vue-next'
import {
  createGroup,
  getMyGroup,
  joinGroup,
  kickGroupMember,
  leaveGroup,
  errorMessage
} from '../utils/api'
import { confirmDialog, toast } from '../utils/ui'
import { avatarFor } from '../utils/avatar'

const router = useRouter()
const loading = ref(true)
const busy = ref(false)
const refreshing = ref(false)
const group = ref({ inGroup: false, members: [] })
const name = ref('')
const code = ref('')
const kicking = ref('')

const totalMinutes = computed(() =>
  (group.value.members || []).reduce((sum, member) => sum + (member.minutes || 0), 0)
)
const myGap = computed(() => {
  const members = group.value.members || []
  const index = members.findIndex((member) => member.me)
  if (index <= 0) return null
  return Math.max(0, (members[index - 1].minutes || 0) - (members[index].minutes || 0))
})

function contribution(minutes) {
  if (!totalMinutes.value) return 0
  return Math.round(((minutes || 0) / totalMinutes.value) * 100)
}

async function load() {
  loading.value = true
  try {
    group.value = await getMyGroup()
  } catch (error) {
    toast(errorMessage(error, '加载班级/社团失败'))
  } finally {
    loading.value = false
  }
}

async function submitCreate() {
  const value = name.value.trim()
  if (value.length < 2 || value.length > 20) {
    toast('名称需为 2–20 个字')
    return
  }
  if (busy.value) return
  busy.value = true
  try {
    group.value = await createGroup(value)
    name.value = ''
    toast('班级/社团已创建')
  } catch (error) {
    toast(errorMessage(error, '创建失败'))
  } finally {
    busy.value = false
  }
}

async function submitJoin() {
  const value = code.value.trim()
  if (value.length !== 6) {
    toast('请输入 6 位邀请码')
    return
  }
  if (busy.value) return
  busy.value = true
  try {
    group.value = await joinGroup(value)
    code.value = ''
    toast('已加入班级/社团')
  } catch (error) {
    toast(errorMessage(error, '加入失败'))
  } finally {
    busy.value = false
  }
}

async function copyCode() {
  if (!group.value.inviteCode) return
  try {
    await navigator.clipboard.writeText(group.value.inviteCode)
    toast('邀请码已复制')
  } catch {
    toast('复制失败，请手动记下邀请码')
  }
}

async function shareInvite() {
  const text = `加入「${group.value.name}」，一起运动吧！邀请码：${group.value.inviteCode}`
  if (navigator.share) {
    try {
      await navigator.share({ title: '动了么 · 班级/社团', text })
      return
    } catch {
      /* 用户取消分享时继续走复制 */
    }
  }
  try {
    await navigator.clipboard.writeText(text)
    toast('邀请文案已复制')
  } catch {
    toast('复制失败，请手动分享邀请码')
  }
}

async function refresh() {
  if (refreshing.value || !group.value.inGroup) return
  refreshing.value = true
  try {
    group.value = await getMyGroup()
  } catch (error) {
    toast(errorMessage(error, '刷新失败'))
  } finally {
    refreshing.value = false
  }
}

function onVisible() {
  if (document.visibilityState === 'visible') {
    refresh()
  }
}

async function kickMember(member) {
  if (kicking.value) return
  try {
    await confirmDialog({
      title: '移出成员',
      message: `确定把「${member.nickname}」移出班级/社团吗？`,
      confirmText: '移出',
      cancelText: '取消'
    })
  } catch {
    return
  }
  kicking.value = member.id
  try {
    group.value = await kickGroupMember(member.id)
    toast('已移出成员')
  } catch (error) {
    toast(errorMessage(error, '移出失败'))
  } finally {
    kicking.value = ''
  }
}

async function leave() {
  if (busy.value) return
  try {
    await confirmDialog({
      title: group.value.owner ? '解散班级/社团' : '退出班级/社团',
      message: group.value.owner
        ? '你是创建者，退出后小组会解散，组内成员也会被移出。'
        : '退出后可以重新加入，但本周数据不会保留。',
      confirmText: group.value.owner ? '解散' : '退出',
      cancelText: '取消'
    })
  } catch {
    return
  }
  busy.value = true
  try {
    group.value = await leaveGroup()
    toast(group.value.owner ? '已退出' : '已退出班级/社团')
  } catch (error) {
    toast(errorMessage(error, '退出失败'))
  } finally {
    busy.value = false
  }
}

function normalizeCode() {
  code.value = code.value.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 6)
}

onMounted(() => {
  load()
  document.addEventListener('visibilitychange', onVisible)
})

onUnmounted(() => {
  document.removeEventListener('visibilitychange', onVisible)
})
</script>

<template>
  <div class="page group-page">
    <header class="topbar">
      <button type="button" class="topbar__btn" aria-label="返回" @click="router.back()">
        <ArrowLeft :size="20" />
      </button>
      <h1>班级 / 社团</h1>
    </header>

    <div v-if="loading" class="card loading-card">
      <div class="loading-line"><span></span></div>
    </div>

    <template v-else-if="!group.inGroup">
      <section class="intro-card">
        <span class="intro-card__icon"><Users :size="22" /></span>
        <div>
          <h2>和同学一起动</h2>
          <p>创建班级或社团，把邀请码发给同学；组内按本周运动时长排名。</p>
        </div>
      </section>

      <section class="form-card">
        <div class="form-card__head">
          <h2>创建班级 / 社团</h2>
          <span>创建后自动加入</span>
        </div>
        <input
          v-model="name"
          type="text"
          maxlength="20"
          placeholder="例如：22 软件 1 班"
          class="text-input"
        />
        <button type="button" class="btn-primary action-btn" :disabled="busy" @click="submitCreate">
          <Plus :size="16" />
          创建
        </button>
      </section>

      <section class="form-card">
        <div class="form-card__head">
          <h2>加入已有小组</h2>
          <span>向创建者要 6 位邀请码</span>
        </div>
        <input
          v-model="code"
          type="text"
          maxlength="6"
          inputmode="text"
          autocapitalize="characters"
          placeholder="输入 6 位邀请码"
          class="text-input text-input--code"
          @blur="normalizeCode"
        />
        <button type="button" class="btn-primary action-btn" :disabled="busy" @click="submitJoin">
          加入
        </button>
      </section>

      <p class="footnote">一个账号同一时间只属于一个班级/社团，可随时退出。</p>
    </template>

    <template v-else>
      <section class="group-hero">
        <div class="group-hero__top">
          <div>
            <p class="group-hero__label">我的班级 / 社团</p>
            <h2>{{ group.name }}</h2>
            <p class="group-hero__meta">
              {{ group.memberCount }} 位成员
              <span v-if="group.owner"> · 我是创建者</span>
            </p>
          </div>
          <Trophy :size="26" class="group-hero__trophy" />
        </div>

        <div class="invite-box">
          <span>
            <small>邀请码</small>
            <strong>{{ group.inviteCode }}</strong>
          </span>
          <span class="invite-box__actions">
            <button type="button" aria-label="复制邀请码" @click="copyCode">
              <Copy :size="16" />
            </button>
            <button type="button" aria-label="分享邀请" @click="shareInvite">
              <Share2 :size="16" />
            </button>
          </span>
        </div>

        <div v-if="group.myRank" class="group-me">
          <span>我的组内排名</span>
          <strong>{{ group.myRank }}<em>名</em></strong>
          <span>本周 {{ group.myMinutes }} 分钟</span>
          <span v-if="myGap !== null">距上一名 {{ myGap }} 分钟</span>
          <span v-else>当前组内第一</span>
        </div>
      </section>

      <div class="section-title">
        <h2>组内本周榜</h2>
        <div class="section-actions">
          <span>{{ group.memberCount }} 人</span>
          <button type="button" class="refresh-btn" :disabled="refreshing" @click="refresh">
            <RefreshCw :size="13" :class="{ spin: refreshing }" />
            刷新
          </button>
        </div>
      </div>

      <div class="card member-list">
        <div
          v-for="(member, index) in group.members"
          :key="member.id"
          class="member-row"
          :class="{ me: member.me }"
        >
          <span class="member-no" :class="{ top: index < 3 }">{{ index + 1 }}</span>
          <span class="member-avatar">
            <img
              v-if="avatarFor(member.gender)"
              :src="avatarFor(member.gender)"
              alt=""
              class="member-avatar__img"
            />
            <template v-else>{{ (member.nickname || '动').slice(0, 1) }}</template>
          </span>
          <span class="member-name">
            {{ member.nickname }}
            <em v-if="member.me">我</em>
          </span>
          <span class="member-minutes">
            {{ member.minutes }}<em>分钟</em>
            <i v-if="totalMinutes">{{ contribution(member.minutes) }}%</i>
          </span>
          <button
            v-if="group.owner && !member.me"
            type="button"
            class="member-kick"
            :disabled="kicking === member.id"
            @click="kickMember(member)"
          >
            移出
          </button>
        </div>
      </div>

      <button type="button" class="leave-btn" :disabled="busy" @click="leave">
        <LogOut :size="15" />
        {{ group.owner ? '解散班级/社团' : '退出班级/社团' }}
      </button>
    </template>
  </div>
</template>

<style scoped>
.group-page {
  padding-bottom: 32px;
}

.loading-card {
  margin-top: 8px;
}

.intro-card {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  margin-top: 8px;
  padding: 16px;
  border-radius: 16px;
  background: var(--blue-soft);
}

.intro-card__icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  flex: none;
  border-radius: 12px;
  background: #fff;
  color: var(--blue);
}

.intro-card h2 {
  margin: 0;
  font-size: 16px;
}

.intro-card p {
  margin: 6px 0 0;
  font-size: 13px;
  line-height: 20px;
  color: var(--muted);
}

.form-card {
  margin-top: 14px;
  padding: 16px;
  border-radius: 16px;
  background: #fff;
  border: 1px solid var(--line-2);
}

.form-card__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
}

.form-card__head h2 {
  margin: 0;
  font-size: 15px;
}

.form-card__head span {
  font-size: 12px;
  color: var(--muted);
}

.text-input {
  width: 100%;
  height: 44px;
  margin-top: 12px;
  padding: 0 12px;
  border: 1px solid var(--line-2);
  border-radius: 10px;
  background: var(--surface, #fff);
  color: var(--text);
  font-size: 14px;
  outline: none;
}

.text-input:focus {
  border-color: var(--blue);
}

.text-input--code {
  letter-spacing: 4px;
  font-weight: 700;
  text-transform: uppercase;
}

.action-btn {
  width: 100%;
  margin-top: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 42px;
}

.footnote {
  margin: 14px 4px 0;
  font-size: 12px;
  color: var(--muted);
}

.group-hero {
  margin-top: 8px;
  padding: 18px;
  border-radius: 18px;
  background: linear-gradient(135deg, #2f6bff, #1f5bf0);
  color: #fff;
}

.group-hero__top {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}

.group-hero__label {
  margin: 0;
  font-size: 12px;
  opacity: 0.75;
}

.group-hero h2 {
  margin: 4px 0 0;
  font-size: 22px;
  line-height: 30px;
}

.group-hero__meta {
  margin: 6px 0 0;
  font-size: 12px;
  opacity: 0.8;
}

.group-hero__trophy {
  opacity: 0.75;
}

.invite-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  margin-top: 16px;
  padding: 10px 12px;
  border: 1px dashed rgba(255, 255, 255, 0.45);
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
}

.invite-box__actions {
  display: flex;
  gap: 6px;
}

.invite-box__actions button {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.16);
  color: #fff;
}

.invite-box small {
  display: block;
  font-size: 11px;
  opacity: 0.75;
}

.invite-box strong {
  font-size: 20px;
  letter-spacing: 4px;
}

.group-me {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid rgba(255, 255, 255, 0.2);
  font-size: 12px;
  opacity: 0.95;
}

.group-me strong {
  font-size: 20px;
}

.group-me em {
  font-style: normal;
  font-size: 12px;
  margin-left: 2px;
}

.member-list {
  margin-top: 8px;
  padding: 4px 14px;
}

.member-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px 0;
  border-bottom: 1px solid var(--line);
}

.member-row:last-child {
  border-bottom: 0;
}

.member-row.me .member-name {
  color: var(--blue);
}

.member-no {
  width: 20px;
  flex: none;
  text-align: center;
  font-size: 12px;
  font-weight: 700;
  color: var(--muted);
}

.member-no.top {
  color: var(--blue);
}

.member-avatar {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  flex: none;
  border-radius: 50%;
  background: var(--blue-soft);
  color: var(--blue);
  font-size: 13px;
  font-weight: 700;
  overflow: hidden;
}

.member-avatar__img {
  width: 100%;
  height: 100%;
  display: block;
  object-fit: cover;
}

.member-name {
  flex: 1;
  min-width: 0;
  font-size: 14px;
  font-weight: 600;
}

.member-name em {
  margin-left: 4px;
  padding: 1px 5px;
  border-radius: 999px;
  background: var(--blue-soft);
  color: var(--blue);
  font-style: normal;
  font-size: 10px;
}

.member-minutes {
  font-size: 14px;
  font-weight: 700;
  color: var(--text);
}

.member-minutes em {
  margin-left: 2px;
  font-style: normal;
  font-size: 11px;
  font-weight: 400;
  color: var(--muted);
}

.member-minutes i {
  display: block;
  margin-top: 1px;
  font-style: normal;
  font-size: 10px;
  font-weight: 400;
  color: var(--muted);
  text-align: right;
}

.member-kick {
  margin-left: 8px;
  padding: 3px 7px;
  border: 1px solid #fecaca;
  border-radius: 8px;
  background: #fff;
  color: #ef4444;
  font-size: 11px;
  white-space: nowrap;
}

.section-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
  font-size: 12px;
}

.refresh-btn {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 4px 8px;
  border: 1px solid var(--line-2);
  border-radius: 999px;
  background: #fff;
  color: var(--muted);
  font-size: 12px;
}

.spin {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.leave-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  width: 100%;
  height: 42px;
  margin-top: 18px;
  border: 1px solid var(--line-2);
  border-radius: 12px;
  background: #fff;
  color: var(--muted);
  font-size: 13px;
}
</style>
