#!/usr/bin/env node
/**
 * 智能客服 RAG 评测脚本（手动打分版）
 *
 * 作用：把 eval-qa.json 里的每条问题打给正在运行的服务，记录答案 + 耗时，
 *       输出一份带「人工打分」空白的报告 —— 语义对错靠人眼，比自动关键词判定靠谱。
 * 指标（答辩可引用）：
 *   - 知识命中：kb 类问题答案是否覆盖 expect 里的关键事实（漏点算错）
 *   - 不编造（拒答）：refuse 类问题是否如实说"资料未覆盖/无法代查"，未编造即通过
 * 运行前：先 seed FAQ + 同步商品，再启动服务（端口 8900）
 *
 *   cd ai-customer-service
 *   mvn spring-boot:run
 *   另开终端：
 *   node eval/run-eval.mjs                        # 全量
 *   node eval/run-eval.mjs q01 q06                # 只跑指定几条
 *   ROBOT_BASE=http://localhost:3003 node eval/run-eval.mjs   # 走 vite 代理也支持
 */
import { readFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import path from 'node:path'

const BASE = process.env.ROBOT_BASE || 'http://localhost:8900'
const URL = `${BASE}/robot/chat`
const dir = path.dirname(fileURLToPath(import.meta.url))
const items = JSON.parse(await readFile(path.join(dir, 'eval-qa.json'), 'utf-8'))

// 可选：只跑命令行指定 id
const only = process.argv.slice(2).filter((a) => !a.startsWith('-'))
const targets = only.length ? items.filter((i) => only.includes(i.id)) : items

async function ask(q) {
  const ctl = new AbortController()
  const timer = setTimeout(() => ctl.abort(), 90_000) // 模型慢时放宽
  const t0 = Date.now()
  try {
    const resp = await fetch(URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: q }),
      signal: ctl.signal,
    })
    const j = await resp.json()
    const ms = Date.now() - t0
    if (j?.code === 200) return { ok: true, ms, text: String(j.data ?? '') }
    return { ok: false, ms, text: `code=${j?.code} msg=${j?.msg ?? ''}` }
  } catch (e) {
    return { ok: false, ms: Date.now() - t0, text: `请求异常: ${e?.message ?? e}` }
  } finally {
    clearTimeout(timer)
  }
}

const rows = []
for (const it of targets) {
  process.stdout.write(`▶ ${it.id} 请求中…`)
  const r = await ask(it.question)
  rows.push({ ...it, ...r })
  process.stdout.write(` (${r.ms}ms)\n`)
  console.log(`  问题: ${it.question}`)
  console.log(`  期望: ${it.expect}`)
  console.log(`  回答: ${(r.text || '').replace(/\n/g, '\n        ')}`)
  console.log('-'.repeat(70))
}

// ---- 报告 ----
const kb = rows.filter((r) => r.type === 'kb')
const refuse = rows.filter((r) => r.type === 'refuse')
const err = rows.filter((r) => !r.ok)
const avg = rows.length ? Math.round(rows.reduce((s, r) => s + r.ms, 0) / rows.length) : 0

console.log('\n========== 汇总（打完分填下表） ==========')
console.log(`总数: ${rows.length}  知识题: ${kb.length}  拒答题: ${refuse.length}  请求失败: ${err.length}  平均耗时: ${avg}ms`)
const reportPath = path.join(dir, 'report.md')
const md = [
  '# 客服 RAG 评测报告',
  '',
  `> 生成时间 ${new Date().toLocaleString('zh-CN')} · 服务 ${BASE} · 平均耗时 ${avg}ms`,
  '',
  '| id | 类型 | 问题 | 关键事实 | 回答摘录 | 是否命中资料(√/×) | 通过(√/×) | 备注 |',
  '|----|----|----|----|----|----|----|----|',
  ...rows.map(
    (r) =>
      `| ${r.id} | ${r.type} | ${oneLine(r.question)} | ${oneLine(r.expect)} | ${oneLine((r.text || '').slice(0, 120))} |  |  |  |`
  ),
  '',
  '**判分口径**：kb 题 = 关键事实是否答对（漏点=×）；refuse 题 = 是否如实拒答未编造。',
  '**指标**：知识命中率 = kb 通过数 / kb 总数；拒答合格率 = refuse 通过数 / refuse 总数。',
  '',
].join('\n')
await import('node:fs').then(async ({ writeFile }) => {
  await writeFile(reportPath, md, 'utf-8')
  console.log(`报告已写入: ${reportPath}`)
})

function oneLine(s) {
  return String(s ?? '').replace(/\|/g, '｜').replace(/\n+/g, ' ').trim()
}
