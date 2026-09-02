'use strict'

const crypto = require('crypto')
const fs = require('fs')
const path = require('path')
const mineflayer = require('mineflayer')
const { Vec3 } = require('vec3')

const phase = process.argv[2]
if (!['rotation', 'phase1', 'phase2'].includes(phase)) {
  throw new Error('Usage: node e2e.js <rotation|phase1|phase2>')
}

const username = 'RookieE2E'
let anchor = new Vec3(0.5, 101, 3.5)
let anchorIndex = -1
const evidenceDirectory = path.join(__dirname, 'evidence')
const reportPath = path.join(evidenceDirectory, phase === 'rotation' ? 'mineflayer-rotation-report.json' : 'mineflayer-e2e-report.json')
const transcriptPath = path.join(evidenceDirectory, phase === 'rotation' ? 'mineflayer-rotation-transcript.log' : 'mineflayer-e2e-transcript.log')
const projectRoot = path.resolve(__dirname, '..', '..')
const pluginJar = path.join(projectRoot, 'build', 'libs', 'RookieArcheology-0.1.3.jar')
const sleep = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds))

fs.mkdirSync(evidenceDirectory, { recursive: true })

const report = phase === 'phase2' && fs.existsSync(reportPath)
  ? JSON.parse(fs.readFileSync(reportPath, 'utf8'))
  : {
      schema: 1,
      startedAt: new Date().toISOString(),
      status: 'RUNNING',
      environment: {
        minecraft: '1.21.4',
        paper: '1.21.4 build 232',
        craftEngine: '26.8.1',
        rookieArcheology: '0.1.3',
        mineflayer: require('mineflayer/package.json').version,
        node: process.version,
        username,
        pluginSha256: sha256(pluginJar)
      },
      phases: {},
      tests: []
    }

const phaseEvidence = {
  startedAt: new Date().toISOString(),
  status: 'RUNNING',
  assertions: [],
  chat: []
}
report.phases[phase] = phaseEvidence

let bot
let transcript = []

function sha256 (file) {
  return crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex').toUpperCase()
}

function emit (event, details = {}) {
  const line = JSON.stringify({ at: new Date().toISOString(), phase, event, ...details })
  transcript.push(line)
  if (event === 'assertion') {
    process.stdout.write(`[${details.status}] ${details.name}\n`)
  } else if (event !== 'chat') {
    process.stdout.write(`${event}${details.status ? ` ${details.status}` : ''}${details.name ? ` ${details.name}` : ''}\n`)
  }
}

function saveEvidence () {
  fs.writeFileSync(reportPath, `${JSON.stringify(report, null, 2)}\n`)
  fs.appendFileSync(transcriptPath, `${transcript.join('\n')}\n`)
  transcript = []
}

function assertEvidence (condition, name, details = {}) {
  const assertion = { name, status: condition ? 'PASS' : 'FAIL', details }
  phaseEvidence.assertions.push(assertion)
  emit('assertion', assertion)
  if (!condition) {
    throw new Error(`${name} failed: ${JSON.stringify(details)}`)
  }
}

function testPassed (name, details = {}) {
  const result = { name, phase, status: 'PASS', details }
  report.tests.push(result)
  emit('test', result)
}

async function waitFor (predicate, description, timeoutMilliseconds = 5000, intervalMilliseconds = 50) {
  const deadline = Date.now() + timeoutMilliseconds
  while (Date.now() < deadline) {
    const value = predicate()
    if (value) return value
    await sleep(intervalMilliseconds)
  }
  throw new Error(`Timed out waiting for ${description}`)
}

async function command (text, waitMilliseconds = 300) {
  const start = phaseEvidence.chat.length
  bot.chat(text)
  await sleep(waitMilliseconds)
  return phaseEvidence.chat.slice(start).map(entry => entry.message)
}

function customIdFromComponents (components) {
  if (!Array.isArray(components)) return null
  const customData = components.find(component => component.type === 'custom_data')
  const value = customData?.data?.value?.['craftengine:id']
  return value?.value ?? null
}

function customIdFromItem (item) {
  return customIdFromComponents(item?.components)
}

function stackInfo (stack) {
  if (!stack || typeof stack !== 'object' || !Number.isInteger(stack.itemId)) return null
  return {
    itemId: stack.itemId,
    name: bot.registry.items[stack.itemId]?.name ?? null,
    count: stack.itemCount ?? stack.count ?? null,
    customId: customIdFromComponents(stack.components),
    components: stack.components ?? []
  }
}

function metadataStack (entity) {
  for (const value of entity.metadata ?? []) {
    const info = stackInfo(value)
    if (info) return info
  }
  return null
}

