'use strict';

// 兼容版核心工作台：负责会话、会员以及车辆/服务/次卡/工单 API 交互。
const $ = id => document.getElementById(id);
const STORAGE_PREFIX = 'car-member-v111';
const TOKEN_KEY = STORAGE_PREFIX + '-token';

let token = sessionStorage.getItem(TOKEN_KEY) || '';
let memberPage = 1;
const MEMBER_PAGE_SIZE = 20;

let memberQuery = '';
let memberRequest = 0;
let memberCreateRequest = 0;
let memberCanEdit = false;
let memberEditing = null;
let memberEditRequest = 0;
let currentActor = null;
let coreMembers = [];
let coreVehicles = [];
let coreServices = [];
let coreCards = [];
let coreOrders = [];

function showLogin() {
    token = '';
    sessionStorage.removeItem(TOKEN_KEY);

    $('login').hidden = false;
    $('app').hidden = true;
    $('identity').textContent = '';
    resetMembers();
    resetCore();
}

function showIdentity(me) {
    const roles = {
        admin: '管理员',
        staff: '员工',
        member: '会员'
    };

    $('identity').textContent =
        `${me.name} · ${roles[me.role] || me.role}`;

    $('loginStatus').textContent = '';
    $('login').hidden = true;
    $('app').hidden = false;
    $('logoutStatus').textContent = '';
    $('memberCreateSection').hidden = me.role !== 'admin';
    memberCanEdit = me.role === 'admin';
    currentActor = me;
    $('serviceForm').hidden = me.role !== 'admin';
    $('cardIssueForm').hidden = me.role !== 'admin';
}

async function api(path, method = 'GET', body) {
    const headers = {};

    if (body !== undefined) {
        headers['Content-Type'] = 'application/json';
    }

    if (token && path !== '/manage/login') {
        headers.Authorization = `Bearer ${token}`;
    }

    const response = await fetch('/api' + path, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body)
    });

    const data = await response.json().catch(() => ({}));

    if (!response.ok) {
        if (response.status === 401 && path !== '/manage/login') {
            showLogin();
        }

        const error = new Error(data.message || `请求失败：${response.status}`);
        error.status = response.status;
        throw error;
    }

    return data;
}

async function loadIdentity() {
    const me = await api('/manage/me');

    showIdentity(me);
    if (me.mustChangePassword) { workPasswordDialog(true); return; }
    await loadMembers(1);
    await loadCore();
}

$('credentials').addEventListener('submit', async event => {
    event.preventDefault();

    const form = event.currentTarget;
    const button = $('loginButton');

    button.disabled = true;
    $('loginStatus').textContent = '正在登录……';

    try {
        const body = Object.fromEntries(new FormData(form));
        const result = await api('/manage/login', 'POST', body);

        token = result.token;
        sessionStorage.setItem(TOKEN_KEY, token);

        form.reset();
        await loadIdentity();
    } catch (error) {
        showLogin();
        $('loginStatus').textContent = error.message;
    } finally {
        button.disabled = false;
    }
});

async function restoreLogin() {
    if (!token) {
        return;
    }

    $('loginButton').disabled = true;
    $('loginStatus').textContent = '正在恢复登录状态……';

    try {
        await loadIdentity();
    } catch (error) {
        showLogin();
        $('loginStatus').textContent = error.message;
    } finally {
        $('loginButton').disabled = false;
    }
}

$('logoutButton').addEventListener('click', async () => {
    const button = $('logoutButton');

    button.disabled = true;
    $('logoutStatus').textContent = '正在退出……';

    try {
        await api('/logout', 'POST');

        showLogin();
        $('credentials').reset();
        $('loginStatus').textContent = '已退出登录';
    } catch (error) {
        if ($('app').hidden) {
            $('loginStatus').textContent = error.message;
        } else {
            $('logoutStatus').textContent =
                '退出未确认，请重试：' + error.message;
        }
    } finally {
        button.disabled = false;
    }
});

// 会话恢复由 core-ui.js 在控件初始化后执行。

function resetMembers() {
    memberRequest += 1;
    memberPage = 1;
    memberQuery = '';

    $('memberSearchForm').reset();
    $('memberRows').replaceChildren();

    $('memberStatus').textContent = '';
    $('memberPageInfo').textContent = '';

    $('memberSearchButton').disabled = false;
    $('memberPrevButton').disabled = true;
    $('memberNextButton').disabled = true;
    memberCreateRequest += 1;

    $('memberCreateSection').hidden = true;
    $('memberCreateForm').reset();
    $('memberCreateFields').disabled = false;
    $('memberCreateStatus').textContent = '';
    memberCanEdit = false;
    closeMemberEditor();
    $('memberEditNotice').textContent = '';
}

