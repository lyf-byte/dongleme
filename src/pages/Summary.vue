<script setup>
import { computed, onMounted, ref } from 'vue'
import { Copy, Download, RefreshCw, Sparkles } from 'lucide-vue-next'
import { generateSummary, getProfile, setNextWeeklyGoal, errorMessage } from '../utils/api'
import { toast } from '../utils/ui'
import { saveBlob } from '../utils/native'
import emptySummary from '../assets/empty-summary.svg'
import posterSummary from '../assets/poster-summary.jpg'
import {
  POSTER_FONT,
  canvasToBlob,
  drawBandChrome,
  loadPosterImage,
  wrapLines
} from '../utils/poster'

const loading = ref(true)
const generating = ref(false)
const content = ref('')
const weekStart = ref('')
const cached = ref(false)
const degraded = ref(false)
const stale = ref(false)
const planGoal = ref(0)
const dailyPlan = ref([])
const profile = ref(null)
const applying = ref(false)
const errorText = ref('')

const isNextGoal = computed(
  () =>
    Boolean(
      profile.value &&
        planGoal.value &&
        profile.value.nextWeeklyGoal === planGoal.value
    )
)

const weekLabel = computed(() => {
  if (!weekStart.value) return ''
  const start = new Date(`${weekStart.value}T00:00:00Z`)
  const end = new Date(start)
  end.setUTCDate(end.getUTCDate() + 6)
  const format = (date) => `${date.getUTCMonth() + 1}月${date.getUTCDate()}日`
  return `${format(start)} - ${format(end)}`
})

async function peek() {
  loading.value = true
  try {
    const result = await generateSummary({ peek: true })
    weekStart.value = result.weekStart || ''
    planGoal.value = result.planGoal || 0
    dailyPlan.value = result.dailyPlan || []
    if (result.content) {
      content.value = result.content
      cached.value = result.cached
      stale.value = Boolean(result.stale)
    }
  } catch {
    /* 首次进入不打断用户 */
  } finally {
    loading.value = false
  }
}

async function generate(force = false) {
  if (generating.value) return
  generating.value = true
  errorText.value = ''
  try {
    const result = await generateSummary(force ? { force: true } : {})
    weekStart.value = result.weekStart || weekStart.value
    content.value = result.content || ''
    planGoal.value = result.planGoal || 0
    dailyPlan.value = result.dailyPlan || []
    cached.value = Boolean(result.cached)
    degraded.value = Boolean(result.degraded)
    stale.value = false
    if (!result.content) errorText.value = '本周还没有可总结的数据，先去打卡吧'
  } catch (error) {
    errorText.value = errorMessage(error, '生成失败，请稍后再试')
  } finally {
    generating.value = false
  }
}

async function copy() {
  try {
    await navigator.clipboard.writeText(content.value)
    toast('已复制')
  } catch {
    toast('复制失败，请长按选择文本')
  }
}

// 底图 1024×1024，下方接一块随文字长度自适应的信息面板
const POSTER_WIDTH = 1024
const POSTER_IMAGE_HEIGHT = 1024
const SUMMARY_LINE_HEIGHT = 62
const SUMMARY_MAX_LINES = 6
const SUMMARY_DIGEST_LIMIT = 120

// 海报只展示本周数据回顾，建议等长文留在页面里
function posterDigest(text) {
  const clean = String(text || '').replace(/\s+/g, ' ').trim()
  if (!clean) return ''
  const sections = clean.match(/【[^】]+】[^【]*/g)
  let digest = clean
  if (sections && sections.length) {
    digest = sections[0].trim()
  } else {
    const end = clean.search(/[。！？]/)
    if (end >= 0) digest = clean.slice(0, end + 1)
  }
  if (digest.length <= SUMMARY_DIGEST_LIMIT) return digest
  const cut = digest.slice(0, SUMMARY_DIGEST_LIMIT)
  const end = Math.max(cut.lastIndexOf('。'), cut.lastIndexOf('！'), cut.lastIndexOf('？'))
  return end >= 40 ? cut.slice(0, end + 1) : `${cut}…`
}