function nearby (radius = 1.6) {
  return Object.values(bot.entities).filter(entity => {
    if (!entity.position) return false
    const dx = entity.position.x - anchor.x
    const dz = entity.position.z - anchor.z
    return Math.hypot(dx, dz) <= radius && Math.abs(entity.position.y - anchor.y) <= 2
  })
}

function furnitureSnapshot () {
  const entities = nearby()
  const displays = entities.filter(entity => entity.name === 'item_display')
  const shulkers = entities.filter(entity => entity.name === 'shulker')
  const interactions = entities.filter(entity => entity.name === 'interaction')
  return {
    displayCount: displays.length,
    shulkerCount: shulkers.length,
    interactionCount: interactions.length,
    displays: displays.map(entity => ({
      id: entity.id,
      position: vec(entity.position),
      yaw: yawDegrees(entity.yaw),
      item: metadataStack(entity),
      translation: entity.metadata?.[11] ?? { x: 0, y: 0, z: 0 },
      scale: entity.metadata?.[12] ?? { x: 1, y: 1, z: 1 }
    })),
    shulkers: shulkers.map(entity => ({ id: entity.id, position: vec(entity.position) })),
    interactions: interactions.map(entity => ({
      id: entity.id,
      position: vec(entity.position),
      width: entity.metadata?.[8] ?? null,
      height: entity.metadata?.[9] ?? null
    }))
  }
}

function dropSnapshot () {
  return nearby(3).filter(entity => entity.name === 'item').map(entity => ({
    id: entity.id,
    position: vec(entity.position),
    item: metadataStack(entity)
  }))
}

function vec (position) {
  return {
    x: round(position.x),
    y: round(position.y),
    z: round(position.z)
  }
}

function round (number) {
  return Math.round(number * 1000000) / 1000000
}

function yawDegrees (yawRadians) {
  if (typeof yawRadians !== 'number') return null
  return round(((yawRadians * 180 / Math.PI) % 360 + 360) % 360)
}

function distanceToRotationGrid (degrees, step) {
  const remainder = ((degrees % step) + step) % step
  return Math.min(remainder, step - remainder)
}

function inventoryItem (customId) {
  return bot.inventory.items().find(item => customIdFromItem(item) === customId)
}

function damageOf (customId) {
  const item = inventoryItem(customId)
  return item?.durabilityUsed ?? null
}

async function giveAndEquip (customId) {
  await command(`/ce item give ${username} ${customId} 1`, 500)
  const item = await waitFor(() => inventoryItem(customId), `inventory item ${customId}`)
  await bot.equip(item, 'hand')
  await sleep(150)
  assertEvidence(customIdFromItem(bot.heldItem) === customId, `equipped ${customId}`, {
    held: customIdFromItem(bot.heldItem)
  })
  const selectedItem = await command(`/data get entity ${username} SelectedItem`, 500)
  assertEvidence(
    selectedItem.some(message => message.includes(`"craftengine:id": "${customId}"`)),
    `server acknowledges equipped ${customId}`,
    { selectedItem }
  )
  return item
}

async function clearTestArea () {
  bot.setControlState('sneak', false)
  anchorIndex++
  anchor = new Vec3(anchorIndex * 6 + 0.5, 101, 3.5)
  await command(`/tp ${username} ${anchor.x} ${anchor.y} ${anchor.z - 2} 0 0`, 450)
  // Furniture anchors are six blocks apart. Restrict cleanup to this anchor so
  // the harness never kills a previous CraftEngine furniture base entity behind
  // CraftEngine's lifecycle manager and pollutes later interaction tests.
  await command('/kill @e[type=!minecraft:player,distance=..5]', 500)
  await command(`/clear ${username}`, 450)
  await waitFor(() => nearby().filter(entity => entity.name !== 'item').length === 0, 'empty furniture area')
}

async function spawnFurniture (furnitureId, variant = 'ground') {
  await command(`/ce debug spawn-furniture ${anchor.x} ${anchor.y} ${anchor.z} ${furnitureId} ${variant} --silent`, 700)
  await waitFor(() => {
    const snapshot = furnitureSnapshot()
    return snapshot.displayCount >= 1 && snapshot.interactionCount >= 1
  }, `furniture ${furnitureId}`)
  return furnitureSnapshot()
}

