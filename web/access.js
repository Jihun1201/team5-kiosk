'use strict';
// 보이는 문구와 발화 언어만 변경한다. 메뉴 ID, 옵션 코드와 서버의 한국어 값은 그대로 유지한다.
const baseLanguage={language:'ko',speech:'ko-KR',words:{}};
let pack=baseLanguage;
// 쉬운 모드의 한국어 화면과 음성에만 쓰는 말이다. 서버로 보내는 값과 관리자 화면은 바뀌지 않는다.
const easyWords={'아이스':'차갑게','핫':'뜨겁게','레귤러':'보통','라지':'크게','라지 +700원':'크게 +700원',
  '단품':'음료만','쿠키 세트':'쿠키 함께','쿠키 세트 +1,500원':'쿠키 함께 +1,500원',
  '라떼':'우유 음료','에이드':'과일 탄산음료','스무디':'과일 얼음음료',
  'ICE / HOT':'차갑게 · 뜨겁게 가능','ICE ONLY':'차갑게만 가능'};
function t(text,...values) {
  const words=SettingsView.easy&&pack.language==='ko'?easyWords:pack.words;
  const phrase=Object.hasOwn(words,text)?words[text]:text;
  return values.length?phrase.replace(/\{(\d+)\}/g,(_,i)=>String(values[i])):phrase;
}
const translateOptions=s=>s.split(' · ').map(x=>t(x)).join(' · ');
const VoiceGuide={
  enabled:false,serial:0,
  stop() {
    this.serial++;
    if(this.current)window.speechSynthesis?.cancel();
    this.current=null;
  },
  set(enabled) {
    this.stop();this.enabled=enabled;
    SettingsView.updateSwitch('#voice',enabled);
    document.querySelectorAll('.speechTools,.preferences .replay').forEach(el=>el.hidden=!enabled);
    $('#voiceNotice').hidden=true;
    if(enabled)this.repeat();
  },
  unavailable() {
    this.set(false);
    $('#voiceNotice').textContent=t('기기에서 음성을 재생할 수 없습니다. 화면 안내를 확인해 주세요.');
    $('#voiceNotice').hidden=false;
  },
  say(text) {
    if(!this.enabled||!text)return;
    this.stop();
    const id=this.serial;
    try {
      const synth=window.speechSynthesis;
      const u=new SpeechSynthesisUtterance(text.replace(/₩([0-9,]+)/g,'$1 won'));
      u.lang=pack.speech;u.rate=.95;
      const matching=synth.getVoices().filter(v=>v.lang.toLowerCase().startsWith(pack.language));
      if(matching.length)u.voice=matching.find(v=>v.localService)||matching[0];
      u.onend=()=>{if(this.serial===id)this.current=null;};
      u.onerror=()=>{if(this.serial===id)this.unavailable();};
      this.current=u;
      synth.speak(u);
    } catch { this.unavailable(); }
  },
  repeat() {
    if($('#timeout').open)return this.say($('#timer').textContent);
    if($('#options').open)return this.say([$('#name').textContent,translateOptions(MenuView.item.options),
      $('#add').textContent,t('옵션과 수량을 선택한 뒤 담기를 눌러 주세요.')].join('. '));
    if($('#pay').open)return this.say([$('#bill').innerText,$('#failure').textContent,
      t('주문을 확인하고 결제 수단을 선택해 주세요.')].join('. '));
    if(!$('#ticket').hidden)return this.say([t('주문번호'),$('#num').textContent,$('#slip').textContent.replace(/\.$/,''),$('#progress').textContent,
      $('#ahead').textContent,$('#receipt').hidden?t('영수증을 받으시겠어요?'):$('#receipt').innerText].join('. '));
    if(!$('#welcome').hidden)return this.say(t('매장 이용 또는 포장을 선택해 주세요.'));
    const prompt=$('#finder').hidden?t('음료를 선택하거나 취향으로 추천받기를 눌러 주세요.'):
      $('#advice').textContent||t('가격대와 맛을 선택하고 추천 보기를 눌러 주세요.');
    this.say(prompt+(state.cart.length?' '+$('#jump').textContent:''));
  }
};
const SettingsView={
  // 원래의 텍스트 노드만 등록해 동적 메뉴와 사용자 입력을 HTML로 해석하지 않는다.
  labels:[],cache:{ko:baseLanguage},easy:false,
  init() {
    const walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);
    while(walker.nextNode()) {
      const node=walker.currentNode;
      if(/[가-힣]/.test(node.data)&&!node.parentElement.closest('.languages'))
        this.labels.push([node,node.data]);
    }
    this.aria=[...document.querySelectorAll('[aria-label]')].map(el=>[el,el.getAttribute('aria-label')]);
    for(const code of ['ko','en'])$('#'+code).onclick=()=>this.selectLanguage(code);
    $('#voice').onclick=()=>VoiceGuide.set(!VoiceGuide.enabled);
    document.querySelectorAll('.replay').forEach(b=>b.onclick=()=>VoiceGuide.repeat());
    document.querySelectorAll('.mute').forEach(b=>b.onclick=()=>VoiceGuide.set(false));
    $('#easy').onclick=()=>this.setEasy(!this.easy);
    window.addEventListener('pagehide',()=>VoiceGuide.stop());
    document.querySelectorAll('#options,#pay').forEach(d=>d.addEventListener('cancel',()=>{
      if(!state.busy)setTimeout(()=>VoiceGuide.repeat(),0);
    }));
    window.addEventListener('pageshow',e=>{if(e.persisted)location.reload();});
  },
  updateSwitch(selector,active) {
    $(selector).setAttribute('aria-pressed',String(active));
    $(selector+' span').textContent=t(active?'켜짐':'꺼짐');
  },
  setEasy(enabled) {
    this.easy=enabled;document.body.classList.toggle('easy',enabled);
    this.apply();
    VoiceGuide.say(t(enabled?'큰 글씨와 높은 대비로 표시합니다.':'일반 화면으로 돌아갑니다.'));
  },
  async selectLanguage(code) {
    if(state.busy||code===pack.language)return;
    state.busy=true;
    $('main').inert=true;
    try {
      this.cache[code]??=await api('language/'+code);
      pack=this.cache[code];this.apply();
    } catch { toast('언어를 불러오지 못했습니다. Please retry.'); }
    finally {state.busy=false;$('main').inert=false;}
  },
  apply() {
    document.documentElement.lang=pack.language;
    document.title=t('오후커피 · 주문하기');
    for(const [node,source] of this.labels)node.data=source.replace(source.trim(),()=>t(source.trim()));
    for(const [el,source] of this.aria)el.setAttribute('aria-label',t(source));
    for(const code of ['ko','en'])$('#'+code).setAttribute('aria-pressed',String(code===pack.language));
    this.updateSwitch('#easy',this.easy);this.updateSwitch('#voice',VoiceGuide.enabled);
    $('#toast').hidden=$('#voiceNotice').hidden=true;
    if(!$('#shop').hidden) {
      $('#type').textContent=t(state.type);
      MenuView.showCategories();CartView.draw(true);
      if($('#finder').hidden)MenuView.onSelectCategory(MenuView.category);
      else {
        const ran=$('#advice').textContent!=='';
        RecommendView.showKeywords();
        if(ran)RecommendView.onClickRecommend();
      }
    } else if(!$('#ticket').hidden)TicketView.show(TicketView.latest);
    VoiceGuide.repeat();
  }
};
