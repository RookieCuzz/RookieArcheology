'use strict'

// Only connects to the explicitly isolated loopback test server. World setup uses
// admin commands; gameplay assertions use real player packets and read-only SQL.
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const { DatabaseSync } = require('node:sqlite')
const mineflayer = require('mineflayer')
const { Vec3 } = require('vec3')
const phase = process.argv[2] || 'native'
const root = path.resolve(__dirname, '../..')
const evidence = path.join(__dirname, 'evidence-v2')
fs.mkdirSync(evidence, { recursive: true })
const stateFile = path.join(evidence, 'fixtures.json')
const reportFile = path.join(evidence, 'report.json')
const sha = p => crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex')
const jarHash = sha(path.join(root, 'build/libs/RookieArcheology-0.2.0.jar'))
const deployedHash = sha(path.join(root, '.mineflayer-test/server/plugins/RookieArcheology-0.2.0.jar'))
if (jarHash !== deployedHash) throw new Error('Source and deployed JARs differ')
const fresh = !fs.existsSync(stateFile) || process.argv.includes('--new')
const tag = Date.now().toString(36).slice(-6)
const previousBase = fs.existsSync(stateFile) ? JSON.parse(fs.readFileSync(stateFile)).base : 0
const state = fresh ? { tag, base: previousBase >= 512 && previousBase < 20000 ? previousBase + 192 : 512, y: 200, z: 30, names: [`RA2A${tag}`, `RA2B${tag}`], jarHash } : JSON.parse(fs.readFileSync(stateFile))
const report = fresh || !fs.existsSync(reportFile) ? {
  version: '0.2.0', started: new Date().toISOString(), environment: { paper: '1.21.4-232', craftengine: '26.8.1', mineflayer: require('mineflayer/package.json').version, node: process.version },
  jarHash, checks: [], phases: {}, visual: 'PENDING: real graphical Minecraft client required'
} : JSON.parse(fs.readFileSync(reportFile))
if (fresh && fs.existsSync(reportFile)) {
  const archive = path.join(evidence, 'archive', `${Date.now()}-preflight`)
  fs.mkdirSync(archive, { recursive: true })
  for (const name of ['fixtures.json', 'report.json', 'transcript.jsonl']) {
    const source = path.join(evidence, name)
    if (fs.existsSync(source)) fs.renameSync(source, path.join(archive, name))
  }
}
if (state.jarHash !== jarHash) throw new Error('JAR changed; begin a fresh --new run (do not reuse old passes)')
const transcript = []
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
let db, admin, a, b
let bots = []
const id = s => s.includes(':') ? s : `elitefantasy:${s}`
const cid = item => item?.components?.find(c => c.type === 'custom_data')?.data?.value?.['craftengine:id']?.value || null
const itemId = item => cid(item) || (item?.name ? `minecraft:${item.name}` : null)
const pos = offset => new Vec3(state.base + offset, state.y, state.z)
const center = p => p.offset(.5, .5, .5)
const sql = (query, ...args) => db.prepare(query).all(...args)
const scalar = (query, ...args) => Object.values(sql(query, ...args)[0] || {})[0]
const record = (kind, key) => { const raw = scalar('SELECT data FROM records WHERE kind=? AND id=?', kind, key); return raw ? JSON.parse(raw) : null }
const inventoryCount = (bot, key) => bot.inventory.items().filter(i => itemId(i) === id(key)).reduce((n, i) => n + i.count, 0)
const invItem = (bot, key) => bot.inventory.items().find(i => itemId(i) === id(key))
const progressCount = bot => Number(scalar('SELECT count(*) FROM events WHERE player=?', bot.uuid))
function emit(event, data = {}) { const row = { at: new Date().toISOString(), phase, event, ...data }; transcript.push(JSON.stringify(row)); if (!['chat', 'packet', 'cursor-sync'].includes(event)) process.stdout.write(`${event} ${data.name || data.message || ''}\n`) }
function save() { fs.writeFileSync(stateFile, JSON.stringify(state, null, 2)); fs.writeFileSync(reportFile, JSON.stringify(report, null, 2)); if (transcript.length) fs.appendFileSync(path.join(evidence, 'transcript.jsonl'), transcript.splice(0).join('\n') + '\n') }
function check(ok, name, details = {}) { report.checks.push({ phase, name, status: ok ? 'PASS' : 'FAIL', jarHash, details }); emit(ok ? 'PASS' : 'FAIL', { name, details }); save(); if (!ok) throw new Error(`${name}: ${JSON.stringify(details)}`) }
async function until(fn, description, timeout = 6000) { const stop = Date.now() + timeout; while (Date.now() < stop) { const r = fn(); if (r) return r; await sleep(50) } throw new Error(`Timeout: ${description}`) }
async function connect(name) {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25570, version: '1.21.4', username: name, auth: 'offline', checkTimeoutInterval: 60000 })
  bots.push(bot); bot.messages = []
  bot.on('resourcePack', () => {
    // Headless protocol acknowledgement only. Mineflayer has no renderer; this
    // must never be treated as proof that textures/models rendered correctly.
    bot.acceptResourcePack()
    emit('headless-resourcepack-ack', { player: name, visualValidation: false })
  })
  bot.on('messagestr', message => { bot.messages.push(message); emit('chat', { player: name, message }) })
  bot.on('error', error => emit('bot-error', { player: name, message: error.message }))
  bot.on('kicked', reason => emit('kicked', { player: name, message: String(reason) }))
  bot.on('end', () => { bot.e2eEnded = true })
  const write = bot._client.write.bind(bot._client)
  bot._client.write = (name, data) => { if (['use_entity', 'block_place', 'use_item', 'block_dig', 'window_click'].includes(name)) emit('packet', { player: bot.username, name, data }); return write(name, data) }
  // Mineflayer 4.38.0 ignores this 1.21.4 server cursor-sync packet. Mirror only
  // authoritative incoming state; otherwise cancelled clicks look like ghosts.
  bot._client.on('set_cursor_item', packet => {
    const Item = require('prismarine-item')(bot.registry)
    const cursor = Item.fromNotch(packet.contents)
    if (bot.currentWindow) bot.currentWindow.selectedItem = cursor
    bot.inventory.selectedItem = cursor
    emit('cursor-sync', { player: name, item: cursor ? { id: itemId(cursor), count: cursor.count } : null })
  })
  bot._client.on('window_items', packet => {
    if (packet.stateId !== undefined) bot.menuState = packet.stateId
    if (packet.carriedItem === undefined) return
    const Item = require('prismarine-item')(bot.registry)
    const window = packet.windowId === 0 ? bot.inventory : bot.currentWindow
    if (window?.id === packet.windowId) window.selectedItem = Item.fromNotch(packet.carriedItem)
  })
  bot._client.on('set_slot', packet => { if (packet.stateId !== undefined) bot.menuState = packet.stateId })
  await new Promise((resolve, reject) => { bot.once('spawn', resolve); bot.once('error', reject); setTimeout(() => reject(new Error(`Login timeout: ${name}`)), 30000).unref() })
  await sleep(650)
  bot.uuid = bot.player?.uuid || bot._client.uuid
  if (typeof bot.uuid !== 'string') throw new Error('Missing authenticated player UUID')
  return bot
}
async function cmd(bot, command, delay = 250) { const start = bot.messages.length; bot.chat(command); await sleep(delay); return bot.messages.slice(start) }
async function teleport(bot, p, diagonal = false) { await cmd(admin, `/tp ${bot.username} ${p.x + .5} ${p.y} ${p.z - 2.5} ${diagonal ? -45 : 0} 12`, 450); await until(() => bot.entity.position.distanceTo(p.offset(.5, 0, -2.5)) < .8, 'teleport applied'); await until(() => bot.blockAt(p), 'target chunk received', 30000); await bot.lookAt(center(p), true); await sleep(150) }
async function look(bot, p) { await bot.lookAt(center(p), true); await sleep(170) }
async function clear(bot) { if (bot.currentWindow) bot.closeWindow(bot.currentWindow); await cmd(admin, `/clear ${bot.username}`, 350) }
async function give(bot, key, amount = 1) { if (key.startsWith('minecraft:')) await cmd(admin, `/give ${bot.username} ${key} ${amount}`, 350); else await cmd(admin, `/ce item give ${bot.username} ${id(key)} ${amount}`, 400); await until(() => inventoryCount(bot, key) >= amount, `give ${key}`) }
async function equip(bot, key) { if (!invItem(bot, key)) await give(bot, key); await bot.equip(invItem(bot, key), 'hand'); await sleep(180); check(itemId(bot.heldItem) === id(key), `held item ${bot.username} ${key}`) }
async function block(p, material) { await cmd(admin, `/setblock ${p.x} ${p.y} ${p.z} ${material}`, 250) }
async function debug(bot, p) { await look(bot, p); return (await cmd(bot, '/ra debug', 250)).join('\n') }
async function nativeCreate(bot, offset, pool, material = 'suspicious_sand', suffix = pool) {
  const p = pos(offset); const name = `${state.tag}_${suffix}`
  await block(p, material); await teleport(bot, p); const messages = await cmd(bot, `/ra site create ${name} ${pool}`, 350)
  const info = await debug(bot, p)
  check(info.includes(`Native: ${name}`), `register native ${suffix}`, { messages, info })
  const item = info.match(/Item: (\S+)/)?.[1]; const generation = info.match(/Generation: (\S+)/)?.[1]
  check(!!item && !!generation, `preburied native CE item ${suffix}`, { item, generation })
  return { p, name, item, generation, material }
}
async function brush(bot, p, ms = 6200) {
  await look(bot, p); const target = bot.blockAt(p)
  await bot.activateBlock(target, new Vec3(0, 0, -1), new Vec3(.5, .5, 0))
  await sleep(ms); bot.deactivateItem(); await sleep(450)
}
function nearby(bot, p, radius = 1.9) { return Object.values(bot.entities).filter(e => e.position && Math.hypot(e.position.x - p.x - .5, e.position.z - p.z - .5) < radius && Math.abs(e.position.y - p.y) < 3) }
function rawItem(e) { return e.metadata?.find(v => v && typeof v === 'object' && Number.isInteger(v.itemId)) }
function drops(bot, p) { return nearby(bot, p, 3).filter(e => e.name === 'item').map(e => ({ entityId: e.id, ce: cid(rawItem(e)), count: rawItem(e)?.itemCount, type: bot.registry.items[rawItem(e)?.itemId]?.name })) }
async function collect(bot, p) { await cmd(admin, `/tp ${bot.username} ${p.x + .5} ${p.y} ${p.z + .5}`, 800); await sleep(550) }
async function nativeTests() {
  await clear(a)
  const fish = await nativeCreate(a, 5, 'fish', 'suspicious_sand', 'native_fish')
  await equip(a, 'minecraft:brush'); const before = progressCount(a)
  await brush(a, fish.p, 1250)
  const dusted = a.blockAt(fish.p).getProperties().dusted
  check(a.blockAt(fish.p).name === 'suspicious_sand' && dusted > 0, 'real continuous vanilla brush advances dusted', { dusted })
  const pausedInfo = await debug(a, fish.p)
  await until(() => Number(a.blockAt(fish.p).getProperties().dusted) === 0, 'vanilla brush progress decays', 12000)
  check(Number(a.blockAt(fish.p).getProperties().dusted) === 0, 'vanilla partial brushing decays after release', { properties: a.blockAt(fish.p).getProperties() })
  await cmd(a, '/ra reload', 400)
  const reloadInfo = await debug(a, fish.p)
  check(reloadInfo.includes(fish.item) && reloadInfo.includes(fish.generation), 'partial brush/reload never rerolls buried item', { pausedInfo, reloadInfo })
  await brush(a, fish.p)
  check(a.blockAt(fish.p).name === 'sand', 'native fish excavation leaves real sand')
  const found = drops(a, fish.p)
  check(found.filter(d => d.ce === fish.item).reduce((n, d) => n + d.count, 0) === 1, 'vanilla excavation emits exactly one CE item', { found })
  check(invItem(a, 'minecraft:brush').durabilityUsed === 1, 'vanilla brush pays one durability on completion')
  check(progressCount(a) === before + 1, 'native completion recorded once', { events: sql('SELECT item,action FROM events WHERE player=?', a.uuid) })
  await collect(a, fish.p)
  await teleport(a, fish.p); await block(fish.p, 'diamond_block')
  const refused = await cmd(a, `/ra site reset ${fish.name}`)
  check(a.blockAt(fish.p).name === 'diamond_block', 'reset refuses overwriting another building', { refused })
  await block(fish.p, 'air'); await cmd(a, `/ra site reset ${fish.name}`)
  const resetInfo = await debug(a, fish.p)
  check(a.blockAt(fish.p).name === 'suspicious_sand' && !resetInfo.includes(fish.generation), 'reset accepts air and chooses a new saved generation')
  state.nativeRestart = { ...fish, p: [fish.p.x, fish.p.y, fish.p.z], item: resetInfo.match(/Item: (\S+)/)?.[1], generation: resetInfo.match(/Generation: (\S+)/)?.[1] }
  const shell = await nativeCreate(a, 13, 'shell', 'suspicious_gravel', 'native_shell')
  await equip(a, 'big_brush'); const damage = invItem(a, 'big_brush').durabilityUsed
  await brush(a, shell.p)
  check(a.blockAt(shell.p).name === 'gravel', 'CE big brush uses vanilla suspicious gravel')
  check(invItem(a, 'big_brush').durabilityUsed === damage + 1, 'CE big brush native durability once')
  check(drops(a, shell.p).filter(d => d.ce === id('fossil_shell_1')).length === 1, 'shell pool has exactly one correct item')
  await collect(a, shell.p)
  check(sql('SELECT artifact FROM unlocks WHERE player=?', a.uuid).some(r => r.artifact === 'shell_sand'), 'native full shell unlocks personal journal')
  const bone = await nativeCreate(a, 21, 'shell', 'suspicious_sand', 'native_bone')
  await equip(a, 'brush_bone'); await brush(a, bone.p)
  check(a.blockAt(bone.p).name === 'sand' && invItem(a, 'brush_bone').durabilityUsed === 1, 'CE bone brush uses native brushing and durability')
  await collect(a, bone.p)
  const ordinary = pos(29); await block(ordinary, 'suspicious_sand{item:{id:"minecraft:diamond",count:1}}'); await teleport(a, ordinary)
  const count = progressCount(a); await brush(a, ordinary)
  check(a.blockAt(ordinary).name === 'sand' && drops(a, ordinary).some(d => d.type === 'diamond') && progressCount(a) === count, 'unregistered vanilla archaeology unchanged and unrecorded')
  const broken = await nativeCreate(a, 37, 'fish', 'suspicious_sand', 'native_broken')
  await equip(a, 'copper_shovel'); const failures = progressCount(a); await a.dig(a.blockAt(broken.p), true); await sleep(400)
  check(a.blockAt(broken.p).name === 'air' && progressCount(a) === failures && !drops(a, broken.p).some(d => d.ce === broken.item), 'breaking suspicious block is not successful archaeology')
  const falling = await nativeCreate(a, 45, 'fish', 'suspicious_sand', 'native_fall')
  await block(falling.p.offset(0, -1, 0), 'air'); await sleep(1800)
  check(a.blockAt(falling.p).name === 'air' && progressCount(a) === failures, 'falling suspicious block is not successful archaeology')
  await block(falling.p.offset(0, -1, 0), 'stone')
  const exploded = await nativeCreate(a, 49, 'fish', 'suspicious_sand', 'native_explosion')
  await teleport(a, pos(37))
  await cmd(admin, `/summon tnt ${exploded.p.x + .5} ${exploded.p.y} ${exploded.p.z + .5} {Fuse:1s}`, 5000)
  check(a.blockAt(exploded.p).name === 'air' && progressCount(a) === failures, 'TNT-destroyed registered suspicious block is not successful archaeology')
  await cmd(admin, `/fill ${exploded.p.x - 3} ${state.y - 1} ${state.z - 3} ${exploded.p.x + 3} ${state.y - 1} ${state.z + 3} stone`, 400)
  state.nativeCompleteEvents = progressCount(a)
}

