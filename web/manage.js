'use strict';
const money = n => n.toLocaleString('ko-KR') + '원';
const field = name => $('#editMenu').elements.namedItem(name);
const flags = ['hot', 'large', 'cookie', 'sold'];
const buttons = [...$('#sections').children];
const catalogChannel = typeof BroadcastChannel === 'function' ? new BroadcastChannel('kiosk-menu') : null;
function selectPane(id) {
    for (const tab of buttons) {
        const selected = tab.dataset.pane === id;
        tab.setAttribute('aria-pressed', String(selected));
        $('#' + tab.dataset.pane).hidden = !selected;
    }
}
function small(cell, text) {
    const node = document.createElement('span');
    node.textContent = text; cell.append(node);
}
const MenuAdminView = {
    list: [], version: 0,
    async load(note = '') {
        const v = ++this.version;
        try {
            const items = await (await request('menu')).json();
            if (v !== this.version) return;
            this.list = items;
            $('#categories').replaceChildren(...[...new Set(items.map(m => m.category))].map(c => new Option(c, c)));
            this.draw(); $('#menuNote').textContent = note;
        } catch (e) { if (v === this.version) $('#menuNote').textContent = message(e); }
    },
    draw() {
        const tbody = $('#menuRows'), q = $('#findMenu').value.trim().toLowerCase();
        tbody.replaceChildren();
        for (const m of this.list) {
            if (!(m.name + ' ' + m.category).toLowerCase().includes(q)) continue;
            const row = tbody.insertRow(), label = row.insertCell();
            label.textContent = m.name; small(label, m.category + ' · #' + m.id);
            row.insertCell().textContent = money(m.price);
            const opts = row.insertCell();
            opts.textContent = [m.hot ? '아이스·핫' : '아이스', m.large ? '라지' : '', m.cookie ? '쿠키 세트' : ''].filter(Boolean).join(' / ');
            small(opts, m.keywords.join(' · '));
            const status = row.insertCell(), actions = row.insertCell();
            const add = (cell, text, fn, cls = '') => {
                const b = document.createElement('button');
                b.textContent = text; b.onclick = fn; b.className = cls; cell.append(b);
            };
            add(status, m.sold ? '품절 · 판매 재개' : '판매중 · 품절 처리',
                () => this.save({ ...m, sold: !m.sold }), 'badge ' + (m.sold ? '접수' : '준비중'));
            add(actions, '수정', () => this.open(m));
            add(actions, '삭제', () => {
                if (confirm(m.name + ' 메뉴를 삭제할까요? 이전 주문과 매출 기록은 유지됩니다.'))
                    this.save(m, true);
            }, 'danger');
        }
        $('#menuCount').textContent = tbody.rows.length + '종 / 전체 ' + this.list.length + '종';
    },
    open(m) {
        this.edit = m;
        $('#editMenu').reset();
        $('#editTitle').textContent = m ? '메뉴 수정' : '메뉴 등록';
        $('#editError').textContent = '';
        if (m) {
            for (const k of ['name', 'category', 'price']) field(k).value = m[k];
            field('keywords').value = m.keywords.join(', ');
            for (const k of flags) field(k).checked = m[k];
        }
        field('price').oninput(); $('#editor').showModal();
    },
    async save(m, remove = false) {
        if (this.busy) return;
        const data = { ...m, action: remove ? 'delete' : m.id ? 'update' : 'create' };
        for (const k of flags) data[k] = m[k] ? 1 : 0;
        if (Array.isArray(m.keywords)) data.keywords = m.keywords.join(',');
        this.busy = true;
        try {
            await request('manage-menu', data);
            catalogChannel?.postMessage('refresh');
            $('#editor').close(); $('#findMenu').value = '';
            const msg = remove ? '메뉴를 삭제했습니다.' : '메뉴를 저장했습니다.';
            await this.load(msg);
            if (remove) alert(msg);
        } catch (e) {
            const text = message(e);
            if ($('#editor').open) $('#editError').textContent = text;
            else if (!$('#manage').hidden) {
                await this.load(text);
                if (remove) alert(text);
            }
        } finally { this.busy = false; }
    }
};
field('price').oninput = () => {
    const price = Number(field('price').value);
    $('#priceGroup').textContent = price > 0 ? '추천 가격대 · ' + (price < 4000 ? '4천원 미만' : price < 5000 ? '4천원대' : '5천원 이상') : '입력한 가격으로 추천 가격대가 정해집니다.';
};
$('#editMenu').onsubmit = e => {
    e.preventDefault();
    const m = { ...MenuAdminView.edit };
    for (const k of ['name', 'category', 'keywords', 'price']) m[k] = field(k).value.trim();
    for (const k of flags) m[k] = field(k).checked;
    if (!m.name || !m.category || m.category === '전체' || m.keywords.split(',').some(k => !k.trim())) {
        $('#editError').textContent = '이름, 분류와 키워드를 빠짐없이 입력하세요. 전체는 분류로 사용할 수 없습니다.'; return;
    }
    MenuAdminView.save(m);
};
$('#cancelEdit').onclick = () => $('#editor').close();
$('#addMenu').onclick = () => MenuAdminView.open();
$('#findMenu').oninput = () => MenuAdminView.draw();
$('#refreshMenu').onclick = () => MenuAdminView.load();

