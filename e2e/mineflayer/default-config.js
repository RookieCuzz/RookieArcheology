'use strict'

// Focused default-config checks. Only the isolated loopback test server is used.
// Admin commands create fixtures; brushing is sent through real player packets.
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const mineflayer = require('mineflayer')
const { Vec3 } = require('vec3')
const root = path.resolve(__dirname, '../..')
const evidence = path.join(__dirname, 'evidence-defaults')
const hash = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex')
const jarHash = hash(path.join(root, 'build/libs/RookieArcheology-0.2.0.jar'))
const configHash = hash(path.join(root, 'src/main/resources/config.yml'))
if (jarHash !== hash(path.join(root, '.mineflayer-test/server/plugins/RookieArcheology-0.2.0.jar'))) throw new Error('Deployed JAR differs')
if (configHash !== hash(path.join(root, '.mineflayer-test/server/plugins/RookieArcheology/config.yml'))) throw new Error('Runtime config is not the complete default fixture')
fs.mkdirSync(evidence, { recursive: true })
const reportPath = path.join(evidence, 'report.json')
const transcriptPath = path.join(evidence, 'transcript.jsonl')
if (fs.existsSync(reportPath)) {
  const archive = path.join(evidence, 'archive', String(Date.now()))
  fs.mkdirSync(archive, { recursive: true })
  for (const file of [reportPath, transcriptPath]) if (fs.existsSync(file)) fs.renameSync(file, path.join(archive, path.basename(file)))
}
const tag = Date.now().toString(36).slice(-6)
const area = { x: 2048, y: 230, z: 100 }
const report = { started: new Date().toISOString(), tag, jarHash, configHash, area, checks: [], status: 'RUNNING',
  environment: { paper: '1.21.4-232', craftengine: '26.8.1', node: process.version, mineflayer: require('mineflayer/package.json').version },
  visual: 'NOT TESTED: headless packets do not validate rendering' }