async function placeFurniture(bot, key, offset) {
  const p = pos(offset)
  await equip(bot, key)
  await teleport(bot, p)
  await cmd(admin, `/tp ${bot.username} ${p.x - 1.5} ${p.y} ${p.z - 1.5}`, 350)
  const floor = await until(() => bot.blockAt(p.offset(0, -1, 0)), 'placement floor')
  await bot.lookAt(p.offset(.5, 0, .5), true); await sleep(180)
  const inputYaw = (bot.entity.yaw * 180 / Math.PI + 360) % 360
  await bot._genericPlace(floor, new Vec3(0, 1, 0), { forceLook: 'ignore', swingArm: 'right' })
  await until(() => nearby(bot, p).some(e => e.name === 'interaction'), `real item furniture placement ${key}`)
  await sleep(250)
  const visuals = nearby(bot, p).filter(e => e.name === 'item_display').map(e => ({ ce: cid(rawItem(e)), yaw: (e.yaw * 180 / Math.PI + 360) % 360, position: e.position }))
  const model = visuals.find(e => e.ce === id(key))
  if (['dinosaur_fosil_sand_0', 'mob_fosil_sand_1', 'fossil_shell_stone_0'].includes(key))
    check(model && Math.min(model.yaw % 90, 90 - model.yaw % 90) < 1, `four-direction furniture ${key}`, { inputYaw, visuals })
  else check(!!model, `finished/decorative furniture model ${key}`, { inputYaw, visuals })
  await teleport(bot, p)
  const info = await debug(bot, p)
  if (['dinosaur_fosil_sand_0', 'mob_fosil_sand_1', 'fossil_shell_stone_0'].includes(key)) check(info.includes('Instance-v2: true'), `new persistent version mark ${key}`, { info })
  return p
}
async function hit(bot, p, options = {}) {
  const target = nearby(bot, p).find(e => e.name === 'shulker') || nearby(bot, p).find(e => e.name === 'interaction')
  if (!target) throw new Error(`No furniture hit target at ${p}`)
  bot.setControlState('sneak', !!options.sneak)
  await bot.lookAt(target.position.offset(0, .5, 0), true); await sleep(180)
  bot.attack(target, true)
  if (options.double) bot.attack(target, true)
  if (options.switchSlot != null) bot.setQuickBarSlot(options.switchSlot)
  await sleep(options.delay ?? 750)
  bot.setControlState('sneak', false)
}
function remainingFurniture(bot, p) { return nearby(bot, p).filter(e => ['shulker', 'interaction', 'item_display'].includes(e.name)) }
async function largeTests() {
  await cmd(a, '/ra reload', 450)
  await clear(a)
  for (const tool of ['copper_shovel', 'big_brush', 'brush_bone', 'archeology_pickaxe']) await give(a, tool)
  const specs = [
    { key: 'dinosaur_fosil_sand_0', offset: 55, drop: 'dinosaur_fosil_1', tools: ['copper_shovel', 'copper_shovel', 'big_brush', 'brush_bone'], variants: ['ground', 'stage_1', 'stage_2', null] },
    { key: 'mob_fosil_sand_1', offset: 63, drop: 'mob_fosil_1', tools: ['copper_shovel', 'big_brush', 'brush_bone'], variants: ['stage_1', 'stage_2', null] },
    { key: 'fossil_shell_stone_0', offset: 71, drop: 'fossil_shell_2', tools: [...Array(12).fill('archeology_pickaxe'), ...Array(3).fill('big_brush'), 'brush_bone'], variants: [...Array.from({ length: 15 }, (_, i) => `stage_${i + 1}`), null] }
  ]
  for (const spec of specs) {
    const p = await placeFurniture(a, spec.key, spec.offset)
    await equip(a, 'brush_bone')
    const old = invItem(a, 'brush_bone').durabilityUsed
    await hit(a, p)
    check((await debug(a, p)).includes('Variant: ground') && invItem(a, 'brush_bone').durabilityUsed === old, `wrong tool neither advances nor damages ${spec.key}`)
    const before = progressCount(a)
    for (let i = 0; i < spec.tools.length; i++) {
      const tool = spec.tools[i]; await equip(a, tool)
      const damage = invItem(a, tool).durabilityUsed
      await hit(a, p, { double: true })
      check(invItem(a, tool).durabilityUsed === damage + 1, `${spec.key} operation ${i + 1} costs exactly one durability despite double packet`)
      if (spec.variants[i]) {
        const info = await debug(a, p)
        check(info.includes(`Variant: ${spec.variants[i]}`), `${spec.key} operation ${i + 1} expected stage`, { info })
        if (i === 0 && spec.key.startsWith('dinosaur')) check(info.includes('Hits: 1/2'), 'configured per-model operation count is independent of visual stages')
      }
    }
    check(remainingFurniture(a, p).length === 0 && a.blockAt(p).name === 'air', `complete removal has no collider/display/barrier ${spec.key}`)
    check(drops(a, p).filter(d => d.ce === id(spec.drop)).reduce((n, d) => n + d.count, 0) === 1, `one final large-fossil drop ${spec.key}`, { drops: drops(a, p) })
    check(progressCount(a) === before + 1, `large fossil final player credited once ${spec.key}`)
    await collect(a, p)
  }
  const dismantled = await placeFurniture(a, 'mob_fosil_sand_1', 79)
  await equip(a, 'archeology_pickaxe'); const damage = invItem(a, 'archeology_pickaxe').durabilityUsed
  await hit(a, dismantled, { sneak: true })
  check(remainingFurniture(a, dismantled).length === 0 && drops(a, dismantled).some(d => d.type === 'sand') && invItem(a, 'archeology_pickaxe').durabilityUsed === damage, 'sneak wrong tool dismantles to sand without damage')
  const stone = await placeFurniture(a, 'fossil_shell_stone_0', 87)
  await equip(a, 'brush_bone'); await hit(a, stone, { sneak: true })
  check(remainingFurniture(a, stone).length === 0 && drops(a, stone).some(d => d.type === 'stone'), 'unfinished stone dismantles to stone with colliders removed')
  const persist = await placeFurniture(a, 'dinosaur_fosil_sand_0', 95)
  await equip(a, 'copper_shovel')
  const slot = a.quickBarSlot; const safeSlot = (slot + 1) % 9
  const previous = invItem(a, 'copper_shovel').durabilityUsed
  await hit(a, persist, { switchSlot: safeSlot })
  const info = await debug(a, persist)
  check(info.includes('Hits: 0/2') && invItem(a, 'copper_shovel').durabilityUsed === previous, 'switching held slot before deferred action cannot advance for free', { info })
  await equip(a, 'copper_shovel'); await hit(a, persist, { double: true })
  const saved = await debug(a, persist)
  check(saved.includes('Variant: ground') && saved.includes('Hits: 1/2'), 'large fossil partial phase prepared for restart', { saved })
  state.largeRestart = [persist.x, persist.y, persist.z]
  // Both players target the same furniture within one cooldown window.
  await equip(b, 'copper_shovel'); await teleport(b, persist)
  const totalBefore = invItem(a, 'copper_shovel').durabilityUsed + invItem(b, 'copper_shovel').durabilityUsed
  await Promise.all([hit(a, persist, { double: true }), hit(b, persist, { double: true })])
  const totalAfter = invItem(a, 'copper_shovel').durabilityUsed + invItem(b, 'copper_shovel').durabilityUsed
  check(totalAfter - totalBefore === 1 && (await debug(a, persist)).includes('Variant: stage_1'), 'furniture-level cooldown serializes two players')
  // Leave a second dinosaur at within-stage 1/2 for persistence, not just variant.
  const partial = await placeFurniture(a, 'dinosaur_fosil_sand_0', 143)
  await equip(a, 'copper_shovel'); await hit(a, partial)
  state.partialRestart = [partial.x, partial.y, partial.z]
  state.largeEvents = progressCount(a)
}

