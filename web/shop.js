'use strict';
const $ = selector => document.querySelector(selector);
const won = n => pack.language === 'en' ? '₩' + n.toLocaleString('en-US') : n.toLocaleString('ko-KR') + '원';
const escapeText = s => String(s).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');
const state = { menu: [], cart: [], keys: new Set(), range: 'all', method: 'card', busy: false, type: '', key: null };
// 영어 화면에서는 점주가 입력한 영어 이름을 먼저 쓰고, 없으면 기본 번역이나 등록한 이름을 쓴다.
const menuName = name => (pack.language === 'en' && state.menu.find(m => m.name === name)?.en) || t(name);
const total = () => state.cart.reduce((n, line) => n + line.unit * line.qty, 0);
let toastTimer, lastAction = Date.now(), generation = 0;
function toast(text) {
    VoiceGuide.say(text); $('#toast').textContent = text; $('#toast').hidden = false;
    clearTimeout(toastTimer); toastTimer = setTimeout(() => $('#toast').hidden = true, 2600);
}
async function api(path, data) {
    let r;
    try {
        r = await fetch('/api/' + path, {
            signal: AbortSignal.timeout(9000), ...(data ? {
                method: 'POST', headers: { 'X-Kiosk': '1' }, body: new URLSearchParams(data)
            } : {})
        });
    } catch { throw new Error(t('서버 연결을 확인하고 다시 시도해 주세요.')); }
    if (!r.ok) throw new Error(t(await r.text()));
    return r.json();
}
function button(text, onClick, active) {
    const b = document.createElement('button');
    b.textContent = t(text); b.onclick = onClick;
    if (active !== undefined) b.setAttribute('aria-pressed', String(active));
    return b;
}
function choose(group, labels, current, cb) {
    $(group).replaceChildren(...Object.entries(labels).map(([v, label]) =>
        button(label, () => cb(v), v === current)));
}
function screen(id) {
    for (const n of ['welcome', 'shop', 'ticket']) $('#' + n).hidden = n !== id;
    $('#home').hidden = id !== 'shop';
    window.scrollTo(0, 0); lastAction = Date.now();
}