const protocolStateDefinitions = [
  { site: 'fish-destroyed-sand-a', furniture: 'elitefantasy:fish_destroyed_sand_1', items: ['elitefantasy:fish_destroyed_sand_1', 'elitefantasy:fish_destroyed_sand_2', 'elitefantasy:fish_destroyed_sand_3'] },
  { site: 'fish-destroyed-sand-b', furniture: 'elitefantasy:fish_destroyed_sand_6', items: ['elitefantasy:fish_destroyed_sand_6', 'elitefantasy:fish_destroyed_sand_5', 'elitefantasy:fish_destroyed_sand_4'] },
  { site: 'dinosaur-fossil-sand', furniture: 'elitefantasy:dinosaur_fosil_sand_0', items: ['elitefantasy:dinosaur_fosil_sand_0', 'elitefantasy:dinosaur_fosil_sand_1', 'elitefantasy:dinosaur_fosil_sand_2'] },
  { site: 'mob-fossil-sand', furniture: 'elitefantasy:mob_fosil_sand_1', items: ['elitefantasy:mob_fosil_sand_1', 'elitefantasy:mob_fosil_sand_2', 'elitefantasy:mob_fosil_sand_3'] },
  { site: 'shell-fossil-sand', furniture: 'elitefantasy:fossil_shell_sand_0', items: ['elitefantasy:fossil_shell_sand_0', 'elitefantasy:fossil_shell_sand_1', 'elitefantasy:fossil_shell_sand_2'] },
  { site: 'clean-fish-part-one', furniture: 'elitefantasy:fish_destroyed_2', items: ['elitefantasy:fish_destroyed_2'] },
  { site: 'clean-fish-part-two', furniture: 'elitefantasy:fish_destroyed_3', items: ['elitefantasy:fish_destroyed_3'] },
  { site: 'shell-fossil-stone', furniture: 'elitefantasy:fossil_shell_stone_0', items: Array.from({ length: 16 }, (_, index) => `elitefantasy:fossil_shell_stone_${index}`) }
]

const protocolToggleDefinitions = [
  { furniture: 'elitefantasy:big_lantern_off', items: ['elitefantasy:big_lantern_off', 'elitefantasy:big_lantern_on'] },
  { furniture: 'elitefantasy:small_flashlight_off', items: ['elitefantasy:small_flashlight_off', 'elitefantasy:small_flashlight'] }
]

function protocolFurnitureState () {
  const visual = furnitureSnapshot().displays.find(display => display.item?.customId)
  const customId = visual?.item?.customId
  if (!customId) return null

  for (const definition of protocolStateDefinitions) {
    const index = definition.items.indexOf(customId)
    if (index < 0) continue
    return {
      furniture: definition.furniture,
      variant: index === 0 ? 'ground' : `stage_${index}`,
      site: definition.site,
      stage: index + 1,
      stages: definition.items.length,
      cooldown: null,
      source: 'client-protocol-entity',
      visual
    }
  }

  for (const definition of protocolToggleDefinitions) {
    const index = definition.items.indexOf(customId)
    if (index < 0) continue
    return {
      furniture: definition.furniture,
      variant: index === 0 ? 'ground' : 'lit',
      source: 'client-protocol-entity',
      visual
    }
  }
  return null
}

async function debugFurniture () {
  for (let attempt = 0; attempt < 4; attempt++) {
    const interaction = nearby().find(entity => entity.name === 'interaction')
    if (!interaction) return null
    await bot.lookAt(interaction.position.offset(0, 0.5, 0), true)
    // Fresh Paper worlds can still be catching up after chunk generation. Wait
    // long enough for the server to apply the look packet before /ra debug does
    // its authoritative ray trace.
    await sleep(250)
    const messages = await command('/ra debug', 350)
    if (messages.some(message => message.includes('No CraftEngine furniture in sight.'))) {
      const fallback = protocolFurnitureState()
      if (fallback) {
        emit('debug-protocol-fallback', { fallback, messages })
        return fallback
      }
      await sleep(100)
      continue
    }
    const field = prefix => messages.find(message => message.startsWith(prefix))?.slice(prefix.length).trim() ?? null
    const stageText = field('Stage: ')
    const cooldownText = field('Cooldown: ')
    return {
      furniture: field('Furniture: '),
      variant: field('Variant: '),
      site: field('Site: '),
      stage: stageText ? Number(stageText.split('/')[0]) : null,
      stages: stageText ? Number(stageText.split('/')[1]) : null,
      cooldown: cooldownText ? Number(cooldownText.split(' ')[0]) : null,
      messages
    }
  }
  return null
}

async function attackFurniture ({ twice = false, sneaking = false } = {}) {
  const hitTarget = await waitFor(
    () => nearby().find(entity => entity.name === 'shulker') ?? nearby().find(entity => entity.name === 'interaction'),
    'furniture hit target'
  )
  await bot.lookAt(hitTarget.position.offset(0, 0.5, 0), true)
  bot.setControlState('sneak', sneaking)
  // Mineflayer resolves lookAt after writing the rotation packet. Give Paper one
  // network tick to apply that rotation before CraftEngine performs its server-side
  // hitbox ray trace for the immediately following ATTACK packet.
  await sleep(150)
  emit('attack-target', {
    target: { id: hitTarget.id, name: hitTarget.name, position: vec(hitTarget.position) },
    playerPosition: vec(bot.entity.position),
    held: customIdFromItem(bot.heldItem),
    sneaking,
    twice
  })
  bot.attack(hitTarget, true)
  if (twice) bot.attack(hitTarget, true)
  await sleep(750)
  if (sneaking) {
    bot.setControlState('sneak', false)
    await sleep(100)
  }
}