async function openStation(bot) {
  const p = pos(105); await teleport(bot, p); await equip(bot, 'minecraft:stick')
  await bot.activateBlock(bot.blockAt(p), new Vec3(0, 0, -1), new Vec3(.5, .5, 0))
  await until(() => bot.currentWindow?.inventoryStart === 27, 'real restoration menu opens')
  return bot.currentWindow
}
async function click(bot, slot, button = 0, mode = 0) {
  if (mode >= 5) {
    // prismarine-windows has no doubleClick/drag implementation. Send the real
    // protocol operation and wait for Paper's authoritative state, no local edits.
    const Item = require('prismarine-item')(bot.registry)
    bot._client.write('window_click', { windowId: bot.currentWindow.id, stateId: bot.menuState, slot, mouseButton: button, mode, changedSlots: [], cursorItem: Item.toNotch(bot.currentWindow.selectedItem) })
  } else await bot.clickWindow(slot, button, mode)
  await sleep(220)
}
async function deposit(bot, key, one = false) {
  const window = bot.currentWindow
  const slot = window.slots.findIndex((item, i) => i >= window.inventoryStart && itemId(item) === id(key))
  if (slot < 0) throw new Error(`No GUI player inventory item ${key}`)
  await click(bot, slot, one ? 1 : 0)
}
async function closeMenu(bot) { if (bot.currentWindow) bot.closeWindow(bot.currentWindow); await sleep(450) }
const guiInput = (bot, slot) => itemId(bot.currentWindow?.slots[slot])
const pending = bot => Number(scalar("SELECT count(*) FROM deliveries WHERE player=? AND status='PENDING'", bot.uuid))
async function restoreTests() {
  const p = pos(105); await block(p, 'crafting_table'); await teleport(a, p)
  const stationId = `${state.tag}_station`; await cmd(a, `/ra station add ${stationId}`)
  check((await debug(a, p)).includes(`Station: ${stationId}`), 'register physical restoration table')
  state.station = stationId
  await clear(a); await give(a, 'fish_destroyed_2', 4); await give(a, 'fish_destroyed_3', 1); await give(a, 'brush_bone')
  const before = progressCount(a)
  await openStation(a); await deposit(a, 'fish_destroyed_2', true)
  check(guiInput(a, 10) === id('fish_destroyed_2'), 'real bottom-inventory click deposits a component into escrow')
  await click(a, 22)
  check(guiInput(a, 10) === id('fish_destroyed_2') && !inventoryCount(a, 'fish_clean_2'), 'missing brush cannot consume material or produce output')
  await deposit(a, 'brush_bone')
  check(guiInput(a, 16) === id('fish_clean_2'), 'CE cleaned component appears only as output preview')
  const controls = [
    ['preview-left', 16, 0, 0], ['shift-preview', 16, 0, 1], ['number-key', 16, 0, 2], ['double-click', 16, 0, 6],
    ['shift-input', 10, 0, 1], ['drop-input', 10, 0, 4]
  ]
  for (const [label, slot, button, mode] of controls) {
    await click(a, slot, button, mode)
    check(guiInput(a, 10) === id('fish_destroyed_2') && guiInput(a, 14) === id('brush_bone') && !inventoryCount(a, 'fish_clean_2') && !a.currentWindow.selectedItem, `menu protection ${label}`)
  }
  // A real drag sequence with the empty cursor cannot move the protected preview.
  for (const [slot, button] of [[-999, 0], [16, 1], [10, 1], [-999, 2]]) await click(a, slot, button, 5)
  check(guiInput(a, 10) === id('fish_destroyed_2') && !inventoryCount(a, 'fish_clean_2'), 'drag packets cannot take or duplicate output preview')
  await click(a, 22)
  check(inventoryCount(a, 'fish_clean_2') === 1 && !a.currentWindow.slots[10] && a.currentWindow.slots[14].durabilityUsed === 1, 'cleaning one consumes one part and one bone-brush durability')
  check(!sql('SELECT artifact FROM unlocks WHERE player=?', a.uuid).some(r => r.artifact === 'fish'), 'cleaned fish part alone does not unlock complete fish')
  await deposit(a, 'fish_destroyed_3')
  await cmd(admin, `/give ${a.username} minecraft:cobblestone 2304`, 500)
  const fullDamage = a.currentWindow.slots[14].durabilityUsed
  await click(a, 22)
  check(guiInput(a, 10) === id('fish_destroyed_3') && a.currentWindow.slots[14].durabilityUsed === fullDamage && !inventoryCount(a, 'fish_clean_3'), 'full backpack refuses crafting without consuming inputs or durability')
  await cmd(admin, `/clear ${a.username} minecraft:cobblestone`, 450)
  await Promise.all([a.clickWindow(22, 0, 0), a.clickWindow(22, 0, 0)]); await sleep(450)
  check(inventoryCount(a, 'fish_clean_3') === 1 && a.currentWindow.slots[14].durabilityUsed === 2, 'rapid confirm clicks produce one second component')
  await deposit(a, 'fish_clean_2'); await deposit(a, 'fish_clean_3')
  check(guiInput(a, 16) === id('fish_clean_1'), 'two cleaned parts preview complete fish')
  await click(a, 22)
  check(inventoryCount(a, 'fish_clean_1') === 1 && !inventoryCount(a, 'fish_clean_2') && !inventoryCount(a, 'fish_clean_3') && a.currentWindow.slots[14].durabilityUsed === 2, 'assembly consumes each part once with no tool or adhesive cost')
  check(progressCount(a) === before + 3 && sql('SELECT artifact FROM unlocks WHERE player=?', a.uuid).some(r => r.artifact === 'fish'), 'actual two cleanings and assembly advance journal and full fish')
  await closeMenu(a)
  check(invItem(a, 'brush_bone')?.durabilityUsed === 2 && pending(a) === 0, 'closing menu returns unconsumed brush exactly once')
  await openStation(a); await deposit(a, 'fish_destroyed_2', true); await deposit(a, 'brush_bone')
  const returnedBefore = inventoryCount(a, 'fish_destroyed_2')
  await closeMenu(a)
  check(inventoryCount(a, 'fish_destroyed_2') === returnedBefore + 1 && inventoryCount(a, 'brush_bone') === 1, 'closing unconfirmed menu refunds exactly the held inputs')
  await openStation(a); await deposit(a, 'fish_destroyed_2', true); await deposit(a, 'brush_bone')
  await cmd(admin, `/kill ${a.username}`, 1500)
  await until(() => a.health > 0, 'death auto-respawn', 8000)
  check(pending(a) === 1 && inventoryCount(a, 'brush_bone') === 0, 'death stores menu contents for manual claim, not death drops')
  await cmd(a, '/ra claim all', 450)
  check(pending(a) === 0 && inventoryCount(a, 'brush_bone') === 1, 'death pending items can be claimed exactly once')
  // Trade/give a finished item is deliberately not a gameplay accomplishment.
  await clear(b); await give(b, 'fish_clean_1')
  await cmd(b, '/ra journal'); await closeMenu(b)
  check(progressCount(b) === 0 && !sql('SELECT artifact FROM unlocks WHERE player=?', b.uuid).length, 'acquiring or viewing a traded finished fossil does not unlock rewards')
  await cmd(admin, `/gamemode creative ${b.username}`)
  await give(b, 'fish_destroyed_2'); await give(b, 'brush_bone')
  await openStation(b); await deposit(b, 'fish_destroyed_2'); await deposit(b, 'brush_bone'); await click(b, 22); await closeMenu(b)
  check(inventoryCount(b, 'fish_clean_2') === 1 && progressCount(b) === 0 && invItem(b, 'brush_bone').durabilityUsed === 0, 'creative restoration operates for testing without journal or durability')
  await cmd(admin, `/gamemode survival ${b.username}`)
  await give(b, 'fish_destroyed_3')
  await openStation(b); await deposit(b, 'fish_destroyed_3'); await deposit(b, 'brush_bone'); await click(b, 22); await closeMenu(b)
  check(inventoryCount(b, 'fish_clean_3') === 1 && progressCount(b) === 1, 'bought raw parts permit personally performed downstream cleaning')
  // Disconnect with real escrow contents; leave pending for cross-restart verification.
  await pendingDisconnectTest()
  state.progressBeforeRestart = progressCount(a)
}