const bots = []
const transcript = []
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const ceId = item => item?.components?.find(c => c.type === 'custom_data')?.data?.value?.['craftengine:id']?.value
const first = 'elitefantasy:fish_destroyed_2', second = 'elitefantasy:fish_destroyed_3', shell = 'elitefantasy:fossil_shell_1'
const pools = { fish: [first, second], shell: [shell], riverbank: [first, second, shell], beach: [first, second, shell], mixed: [first, second, shell] }
function save() {
  fs.writeFileSync(reportPath, JSON.stringify(report, null, 2))
  if (transcript.length) fs.appendFileSync(transcriptPath, transcript.splice(0).join('\n') + '\n')
}
function log(event, data) { transcript.push(JSON.stringify({ at: new Date().toISOString(), event, ...data })) }
function check(ok, name, details = {}) {
  report.checks.push({ name, status: ok ? 'PASS' : 'FAIL', details })
  process.stdout.write((ok ? 'PASS ' : 'FAIL ') + name + '\n')
  save()
  if (!ok) throw new Error(name + ': ' + JSON.stringify(details))
}
async function until(fn, label, timeout = 10000) {
  const end = Date.now() + timeout
  while (Date.now() < end) { const value = fn(); if (value) return value; await sleep(80) }
  throw new Error('Timeout: ' + label)
}
async function connect(username) {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25570, version: '1.21.4', auth: 'offline', username, checkTimeoutInterval: 60000 })
  bots.push(bot); bot.messages = []
  bot.on('resourcePack', () => { bot.acceptResourcePack(); log('headless-resourcepack-ack', { player: username, visualValidation: false }) })
  bot.on('messagestr', message => { bot.messages.push(message); log('chat', { player: username, message }) })
  bot.on('error', error => log('error', { player: username, message: error.message }))
  bot.on('kicked', reason => log('kicked', { player: username, reason: String(reason) }))
  const write = bot._client.write.bind(bot._client)
  bot._client.write = (name, data) => { if (['use_item', 'block_place', 'block_dig'].includes(name)) log('packet', { player: username, name, data }); return write(name, data) }
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Login timeout: ' + username)), 45000)
    bot.once('spawn', () => { clearTimeout(timer); resolve() })
    bot.once('error', error => { clearTimeout(timer); reject(error) })
  })
  await sleep(600)
  return bot
}
async function cmd(bot, command, wait = 350) {
  const start = bot.messages.length
  log('command', { player: bot.username, command })
  bot.chat(command); await sleep(wait)
  return bot.messages.slice(start)
}
let admin, player
async function at(p) {
  await cmd(admin, '/tp ' + player.username + ' ' + (p.x + .5) + ' ' + p.y + ' ' + (p.z - 2.5) + ' 0 12', 500)
  await until(() => player.blockAt(p), 'site chunk delivered', 30000)
  await player.lookAt(p.offset(.5, .5, .5), true); await sleep(180)
}
async function debug(p) {
  await player.lookAt(p.offset(.5, .5, .5), true); await sleep(180)
  return (await cmd(player, '/ra debug')).join('\n')
}
async function main() {
  admin = await connect('RookieE2E')
  player = await connect('RADef' + tag)
  report.player = player.username
  await cmd(admin, '/op ' + player.username)
  await cmd(admin, '/gamemode creative ' + player.username)
  await at(new Vec3(area.x + 8, area.y + 1, area.z))
  await until(() => player.blockAt(new Vec3(area.x - 2, area.y, area.z - 4)) && player.blockAt(new Vec3(area.x + 22, area.y + 3, area.z + 2)), 'bounded arena chunks', 30000)
  const obstructions = []
  for (let x = area.x - 2; x <= area.x + 22; x++) for (let y = area.y; y <= area.y + 3; y++) for (let z = area.z - 4; z <= area.z + 2; z++) {
    const block = player.blockAt(new Vec3(x, y, z))
    if (!block || !['air', 'cave_air', 'void_air'].includes(block.name)) obstructions.push({ x, y, z, block: block?.name })
  }
  check(obstructions.length === 0, 'fixture area is empty; existing structures are not overwritten', { obstructions: obstructions.slice(0, 5) })
  await cmd(admin, '/fill ' + (area.x - 2) + ' ' + area.y + ' ' + (area.z - 4) + ' ' + (area.x + 22) + ' ' + area.y + ' ' + (area.z + 2) + ' stone_bricks')
  await at(new Vec3(area.x, area.y + 1, area.z))
  await cmd(admin, '/gamemode survival ' + player.username)
  await cmd(admin, '/give ' + player.username + ' minecraft:brush 1')
  await until(() => player.inventory.items().find(item => item.name === 'brush'), 'brush given')
  await player.equip(player.inventory.items().find(item => item.name === 'brush'), 'hand')
  const initialReload = await cmd(player, '/ra reload', 600)
  check(initialReload.some(m => m.includes('RookieArcheology reloaded: 3 large sites')), 'complete annotated defaults load and validate against real CE', { messages: initialReload })
  let index = 0
  for (const [pool, allowed] of Object.entries(pools)) {
    const p = new Vec3(area.x + index * 4, area.y + 1, area.z)
    const material = index % 2 ? 'suspicious_gravel' : 'suspicious_sand'
    const remaining = index % 2 ? 'gravel' : 'sand'
    const site = 'defaults_' + tag + '_' + pool
    await cmd(admin, '/setblock ' + p.x + ' ' + p.y + ' ' + p.z + ' ' + material)
    await at(p)
    const created = await cmd(player, '/ra site create ' + site + ' ' + pool, 500)
    const before = await debug(p)
    const selected = before.match(/Item: (\S+)/)?.[1], generation = before.match(/Generation: (\S+)/)?.[1]
    check(before.includes('Native: ' + site) && before.includes('Pool: ' + pool), pool + ' registers using its default ID', { created, before })
    check(allowed.includes(selected) && !!generation, pool + ' buries one of its configured CE items', { selected, generation })
    const reload = await cmd(player, '/ra reload', 500)
    const after = await debug(p)
    check(reload.some(m => m.includes('RookieArcheology reloaded')) && after.includes(selected) && after.includes(generation), pool + ' reload retains the exact buried item and generation')
    const damage = player.inventory.items().find(item => item.name === 'brush').durabilityUsed
    await player.activateBlock(player.blockAt(p), new Vec3(0, 0, -1), new Vec3(.5, .5, 0))
    await until(() => player.blockAt(p)?.name === remaining, 'real right-button brushing completes ' + pool, 18000)
    player.deactivateItem(); await sleep(450)
    check(player.blockAt(p).name === remaining, pool + ' real brushing leaves vanilla ' + remaining)
    const drops = Object.values(player.entities).filter(e => e.name === 'item' && e.position.distanceTo(p.offset(.5, .5, .5)) < 3).map(e => {
      const raw = e.metadata?.find(v => v && typeof v === 'object' && Number.isInteger(v.itemId))
      return { ce: ceId(raw), count: raw?.itemCount }
    })
    check(drops.length === 1 && drops[0].ce === selected && drops[0].count === 1, pool + ' produces exactly the saved single CE drop', { drops })
    check(player.inventory.items().find(item => item.name === 'brush').durabilityUsed === damage + 1, pool + ' successful vanilla brushing consumes one durability')
    await cmd(admin, '/tp ' + player.username + ' ' + (p.x + .5) + ' ' + p.y + ' ' + (p.z + .5), 900)
    await at(p)
    if (pool === 'mixed') {
      const reset = await cmd(player, '/ra site reset ' + site, 700)
      const resetInfo = await debug(p)
      const newGeneration = resetInfo.match(/Generation: (\S+)/)?.[1]
      check(player.blockAt(p).name === material && newGeneration && newGeneration !== generation && allowed.includes(resetInfo.match(/Item: (\S+)/)?.[1]), 'mixed pool manual reset creates a fresh valid buried selection', { reset, resetInfo })
    }
    const removed = await cmd(player, '/ra site remove ' + site, 700)
    check(removed.some(m => m.includes('解除完成：1') && m.includes('跳过：0')), pool + ' test registration is removed after verification', { removed })
    index++
  }
  report.status = 'PASS'
}
main().catch(error => { report.status = 'FAIL'; report.error = error.stack; process.stderr.write(error.stack + '\n'); process.exitCode = 1 }).finally(async () => {
  report.finished = new Date().toISOString()
  save()
  for (const bot of bots) { try { bot.deactivateItem(); bot.quit() } catch {} }
  await sleep(250)
})
