'use strict';
const app = document.getElementById('app');
const notice = document.getElementById('notice');
const sample = [
  {prompt:'Which protocol securely encrypts website traffic?', options:['HTTP','HTTPS','FTP','Telnet'], correctIndex:1, seconds:20},
  {prompt:'What does the principle of least privilege mean?', options:['Grant only necessary access','Share all credentials','Disable all logs','Always run as administrator'], correctIndex:0, seconds:20},
  {prompt:'Which tool is commonly used to build containers?', options:['Wireshark','Excel','Docker','Gmail'], correctIndex:2, seconds:20}
];
let access = null, current = null, polling = false, busy = false, draft = null, toastTimer, epoch = 0;
const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
function toast(message) { notice.textContent=message; notice.hidden=false; clearTimeout(toastTimer); toastTimer=setTimeout(()=>notice.hidden=true,5000); }
async function api(path, method='GET', body, token) {
  const headers = {'Accept':'application/json'};
  if (body !== undefined) headers['Content-Type']='application/json';
  if (token) headers['X-Quiz-Token']=token;
  const response = await fetch('/api/live/rooms'+path,{method,headers,body:body===undefined?undefined:JSON.stringify(body),cache:'no-store'});
  let data; try { data=await response.json(); } catch (_) { data={}; }
  if (!response.ok) { const e=new Error(data.message||`Request failed (${response.status})`); e.status=response.status; throw e; }
  return data;
}
function landing() {
  access=null; current=null; sessionStorage.removeItem('quizrush-access');
  const join=new URLSearchParams(location.search).get('join')||'';
  app.innerHTML=`<section class="hero"><span class="pill">LEARN · PLAY · COMPETE</span><h1>Make learning<br><em>a little more fun.</em></h1><p>Host a live quiz for your class, team or friends. Enter a room code and compete in timed rounds.</p></section>
  <div class="grid"><section class="card"><div class="icon green">↗</div><h2>Join a quiz</h2><p>Get your code from your host and jump into the game.</p><form id="join-form"><label class="label" for="code">6-digit room code</label><input id="code" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" required value="${esc(join)}" placeholder="000000"><label class="label" for="nickname">Nickname</label><input id="nickname" required maxlength="24" placeholder="Your game name" autocomplete="off"><button class="primary">Join game</button></form></section>
  <section class="card"><div class="icon">✦</div><h2>Host a quiz</h2><p>Build your own four-choice questions, share a room code, and lead the competition.</p><button class="primary" data-action="build">Create a quiz</button><p class="muted">Includes a ready-to-edit cybersecurity sample.</p></section></div>`;
}
function builder() {
  app.innerHTML=`<section class="builder"><div class="heading"><div><span class="pill">HOST STUDIO</span><h1>Build your quiz</h1></div><button class="ghost small" data-action="home">Back</button></div><div class="card"><form id="create-form"><label class="label" for="title">Quiz title</label><input id="title" maxlength="80" required value="${esc(draft.title)}"><p class="muted">Select the correct choice and set the time limit for each question.</p><div id="questions">${draft.questions.map((q,i)=>`<fieldset class="question-editor" data-index="${i}"><legend>Question ${i+1}</legend><div class="heading"><h3>Round ${i+1}</h3><button type="button" class="ghost small" data-remove="${i}" ${draft.questions.length===1?'disabled':''}>Remove</button></div><label class="label" for="q${i}">Question</label><textarea id="q${i}" name="prompt" maxlength="200" required>${esc(q.prompt)}</textarea><div class="option-editor">${q.options.map((o,j)=>`<div><label class="label" for="o${i}-${j}">Option ${j+1}</label><div class="option-edit"><input type="radio" name="correct-${i}" aria-label="Option ${j+1} is correct" value="${j}" ${q.correctIndex===j?'checked':''}><input id="o${i}-${j}" name="option" maxlength="120" required value="${esc(o)}"></div></div>`).join('')}</div><label class="label" for="seconds-${i}">Seconds (5–120)</label><input id="seconds-${i}" name="seconds" type="number" required min="5" max="120" value="${q.seconds}"></fieldset>`).join('')}</div><div class="actions"><button class="secondary" type="button" data-action="add" ${draft.questions.length>=30?'disabled':''}>+ Add question</button><button type="submit">Create live room</button></div></form></div></section>`;
}
function collectDraft() {
  return {title:document.getElementById('title').value,questions:[...document.querySelectorAll('.question-editor')].map((row,i)=>({prompt:row.querySelector('[name=prompt]').value,options:[...row.querySelectorAll('[name=option]')].map(el=>el.value),correctIndex:Number(row.querySelector(`input[name="correct-${i}"]:checked`).value),seconds:Number(row.querySelector('[name=seconds]').value)}))};
}
function gameView(v, timerOnly=false) {
  if (timerOnly && current && current.phase === 'QUESTION' && v.phase === 'QUESTION') {
    const stripTime = state => ({...state,remainingMs:0});
    if (JSON.stringify(stripTime(current)) === JSON.stringify(stripTime(v))) {
      current=v;
      const timer=app.querySelector('.timer'), fill=app.querySelector('.bar>span');
      if(timer) timer.textContent=Math.ceil(v.remainingMs/1000)+'s';
      if(fill) fill.style.width=Math.min(100,v.remainingMs/(v.durationSeconds*1000)*100)+'%';
      return;
    }
  }
  current=v;
  const host=v.role==='host', lobby=v.phase==='LOBBY', question=v.phase==='QUESTION', reveal=v.phase==='REVEAL', finished=v.phase==='FINISHED';
  const heading=`<div class="game-head"><div><span class="pill">${host?'HOST VIEW':'PLAYER VIEW'} · ${v.phase}</span><h1>${esc(v.title)}</h1></div><div class="room-code">ROOM <strong>${esc(v.code)}</strong><button class="ghost small" data-action="leave">Leave</button></div></div>`;
  if (lobby) { app.innerHTML=heading+`<section class="card lobby"><span class="pill">WAITING FOR PLAYERS</span><h2>Invite everyone to join</h2><div class="lobby-code">${esc(v.code)}</div><p>Share the room code with players on the same server. For phones on your Wi-Fi, use the host’s local network address rather than localhost.</p><div class="actions" style="justify-content:center"><button class="secondary" data-action="copy">Copy invite link</button>${host?`<button data-action="advance" ${busy||!v.playerCount?'disabled':''}>Start quiz</button>`:''}</div><h3>${v.playerCount} player${v.playerCount===1?'':'s'} joined</h3><div class="names">${v.players.map(p=>`<span class="name-tag">${esc(p.nickname)}</span>`).join('')||'<span class="muted">Waiting for the first player…</span>'}</div>${host?'':'<div class="statusbox">You’re in! Waiting for the host.</div>'}</section>`; return; }
  const actualTime=Math.ceil(v.remainingMs/1000), percent=v.durationSeconds?Math.min(100,v.remainingMs/(v.durationSeconds*1000)*100):0;
  const leaderboard=`<section class="card leaderboard"><h2>${finished?'Final leaderboard':'Leaderboard'}</h2>${finished&&v.players.length?`<p class="winner">🏆 ${esc(v.players[0].nickname)} wins!</p>`:''}${v.players.map((p,i)=>`<div class="leader-row"><span class="rank">${i+1}</span><span>${esc(p.nickname)}</span><span class="score">${p.score??0} pts</span></div>`).join('')}</section>`;
  if (finished) { app.innerHTML=heading+`<div class="card lobby"><span class="pill">GAME COMPLETE</span><h2>Great game!</h2>${v.yourScore===null?'':`<p>Your score: <strong>${v.yourScore} points</strong></p>`}<button data-action="leave">Back to home</button></div>`+leaderboard;return; }
  const choices=v.options.map((o,i)=>`<button class="choice c${i} ${v.selectedOption===i?'selected':''} ${reveal&&v.correctIndex===i?'correct':''}" data-option="${i}" ${host||!question||v.selectedOption!==null||busy?'disabled':''} aria-label="Option ${i+1}: ${esc(o)}"><span class="shape">${['▲','◆','●','■'][i]}</span><span>${esc(o)}</span></button>`).join('');
  app.innerHTML=heading+`<section class="card"><div class="stats"><span>QUESTION ${v.round+1} / ${v.questionCount}</span><span class="timer">${question?actualTime+'s':'REVEALED'}</span><span>${v.answerCount}/${v.playerCount} answers</span></div><div class="bar" aria-hidden="true"><span style="width:${percent}%"></span></div><h2 class="question">${esc(v.question)}</h2><div class="choices">${choices}</div>${question&&v.selectedOption!==null?'<div class="statusbox">Answer submitted. Waiting for reveal…</div>':''}${reveal?`<div class="statusbox ${v.selectedOption===v.correctIndex?'success':''}">${host?'Correct answer: '+esc(v.options[v.correctIndex]):v.selectedOption===null?'Time’s up! Correct answer: '+esc(v.options[v.correctIndex]):v.selectedOption===v.correctIndex?'Correct! Your total: '+v.yourScore+' points':'Correct answer: '+esc(v.options[v.correctIndex])+' · Your total: '+v.yourScore+' points'}</div>`:''}${host?`<div class="actions"><button data-action="advance" ${busy?'disabled':''}>${question?'Reveal now':v.round+1===v.questionCount?'Finish game':'Next question'}</button></div>`:''}</section>${reveal?leaderboard:''}`;
}
async function connect(a) { access=a; sessionStorage.setItem('quizrush-access',JSON.stringify(a)); await poll(); }
async function poll() {
  if(!access||polling||busy) return;
  polling=true; const active=access, requestEpoch=epoch;
  try { const v=await api('/'+active.code,'GET',undefined,active.token); if(access===active&&!busy&&requestEpoch===epoch) gameView(v,true); }
  catch(e) { if(access!==active)return;if(e.status===403||e.status===404){landing();toast(e.message);}else toast('Reconnecting to the quiz…'); }
  finally { polling=false; }
}
async function mutate(action, data) {
  if (!access||busy) return;
  const active=access; busy=true; epoch++; if(current)gameView(current);
  try { const v=await api('/'+active.code+'/'+action,'POST',data,active.token);if(access===active)gameView(v); }
  catch(e){toast(e.message);}
  finally{busy=false;if(access===active){if(current)gameView(current);await poll();}}
}
app.addEventListener('submit',async e=>{
  e.preventDefault();if(busy)return;busy=true;const button=e.target.querySelector('button[type=submit],button:not([type])');if(button)button.disabled=true;
  try{let a;if(e.target.id==='join-form'){a=await api('/'+document.getElementById('code').value+'/join','POST',{nickname:document.getElementById('nickname').value});}else if(e.target.id==='create-form'){draft=collectDraft();a=await api('','POST',draft);}else return;busy=false;await connect(a);}
  catch(err){toast(err.message);}finally{busy=false;if(button)button.disabled=false;}
});
app.addEventListener('click',async e=>{
  const b=e.target.closest('button');if(!b||b.disabled) return;
  if(b.dataset.remove!==undefined){draft=collectDraft();draft.questions.splice(Number(b.dataset.remove),1);builder();return;}
  if(b.dataset.option!==undefined){if(current)await mutate('answer',{round:current.round,option:Number(b.dataset.option)});return;}
  switch(b.dataset.action){
    case 'build':draft={title:'Cybersecurity quickfire',questions:structuredClone(sample)};builder();break;
    case 'add':draft=collectDraft();draft.questions.push({prompt:'',options:['','','',''],correctIndex:0,seconds:20});builder();break;
    case 'home':case 'leave':if(busy)return;landing();break;
    case 'advance':if(current)await mutate('advance',{round:current.round,phase:current.phase});break;
    case 'copy':try{await navigator.clipboard.writeText(location.origin+'/?join='+access.code);toast('Invite copied!');}catch(_){toast('Share room code '+access.code);}break;
  }
});
try{access=JSON.parse(sessionStorage.getItem('quizrush-access'));if(!access||!/^\d{6}$/.test(access.code)||!access.token)access=null;}catch(_){access=null;}
if(access){app.innerHTML='<div class="card lobby">Reconnecting to your room…</div>';poll();}else landing();
setInterval(poll,800);