async function pendingDisconnectTest() {
  if (!invItem(a, 'fish_destroyed_2')) await give(a, 'fish_destroyed_2')
  if (!invItem(a, 'brush_bone')) await give(a, 'brush_bone')
  await openStation(a); await deposit(a, 'fish_destroyed_2', true); await deposit(a, 'brush_bone')
  // With free slots Paper can legitimately refund during its pre-quit close event.
  // Fill the backpack to force the specified durable pending-item path.
  await cmd(admin, `/give ${a.username} minecraft:cobblestone 2304`, 450)
  const old = a; old.quit('intentional disconnect with restoration escrow'); await sleep(700)
  a = await connect(state.names[0]); await teleport(a, pos(105))
  check(pending(a) === 1 && inventoryCount(a, 'brush_bone') === 0, 'full-backpack disconnect stores one pending refund with no inventory duplicate', { pending: pending(a), brushes: inventoryCount(a, 'brush_bone') })
  await cmd(a, '/ra claim all', 450)
  check(pending(a) === 1 && inventoryCount(a, 'brush_bone') === 0, 'pending claim with full inventory delivers nothing and stays claimable')
  await cmd(admin, `/clear ${a.username} minecraft:cobblestone`, 400)
  state.pendingBeforeRestart = sql("SELECT id FROM deliveries WHERE player=? AND status='PENDING'", a.uuid).map(r => r.id)
}