async function activateFurniture () {
  const interaction = await waitFor(() => nearby().find(entity => entity.name === 'interaction'), 'furniture interaction')
  const hitPoint = interaction.position.offset(0, 0.5, 0)
  await bot.lookAt(hitPoint, true)
  await bot.activateEntityAt(interaction, hitPoint)
  await sleep(750)
}

function assertSingleFurniture (context) {
  const snapshot = furnitureSnapshot()
  const oneFurnitureSet = snapshot.interactionCount === 1 && snapshot.shulkerCount <= 1 &&
    snapshot.displayCount === snapshot.shulkerCount + 1
  assertEvidence(
    oneFurnitureSet,
    `${context}: exactly one visual/base/collider set`,
    snapshot
  )
  return snapshot
}

function assertRemovedWithoutCollider (context) {
  const snapshot = furnitureSnapshot()
  assertEvidence(
    snapshot.displayCount === 0 && snapshot.shulkerCount === 0 && snapshot.interactionCount === 0,
    `${context}: furniture and colliders removed`,
    snapshot
  )
}

function assertExpectedDrop (expected, context) {
  const drops = dropSnapshot()
  const pickedUp = bot.inventory.items()
    .filter(item => customIdFromItem(item) === expected || item.name === expected)
    .map(item => ({
      slot: item.slot,
      name: item.name,
      count: item.count,
      customId: customIdFromItem(item)
    }))
  const matched = drops.some(drop => drop.item?.customId === expected || drop.item?.name === expected) || pickedUp.length > 0
  assertEvidence(matched, `${context}: expected drop ${expected}`, { drops, pickedUp })
  return { drops, pickedUp }
}

async function testGeometryAndStoneRegression () {
  const toolId = 'elitefantasy:archeology_pickaxe'
  await clearTestArea()
  await giveAndEquip(toolId)
  const initial = await spawnFurniture('elitefantasy:fossil_shell_stone_0')
  const visual = initial.displays.find(display => display.item?.customId === 'elitefantasy:fossil_shell_stone_0')
  const base = initial.displays.find(display => display.item == null)
  const shulker = initial.shulkers[0]
  const interaction = initial.interactions[0]
  const geometryAligned = visual != null && base != null && shulker != null && interaction != null &&
    visual.position.x === shulker.position.x && visual.position.z === shulker.position.z &&
    visual.position.y === shulker.position.y + 0.5 &&
    base.position.x === shulker.position.x && base.position.y === shulker.position.y && base.position.z === shulker.position.z &&
    Math.abs(interaction.position.x - shulker.position.x) < 0.01 &&
    Math.abs(interaction.position.y - shulker.position.y) < 0.01 &&
    Math.abs(interaction.position.z - shulker.position.z) < 0.01 &&
    visual.translation.x === 0 && visual.translation.y === 0 && visual.translation.z === 0 &&
    visual.scale.x === 1 && visual.scale.y === 1 && visual.scale.z === 1
  assertEvidence(geometryAligned, 'protocol geometry: model cube and collider occupy the same block', {
    snapshot: initial,
    derivedModelBounds: {
      min: { x: visual ? visual.position.x - 0.5 : null, y: visual ? visual.position.y - 0.5 : null, z: visual ? visual.position.z - 0.5 : null },
      max: { x: visual ? visual.position.x + 0.5 : null, y: visual ? visual.position.y + 0.5 : null, z: visual ? visual.position.z + 0.5 : null }
    },
    derivedShulkerBounds: {
      min: { x: shulker ? shulker.position.x - 0.5 : null, y: shulker?.position.y ?? null, z: shulker ? shulker.position.z - 0.5 : null },
      max: { x: shulker ? shulker.position.x + 0.5 : null, y: shulker ? shulker.position.y + 1 : null, z: shulker ? shulker.position.z + 0.5 : null }
    }
  })

  const initialDebug = await debugFurniture()
  assertEvidence(initialDebug?.stage === 1 && initialDebug?.stages === 16 && initialDebug?.variant === 'ground', 'stone starts at ground stage 1/16', { debug: initialDebug })

  await bot.unequip('hand')
  await attackFurniture()
  const wrongToolDebug = await debugFurniture()
  assertEvidence(wrongToolDebug?.stage === 1 && damageOf(toolId) === 0, 'wrong tool does not advance or consume durability', {
    debug: wrongToolDebug,
    damage: damageOf(toolId)
  })

  await bot.equip(inventoryItem(toolId), 'hand')
  await attackFurniture({ twice: true })
  const rapidDebug = await debugFurniture()
  assertEvidence(rapidDebug?.stage === 2 && damageOf(toolId) === 1, 'two same-tick attacks advance exactly once', {
    debug: rapidDebug,
    damage: damageOf(toolId)
  })
  assertSingleFurniture('stone rapid-click result')

  const stages = [{ stage: rapidDebug.stage, variant: rapidDebug.variant, damage: damageOf(toolId), entities: furnitureSnapshot() }]
  for (let expectedStage = 3; expectedStage <= 16; expectedStage++) {
    await attackFurniture()
    const debug = await debugFurniture()
    const snapshot = assertSingleFurniture(`stone stage ${expectedStage}`)
    assertEvidence(debug?.stage === expectedStage, `stone reaches stage ${expectedStage}/16`, { debug })
    assertEvidence(damageOf(toolId) === expectedStage - 1, `stone stage ${expectedStage} durability`, { damage: damageOf(toolId) })
    stages.push({ stage: debug.stage, variant: debug.variant, damage: damageOf(toolId), entities: snapshot })
  }

  await attackFurniture()
  await sleep(350)
  assertRemovedWithoutCollider('stone final collection')
  assertEvidence(damageOf(toolId) === 16, 'stone completion consumes exactly 16 durability', { damage: damageOf(toolId) })
  const drops = assertExpectedDrop('elitefantasy:fossil_shell_2', 'stone final collection')
  testPassed('full 16-stage stone archaeology via Mineflayer left clicks', { stages, finalDamage: damageOf(toolId), drops })
}

