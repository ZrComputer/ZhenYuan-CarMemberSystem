// 此文件在 app.js 初始化完成后加载；负责核心列表、关联选择器和幂等表单提交。
const coreLists = {
    vehicles: {rows: 'vehicleRows', status: 'vehicleStatus', render: renderVehicles, max: 32},
    services: {rows: 'serviceRows', status: 'serviceStatus', render: renderServices, max: 24},
    cards: {rows: 'cardRows', status: 'cardStatus', render: renderCards, max: 40},
    orders: {rows: 'orderRows', status: 'orderStatus', render: renderOrders, max: 40}
};
const referenceControls = new Map();
let coreEpoch = 0;
let coreSessionReady = false;

function fenToYuan(fen) {
    const value = Number(fen);
    if (!Number.isSafeInteger(value)) throw new Error('金额数据无效');
    return (value / 100).toFixed(2);
}

function yuanToFen(raw, minFen, maxFen) {
    const match = /^(-?)(\d+)(?:\.(\d{1,2}))?$/.exec(String(raw ?? '').trim());
    if (!match) throw new Error('请输入有效的元金额，最多两位小数');
    const sign = match[1] ? -1 : 1;
    const fen = sign * (Number(match[2]) * 100 + Number((match[3] || '').padEnd(2, '0')));
    if (!Number.isSafeInteger(fen) || fen < minFen || fen > maxFen) throw new Error('金额超出允许范围');
    return fen;
}