async function rewardTests() {
  const unlocks = sql('SELECT artifact FROM unlocks WHERE player=? ORDER BY artifact', a.uuid).map(r => r.artifact)
  check(unlocks.length === 5, 'all five complete collections unlocked by actual excavation/assembly', { unlocks })
  const emeraldBefore = inventoryCount(a, 'minecraft:emerald'); const pickBefore = inventoryCount(a, 'archeology_pickaxe')
  await cmd(a, '/ra rewards', 400); await until(() => a.currentWindow, 'reward menu')
  for (let slot = 0; slot < 6; slot++) await click(a, slot)
  const claims = sql('SELECT reward FROM reward_claims WHERE player=? ORDER BY reward', a.uuid).map(r => r.reward)
  check(claims.length === 6 && inventoryCount(a, 'minecraft:emerald') === emeraldBefore + 28 && inventoryCount(a, 'archeology_pickaxe') === pickBefore + 1, 'five first rewards plus collection reward delivered exactly', { claims })
  for (let slot = 0; slot < 6; slot++) await click(a, slot)
  check(inventoryCount(a, 'minecraft:emerald') === emeraldBefore + 28 && Number(scalar('SELECT count(*) FROM reward_claims WHERE player=?', a.uuid)) === 6, 'repeat reward clicks cannot duplicate rewards')
  await closeMenu(a); await cmd(a, '/ra reload'); await cmd(a, '/ra rewards'); await click(a, 0); await closeMenu(a)
  check(inventoryCount(a, 'minecraft:emerald') === emeraldBefore + 28, 'config reload does not reset stable reward claims')
  await cmd(b, '/ra rewards'); await click(b, 0); await closeMenu(b)
  check(inventoryCount(b, 'minecraft:emerald') === 0 && Number(scalar('SELECT count(*) FROM reward_claims WHERE player=?', b.uuid)) === 0, 'traded finished fish and part cleaning do not qualify for full-fish reward')
  state.rewardEmeralds = inventoryCount(a, 'minecraft:emerald')
}

async function openMuseum(bot, museum = state.museum) {
  const p = pos(115); await teleport(bot, p); await equip(bot, 'minecraft:stick')
  await bot.activateBlock(bot.blockAt(p), new Vec3(0, 0, -1), new Vec3(.5, .5, 0))
  await until(() => bot.currentWindow?.inventoryStart === 54, `entrance menu ${museum}`)
}
function museumSnapshot(bot, p = pos(123).offset(0, 1, 0)) {
  const entities = nearby(bot, p)
  return { displays: entities.filter(e => e.name === 'item_display').length, interactions: entities.filter(e => e.name === 'interaction').length, labels: entities.filter(e => e.name === 'text_display').length }
}
async function museumTests() {
  const entrance = pos(115), pedestal = pos(123), museum = `${state.tag}_museum`
  state.museum = museum
  await block(entrance, 'lectern'); await teleport(a, entrance); await cmd(a, `/ra museum create ${museum} 公共测试馆`)
  check((await debug(a, entrance)).includes(`Museum: ${museum}`), 'register physical public-museum lectern')
  await block(pedestal, 'quartz_block'); await teleport(a, pedestal); await cmd(a, `/ra museum exhibit set ${museum} fish`)
  check((await debug(a, pedestal)).includes(`Exhibit: ${museum}:fish`), 'register collection-specific museum pedestal')
  if (!inventoryCount(a, 'fish_clean_1')) await give(a, 'fish_clean_1')
  if (!inventoryCount(b, 'fish_clean_1')) await give(b, 'fish_clean_1')
  const initial = inventoryCount(a, 'fish_clean_1')
  await cmd(a, `/ra museum ${museum}`); await until(() => a.currentWindow, 'remote museum menu')
  await click(a, a.currentWindow.slots.findIndex(i => cid(i) === id('fish_clean_1'))); await closeMenu(a)
  check(inventoryCount(a, 'fish_clean_1') === initial && !sql('SELECT * FROM donations WHERE museum=?', museum).length, 'remote museum view cannot donate or consume item')
  await openMuseum(a); await openMuseum(b)
  const before = inventoryCount(a, 'fish_clean_1') + inventoryCount(b, 'fish_clean_1')
  const progressA = progressCount(a), progressB = progressCount(b)
  const slotA = a.currentWindow.slots.findIndex(i => cid(i) === id('fish_clean_1'))
  const slotB = b.currentWindow.slots.findIndex(i => cid(i) === id('fish_clean_1'))
  await Promise.all([click(a, slotA), click(b, slotB)])
  const donations = sql('SELECT * FROM donations WHERE museum=?', museum)
  check(donations.length === 1 && donations[0].status === 'COMMITTED' && inventoryCount(a, 'fish_clean_1') + inventoryCount(b, 'fish_clean_1') === before - 1, 'two simultaneous donors consume exactly one fossil', { donations })
  check(state.names.includes(donations[0].name) && Number(donations[0].created) > Date.now() - 60000, 'museum stores permanent real contributor and donation timestamp')
  await Promise.all([click(a, slotA), click(b, slotB)])
  check(inventoryCount(a, 'fish_clean_1') + inventoryCount(b, 'fish_clean_1') === before - 1, 'duplicate donation does not consume a second item')
  check(progressCount(a) === progressA && progressCount(b) === progressB && !sql("SELECT 1 FROM unlocks WHERE player=? AND artifact='fish'", b.uuid).length, 'donation itself never advances personal gameplay rewards')
  await closeMenu(a); await closeMenu(b); await teleport(a, pedestal)
  await until(() => museumSnapshot(a).labels === 1 && museumSnapshot(a).interactions === 1, 'dedicated exhibit and donor label')
  const original = museumSnapshot(a)
  const text = nearby(a, pedestal.offset(0, 1, 0)).find(e => e.name === 'text_display')
  check(JSON.stringify(text.metadata).includes(donations[0].name), 'display label contains the saved donor name', { metadata: text.metadata })
  await hit(a, pedestal.offset(0, 1, 0), { sneak: true, double: true })
  check(JSON.stringify(museumSnapshot(a)) === JSON.stringify(original) && !drops(a, pedestal).some(d => d.ce === id('fish_clean_1')), 'museum fossil cannot be dismantled or taken as loot')
  await equip(a, 'minecraft:diamond_pickaxe')
  await a.dig(a.blockAt(pedestal), true); await sleep(450)
  check(a.blockAt(pedestal).name === 'quartz_block', 'registered pedestal resists player breaking')
  await teleport(a, entrance); await a.dig(a.blockAt(entrance), true); await sleep(450)
  check(a.blockAt(entrance).name === 'lectern', 'registered entrance resists player breaking')
  await teleport(a, pos(105)); await a.dig(a.blockAt(pos(105)), true); await sleep(450)
  check(a.blockAt(pos(105)).name === 'crafting_table', 'registered restoration table resists player breaking')
  await cmd(a, `/ra museum disable ${museum}`, 500); await teleport(a, pedestal)
  check(museumSnapshot(a).displays === 0 && museumSnapshot(a).labels === 0 && sql('SELECT * FROM donations WHERE museum=?', museum).length === 1, 'disable removes only displays and keeps donation history')
  await cmd(a, `/ra museum enable ${museum}`, 500)
  await until(() => museumSnapshot(a).interactions === 1, 'enable restores exhibit')
  check(JSON.stringify(museumSnapshot(a)) === JSON.stringify(original), 're-enable restores one exhibit without duplication')
  // Simulate external removal of the exact RA-owned anchor. No nearby entities are killed.
  const selector = `@e[type=minecraft:item_display,nbt={BukkitValues:{"rookiearcheology:museum_exhibit":"${museum}:fish"}}]`
  await cmd(admin, `/kill ${selector}`, 500)
  await until(() => museumSnapshot(a).interactions === 1 && museumSnapshot(a).labels === 1, 'periodic missing-exhibit recovery', 9000)
  await sleep(5500)
  check(JSON.stringify(museumSnapshot(a)) === JSON.stringify(original), 'missing display is repaired once with no duplicate labels or furniture')
  state.museumSnapshot = original; state.donation = donations[0]
  const second = pos(131); await block(second, 'lectern'); await teleport(a, second)
  await cmd(a, `/ra museum create ${museum}_second 第二公共馆`)
  check(Number(scalar("SELECT count(*) FROM records WHERE kind='museum' AND id LIKE ?", museum + '%')) === 2, 'multiple independent public museums can be registered')
}