const blockAlignedFurniture = [
  'elitefantasy:fish_destroyed_sand_1',
  'elitefantasy:fish_destroyed_sand_6',
  'elitefantasy:dinosaur_fosil_sand_0',
  'elitefantasy:mob_fosil_sand_1',
  'elitefantasy:fossil_shell_sand_0',
  'elitefantasy:fossil_shell_stone_0'
]

async function testVanillaPlacementTransport () {
  await clearTestArea()
  await command(`/give ${username} minecraft:stone 1`, 500)
  const stone = await waitFor(
    () => bot.inventory.items().find(item => item.name === 'stone'),
    'vanilla stone in inventory'
  )
  await bot.equip(stone, 'hand')
  await command(`/tp ${username} ${anchor.x - 2} ${anchor.y} ${anchor.z - 2} 0 0`, 450)

  const floor = await waitFor(
    () => bot.blockAt(new Vec3(Math.floor(anchor.x), anchor.y - 1, Math.floor(anchor.z))),
    'vanilla placement floor'
  )
  await bot.lookAt(floor.position.offset(0.5, 1, 0.5), true)
  await sleep(150)
  await bot._genericPlace(floor, new Vec3(0, 1, 0), {
    forceLook: 'ignore',
    swingArm: 'right'
  })
  const placed = await waitFor(
    () => bot.blockAt(floor.position.offset(0, 1, 0))?.name === 'stone',
    'server-accepted vanilla block placement'
  )
  assertEvidence(placed, 'Mineflayer placement transport is accepted by Paper', {
    floor: vec(floor.position),
    destination: vec(floor.position.offset(0, 1, 0))
  })
}

async function testBlockAlignedPlacementRotations () {
  const observations = []
  for (const furniture of blockAlignedFurniture) {
    await clearTestArea()
    await giveAndEquip(furniture)
    await command(`/tp ${username} ${anchor.x - 2} ${anchor.y} ${anchor.z - 2} 0 0`, 450)

    const floor = await waitFor(
      () => bot.blockAt(new Vec3(Math.floor(anchor.x), anchor.y - 1, Math.floor(anchor.z))),
      `placement floor for ${furniture}`
    )
    const clickPoint = floor.position.offset(0.5, 1, 0.5)
    await bot.lookAt(clickPoint, true)
    await sleep(150)
    const playerYaw = yawDegrees(bot.entity.yaw)
    const unsnappedFurnitureYaw = (180 + playerYaw) % 360
    assertEvidence(
      distanceToRotationGrid(unsnappedFurnitureYaw, 90) > 40,
      `${furniture}: test placement really uses a diagonal yaw`,
      { playerYaw, unsnappedFurnitureYaw }
    )

    // Keep the deliberately diagonal look direction established above. Mineflayer's
    // activateBlock() performs a second lookAt(block center), which can make Paper's
    // server-side hit validation disagree with the claimed UP face on modern clients.
    // _genericPlace still sends the real use_item_on/block_place packet, but lets this
    // test preserve the exact player rotation that CraftEngine must quantize.
    await bot._genericPlace(floor, new Vec3(0, 1, 0), {
      forceLook: 'ignore',
      swingArm: 'right'
    })
    await waitFor(() => furnitureSnapshot().displayCount >= 2, `placed furniture ${furniture}`)
    await sleep(350)

    const snapshot = assertSingleFurniture(`${furniture} diagonal placement`)
    const visual = snapshot.displays.find(display => display.item?.customId === furniture)
    assertEvidence(
      visual != null && typeof visual.yaw === 'number' && distanceToRotationGrid(visual.yaw, 90) < 1,
      `${furniture}: diagonal placement snaps to a 90-degree block axis`,
      { playerYaw, unsnappedFurnitureYaw, visual, snapshot }
    )
    observations.push({ furniture, playerYaw, unsnappedFurnitureYaw, placedYaw: visual.yaw, entities: snapshot })
  }
  testPassed('all archaeology sand and stone items snap diagonal placement to 90-degree axes', { observations })
}