function createControl(tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

function controls(searchMax, run) {
    const box = createControl('div');
    box.className = 'query-controls';
    const search = createControl('input');
    search.type = 'search';
    search.maxLength = searchMax;
    search.placeholder = '输入关键词搜索';
    search.setAttribute('aria-label', '查询关键词');
    const prev = createControl('button', '上一页');
    const next = createControl('button', '下一页');
    const info = createControl('span');
    prev.type = next.type = 'button';
    box.append(search, prev, info, next);
    let timer;
    search.addEventListener('input', () => {
        // 立即使旧请求失效，防止防抖期间旧数据覆盖新搜索条件。
        run.invalidate();
        clearTimeout(timer);
        timer = setTimeout(() => run(1), 250);
    });
    prev.onclick = () => run(Math.max(1, Number(box.dataset.page || 1) - 1));
    next.onclick = () => run(Number(box.dataset.page || 1) + 1);
    return {box, search, prev, next, info};
}

function pageControls(ui, result) {
    ui.box.dataset.page = result.page;
    ui.info.textContent = `第 ${result.page} 页，共 ${result.total} 条`;
    ui.prev.disabled = result.page <= 1;
    ui.next.disabled = result.page * result.pageSize >= result.total;
}

async function loadCoreList(kind, page = 1) {
    const state = coreLists[kind], run = ++state.request, epoch = coreEpoch;
    state.ui.prev.disabled = state.ui.next.disabled = true;
    $(state.status).textContent = '正在加载……';
    try {
        const params = new URLSearchParams({page, pageSize: 20, q: state.ui.search.value.trim()});
        if (kind === 'orders' && state.filter.value) params.set('status', state.filter.value);
        const result = await api('/manage/' + kind + '?' + params);
        if (epoch !== coreEpoch || run !== state.request || $('app').hidden) return;
        if (kind === 'vehicles') coreVehicles = result.items;
        if (kind === 'services') coreServices = result.items;
        if (kind === 'cards') coreCards = result.items;
        if (kind === 'orders') coreOrders = result.items;
        state.page = result.page;
        state.render();
        pageControls(state.ui, result);
        $(state.status).textContent = '';
    } catch (error) {
        if (epoch !== coreEpoch || run !== state.request || $('app').hidden) return;
        $(state.status).textContent = '列表加载失败：' + error.message;
        // 失败时保留原页，可点击刷新或重新搜索。
        state.ui.prev.disabled = (state.page || 1) <= 1;
    }
}

async function loadReference(selectId, page = 1) {
    const state = referenceControls.get(selectId), run = ++state.request, epoch = coreEpoch;
    const select = $(selectId);
    select.disabled = true;
    state.ui.prev.disabled = state.ui.next.disabled = true;
    const memberId = $('orderMember').value, serviceId = $('orderService').value;
    if ((selectId === 'orderVehicle' && !memberId)
            || (selectId === 'orderCard' && (!memberId || !serviceId))) {
        replaceOptions(selectId, [], state.empty);
        state.ui.info.textContent = '请先选择会员' + (selectId === 'orderCard' ? '及服务' : '');
        return;
    }
    try {
        const params = new URLSearchParams({page, pageSize: 20, q: state.ui.search.value.trim()});
        if (state.kind === 'members') params.set('enabled', '1');
        if (state.kind === 'services') params.set('active', '1');
        if (selectId === 'orderVehicle' || selectId === 'orderCard') params.set('memberId', memberId);
        if (selectId === 'orderCard') params.set('serviceId', serviceId);
        const result = await api('/manage/' + state.kind + '?' + params);
        if (epoch !== coreEpoch || run !== state.request || $('app').hidden) return;
        const items = result.items.filter(item => selectId !== 'orderCard' || item.available > 0);
        replaceOptions(selectId, items.map(item => ({value: item.id, label: state.label(item)})), state.empty);
        // 保留已选项，即使它不在当前搜索结果页；清除依赖时会显式清空。
        if (state.selected && !items.some(item => item.id === state.selected.value)) {
            select.append(option(state.selected.value, state.selected.label));
            select.value = state.selected.value;
        }
        select.disabled = false;
        pageControls(state.ui, result);
    } catch (error) {
        if (epoch !== coreEpoch || run !== state.request || $('app').hidden) return;
        state.ui.info.textContent = '加载失败：' + error.message + '，请重新搜索';
    }
}

function clearDependent(selectId) {
    const state = referenceControls.get(selectId);
    state.request++;
    state.selected = null;
    state.ui.search.value = '';
    replaceOptions(selectId, [], state.empty);
    $(selectId).disabled = true;
}

function coreResetControls() {
    coreEpoch++;
    coreSessionReady = false;
    for (const state of Object.values(coreLists)) {
        state.request++;
        state.page = 1;
        state.ui.search.value = '';
        state.ui.info.textContent = '';
        state.ui.prev.disabled = state.ui.next.disabled = true;
        if (state.filter) state.filter.value = '';
    }
    for (const [id, state] of referenceControls) {
        clearDependent(id);
        state.ui.info.textContent = '';
    }
}

async function coreLoadAll(refreshMembers = false) {
    const first = !coreSessionReady;
    coreSessionReady = true;
    await Promise.allSettled(Object.keys(coreLists).map(kind => loadCoreList(kind, first ? 1 : coreLists[kind].page || 1)));
    if (first && !$('app').hidden) {
        await Promise.allSettled(['vehicleMember', 'cardMember', 'orderMember', 'cardService', 'orderService'].map(id => loadReference(id)));
        restoreCardAttempt();
    } else if (refreshMembers && !$('app').hidden) {
        await Promise.allSettled(['vehicleMember', 'cardMember', 'orderMember'].map(id =>
            loadReference(id, Number(referenceControls.get(id).ui.box.dataset.page || 1))));
    }
}

function pendingKey() { return STORAGE_PREFIX + '-pending-card:' + currentActor.id; }

function readCardAttempt() {
    try { return JSON.parse(sessionStorage.getItem(pendingKey()) || 'null'); }
    catch { return null; }
}

function restoreCardAttempt() {
    if (currentActor?.role !== 'admin') return;
    const attempt = readCardAttempt();
    if (!attempt?.requestId || !attempt.body || !attempt.memberLabel || !attempt.serviceLabel) return;
    for (const [id, value, label] of [
        ['cardMember', attempt.body.memberId, attempt.memberLabel],
        ['cardService', attempt.body.serviceId, attempt.serviceLabel]
    ]) {
        const state = referenceControls.get(id);
        state.selected = {value, label};
        if (!Array.from($(id).options).some(item => item.value === value)) $(id).append(option(value, label));
        $(id).value = value;
    }
    $('cardTotal').value = attempt.body.total;
    $('cardStatus').textContent = '存在结果未确认的发卡请求。核对内容后再次提交，将使用原编号查询或重试。';
}

function freshRequestId() {
    return globalThis.crypto.randomUUID();
}

async function saveCore(form, statusId, save, success, afterSave = () => {}) {
    if (form.dataset.busy === 'true') return;
    form.dataset.busy = 'true';
    const epoch = coreEpoch, fields = form.querySelector('fieldset');
    fields.disabled = true;
    $(statusId).textContent = '正在提交……';
    let saved = false;
    try {
        await save();
        saved = true;
        if (epoch !== coreEpoch || $('app').hidden) return;
        afterSave();
        await coreLoadAll();
        if (epoch !== coreEpoch || $('app').hidden) return;
        const failed = Object.values(coreLists).some(state => $(state.status).textContent.startsWith('列表加载失败'));
        $(statusId).textContent = success + (failed ? '，部分列表刷新失败，请点击刷新查看。' : '');
    } catch (error) {
        if (epoch !== coreEpoch || $('app').hidden) return;
        $(statusId).textContent = saved ? '已保存，页面刷新失败，请刷新查看。'
            : error.status ? '提交失败：' + error.message
            : '请求结果尚未确认，请先刷新核对；发卡重试会沿用原请求编号。';
    } finally {
        fields.disabled = false;
        form.dataset.busy = 'false';
    }
}

for (const [kind, state] of Object.entries(coreLists)) {
    state.request = 0;
    const run = page => loadCoreList(kind, page);
    run.invalidate = () => state.request++;
    state.ui = controls(state.max, run);
    const refresh = createControl('button', '刷新');
    refresh.type = 'button';
    refresh.onclick = () => loadCoreList(kind, state.page || 1);
    state.ui.box.append(refresh);
    $(state.rows).closest('table').before(state.ui.box);
    if (kind === 'orders') {
        state.filter = createControl('select');
        state.filter.setAttribute('aria-label', '工单状态');
        for (const [value, label] of [['', '全部状态'], ['pending', '待接单'], ['working', '施工中'], ['done', '已完工'], ['canceled', '已取消']])
            state.filter.append(option(value, label));
        state.filter.onchange = () => loadCoreList(kind, 1);
        state.ui.box.prepend(state.filter);
    }
}

for (const [id, kind, label, empty] of [
    ['vehicleMember', 'members', item => `${item.name} · ${item.mobile || '未登记手机'}`, '请选择会员'],
    ['cardMember', 'members', item => `${item.name} · ${item.mobile || '未登记手机'}`, '请选择会员'],
    ['orderMember', 'members', item => `${item.name} · ${item.mobile || '未登记手机'}`, '请选择会员'],
    ['cardService', 'services', item => `${item.name} · ¥${(item.priceFen / 100).toFixed(2)}`, '请选择服务'],
    ['orderService', 'services', item => `${item.name} · ¥${(item.priceFen / 100).toFixed(2)}`, '请选择服务'],
    ['orderVehicle', 'vehicles', item => `${item.plate} · ${item.model}`, '请选择车辆'],
    ['orderCard', 'cards', item => `${item.id} · ${item.serviceName} · 可用 ${item.available} 次`, '不使用次卡']
]) {
    const state = {kind, label, empty, request: 0, selected: null};
    const run = page => loadReference(id, page);
    run.invalidate = () => { state.request++; $(id).disabled = true; };
    state.ui = controls(kind === 'members' || kind === 'services' ? 24 : 32, run);
    referenceControls.set(id, state);
    $(id).after(state.ui.box);
    replaceOptions(id, [], empty);
    $(id).addEventListener('change', () => {
        state.selected = $(id).value ? {value: $(id).value, label: $(id).selectedOptions[0].textContent} : null;
        if (id === 'orderMember') {
            clearDependent('orderVehicle');
            clearDependent('orderCard');
            loadReference('orderVehicle');
            loadReference('orderCard');
        } else if (id === 'orderService') {
            clearDependent('orderCard');
            loadReference('orderCard');
        }
    });
}

// app.js 只定义事件函数，由此处统一注册，避免同一表单提交两次。
$('vehicleCreateForm').addEventListener('submit', event => {
    event.preventDefault();
    const form = event.currentTarget;
    const body = {memberId: $('vehicleMember').value, plate: $('vehiclePlate').value.trim(), model: $('vehicleModel').value.trim()};
    return saveCore(form, 'vehicleStatus', () => api('/manage/vehicles', 'POST', body), '车辆绑定成功', () => {
        $('vehiclePlate').value = $('vehicleModel').value = '';
        if ($('orderMember').value === body.memberId) loadReference('orderVehicle');
    });
});

$('serviceForm').addEventListener('submit', event => {
    event.preventDefault();
    const form = event.currentTarget, id = $('serviceId').value;
    let body;
    try {
        body = {name: $('serviceName').value.trim(), category: $('serviceCategory').value.trim(),
            minutes: Number($('serviceMinutes').value), priceFen: yuanToFen($('servicePrice').value, 0, 9999999), active: Number($('serviceActive').value)};
    } catch (error) {
        $('serviceStatus').textContent = error.message;
        return;
    }
    return saveCore(form, 'serviceStatus', () => api('/manage/services' + (id ? '/' + encodeURIComponent(id) : ''), id ? 'PUT' : 'POST', body),
        '服务项目已保存', () => { clearServiceEditor(); loadReference('cardService'); loadReference('orderService'); });
});

$('cardIssueForm').addEventListener('submit', event => {
    event.preventDefault();
    const form = event.currentTarget;
    if (form.dataset.busy === 'true') return;
    const body = {memberId: $('cardMember').value, serviceId: $('cardService').value, total: Number($('cardTotal').value)};
    const previous = readCardAttempt();
    const signature = JSON.stringify(body);
    if (previous && JSON.stringify(previous.body) !== signature &&
            !window.confirm('上次发卡结果尚未确认。修改内容将开始一次新的发卡，请先核对已有次卡，是否继续？')) return;
    const attempt = previous && JSON.stringify(previous.body) === signature ? previous : {
        body, requestId: freshRequestId(),
        memberLabel: $('cardMember').selectedOptions[0].textContent,
        serviceLabel: $('cardService').selectedOptions[0].textContent
    };
    // 必须成功保存编号后才发送请求，保证刷新后仍能重试。
    try { sessionStorage.setItem(pendingKey(), JSON.stringify(attempt)); }
    catch { $('cardStatus').textContent = '浏览器无法保存请求编号，请检查存储设置后重试。'; return; }
    const storageKey = pendingKey();
    return saveCore(form, 'cardStatus', () => api('/manage/cards', 'POST', {...body, requestId: attempt.requestId}), '次卡发放成功', () => {
        sessionStorage.removeItem(storageKey);
        $('cardTotal').value = 10;
        if ($('orderMember').value === body.memberId && $('orderService').value === body.serviceId) loadReference('orderCard');
    });
});

function dateTextAfter(days) {
    return new Date(Date.now() + 8 * 3600000 + days * 86400000).toISOString().slice(0, 10);
}
$('orderDate').min = dateTextAfter(0);
$('orderDate').max = dateTextAfter(30);
$('orderDate').value = dateTextAfter(1);
$('orderCreateForm').addEventListener('submit', event => {
    event.preventDefault();
    const form = event.currentTarget;
    const body = {memberId: $('orderMember').value, vehicleId: $('orderVehicle').value, serviceId: $('orderService').value,
        cardId: $('orderCard').value, visitDate: $('orderDate').value, slot: $('orderSlot').value};
    return saveCore(form, 'orderStatus', () => api('/manage/orders', 'POST', body), '工单创建成功', () => loadReference('orderCard'));
});

const workingOrders = new Set();
async function transitionOrder(order, action) {
    if (workingOrders.has(order.id)) return;
    const label = {accept: '接单', finish: '完工核销', cancel: '取消'}[action];
    if (!window.confirm(`确定要${label}工单 ${order.id} 吗？`)) return;
    workingOrders.add(order.id);
    const epoch = coreEpoch;
    try {
        await api('/manage/orders/' + encodeURIComponent(order.id) + '/actions', 'POST', {action});
        if (epoch !== coreEpoch) return;
        await coreLoadAll();
        if (epoch === coreEpoch) {
            const failed = Object.values(coreLists).some(state => $(state.status).textContent.startsWith('列表加载失败'));
            $('orderStatus').textContent = label + '成功' + (failed ? '，部分列表刷新失败，请点击刷新查看。' : '');
        }
        loadReference('orderCard');
    } catch (error) {
        if (epoch === coreEpoch && !$('app').hidden) $('orderStatus').textContent = label + '未确认：' + error.message;
    } finally { workingOrders.delete(order.id); }
}

// 所有脚本和控件就绪后恢复会话。
restoreLogin();
