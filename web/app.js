'use strict';
const $ = selector => document.querySelector(selector);
async function request(path, data) {
  const res = await fetch('/api/' + path, data ? {
    method: 'POST', headers: {'X-Kiosk':'1'}, body: new URLSearchParams(data)
  } : {});
  if (res.status === 401 && path !== 'login') AdminLoginView.showLoginView();
  if (!res.ok) throw new Error(await res.text());
  return res;
}
const message = err => err instanceof TypeError ? '서버에 연결할 수 없습니다. 다시 시도해 주세요.' : err.message;

// UML의 화면 객체에 대응한다. 비밀번호는 로그인 시도 후 지운다.
const AdminLoginView = {
  async openLoginView() {
    try { await OrderManageView.moveToManageView(); }
    catch (e) { this.showLoginView(); if (e instanceof TypeError) $('#error').textContent = message(e); }
  },
  showLoginView() {
    document.dispatchEvent(new Event('admin-reset'));
    $('#manage').hidden = $('#logout').hidden = true;
    $('#login').hidden = false;
    $('#loginForm').reset();
    $('tbody').replaceChildren();
    $('#selectStatus').replaceChildren();
    $('#error').textContent = '';
    OrderManageView.rows = [];
    OrderManageView.filter = '전체';
    OrderManageView.version++;
    $('#inputId').focus();
  },
  async onClickLogin(e) {
    e.preventDefault();
    $('#btnLogin').disabled = true;
    try {
      await request('login', {id:$('#inputId').value, pw:$('#inputPw').value});
      await OrderManageView.moveToManageView();
    } catch (err) { $('#error').textContent = message(err); }
    finally { $('#inputPw').value = ''; $('#btnLogin').disabled = false; }
  }
};

const OrderManageView = {
  rows: [], filter: '전체', version: 0,
  async moveToManageView() {
    if (await this.onSelectOrderList()) this.showManageView();
  },
  showManageView() {
    $('#login').hidden = true;
    $('#manage').hidden = $('#logout').hidden = false;
    $('#notice').textContent = '';
  },
  async onSelectOrderList() {
    const version = ++this.version;
    const rows = await (await request('orders')).json();
    if (version !== this.version) return false;
    const changed = JSON.stringify(this.rows) !== JSON.stringify(rows);
    this.rows = rows;
    $('#stamp').textContent = new Date().toLocaleTimeString('ko-KR') + ' 기준';
    if (changed || !$('#selectStatus').childElementCount) this.showOrderList();
    return true;
  },
  showOrderList() {
    const nav = $('#selectStatus'), body = $('tbody');
    nav.replaceChildren();
    body.replaceChildren();
    const by = stage => this.rows.filter(o => stage === '전체' || o.status === stage);
    for (const stage of ['전체','접수','준비중','완료']) {
      const tab = document.createElement('button');
      tab.textContent = stage + '  ' + by(stage).length;
      tab.setAttribute('aria-pressed', String(this.filter === stage));
      tab.onclick = () => { this.filter = stage; this.showOrderList(); $('#notice').textContent = ''; };
      nav.append(tab);
    }
    $('#empty').hidden = by(this.filter).length > 0;
    for (const o of by(this.filter)) {
      const row = body.insertRow();
      row.insertCell().textContent = '#' + o.id;
      row.insertCell().textContent = o.time.slice(5,16).replace('T',' ').replace('-','/');
      const details = row.insertCell();
      if (!o.items.length) details.textContent = o.menu;
      for (const item of o.items) {
        const line = document.createElement('div'), option = document.createElement('span');
        line.textContent = item.name + ' × ' + item.qty;
        option.textContent = item.options + ' · ' + (item.qty*item.unit).toLocaleString('ko-KR') + '원';
        line.append(option);
        details.append(line);
      }
      if (o.method) {
        const paid = document.createElement('div');
        paid.className = 'paid';
        paid.textContent = '모의 ' + (o.method === 'card' ? '카드' : '간편결제') + ' · 합계 ' + o.total.toLocaleString('ko-KR') + '원';
        details.append(paid);
      }
      row.insertCell().textContent = o.qty;
      row.insertCell().textContent = o.type;
      const badge = document.createElement('span');
      badge.className = 'badge ' + o.status;
      badge.textContent = o.status;
      row.insertCell().append(badge);
      const action = row.insertCell();
      if (o.status === '완료') { action.textContent = '처리 완료'; continue; }
      const button = document.createElement('button');
      button.className = 'btnChangeStatus' + (o.status === '접수' ? ' primary' : '');
      button.textContent = o.status === '접수' ? '준비 시작' : '완료 처리';
      button.onclick = () => { button.disabled = true; this.onChangeStatus(o, button); };
      action.append(button);
    }
  },
  async onChangeStatus(o, button) {
    const next = o.status === '접수' ? '준비중' : '완료';
    let result;
    try {
      await request('status', {id:o.id, expected:o.status, next});
      result = '#' + o.id + ' 주문을 ' + next + ' 상태로 변경했습니다.';
    } catch (e) { result = message(e); }
    finally { button.disabled = false; }
    await this.showChangedOrders(result);
  },
  async showChangedOrders(result) {
    try { if (await this.onSelectOrderList()) $('#notice').textContent = result; }
    catch (e) { $('#notice').textContent = message(e); }
  }
};
$('#loginForm').onsubmit = e => AdminLoginView.onClickLogin(e);
$('#reload').onclick = () => OrderManageView.showChangedOrders('주문 내역을 새로 불러왔습니다.');
$('#logout').onclick = async () => {
  try { await request('logout', {}); AdminLoginView.showLoginView(); }
  catch (e) { $('#notice').textContent = message(e); }
};
AdminLoginView.openLoginView();
// 자동 조회는 현재 필터와 처리 결과를 유지한다.
let refreshing = false;
setInterval(async () => {
  if ($('#manage').hidden || refreshing || $('.btnChangeStatus:disabled')) return;
  refreshing = true;
  try { await OrderManageView.onSelectOrderList(); }
  catch (e) { $('#stamp').textContent = '자동 갱신 지연'; }
  finally { refreshing = false; }
}, 3000);