const sites = [
  {
    name: 'fish-destroyed-sand-a',
    furniture: 'elitefantasy:fish_destroyed_sand_1',
    tool: 'elitefantasy:copper_shovel',
    stages: 3,
    drop: 'elitefantasy:fish_destroyed_3'
  },
  {
    name: 'fish-destroyed-sand-b',
    furniture: 'elitefantasy:fish_destroyed_sand_6',
    tool: 'elitefantasy:copper_shovel',
    stages: 3,
    drop: 'elitefantasy:fish_destroyed_2'
  },
  {
    name: 'dinosaur-fossil-sand',
    furniture: 'elitefantasy:dinosaur_fosil_sand_0',
    tool: 'elitefantasy:big_brush',
    stages: 3,
    drop: 'elitefantasy:dinosaur_fosil_1'
  },
  {
    name: 'mob-fossil-sand',
    furniture: 'elitefantasy:mob_fosil_sand_1',
    tool: 'elitefantasy:big_brush',
    stages: 3,
    drop: 'elitefantasy:mob_fosil_1'
  },
  {
    name: 'shell-fossil-sand',
    furniture: 'elitefantasy:fossil_shell_sand_0',
    tool: 'elitefantasy:copper_shovel',
    stages: 3,
    drop: 'elitefantasy:fossil_shell_1'
  },
  {
    name: 'clean-fish-part-one',
    furniture: 'elitefantasy:fish_destroyed_2',
    tool: 'elitefantasy:brush_bone',
    stages: 1,
    drop: 'elitefantasy:fish_clean_2'
  },
  {
    name: 'clean-fish-part-two',
    furniture: 'elitefantasy:fish_destroyed_3',
    tool: 'elitefantasy:big_brush',
    stages: 1,
    drop: 'elitefantasy:fish_clean_3'
  }
]

async function testSite (site) {
  await clearTestArea()
  await giveAndEquip(site.tool)
  await spawnFurniture(site.furniture)
  const initial = await debugFurniture()
  assertEvidence(initial?.stage === 1 && initial?.stages === site.stages, `${site.name}: initial stage`, { debug: initial })

  const observed = [{ stage: initial.stage, variant: initial.variant }]
  for (let expectedStage = 2; expectedStage <= site.stages; expectedStage++) {
    await attackFurniture()
    const debug = await debugFurniture()
    assertEvidence(debug?.stage === expectedStage, `${site.name}: reaches stage ${expectedStage}`, { debug })
    assertSingleFurniture(`${site.name} stage ${expectedStage}`)
    observed.push({ stage: debug.stage, variant: debug.variant })
  }

  await attackFurniture()
  await sleep(350)
  assertRemovedWithoutCollider(`${site.name} completion`)
  assertEvidence(damageOf(site.tool) === site.stages, `${site.name}: durability equals successful operations`, {
    damage: damageOf(site.tool),
    expected: site.stages
  })
  const drops = assertExpectedDrop(site.drop, `${site.name} completion`)
  testPassed(`${site.name} actual player flow`, { observed, damage: damageOf(site.tool), drops })
}

async function testSneakDismantle () {
  await clearTestArea()
  await spawnFurniture('elitefantasy:fossil_shell_stone_0')
  await attackFurniture({ sneaking: true })
  await sleep(350)
  assertRemovedWithoutCollider('sneak dismantle')
  const drops = assertExpectedDrop('stone', 'sneak dismantle')
  testPassed('sneak + wrong tool dismantles and drops stone', { drops })
}

async function testOrdinaryFurnitureDrop () {
  const furniture = 'elitefantasy:candle_support'
  await clearTestArea()
  await spawnFurniture(furniture)
  assertSingleFurniture('ordinary furniture initial')
  await attackFurniture()
  await sleep(350)
  assertRemovedWithoutCollider('ordinary furniture completion')
  const drops = assertExpectedDrop(furniture, 'ordinary furniture completion')
  testPassed('ordinary CraftEngine furniture breaks and drops itself', { furniture, drops })
}