function renderMemberRows(items) {
    const fragment = document.createDocumentFragment();

    for (const member of items) {
        const row = document.createElement('tr');

        const state = member.enabled === 1
            ? '启用'
            : member.enabled === 0
                ? '停用'
                : '资料未补齐';

        const values = [
            member.id,
            member.name,
            member.mobile ?? '未登记',
            state
        ];

        for (const value of values) {
            const cell = document.createElement('td');
            cell.textContent = value;
            row.appendChild(cell);
        }

        const actions = document.createElement('td');

        if (memberCanEdit) {
            const button = document.createElement('button');

            button.type = 'button';
            button.textContent = '编辑';

            button.disabled = member.version == null
                || member.enabled == null;

            button.addEventListener('click', () => {
                openMemberEditor(member);
            });

            actions.appendChild(button);
        } else {
            actions.textContent = '—';
        }

        row.appendChild(actions);

        fragment.appendChild(row);
    }

    $('memberRows').replaceChildren(fragment);
}

async function loadMembers(targetPage = 1) {
    const request = ++memberRequest;

    $('memberSearchButton').disabled = true;
    $('memberPrevButton').disabled = true;
    $('memberNextButton').disabled = true;

    $('memberRows').replaceChildren();
    $('memberPageInfo').textContent = '';
    $('memberStatus').textContent = '正在加载会员……';

    try {
        const params = new URLSearchParams({
            q: memberQuery,
            page: String(targetPage),
            pageSize: String(MEMBER_PAGE_SIZE)
        });

        const result = await api('/manage/members?' + params);

        if (request !== memberRequest || $('app').hidden) {
            return;
        }

        memberPage = result.page;

        renderMemberRows(result.items);

        const totalPages = Math.ceil(
            result.total / result.pageSize
        );

        $('memberPageInfo').textContent = result.total === 0
            ? '共 0 位会员'
            : `共 ${result.total} 位会员，`
                + `第 ${result.page} 页 / 共 ${totalPages} 页`;

        $('memberStatus').textContent = result.items.length > 0
            ? ''
            : result.total > 0
                ? '本页暂无会员，请返回上一页或重新查询'
                : memberQuery
                    ? '没有找到符合条件的会员'
                    : '暂无会员，新增后将在这里显示';

        $('memberPrevButton').disabled = memberPage <= 1;

        $('memberNextButton').disabled =
            memberPage >= totalPages;
    } catch (error) {
        if (request !== memberRequest) {
            return;
        }

        if ($('app').hidden) {
            $('loginStatus').textContent = error.message;
            return;
        }

        $('memberStatus').textContent =
            '会员列表加载失败：' + error.message
            + '。请点击查询重试。';
    } finally {
        if (request === memberRequest) {
            $('memberSearchButton').disabled = false;
        }
    }
}

$('memberSearchForm').addEventListener('submit', event => {
    event.preventDefault();

    memberQuery = $('memberKeyword').value.trim();

    loadMembers(1);
});

$('memberPrevButton').addEventListener('click', () => {
    if (memberPage > 1) {
        loadMembers(memberPage - 1);
    }
});

$('memberNextButton').addEventListener('click', () => {
    loadMembers(memberPage + 1);
});

$('memberCreateForm').addEventListener('submit', async event => {
    event.preventDefault();

    const fields = $('memberCreateFields');
    const status = $('memberCreateStatus');

    if (fields.disabled) {
        return;
    }

    const name = $('memberName').value.trim();
    const mobile = $('memberMobile').value.trim();

    if (!name) {
        status.textContent = '姓名不能为空';
        $('memberName').focus();
        return;
    }

    if (Array.from(name).length > 24) {
        status.textContent = '姓名不能超过24个字符';
        $('memberName').focus();
        return;
    }

    if (!/^1[0-9]{10}$/.test(mobile)) {
        status.textContent = '请输入以1开头的11位手机号';
        $('memberMobile').focus();
        return;
    }

    const request = ++memberCreateRequest;

    fields.disabled = true;
    status.textContent = '正在保存会员……';

    try {
        const member = await api('/manage/members', 'POST', {
            name,
            mobile
        });

        if (request !== memberCreateRequest || $('app').hidden) {
            return;
        }

        $('memberCreateForm').reset();

        status.textContent = `已新增会员：${member.name}`;

        memberQuery = '';
        $('memberKeyword').value = '';

        await loadMembers(1);
    } catch (error) {
        if (request !== memberCreateRequest || $('app').hidden) {
            return;
        }

        status.textContent = error instanceof TypeError
            ? '未收到保存结果，请先按手机号查询确认，再决定是否重试。'
            : '保存未完成：' + error.message;
    } finally {
        if (request === memberCreateRequest) {
            fields.disabled = false;
        }
    }
});