async function savePoster() {
  if (!content.value) return

  let image
  try {
    image = await loadPosterImage(posterSummary)
  } catch {
    toast('海报底图加载失败，请重试')
    return
  }

  const canvas = document.createElement('canvas')
  const bandTop = POSTER_IMAGE_HEIGHT
  canvas.width = POSTER_WIDTH
  // 高度依赖文字行数，先占位再改尺寸；改尺寸会重置绘图状态，因此必须在绘制前算好
  canvas.height = bandTop + 10
  const ctx = canvas.getContext('2d')
  if (!ctx) {
    toast('当前浏览器不支持生成海报')
    return
  }

  ctx.font = `40px ${POSTER_FONT}`
  const lines = wrapLines(
    ctx,
    posterDigest(content.value),
    POSTER_WIDTH - 128
  ).slice(0, SUMMARY_MAX_LINES)

  const textTop = bandTop + 206
  const footerY = textTop + Math.max(0, lines.length - 1) * SUMMARY_LINE_HEIGHT + 76
  const bandHeight = footerY - bandTop + 56
  canvas.height = bandTop + bandHeight

  ctx.drawImage(image, 0, 0, POSTER_WIDTH, POSTER_IMAGE_HEIGHT)
  drawBandChrome(ctx, POSTER_WIDTH, bandTop, bandHeight)

  ctx.fillStyle = 'rgba(255,255,255,0.5)'
  ctx.font = `24px ${POSTER_FONT}`
  ctx.fillText('动了么 · 运动周小结', 64, bandTop + 62)

  ctx.fillStyle = '#ffffff'
  ctx.font = `bold 44px ${POSTER_FONT}`
  ctx.fillText(weekLabel.value || '本周小结', 64, bandTop + 124)

  ctx.fillStyle = 'rgba(255,255,255,0.14)'
  ctx.fillRect(64, bandTop + 152, POSTER_WIDTH - 128, 1)

  ctx.fillStyle = 'rgba(255,255,255,0.92)'
  ctx.font = `40px ${POSTER_FONT}`
  lines.forEach((line, index) => {
    ctx.fillText(line, 64, textTop + index * SUMMARY_LINE_HEIGHT)
  })

  ctx.fillStyle = 'rgba(255,255,255,0.42)'
  ctx.font = `24px ${POSTER_FONT}`
  ctx.fillText('每天动一点，连续看得见', 64, footerY)

  try {
    const blob = await canvasToBlob(canvas)
    const result = await saveBlob(blob, `dongleme-${weekStart.value || 'summary'}.png`)
    toast(result === 'ok' ? '海报已保存' : '保存失败，请重试')
  } catch {
    toast('海报生成失败')
  }
}

async function applyPlan() {
  if (!planGoal.value || applying.value) return
  applying.value = true
  try {
    if (!profile.value) {
      profile.value = await getProfile()
    }
    await setNextWeeklyGoal(planGoal.value)
    profile.value.nextWeeklyGoal = planGoal.value
    toast(`已设为下周目标：${planGoal.value} 分钟 / 周，下周一生效`)
  } catch (error) {
    toast(errorMessage(error, '设置失败'))
  } finally {
    applying.value = false
  }
}

onMounted(() => {
  peek()
  getProfile()
    .then((data) => {
      profile.value = data
    })
    .catch(() => {
      /* 资料加载失败时按钮仍可点，点击时会重试 */
    })
})
</script>

<template>
  <div class="page summary">
    <header class="nav-large">
      <div>
        <p class="eyebrow">{{ weekLabel || '每周更新' }}</p>
        <h1>本周小结</h1>
      </div>
      <div class="nav-large__action"><Sparkles :size="20" /></div>
    </header>

    <template v-if="loading">
      <div class="card loading-card">
        <div class="loading-line"><span></span></div>
      </div>
    </template>

    <template v-else>
      <section v-if="content" class="card report">
        <div class="report-head">
          <span class="report-icon"><Sparkles :size="18" /></span>
          <div class="report-title">
            <strong>AI 教练</strong>
            <span>{{ weekLabel }} · 每周小结</span>
          </div>
          <span v-if="cached" class="chip chip--blue">已缓存</span>
        </div>

        <div class="report-body">
          <h2>本周复盘</h2>
          <p class="report-text">{{ content }}</p>
        </div>

        <section v-if="dailyPlan.length" class="daily-plan">
          <div class="daily-plan__heading">
            <h2>下周每日计划</h2>
            <span>合计 {{ dailyPlan.reduce((sum, day) => sum + day.minutes, 0) }} 分钟</span>
          </div>
          <div class="daily-plan__table-wrap">
            <table>
              <thead><tr><th>日期</th><th>运动安排</th><th>计划时长</th></tr></thead>
              <tbody>
                <tr v-for="day in dailyPlan" :key="day.day">
                  <th scope="row">{{ day.day }}</th>
                  <td>{{ day.type }}</td>
                  <td class="daily-plan__minutes">{{ day.minutes }} 分钟</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <div v-if="planGoal" class="plan-card">
          <div class="plan-info">
            <span>AI 下周计划</span>
            <strong>{{ planGoal }} 分钟 / 周</strong>
          </div>
          <button
            type="button"
            class="btn-primary btn-sm"
            :disabled="applying || isNextGoal"
            @click="applyPlan"
          >
            {{ isNextGoal ? '已是下周目标' : applying ? '设置中…' : '设为下周目标' }}
          </button>
        </div>

        <p v-if="stale" class="report-note">
          本周有新打卡记录，建议重新生成小结。
        </p>

        <p v-if="degraded" class="report-note">
          AI 服务暂时不可用，以上为根据数据生成的兜底建议。
        </p>

        <div class="report-actions">
          <button type="button" class="btn-primary btn-sm btn-secondary" @click="copy">
            <Copy :size="16" />
            复制
          </button>
          <button type="button" class="btn-primary btn-sm btn-secondary" @click="savePoster">
            <Download :size="16" />
            保存海报
          </button>
          <button
            type="button"
            class="btn-primary btn-sm btn-ghost"
            :disabled="generating"
            @click="generate(true)"
          >
            <RefreshCw :size="16" />
            {{ generating ? '生成中' : '重新生成' }}
          </button>
        </div>
      </section>

      <div v-else class="card empty-state report-empty">
        <img class="empty-state__art" :src="emptySummary" alt="" aria-hidden="true" />
        <h3>还没有本周小结</h3>
        <p>汇总你本周的打卡数据，生成一段专属的教练建议。</p>
        <button
          type="button"
          class="btn-primary btn-sm"
          :disabled="generating"
          @click="generate(false)"
        >
          {{ generating ? '生成中…' : '生成本周小结' }}
        </button>
      </div>

      <p v-if="errorText" class="form-error">{{ errorText }}</p>
      <p class="foot">AI 生成内容仅作运动参考，不构成医疗建议。</p>
    </template>
  </div>