async function testReload () {
  const messages = await command('/ra reload', 700)
  assertEvidence(
    messages.some(message => message.includes('RookieArcheology reloaded: 8 sites, 2 toggles, 0 errors.')),
    '/ra reload succeeds with the complete registry',
    { messages }
  )
  testPassed('/ra reload through a real player command', { messages })
}

async function testToggle (name, furniture) {
  await clearTestArea()
  await spawnFurniture(furniture)
  const ground = await debugFurniture()
  assertEvidence(ground?.variant === 'ground', `${name}: starts off`, { debug: ground })
  await activateFurniture()
  const lit = await debugFurniture()
  assertEvidence(lit?.variant === 'lit', `${name}: right click switches on`, { debug: lit })
  assertSingleFurniture(`${name} lit`)
  await activateFurniture()
  const off = await debugFurniture()
  assertEvidence(off?.variant === 'ground', `${name}: second right click switches off`, { debug: off })
  assertSingleFurniture(`${name} ground`)
  testPassed(`${name} right-click toggle`, { variants: [ground.variant, lit.variant, off.variant] })
}

async function preparePersistenceFurniture () {
  const toolId = 'elitefantasy:archeology_pickaxe'
  await clearTestArea()
  await giveAndEquip(toolId)
  await spawnFurniture('elitefantasy:fossil_shell_stone_0')
  const observed = []
  for (let expectedStage = 2; expectedStage <= 4; expectedStage++) {
    await attackFurniture()
    const debug = await debugFurniture()
    assertEvidence(debug?.stage === expectedStage, `persistence setup reaches stage ${expectedStage}`, { debug })
    observed.push(debug)
  }
  const entities = assertSingleFurniture('persistence setup')
  assertEvidence(damageOf(toolId) === 3, 'persistence setup tool damage is 3', { damage: damageOf(toolId) })
  report.persistence = {
    anchor: vec(anchor),
    expectedStage: 4,
    expectedVariant: 'stage_3',
    expectedToolDamage: 3,
    phase1Entities: entities,
    observed
  }
  testPassed('prepared stage_3 furniture for clean server restart', report.persistence)
}

async function verifyPersistenceAndFinish () {
  const toolId = 'elitefantasy:archeology_pickaxe'
  anchor = new Vec3(report.persistence.anchor.x, report.persistence.anchor.y, report.persistence.anchor.z)
  await command(`/tp ${username} ${anchor.x} ${anchor.y} ${anchor.z - 2} 0 0`, 500)
  const snapshot = await waitFor(() => {
    const value = furnitureSnapshot()
    return value.displayCount >= 2 && value.shulkerCount >= 1 && value.interactionCount >= 1 ? value : null
  }, 'persisted furniture after restart', 10000)
  assertSingleFurniture('post-restart furniture')
  const debug = await debugFurniture()
  assertEvidence(debug?.stage === report.persistence.expectedStage && debug?.variant === report.persistence.expectedVariant,
    'variant survives clean server restart', { debug, expected: report.persistence })
  assertEvidence(damageOf(toolId) === report.persistence.expectedToolDamage, 'tool durability survives clean server restart', {
    damage: damageOf(toolId),
    expected: report.persistence.expectedToolDamage
  })

  const observed = [{ stage: debug.stage, variant: debug.variant, entities: snapshot }]
  for (let expectedStage = 5; expectedStage <= 16; expectedStage++) {
    await attackFurniture()
    const current = await debugFurniture()
    assertEvidence(current?.stage === expectedStage, `post-restart stone reaches stage ${expectedStage}`, { debug: current })
    const entities = assertSingleFurniture(`post-restart stage ${expectedStage}`)
    observed.push({ stage: current.stage, variant: current.variant, entities })
  }
  await attackFurniture()
  await sleep(350)
  assertRemovedWithoutCollider('post-restart final collection')
  assertEvidence(damageOf(toolId) === 16, 'post-restart completion has cumulative damage 16', { damage: damageOf(toolId) })
  const drops = assertExpectedDrop('elitefantasy:fossil_shell_2', 'post-restart final collection')
  testPassed('variant persistence plus final removal after restart', { initial: debug, observed, finalDamage: damageOf(toolId), drops })
}