const legacyIds = ['fish_destroyed_sand_1', 'fish_destroyed_sand_6', 'fossil_shell_sand_0', 'dinosaur_fosil_sand_0', 'mob_fosil_sand_1', 'fossil_shell_stone_0', 'fish_destroyed_2', 'fish_destroyed_3']
async function summonLegacy(key, p, label, version = 0) {
  const tags = { Tags: [label], BukkitValues: { 'craftengine:furniture_id': id(key), 'rookiearcheology:instance_version': version } }
  const reply = await cmd(admin, `/summon minecraft:item_display ${p.x + .5} ${p.y} ${p.z + .5} ${JSON.stringify(tags)}`, 300)
  check(reply.some(m => m.includes('Summoned')), `legacy fixture ${label} summoned`, { reply })
}
async function legacyTests() {
  const p = pos(139)
  // Exact known fixtures in the existing loaded scene; never delete by proximity.
  for (let i = 0; i < legacyIds.length; i++) await summonLegacy(legacyIds[i], p.offset(0, 0, 3), `ra2old_${state.tag}_${i}`)
  await block(p.offset(1, 0, 3), 'barrier')
  const finish = await placeFurniture(a, 'fish_clean_1', 135)
  const decor = await placeFurniture(a, 'big_lantern_off', 151)
  const far = pos(4096)
  const start = admin.messages.length
  await cmd(admin, `/forceload add ${far.x} ${far.z}`, 300)
  await until(() => admin.messages.slice(start).some(m => /force load|already marked|already forced|No chunks were/.test(m)), 'unloaded legacy fixture chunk creation', 60000)
  await summonLegacy('fish_destroyed_3', far, `ra2far_${state.tag}`)
  await cmd(admin, '/save-all flush', 800)
  await cmd(admin, `/forceload remove ${far.x} ${far.z}`, 350)
  let unloaded = false
  for (let i = 0; i < 35; i++) {
    const replies = await cmd(admin, `/execute unless loaded ${far.x} ${far.y} ${far.z} run say RA2_UNLOADED_${state.tag}`, 500)
    if (replies.some(m => m.includes(`RA2_UNLOADED_${state.tag}`))) { unloaded = true; break }
    await sleep(500)
  }
  check(unloaded, 'legacy fixture is actually in an unloaded saved entity chunk before purge')
  const beforeDropped = drops(a, p).length
  await cmd(a, '/ra legacy purge world', 600)
  let last
  for (let i = 0; i < 480; i++) {
    last = (await cmd(a, '/ra legacy status', 300)).join('\n')
    if (last.includes('running=false')) break
    if (i % 10 === 0) { emit('legacy-progress', { message: last }); save() }
    await sleep(700)
  }
  check(last?.includes('running=false') && last.includes('failures=0') && Number(last.match(/removed=(\d+)/)?.[1]) >= 9, 'full legacy purge completes loaded and unloaded fixtures without failure', { last })
  const log = fs.readFileSync(path.join(root, '.mineflayer-test/server/logs/latest.log'), 'utf8')
  for (const key of legacyIds) check(log.includes(`LEGACY_PURGE removed id=${id(key)}`), `legacy whitelist audit contains ${key}`)
  for (let i = 0; i < legacyIds.length; i++) {
    const answer = await cmd(admin, `/execute unless entity @e[tag=ra2old_${state.tag}_${i}] run say RA2_REMOVED_${state.tag}_${i}`)
    check(answer.some(m => m.includes(`RA2_REMOVED_${state.tag}_${i}`)), `this run's exact legacy fixture removed ${legacyIds[i]}`)
  }
  check(log.includes(`xyz=${far.x + .5},${far.y}.0,${far.z + .5}`), 'audit confirms removal at the formerly unloaded chunk coordinates')
  const gone = await cmd(admin, `/execute unless entity @e[tag=ra2far_${state.tag}] run say RA2_FAR_REMOVED_${state.tag}`)
  check(gone.some(m => m.includes(`RA2_FAR_REMOVED_${state.tag}`)), 'previously unloaded legacy anchor is removed after indexed purge')
  await teleport(a, p)
  check(a.blockAt(p.offset(1, 0, 3)).name === 'barrier' && remainingFurniture(a, p.offset(0, 0, 3)).length === 0 && drops(a, p.offset(0, 0, 3)).length === 0, 'legacy purge removes owned colliders without drops and preserves an unrelated adjacent barrier')
  await teleport(a, new Vec3(...state.partialRestart))
  const partial = await debug(a, new Vec3(...state.partialRestart))
  check(partial.includes('Instance-v2: true') && partial.includes('Hits: 1/2'), 'new same-ID v2 instance and in-stage progress survive legacy purge', { partial })
  await teleport(a, finish)
  check((await debug(a, finish)).includes('Furniture: elitefantasy:fish_clean_1'), 'completed fossil furniture is not in legacy cleanup scope')
  await teleport(a, decor)
  check((await debug(a, decor)).includes('Furniture: elitefantasy:big_lantern_off'), 'neighboring decoration is not deleted by legacy cleanup')
  // Toggle is still a real right-click interaction, not a debug variant mutation.
  const interaction = nearby(a, decor).find(e => e.name === 'interaction')
  await a.lookAt(interaction.position.offset(0, .5, 0), true); await sleep(150)
  await a.activateEntityAt(interaction, interaction.position.offset(0, .5, 0)); await sleep(500)
  check((await debug(a, decor)).includes('Variant: lit'), 'existing lantern right-click toggle remains functional')
  state.legacyStatus = last
  state.legacyAudit = log.split(/\r?\n/).filter(line => line.includes('LEGACY_PURGE removed'))
  state.preservedDecor = [decor.x, decor.y, decor.z]
}