// 관리자가 고르는 음료 색. 이름은 서버의 MenuAdminController.COLORS와 같아야 한다.
const drinkColors = {
    darkBrown: '61301f', lightBrown: 'ba8055', cream: 'ead3a2', gray: '817274', mint: '74cbb0', green: '7ba845',
    yellow: 'f0c030', orange: 'f58a3c', red: 'd6323a', pink: 'f39ab0', purple: '8076b5', sky: '6bbfe8',
};
// 색과 토핑이 다른 컵을 그린다. 색을 고르지 않은 기본 메뉴 14개는 정해진 그림을 쓰고, 나머지는 카테고리에 맞춘다.
function drink({ id, category, color }) {
    const base = !color && id <= 14;
    const colors = ['', '61301f', 'ba8055', 'dfa364', '794335', 'ac663c', '729346', '8c4930', '817274',
        'f27551', 'eebf32', '84b74d', 'ec6972', 'fbad32', '8076b5'];
    const c = '#' + (drinkColors[color] || colors[id] || colors[1 + (id % 14)]), dark = base && id === 1;
    const smoothie = base ? id >= 12 : category === '스무디', fruit = base ? id >= 9 : smoothie || category === '에이드';
    const ice = Array.from({ length: 6 }, (_, i) => {
        const x = 77 + 24 * (i % 3), y = 52 + Math.floor(i / 3) * 27;
        return '<rect x="' + x + '" y="' + y + '" width="21" height="22" rx="5" fill="#fff" opacity=".36" transform="rotate(' + ((i * 17) % 40 - 20) + ' ' + x + ' ' + y + ')"/>';
    }).join('');
    return `<svg viewBox="0 0 220 160" aria-hidden="true">
    <defs><linearGradient id="g${id}" x2=".3" y2="1">
      <stop stop-color="${dark ? '#1e1009' : c}"/><stop offset=".5" stop-color="${c}"/>
      <stop offset="1" stop-color="${dark ? '#a65e2b' : fruit ? '#fff2c0' : '#fff7dc'}"/></linearGradient></defs>
    <circle cx="110" cy="79" r="70" fill="${c}" opacity=".09"/>
    <ellipse cx="112" cy="142" rx="62" ry="8" fill="#22352e" opacity=".15"/>
    <path d="M66 42H154L144 133Q110 146 76 133Z" fill="url(#g${id})" stroke="#fff" stroke-width="3"/>
    <ellipse cx="110" cy="42" rx="45" ry="9" fill="${c}" stroke="#fffbef" stroke-width="4"/>
    <path d="M120 57L144 10" stroke="#225747" stroke-width="6" stroke-linecap="round"/>
    ${!smoothie ? ice : '<path d="M66 42Q75 24 93 28Q106 4 126 25Q145 21 154 42Q111 55 66 42Z" fill="' + c + '"/>'}
    ${fruit ? '<circle cx="78" cy="39" r="20" fill="' + c + '" stroke="#fff2ca" stroke-width="5"/><path d="M62 39H94M78 23V55M66 27L90 51M66 51L90 27" stroke="#fff2ca" stroke-width="2"/><path d="M76 25Q68 5 46 17Q54 35 76 25" fill="#346d45"/>' : ''}
    <path d="M72 53L81 127" stroke="white" stroke-width="5" opacity=".55"/>
    <circle cx="110" cy="98" r="21" fill="#185346"/><path d="M95 96a15 15 0 0 0 30 0Z" fill="#ffd39a"/>
  </svg>`;
}
const StartView = {
    async onSelectDiningType(type) {
        if (state.busy) return;
        state.busy = true;
        try {
            $('#toast').textContent = t('메뉴를 불러오는 중입니다.'); $('#toast').hidden = false;
            state.menu = await api('menu'); $('#toast').hidden = true; state.type = type; $('#type').textContent = t(type);
            MenuView.showCategories(); MenuView.onSelectCategory('전체'); CartView.draw(); screen('shop'); VoiceGuide.repeat();
        } catch (e) { toast(e.message); } finally { state.busy = false; }
    }
};
const MenuView = {
    showCategories() {
        const cats = ['전체', ...new Set(state.menu.map(m => m.category))];
        $('#cats').replaceChildren(...cats.map(c => {
            const tab = button(c, () => { this.onSelectCategory(c); VoiceGuide.say(t(c)); });
            tab.dataset.category = c; return tab;
        }));
    },
    onSelectCategory(category) {
        this.category = category;
        generation++;
        $('#finder').hidden = true;
        for (const b of $('#cats').children) b.setAttribute('aria-pressed', String(b.dataset.category === category));
        this.showMenus(state.menu.filter(m => category === '전체' || m.category === category));
    },
    showMenus(list) {
        if (!state.menu.length) {
            $('#grid').textContent = t('현재 등록된 메뉴가 없습니다.'); return;
        }
        $('#grid').replaceChildren(...list.map(m => {
            const card = button('', () => this.onSelectMenu(m));
            card.className = 'card'; card.disabled = m.sold;
            const reason = m.matches ? t('일치') + ' · ' + m.matches.map(k => t(k)).join(' · ') : t(m.hot ? 'ICE / HOT' : 'ICE ONLY');
            card.innerHTML = drink(m) + '<div class="copy"><strong>' + escapeText(menuName(m.name)) + '</strong><b>' +
                (m.sold ? t('품절') : won(m.price)) + '</b><small>' + escapeText(reason) + '</small></div>';
            return card;
        }));
    },
    onSelectMenu(m) {
        if (m.sold) return;
        this.current = m; this.qty = 1; $('#pick').reset();
        $('#name').textContent = menuName(m.name);
        $('#detail').innerHTML = '<p>' + won(m.price) + ' &nbsp; ' + escapeText(m.keywords.map(k => t(k)).join(' · ')) + '</p>';
        $('#temps').innerHTML = '<label><input type="radio" name="temp" value="ice" checked> ' + t('아이스') + '</label>' +
            (m.hot ? '<label><input type="radio" name="temp" value="hot"> ' + t('핫') + '</label>' : '');
        for (const [key, allowed] of [['size', m.large], ['set', m.cookie]]) {
            const option = $('#pick').elements[key][1];
            option.disabled = !allowed; option.parentElement.hidden = !allowed;
        }
        this.update(0); $('#options').showModal(); VoiceGuide.repeat();
    },
    update(delta) {
        this.qty = Math.min(20, Math.max(1, this.qty + delta));
        const { temp, size, set } = $('#pick').elements;
        const unit = this.current.price + (size.value === 'L' ? 700 : 0) + (set.value === '1' ? 1500 : 0);
        this.item = {
            id: this.current.id, rev: this.current.rev, name: this.current.name, unit, qty: this.qty, temp: temp.value,
            size: size.value, set: set.value, options: [temp.value === 'hot' ? '핫' : '아이스', size.value === 'L' ? '라지' : '레귤러',
            set.value === '1' ? '쿠키 세트' : '단품'].join(' · ')
        };
        $('#qty').textContent = this.qty; $('#less').disabled = this.qty === 1; $('#more').disabled = this.qty === 20;
        $('#add').textContent = won(unit * this.qty) + ' ' + t('담기');
        if ($('#options').open) VoiceGuide.say(translateOptions(this.item.options) + '. ' + t('수량') + ' ' + this.qty + '. ' + $('#add').textContent);
    }
};
const RecommendView = {
    moveToRecommendView() {
        generation++; $('#finder').hidden = false;
        for (const b of $('#cats').children) b.setAttribute('aria-pressed', 'false');
        this.showKeywords();
    },
    showKeywords() {
        generation++; $('#grid').replaceChildren(); $('#advice').textContent = '';
        choose('#ranges', { all: '상관없음', low: '4천원 미만', mid: '4천원대', high: '5천원 이상' }, state.range,
            v => { state.range = v; this.showKeywords(); });
        const keys = [...new Set(state.menu.flatMap(m => m.keywords))];
        $('#keys').replaceChildren(...keys.map(k => button(k, () => {
            state.keys.has(k) ? state.keys.delete(k) : state.keys.add(k); this.showKeywords();
        }, state.keys.has(k))));
    },
    async onClickRecommend() {
        const version = ++generation;
        if (!state.keys.size) { $('#advice').textContent = t('키워드를 하나 이상 골라 주세요.'); VoiceGuide.repeat(); return; }
        $('#advice').textContent = t('추천 음료를 찾고 있어요.');
        try {
            const choices = await api('recommend', { range: state.range, keys: [...state.keys].join(',') });
            if (version !== generation) return;
            $('#advice').textContent = choices.length ? t('추천 음료 {0}종 · 일치한 키워드를 확인해 보세요.', choices.length) :
                t('조건에 맞는 음료가 없어요. 가격대나 키워드를 바꿔 보세요.');
            VoiceGuide.say($('#advice').textContent);
            MenuView.showMenus(choices.map(c => ({ ...state.menu.find(m => m.id === c.id), matches: c.matches })));
        } catch (e) { if (version === generation) $('#advice').textContent = e.message; }
    }
};
const CartView = {
    addItem(item) {
        const old = state.cart.find(l => l.id === item.id && l.options === item.options);
        if (old && old.qty + item.qty > 20) { alert(t('동일한 옵션은 최대 20잔까지 담을 수 있습니다.')); return; }
        if (!old && state.cart.length >= 30) { alert(t('서로 다른 메뉴와 옵션은 30건까지 담을 수 있습니다.')); return; }
        if (old) old.qty += item.qty; else state.cart.push(item);
        $('#options').close(); this.draw(); toast(t('{0} {1}잔을 담았습니다.', menuName(item.name), item.qty));
    },
    draw(keepKey = false) {
        if (!keepKey) state.key = null;
        $('#lines').replaceChildren();
        if (!state.cart.length) $('#lines').innerHTML = '<p>' + escapeText(t('원하는 음료를 담아 주세요.')) + '</p>';
        state.cart.forEach((item, i) => {
            const div = document.createElement('div'); div.className = 'item';
            div.innerHTML = '<strong>' + escapeText(menuName(item.name)) + '</strong><p>' + escapeText(translateOptions(item.options)) + '</p>';
            const bar = document.createElement('div'); bar.className = 'bar';
            const dec = button('−', () => { item.qty--; this.draw(); }), inc = button('+', () => { item.qty++; this.draw(); });
            dec.disabled = item.qty <= 1; inc.disabled = item.qty >= 20;
            const remove = button('삭제', () => { state.cart.splice(i, 1); this.draw(); }); remove.className = 'remove';
            const sum = document.createElement('b'); sum.textContent = won(item.qty * item.unit);
            dec.setAttribute('aria-label', menuName(item.name) + ' ' + t('수량 감소'));
            inc.setAttribute('aria-label', menuName(item.name) + ' ' + t('수량 증가'));
            bar.append(dec, String(item.qty), inc, remove, sum); div.append(bar); $('#lines').append(div);
        });
        const n = state.cart.reduce((s, i) => s + i.qty, 0);
        $('#count').textContent = n; $('#total').textContent = won(total());
        $('#checkout').disabled = $('#clear').disabled = !n;
        $('#jump').hidden = !n; $('#jump').textContent = t('장바구니 {0}잔 · {1}', n, won(total()));
        if (!keepKey && !$('#shop').hidden && !$('#options').open) VoiceGuide.say($('#jump').textContent);
    }
};
function bill(items, amount) {
    return items.map(i => '<div class="item"><b>' + escapeText(menuName(i.name)) + ' × ' + i.qty + ' · ' + won(i.unit * i.qty) +
        '</b><p>' + escapeText(translateOptions(i.options)) + '</p></div>').join('') + '<div class="bar sum">' + t('합계') + '<strong>' + won(amount) + '</strong></div>';
}
const PaymentView = {
    open() {
        if (!state.cart.length) return;
        $('#bill').innerHTML = '<h3>' + t('{0} 주문', t(state.type)) + '</h3>' + bill(state.cart, total());
        $('#mode').value = 'ok'; $('#failure').textContent = ''; this.methods();
        $('#confirm').textContent = won(total()) + ' ' + t('모의 결제'); $('#pay').showModal(); VoiceGuide.repeat();
    },
    methods() {
        choose('#methods', { card: '신용·체크카드', pay: '간편결제' }, state.method,
            method => { state.method = method; this.methods(); VoiceGuide.say($('#methods [aria-pressed=true]').textContent); });
    },
    async pay() {
        if (state.busy || !state.cart.length) return;
        state.busy = true;
        const key = state.key ??= crypto.randomUUID();
        const items = state.cart.map(i => [i.id, i.qty, i.temp, i.size, i.set, i.rev].join(',')).join(';');
        $('#pay').querySelectorAll('button,select').forEach(b => b.disabled = true);
        $('#failure').textContent = t('승인 요청 중입니다.');
        try {
            const data = await api('checkout', { key, items, type: state.type, method: state.method, amount: total(), mode: $('#mode').value });
            $('#pay').close(); state.cart = []; generation++;
            TicketView.show(data); VoiceGuide.repeat();
        } catch (e) { $('#failure').textContent = e.message; VoiceGuide.say(e.message); }
        finally { state.busy = false; $('#pay').querySelectorAll('button,select').forEach(b => b.disabled = false); }
    }
};
// 주문한 순간의 대기 현황만 보여 주고 다음 손님을 위해 첫 화면으로 돌아간다.
const TicketView = {
    show(ticket) {
        this.latest = ticket; screen('ticket'); $('#num').textContent = '#' + ticket.id;
        $('#receipt').innerHTML = '<h2>' + t('오후커피 · 모의 영수증') + ' #' + ticket.id + '</h2><p>' + t(ticket.type) + ' · ' +
            t(ticket.method === 'card' ? '신용·체크카드' : '간편결제') + '</p>' + bill(ticket.items, ticket.total) + '<button id="print">' + t('영수증 인쇄') + '</button>';
        $('#print').onclick = () => { window.print(); lastAction = Date.now(); };
        // 실제 매장처럼 주문번호표는 항상 출력된 것으로 안내하고, 영수증만 손님이 고른다.
        $('#slip').textContent = t('주문번호표가 출력됐어요. 번호표를 챙겨 주세요.');
        $('#progress').textContent = t('주문이 접수됐어요');
        $('#ahead').textContent = t('앞선 주문 {0}건 · 대기 음료 {1}잔', ticket.ahead, ticket.cups);
    }
};
SettingsView.init();
// 메뉴 목록의 3번 그림과 색상 id가 겹치지 않게 한다.
$('#art').innerHTML = drink({ id: 3 }).replaceAll('g3', 'gArt');
// 메뉴가 변경된 경우에만 화면을 갱신한다. 변경된 항목을 임의의 가격으로 결제하지 않는다.
let syncing = false;
async function refreshMenu() {
    if (syncing || state.busy || $('#shop').hidden || $('#timeout').open) return;
    syncing = true;
    try {
        const next = await api('menu');
        if (state.busy || $('#shop').hidden || JSON.stringify(next) === JSON.stringify(state.menu)) return;
        const changed = id => state.menu.find(m => m.id === id)?.rev !== next.find(m => m.id === id)?.rev;
        const affected = state.cart.some(item => changed(item.id));
        const editing = $('#options').open && changed(MenuView.current.id);
        if (editing) $('#options').close();
        if (affected) {
            $('#pay').close();
            state.cart = state.cart.filter(item => !changed(item.id));
            CartView.draw();
        }
        state.menu = next;
        state.keys = new Set([...state.keys].filter(k => next.some(m => m.keywords.includes(k))));
        MenuView.showCategories();
        if ($('#finder').hidden) {
            const cat = MenuView.category;
            MenuView.onSelectCategory(next.some(m => m.category === cat) ? cat : '전체');
        } else {
            RecommendView.moveToRecommendView();
            if (state.keys.size) RecommendView.onClickRecommend();
        }
        toast(affected ? t('변경된 메뉴를 장바구니에서 뺐습니다. 다시 선택해 주세요.') :
            editing ? t('옵션이 변경되었습니다. 다시 선택해 주세요.') : t('최신 메뉴로 갱신했습니다.'));
    } catch { /* 연결을 복구하면 다음 주기에 다시 조회한다. */ }
    finally { syncing = false; }
}
setInterval(refreshMenu, 3000);
// 같은 브라우저의 점주 탭이 저장하면 데이터는 서버에서 곧바로 다시 읽는다.
const catalogChannel = typeof BroadcastChannel === 'function' ? new BroadcastChannel('kiosk-menu') : null;
if (catalogChannel) catalogChannel.onmessage = refreshMenu;
window.addEventListener('focus', refreshMenu);
$('#dine').onclick = () => StartView.onSelectDiningType('매장');
$('#take').onclick = () => StartView.onSelectDiningType('포장');
$('#home').onclick = () => { if (!state.cart.length || confirm(t('현재 주문을 취소하고 처음으로 돌아갈까요?'))) location.reload(); };
$('#suggest').onclick = () => { RecommendView.moveToRecommendView(); VoiceGuide.repeat(); };
$('#recommend').onclick = () => RecommendView.onClickRecommend();
$('#less').onclick = () => MenuView.update(-1);
$('#more').onclick = () => MenuView.update(1);
$('#pick').onchange = () => MenuView.update(0);
$('#pick').onsubmit = e => { e.preventDefault(); CartView.addItem(MenuView.item); };
$('#clear').onclick = () => { state.cart = []; CartView.draw(); };
$('#jump').onclick = () => $('#basket').scrollIntoView({ behavior: 'smooth' });
$('#checkout').onclick = () => PaymentView.open();
$('#confirm').onclick = () => PaymentView.pay();
$('#pay').oncancel = e => { if (state.busy) e.preventDefault(); };
document.querySelectorAll('[data-close]').forEach(b => b.onclick = () => { b.closest('dialog').close(); VoiceGuide.repeat(); });
$('#yes').onclick = () => { $('#receipt').hidden = false; VoiceGuide.repeat(); };
$('#no').onclick = () => location.reload();
$('#again').onclick = () => location.reload();
for (const event of ['pointerdown', 'keydown', 'wheel']) document.addEventListener(event, () => {
    if (!$('#timeout').open) lastAction = Date.now();
});
$('#stay').onclick = () => { lastAction = Date.now(); $('#timeout').close(); VoiceGuide.repeat(); };
$('#timeout').oncancel = e => e.preventDefault();
setInterval(() => {
    if (state.busy) return;
    if (!$('#welcome').hidden && !SettingsView.easy && !VoiceGuide.enabled && pack.language === 'ko') return;
    const ordered = !$('#ticket').hidden;
    // 주문 완료 화면은 15초, 쉬운 모드는 30초, 음성 안내를 듣는 손님에게는 40초 동안 보여 준다.
    const limit = ordered ? (VoiceGuide.enabled ? 40 : SettingsView.easy ? 30 : 15) : SettingsView.easy ? 180 : 100;
    const left = limit - Math.floor((Date.now() - lastAction) / 1000);
    if (left <= 0) location.reload();
    else if (ordered) $('#back').textContent = t('{0}초 후 처음 화면으로 돌아갑니다.', left);
    else if (left <= 10) {
        $('#timer').textContent = t('{0}초 후 처음 화면으로 돌아갑니다.', left);
        if (!$('#timeout').open) { $('#timeout').showModal(); VoiceGuide.repeat(); }
    }
}, 500);