async function prepareBot () {
  bot = mineflayer.createBot({
    host: '127.0.0.1',
    port: 25570,
    username,
    auth: 'offline',
    version: '1.21.4'
  })
  bot.on('messagestr', (message, position) => {
    const entry = { at: new Date().toISOString(), position, message }
    phaseEvidence.chat.push(entry)
    emit('chat', { position, message })
  })
  bot.on('kicked', reason => emit('kicked', { reason: String(reason) }))
  bot.on('error', error => emit('bot-error', { error: error.stack ?? String(error) }))
  bot.on('soundEffectHeard', (sound, position, volume, pitch) => {
    emit('sound', { sound, position: vec(position), volume, pitch })
  })
  bot._client.on('world_particles', packet => {
    emit('particle', {
      particleId: packet.particleId,
      position: { x: packet.x, y: packet.y, z: packet.z },
      count: packet.particleCount
    })
  })
  await new Promise((resolve, reject) => {
    const timeout = setTimeout(() => reject(new Error('Mineflayer spawn timeout')), 20000)
    bot.once('spawn', () => {
      clearTimeout(timeout)
      resolve()
    })
    bot.once('error', reject)
  })
  await sleep(1000)
  const originalWrite = bot._client.write.bind(bot._client)
  bot._client.write = (name, data) => {
    if (name === 'use_entity') {
      emit('outgoing-use-entity', {
        packet: data,
        held: customIdFromItem(bot.heldItem),
        playerPosition: vec(bot.entity.position)
      })
    } else if (name === 'block_place') {
      emit('outgoing-block-place', {
        packet: data,
        held: customIdFromItem(bot.heldItem),
        playerPosition: vec(bot.entity.position),
        playerYaw: yawDegrees(bot.entity.yaw)
      })
    }
    return originalWrite(name, data)
  }
  emit('spawn', { version: bot.version, position: vec(bot.entity.position) })
}

async function runPhase1 () {
  const forceloadMessages = await command('/forceload add -16 -16 127 31', 1200)
  const fillMessages = await command('/fill -2 100 -6 120 100 9 minecraft:stone', 800)
  const clearMessages = await command('/fill -2 101 -6 120 106 9 minecraft:air', 800)
  assertEvidence(
    ![...fillMessages, ...clearMessages].some(message => message.includes('not loaded')),
    'test platform chunks are loaded before player interaction',
    { forceloadMessages, fillMessages, clearMessages }
  )
  await command(`/gamemode survival ${username}`, 350)
  report.environment.pluginsCommand = await command('/plugins', 500)

  await testReload()
  await testGeometryAndStoneRegression()
  await testToggle('big lantern', 'elitefantasy:big_lantern_off')
  await testToggle('small flashlight', 'elitefantasy:small_flashlight_off')
  for (const site of sites) await testSite(site)
  await testSneakDismantle()
  await testOrdinaryFurnitureDrop()
  await testBlockAlignedPlacementRotations()
  await preparePersistenceFurniture()
}

async function runRotation () {
  const forceloadMessages = await command('/forceload add -16 -16 47 31', 1200)
  const fillMessages = await command('/fill -2 100 -6 42 100 9 minecraft:stone', 800)
  const clearMessages = await command('/fill -2 101 -6 42 106 9 minecraft:air', 800)
  assertEvidence(
    ![...fillMessages, ...clearMessages].some(message => message.includes('not loaded')),
    'rotation test platform chunks are loaded before player placement',
    { forceloadMessages, fillMessages, clearMessages }
  )
  await command(`/gamemode survival ${username}`, 350)
  report.environment.pluginsCommand = await command('/plugins', 500)
  const debugMessages = await command('/ce debug furniture', 350)
  if (debugMessages.some(message => message.includes('OFF'))) {
    await command('/ce debug furniture', 350)
  }
  await testVanillaPlacementTransport()
  await testBlockAlignedPlacementRotations()
}

async function main () {
  try {
    await prepareBot()
    if (phase === 'phase1') {
      await runPhase1()
    } else if (phase === 'phase2') {
      await verifyPersistenceAndFinish()
    } else {
      await runRotation()
    }
    phaseEvidence.status = 'PASS'
    phaseEvidence.finishedAt = new Date().toISOString()
    report.status = phase === 'phase1' ? 'AWAITING_RESTART' : 'PASS'
    if (phase !== 'phase1') report.finishedAt = new Date().toISOString()
    emit('phase-complete', { status: phaseEvidence.status, assertions: phaseEvidence.assertions.length })
    saveEvidence()
    bot.quit(`${phase} complete`)
  } catch (error) {
    phaseEvidence.status = 'FAIL'
    phaseEvidence.finishedAt = new Date().toISOString()
    phaseEvidence.error = error.stack ?? String(error)
    report.status = 'FAIL'
    report.finishedAt = new Date().toISOString()
    emit('phase-failed', { error: phaseEvidence.error })
    saveEvidence()
    if (bot) bot.quit(`${phase} failed`)
    process.exitCode = 1
  }
}

const timeout = setTimeout(() => {
  const error = new Error(`${phase} exceeded 180 seconds`)
  phaseEvidence.status = 'FAIL'
  phaseEvidence.error = error.stack
  report.status = 'FAIL'
  emit('phase-timeout', { error: error.stack })
  saveEvidence()
  if (bot) bot.end()
  process.exit(2)
}, 180000)
timeout.unref()

main().finally(() => clearTimeout(timeout))