async function restartCheck() {
  const native = state.nativeRestart; const p = new Vec3(...native.p)
  await teleport(a, p); const info = await debug(a, p)
  check(a.blockAt(p).name === native.material && info.includes(native.generation) && info.includes(native.item), 'restart keeps the exact buried CE item and generation, no reroll', { info })
  const partial = new Vec3(...state.partialRestart); await teleport(a, partial)
  const partialInfo = await debug(a, partial)
  check(partialInfo.includes('Variant: ground') && partialInfo.includes('Hits: 1/2') && partialInfo.includes('Instance-v2: true'), 'CE variant and PDC within-stage progress survive restart', { partialInfo })
  const variant = new Vec3(...state.largeRestart); await teleport(a, variant)
  check((await debug(a, variant)).includes('Variant: stage_1'), 'advanced large-fossil variant survives restart')
  check(Number(scalar('SELECT count(*) FROM unlocks WHERE player=?', a.uuid)) === 5 && Number(scalar('SELECT count(*) FROM reward_claims WHERE player=?', a.uuid)) === 6, 'journal and one-time reward claims persist through restart')
  check(progressCount(a) === state.progressBeforeRestart, 'all component excavation/cleaning/assembly event counts persist through restart')
  check(state.pendingBeforeRestart.every(p => sql("SELECT 1 FROM deliveries WHERE id=? AND status='PENDING'", p).length), 'disconnected escrow refund survives server restart')
  await cmd(a, '/ra claim all', 450)
  check(state.pendingBeforeRestart.every(p => sql("SELECT 1 FROM deliveries WHERE id=? AND status='DELIVERED'", p).length) && inventoryCount(a, 'brush_bone') === 1, 'pending restoration input delivered exactly once after restart')
  const count = inventoryCount(a, 'brush_bone'); await cmd(a, '/ra claim all')
  check(inventoryCount(a, 'brush_bone') === count, 'repeating pending claim after restart cannot duplicate brush')
  await cmd(a, '/ra rewards'); for (let i = 0; i < 6; i++) await click(a, i); await closeMenu(a)
  check(inventoryCount(a, 'minecraft:emerald') === state.rewardEmeralds, 'restarting and re-clicking all rewards never grants duplicates')
  await teleport(a, pos(123)); await until(() => museumSnapshot(a).labels === 1, 'museum restored on restart', 8000)
  check(JSON.stringify(museumSnapshot(a)) === JSON.stringify(state.museumSnapshot), 'museum restart restores one exhibit and one donor label')
  const donation = sql('SELECT * FROM donations WHERE museum=? AND artifact=?', state.museum, 'fish')[0]
  check(JSON.stringify(donation) === JSON.stringify(state.donation), 'museum contributor and donation history unchanged after restart')
  if (state.shutdownEscrow) {
    await cmd(b, '/ra claim all', 400)
    check(inventoryCount(b, 'fish_destroyed_2') === state.shutdownEscrow.parts && inventoryCount(b, 'brush_bone') === state.shutdownEscrow.brushes, 'server shutdown with an open restoration menu returns all inputs exactly once')
    check(!sql('SELECT session FROM escrows WHERE session=?', state.shutdownEscrow.session).length, 'graceful shutdown leaves no stranded open escrow')
  }
  await teleport(a, partial); await equip(a, 'copper_shovel'); const damage = invItem(a, 'copper_shovel').durabilityUsed
  await hit(a, partial)
  check((await debug(a, partial)).includes('Variant: stage_1') && invItem(a, 'copper_shovel').durabilityUsed === damage + 1, 'one remaining configured hit advances the persisted partial stage')
  await cmd(admin, '/ce reload pack', 600)
  await sleep(1200)
  state.restartVerifiedAt = new Date().toISOString()
}

async function extraTests() {
  await cmd(admin, `/deop ${b.username}`, 350)
  const blocked = await cmd(b, '/ra reload')
  check(blocked.some(m => m.includes('没有管理权限')), 'non-operator cannot run administrator commands', { blocked })
  await cmd(b, '/ra journal'); await until(() => b.currentWindow, 'non-op journal')
  check(b.currentWindow.inventoryStart === 54, 'default use permission permits ordinary player journal'); await closeMenu(b)
  await cmd(admin, `/op ${b.username}`)
  const fence = await placeFurniture(a, 'wood_fence', 63)
  await equip(a, 'minecraft:stick'); await hit(a, fence)
  check(remainingFurniture(a, fence).length === 0 && drops(a, fence).filter(d => d.ce === id('wood_fence')).reduce((n, d) => n + d.count, 0) === 1, 'ordinary decorative furniture still drops its own CE item')
  await collect(a, fence)
  const flashlight = await placeFurniture(a, 'small_flashlight_off', 71)
  for (const variant of ['lit', 'ground']) {
    const target = nearby(a, flashlight).find(e => e.name === 'interaction')
    await a.lookAt(target.position.offset(0, .5, 0), true); await sleep(150)
    await a.activateEntityAt(target, target.position.offset(0, .5, 0)); await sleep(500)
    check((await debug(a, flashlight)).includes(`Variant: ${variant}`), `small flashlight real right click toggles to ${variant}`)
  }
  const site = await nativeCreate(a, 87, 'shell', 'suspicious_sand', 'partial_reset')
  await equip(a, 'minecraft:brush'); await brush(a, site.p, 3200)
  check(a.blockAt(site.p).name === 'suspicious_sand' && Number(a.blockAt(site.p).getProperties().dusted) > 0, 'partial-reset fixture has real native brush progress')
  await cmd(a, `/ra site reset ${site.name}`, 450)
  check(Number(a.blockAt(site.p).getProperties().dusted) === 0, 'reset already-suspicious block clears visible progress')
  await brush(a, site.p, 2100)
  check(a.blockAt(site.p).name === 'suspicious_sand', 'reset also clears the hidden vanilla brush counter')
  await cmd(a, `/ra site remove ${site.name}`, 450)
  check(a.blockAt(site.p).name === 'sand' && !record('site', site.name), 'remove unregisters native point and clears buried item')
  await block(site.p, 'air')
  for (const [key, offset] of [['dinosaur_fosil_sand_0', 55], ['mob_fosil_sand_1', 79], ['fossil_shell_stone_0', 87]]) {
    const p = await placeFurniture(a, key, offset)
    const entities = nearby(a, p)
    const visual = entities.find(e => e.name === 'item_display' && cid(rawItem(e)) === id(key))
    const solid = entities.find(e => e.name === 'shulker'), interaction = entities.find(e => e.name === 'interaction')
    const aligned = visual && solid && interaction && Math.abs(visual.position.x - solid.position.x) < .01 && Math.abs(visual.position.z - solid.position.z) < .01
      && Math.abs(visual.position.y - solid.position.y - .5) < .01 && solid.position.distanceTo(p.offset(.5, 0, .5)) < .01
      && interaction.position.distanceTo(solid.position) < .01
    check(aligned, `packet-space model/collision origins are aligned ${key}`, { visual: visual?.position, collider: solid?.position, interaction: interaction?.position })
    await equip(a, 'minecraft:stick'); await hit(a, p, { sneak: true })
    check(remainingFurniture(a, p).length === 0, `aligned extra specimen fully removes its owned entities ${key}`)
  }
  const removeStation = await cmd(a, `/ra station remove ${state.station}`, 350)
  check(!record('station', state.station), 'station remove unregisters only the physical restoration table', { removeStation })
  await teleport(a, pos(105)); await cmd(a, `/ra station add ${state.station}`, 350)
  check(!!record('station', state.station), 'station can be deliberately registered again')
  const far = pos(4160), farId = `${state.tag}_unloaded_reset`
  const start = admin.messages.length
  await cmd(admin, `/forceload add ${far.x - 1} ${far.z - 4} ${far.x + 1} ${far.z + 1}`, 250)
  await until(() => admin.messages.slice(start).some(m => /force load|already marked|already forced|No chunks were/.test(m)), 'far reset fixture force-load acknowledgement', 60000)
  await cmd(admin, `/fill ${far.x - 1} ${far.y - 1} ${far.z - 4} ${far.x + 1} ${far.y - 1} ${far.z + 1} stone`, 500)
  await block(far, 'suspicious_sand'); await teleport(a, far); await cmd(a, `/ra site create ${farId} shell`, 450)
  const original = await debug(a, far); const generation = original.match(/Generation: (\S+)/)?.[1]
  check(!!generation, 'far native point initially registered before unloading')
  await teleport(a, pos(105)); await cmd(admin, `/forceload remove ${far.x - 1} ${far.z - 4} ${far.x + 1} ${far.z + 1}`, 400)
  let unloaded = false
  for (let i = 0; i < 45; i++) {
    const replies = await cmd(admin, `/execute unless loaded ${far.x} ${far.y} ${far.z} run say RA2_SITE_UNLOADED_${state.tag}`, 400)
    if (replies.some(m => m.includes(`RA2_SITE_UNLOADED_${state.tag}`))) { unloaded = true; break }
    await sleep(600)
  }
  check(unloaded, 'registered ordinary site is really unloaded before remote reset')
  await cmd(a, `/ra site reset ${farId}`, 450)
  await until(() => record('site', farId)?.generation !== generation, 'unloaded native point reset', 12000)
  check(record('site', farId)?.generation !== generation, 'administrator resets an unloaded existing site without standing nearby')
  await cmd(a, `/ra site remove ${farId}`, 500)
  await until(() => !record('site', farId), 'far site unregistered')
}