</template>

<style scoped>
.summary {
  padding-top: 0;
}

.loading-card {
  padding: 18px;
  margin-top: 4px;
}

.report {
  padding: 16px;
  border-radius: 20px;
}

.report-head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.report-icon {
  width: 36px;
  height: 36px;
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  border-radius: 12px;
  background: var(--blue-soft);
  color: var(--blue);
}

.report-title {
  flex: 1;
  min-width: 0;
}

.report-title strong {
  display: block;
  font-size: 15px;
  line-height: 21px;
  font-weight: 600;
}

.report-title span {
  display: block;
  margin-top: 1px;
  font-size: 11px;
  color: var(--muted);
}

.report-body {
  margin-top: 16px;
}

.report-body h2,
.daily-plan__heading h2 {
  margin: 0;
  font-size: 14px;
  line-height: 20px;
  font-weight: 650;
}

.report-text {
  margin: 8px 0 0;
  font-size: 14px;
  line-height: 24px;
  color: var(--text);
  white-space: pre-wrap;
}

.daily-plan {
  margin-top: 18px;
}

.daily-plan__heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.daily-plan__heading span {
  color: var(--blue);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.daily-plan__table-wrap {
  overflow-x: auto;
  border: 1px solid var(--blue-soft-2);
  border-radius: 10px;
}

.daily-plan table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.daily-plan thead {
  background: var(--blue-soft);
  color: var(--blue);
}

.daily-plan th,
.daily-plan td {
  padding: 9px 10px;
  text-align: left;
  border-bottom: 1px solid var(--line-2);
}

.daily-plan thead th {
  font-size: 12px;
  font-weight: 600;
}

.daily-plan tbody th {
  width: 54px;
  color: var(--text);
  font-weight: 600;
}

.daily-plan tbody tr:last-child th,
.daily-plan tbody tr:last-child td {
  border-bottom: 0;
}

.daily-plan__minutes {
  color: var(--blue);
  font-weight: 650;
  white-space: nowrap;
}

.plan-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 14px;
  padding: 12px 14px;
  border: 1px dashed var(--blue);
  border-radius: 14px;
  background: var(--blue-soft);
}

.plan-info span {
  display: block;
  font-size: 11px;
  color: var(--muted);
}

.plan-info strong {
  display: block;
  margin-top: 2px;
  font-size: 15px;
  font-weight: 700;
  color: var(--blue);
}

.plan-card .btn-primary {
  flex: 0 0 auto;
}

.report-note {
  margin: 12px 0 0;
  padding-top: 10px;
  border-top: 1px dashed var(--line-2);
  font-size: 12px;
  line-height: 18px;
  color: var(--muted);
}

.report-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}

.report-empty .btn-primary {
  margin: 16px auto 0;
}

.foot {
  margin: 20px 0 0;
  text-align: center;
  font-size: 11px;
  line-height: 17px;
  color: var(--muted);
}
</style>