function closeMemberEditor() {
    memberEditRequest += 1;
    memberEditing = null;

    $('memberEditSection').hidden = true;
    $('memberEditForm').reset();
    $('memberEditFields').disabled = false;
    $('memberEditId').textContent = '';
    $('memberEditStatus').textContent = '';
}

function openMemberEditor(member) {
    if (!memberCanEdit || $('memberEditFields').disabled) {
        return;
    }

    closeMemberEditor();

    memberEditing = { ...member };

    $('memberEditId').textContent = member.id;
    $('memberEditName').value = member.name;
    $('memberEditMobile').value = member.mobile ?? '';
    $('memberEditEnabled').value = String(member.enabled);

    $('memberEditNotice').textContent = '';
    $('memberEditSection').hidden = false;

    $('memberEditName').focus();
}

$('memberEditCancel').addEventListener('click', () => {
    closeMemberEditor();
});

$('memberEditForm').addEventListener('submit', async event => {
    event.preventDefault();

    const fields = $('memberEditFields');
    const status = $('memberEditStatus');

    if (!memberCanEdit || !memberEditing || fields.disabled) {
        return;
    }

    const name = $('memberEditName').value.trim();
    const mobile = $('memberEditMobile').value.trim();
    const enabled = Number($('memberEditEnabled').value);

    if (!name) {
        status.textContent = '姓名不能为空';
        $('memberEditName').focus();
        return;
    }

    if (Array.from(name).length > 24) {
        status.textContent = '姓名不能超过24个字符';
        $('memberEditName').focus();
        return;
    }

    if (!/^1[0-9]{10}$/.test(mobile)) {
        status.textContent = '请输入以1开头的11位手机号';
        $('memberEditMobile').focus();
        return;
    }

    if (enabled !== 0 && enabled !== 1) {
        status.textContent = '请选择有效的会员状态';
        return;
    }

    const original = { ...memberEditing };

    if (original.enabled === 1 && enabled === 0) {
        const confirmed = window.confirm(
            `确定停用会员“${original.name}”吗？`
            + '停用后，该会员的已有会话将失效。'
        );

        if (!confirmed) {
            return;
        }
    }

    const request = ++memberEditRequest;

    fields.disabled = true;
    status.textContent = '正在保存修改……';
    $('memberEditNotice').textContent = '';

    try {
        const saved = await api(
            '/manage/members/' + encodeURIComponent(original.id),
            'PUT',
            {
                name,
                mobile,
                enabled,
                version: original.version
            }
        );

        if (request !== memberEditRequest || $('app').hidden) {
            return;
        }

        closeMemberEditor();

        $('memberEditNotice').textContent =
            `已更新会员：${saved.name}`;

        await loadMembers(memberPage);
    } catch (error) {
        if (request !== memberEditRequest || $('app').hidden) {
            return;
        }

        status.textContent = error instanceof TypeError
            ? '未收到保存结果，请先取消编辑并重新查询，'
                + '确认当前资料后再操作。'
            : '保存未完成：' + error.message;
    } finally {
        if (request === memberEditRequest) {
            fields.disabled = false;
        }
    }
});

function resetCore() {
    coreResetControls();
    currentActor = null;
    coreMembers = [];
    coreVehicles = [];
    coreServices = [];
    coreCards = [];
    coreOrders = [];

    for (const id of [
        'vehicleRows',
        'serviceRows',
        'cardRows',
        'orderRows'
    ]) {
        $(id).replaceChildren();
    }

    for (const id of [
        'vehicleStatus',
        'serviceStatus',
        'cardStatus',
        'orderStatus'
    ]) {
        $(id).textContent = '';
    }
}

function option(value, label) {
    const item = document.createElement('option');
    item.value = value;
    item.textContent = label;
    return item;
}