const SalesView = {
    version: 0,
    reset() {
        this.version++; $('#stats').hidden = true; $('#salesNote').textContent = '';
        $('#salesRows').replaceChildren();
        for (const id of ['#revenue', '#paidCount', '#soldCups']) $(id).textContent = '';
    },
    async load() {
        this.reset();
        const v = this.version, period = $('#period').value, date = $('#salesDate').value;
        if (!date) return;
        try {
            const data = await (await request('sales', { period, date })).json();
            if (v !== this.version) return;
            $('#salesNote').textContent = date + ' · ' + (data.count ? '승인된 주문 기준' : '해당 기간에 매출 데이터가 없습니다.');
            if (!data.count) return;
            $('#stats').hidden = false;
            $('#revenue').textContent = money(data.total);
            $('#paidCount').textContent = data.count + '건';
            $('#soldCups').textContent = data.cups + '잔';
            this.draw(data.rows);
        } catch (e) { if (v === this.version) $('#salesNote').textContent = message(e); }
    },
    draw(rows) {
        for (const m of rows) {
            const row = $('#salesRows').insertRow();
            for (const text of ['#' + m.id, m.name, m.qty + '잔', money(m.amount)]) row.insertCell().textContent = text;
        }
    },
    toggle(show) {
        $('#salesDetails').hidden = !show;
        $('#breakdown').setAttribute('aria-expanded', String(show));
        $('#breakdown').textContent = show ? '메뉴별 판매량 접기' : '메뉴별 판매량 보기';
    }
};
function today() {
    const d = new Date();
    return new Date(d.getTime() - 60000 * d.getTimezoneOffset()).toISOString().slice(0, 10);
}
$('#salesDate').value = today();
$('#salesDate').oninput = () => SalesView.reset();
$('#period').onchange = () => {
    const el = $('#salesDate'), month = $('#period').value === 'month', value = el.value || today();
    el.type = month ? 'month' : 'date';
    el.value = month ? value.slice(0, 7) : value.length === 7 ? value + '-01' : value;
    SalesView.load();
};
$('#salesForm').onsubmit = e => { e.preventDefault(); SalesView.load(); };
$('#breakdown').onclick = () => SalesView.toggle($('#salesDetails').hidden);
for (const tab of buttons) tab.onclick = () => {
    const id = tab.dataset.pane; selectPane(id);
    if (id === 'menuPane') MenuAdminView.load();
    if (id === 'salesPane') SalesView.load();
    if (id === 'ordersPane') OrderManageView.showChangedOrders('');
};
document.addEventListener('admin-reset', () => {
    $('#editor').close(); $('#editMenu').reset(); $('#menuRows').replaceChildren();
    MenuAdminView.version++; MenuAdminView.list = []; $('#findMenu').value = '';
    SalesView.reset(); SalesView.toggle(false); selectPane('ordersPane');
});