async function configTests(invalid) {
  const messages = await cmd(a, '/ra reload', 450)
  check(invalid ? messages.some(m => m.includes('Expected finite number')) : messages.some(m => m.includes('RookieArcheology reloaded')), invalid ? 'invalid candidate config is rejected before replacing active config' : 'corrected candidate config reloads successfully', { messages })
  const native = state.nativeRestart; await teleport(a, new Vec3(...native.p))
  const info = await debug(a, new Vec3(...native.p))
  check(info.includes(native.item) && info.includes(native.generation), 'config reload never re-rolls previously buried item', { info })
  await cmd(a, '/ra journal'); await until(() => a.currentWindow, 'journal after reload'); await closeMenu(a)
  check(Number(scalar('SELECT count(*) FROM reward_claims WHERE player=?', a.uuid)) === 6, 'config reload does not reset stable claimed rewards')
}

async function initialize() {
  db = new DatabaseSync(path.join(root, '.mineflayer-test/server/plugins/RookieArcheology/rookie-archeology.db'), { readOnly: true })
  admin = await connect('RookieE2E')
  a = await connect(state.names[0]); b = await connect(state.names[1])
  state.uuids = [a.uuid, b.uuid]
  await cmd(admin, `/op ${a.username}`); await cmd(admin, `/op ${b.username}`)
  await cmd(admin, '/gamerule keepInventory true'); await cmd(admin, '/gamerule doImmediateRespawn true'); await cmd(admin, '/gamerule doDaylightCycle false'); await cmd(admin, '/time set day')
  await cmd(admin, `/gamemode creative ${admin.username}`)
  if (fresh || !state.sceneReady) {
    // Bounded fresh test scene, never a production world or the previous v1 scene.
    const start = admin.messages.length
    await cmd(admin, `/forceload add ${state.base - 5} ${state.z - 6} ${state.base + 155} ${state.z + 6}`, 500)
    await until(() => admin.messages.slice(start).some(m => /force load|already marked|already forced|No chunks were/.test(m)), 'forceload command acknowledged', 60000)
    let messages
    for (let attempt = 0; attempt < 15; attempt++) {
      messages = await cmd(admin, `/fill ${state.base - 5} ${state.y - 1} ${state.z - 6} ${state.base + 155} ${state.y - 1} ${state.z + 6} stone`, 750)
      if (messages.length && !messages.some(m => m.includes('not loaded'))) break
    }
    check(messages.length && !messages.some(m => m.includes('not loaded')), 'bounded test platform chunks loaded', { messages })
    await cmd(admin, `/fill ${state.base - 5} ${state.y} ${state.z - 6} ${state.base + 155} ${state.y + 7} ${state.z + 6} air`, 600)
    state.sceneReady = true
  }
  await cmd(admin, `/gamemode survival ${a.username}`); await cmd(admin, `/gamemode survival ${b.username}`)
  await teleport(a, pos(0)); await teleport(b, pos(3))
  save()
}
async function main() {
  report.phases[phase] = { started: new Date().toISOString(), status: 'RUNNING' }; save()
  await initialize()
  if (phase === 'native' || phase === 'all') await nativeTests()
  if (phase === 'large' || phase === 'all') await largeTests()
  if (phase === 'restore' || phase === 'all') await restoreTests()
  if (phase === 'rewards' || phase === 'all') await rewardTests()
  if (phase === 'pending') await pendingDisconnectTest()
  if (phase === 'museum' || phase === 'all') await museumTests()
  if (phase === 'legacy' || phase === 'all') await legacyTests()
  if (phase === 'restart') await restartCheck()
  if (phase === 'extra') await extraTests()
  if (phase === 'config-invalid' || phase === 'config-valid') await configTests(phase === 'config-invalid')
  if (phase === 'stop') {
    if (!invItem(b, 'fish_destroyed_2')) await give(b, 'fish_destroyed_2')
    if (!invItem(b, 'brush_bone')) await give(b, 'brush_bone')
    const parts = inventoryCount(b, 'fish_destroyed_2'), brushes = inventoryCount(b, 'brush_bone')
    await openStation(b); await deposit(b, 'fish_destroyed_2'); await deposit(b, 'brush_bone')
    state.shutdownEscrow = { parts, brushes, session: scalar("SELECT session FROM escrows WHERE player=? AND status='OPEN'", b.uuid) }
    save(); admin.chat('/stop')
    await until(() => bots.every(bot => bot.e2eEnded), 'server closes clients with escrow menu still open', 60000)
  }
  if (!['native', 'large', 'restore', 'rewards', 'pending', 'museum', 'legacy', 'restart', 'extra', 'config-invalid', 'config-valid', 'stop', 'all'].includes(phase)) throw new Error(`Unimplemented phase ${phase}`)
  report.phases[phase].status = 'PASS'; report.phases[phase].finished = new Date().toISOString(); save()
}
main().catch(error => { report.phases[phase].status = 'FAIL'; report.phases[phase].error = error.stack; emit('ERROR', { message: error.stack }); process.exitCode = 1 }).finally(async () => { save(); for (const bot of bots) { if (phase !== 'stop' && bot.currentWindow) bot.closeWindow(bot.currentWindow); if (!bot.e2eEnded) bot.quit('RA 0.2 test phase finished') } await sleep(600); db?.close() })