function replaceOptions(selectId, items, emptyLabel) {
    const select = $(selectId);
    const selected = select.value;
    const nodes = [];

    if (emptyLabel !== undefined) {
        nodes.push(option('', emptyLabel));
    }

    for (const item of items) {
        nodes.push(option(item.value, item.label));
    }

    select.replaceChildren(...nodes);

    if (Array.from(select.options).some(item => item.value === selected)) {
        select.value = selected;
    }
}

async function loadCore() { return coreLoadAll(true); }

function renderCore() {
    renderVehicles();
    renderServices();
    renderCards();
    renderOrders();
}

function renderVehicles() {
    const rows = coreVehicles.map(vehicle => {
        const row = document.createElement('tr');
        for (const value of [
            vehicle.plate,
            vehicle.model,
            vehicle.memberName,
            vehicle.mobile ?? '未登记'
        ]) {
            const cell = document.createElement('td');
            cell.textContent = value;
            row.appendChild(cell);
        }
        return row;
    });
    $('vehicleRows').replaceChildren(...rows);
}

function renderServices() {
    const rows = coreServices.map(service => {
        const row = document.createElement('tr');

        for (const value of [
            service.name,
            service.category,
            `${service.minutes} 分钟`,
            `¥${(service.priceFen / 100).toFixed(2)}`,
            service.active === 1 ? '上架' : '下架'
        ]) {
            const cell = document.createElement('td');
            cell.textContent = value;
            row.appendChild(cell);
        }

        const actions = document.createElement('td');
        if (currentActor?.role === 'admin') {
            const edit = document.createElement('button');
            edit.type = 'button';
            edit.textContent = '编辑';
            edit.addEventListener('click', () => editService(service));
            actions.appendChild(edit);
        } else {
            actions.textContent = '—';
        }
        row.appendChild(actions);
        return row;
    });

    $('serviceRows').replaceChildren(...rows);
}

function renderCards() {
    const rows = coreCards.map(card => {
        const row = document.createElement('tr');
        for (const value of [
            card.id,
            card.memberName,
            card.serviceName,
            card.total,
            card.used,
            card.remaining,
            card.held,
            card.available
        ]) {
            const cell = document.createElement('td');
            cell.textContent = value;
            row.appendChild(cell);
        }
        return row;
    });
    $('cardRows').replaceChildren(...rows);
}

function renderOrders() {
    const labels = {
        pending: '待接单',
        working: '施工中',
        done: '已完工',
        canceled: '已取消'
    };

    const rows = coreOrders.map(order => {
        const row = document.createElement('tr');
        for (const value of [
            `${order.visitDate} ${order.slot}`,
            order.memberName,
            order.plate,
            order.serviceName,
            order.cardId || '不使用',
            labels[order.status] || order.status,
            order.staffName || '未接单'
        ]) {
            const cell = document.createElement('td');
            cell.textContent = value;
            row.appendChild(cell);
        }

        const actions = document.createElement('td');
        const buttons = [];
        if (order.status === 'pending') {
            buttons.push(['接单', 'accept'], ['取消', 'cancel']);
        } else if (order.status === 'working') {
            buttons.push(['完工核销', 'finish'], ['取消', 'cancel']);
        }

        for (const [label, action] of buttons) {
            const button = document.createElement('button');
            button.type = 'button';
            button.textContent = label;
            button.addEventListener('click', () => transitionOrder(order, action));
            actions.appendChild(button);
        }
        if (buttons.length === 0) {
            actions.textContent = '—';
        }
        row.appendChild(actions);
        return row;
    });

    $('orderRows').replaceChildren(...rows);
}

function clearServiceEditor() {
    $('serviceForm').reset();
    $('serviceId').value = '';
    $('serviceFormTitle').textContent = '新增服务';
    $('serviceCancelEdit').hidden = true;
}

function editService(service) {
    if ($('serviceForm').dataset.busy === 'true') return;
    $('serviceId').value = service.id;
    $('serviceName').value = service.name;
    $('serviceCategory').value = service.category;
    $('serviceMinutes').value = service.minutes;
    $('servicePrice').value = fenToYuan(service.priceFen);
    $('serviceActive').value = String(service.active);
    $('serviceFormTitle').textContent = '编辑服务';
    $('serviceCancelEdit').hidden = false;
    $('serviceName').focus();
}

$('serviceCancelEdit').addEventListener('click', clearServiceEditor);

