async () => {
  const { streamAiChat } = await import('/src/api/ai.js')
  const original = window.fetch
  let count = 0

  // 只替换传输层，验证真实解析器在分发回调前拦截不合法的整批卡片。
  async function test(name, data, valid) {
    const stream = 'event: ' + name + '\ndata: ' + JSON.stringify(data)
      + '\n\nevent: done\ndata: {"finishReason":"stop"}\n\n'
    window.fetch = async () => new Response(stream, { headers: { 'content-type': 'text/event-stream' } })
    let rendered = 0
    let done = 0
    let error = ''
    const receive = () => { rendered++ }
    try {
      await streamAiChat({}, { onCards: receive, onActions: receive, onDone() { done++ } })
    } catch (e) {
      error = e.message
    }

    const passed = valid
      ? !error && rendered === 1 && done === 1
      : error.includes('流式数据格式异常') && !rendered && !done
    if (!passed) throw new Error(name + ' 用例 ' + (count + 1) + ' 失败 ' + error + JSON.stringify(data))
    count++
  }

  const device = id => ({
    id, slug: 'abc-' + id, name: 'abc', brand: 'Example', category: 'phones', price: null, image: null
  })
  const list = n => Array.from({ length: n }, (_, i) => device(i + 1))
  const compare = {
    actionId: 'a', actionType: 'ADD_TO_COMPARE', title: 'compare',
    requiresLogin: false, reason: null, devices: list(4)
  }

  try {
    await test('cards', list(6), true)
    await test('cards', [{ ...device(1), image: '/a.png', price: '100', category: 'mobile-socs' }], true)
    const invalidLists = [null, [], list(7), [device(1), device(1)], [device(1), { ...device(2), slug: 'abc-1' }]]
    for (const items of invalidLists) await test('cards', items, false)
    const invalidCards = [
      { id: -1 }, { slug: 'compare' }, { slug: 'a/b' }, { brand: '' }, { name: ' ' },
      { category: 'constructor' }, { category: 'phone' }, { price: 4 }, { image: {} },
      { image: undefined }, { price: undefined }
    ]
    for (const fields of invalidCards) await test('cards', [{ ...device(1), ...fields }], false)

    const kinds = ['FAVORITE_DEVICE', 'UNFAVORITE_DEVICE', 'OPEN_CORRECTION', 'NAVIGATE_DEVICE', 'ADD_TO_COMPARE']
    for (const actionType of kinds) {
      const requiresLogin = !['NAVIGATE_DEVICE', 'ADD_TO_COMPARE'].includes(actionType)
      const action = { ...compare, actionType, requiresLogin, devices: list(1) }
      await test('actions', [action], true)
      await test('actions', [{ ...action, requiresLogin: !requiresLogin }], false)
      await test('actions', [{ ...action, devices: list(2) }], actionType === 'ADD_TO_COMPARE')
    }
    await test('actions', [compare], true)
    await test('actions', [compare, compare], false)
    await test('actions', list(4).map(item => ({ ...compare, actionId: String(item.id) })), false)
    const invalidActions = [
      { actionType: 'constructor' }, { actionType: 'UNKNOWN' }, { requiresLogin: 0 },
      { requiresLogin: undefined }, { reason: 1 }, { reason: undefined }, { title: '' },
      { devices: [] }, { devices: list(5) }, { devices: [device(1), { ...device(2), category: 'tablets' }] },
      { devices: [device(1), device(1)] }, { devices: [{ ...device(1), brand: null }] }
    ]
    for (const fields of invalidActions) await test('actions', [{ ...compare, ...fields }], false)
    return count
  } finally {
    window.fetch = original
  }
}
