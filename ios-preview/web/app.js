'use strict'
const $ = selector => document.querySelector(selector)
const phone = $('#phone'), app = $('#app'), main = $('main'), play = $('#play')
const disc = $('#disc'), intro = $('#intro')
const reduced = matchMedia('(prefers-reduced-motion: reduce)')
phone.classList.toggle('dark', matchMedia('(prefers-color-scheme: dark)').matches)
document.querySelectorAll('.brand').forEach(el => el.insertAdjacentHTML('afterbegin', icons.strive_logo))
$('header button').innerHTML = icons.bell
$('#ticks').innerHTML = Array.from({length:60}, (_, i) =>
  `<path d="M95 2v${i % 5 ? 3 : 7}" transform="rotate(${6*i} 95 95)" opacity="${i % 5 ? .2 : .46}" stroke-width="1.4"/>`).join('')
const ring = $('#charge')
const vehicles = ['Toyota Innova Zenix', 'Yamaha NMAX 155']
const photos = ['assets/innova.webp', 'assets/nmax.webp']
const tabs = ['Beranda','Garasi','Riwayat','Pengaturan']
const glyphs = ['house','car','clock_counter_clockwise','gear_six']
let schedule = [null,null]
let vehicle = 0, page = 0, opening = false
const km = n => n.toLocaleString('id-ID') + ' km'
const viewport = $('#viewport')
const nav = $('nav')
const themeColor = $('meta[name=theme-color]')
const openingCurve = 'cubic-bezier(.26,.05,.39,1)'
const zoomCurve = 'cubic-bezier(.31,0,.51,1)'
const animations = []
let frameId, deadline, run = 0
function reset() {
  leaveDemo()
  ++run
  cancelAnimationFrame(frameId)
  clearTimeout(deadline)
  opening = false
  intro.hidden = false
  intro.classList.remove('opening')
  app.setAttribute('inert','')
  app.setAttribute('aria-hidden','true')
  ring.style.strokeDashoffset = 490.09
  disc.innerHTML = icons.play_fill
  play.disabled = false
  themeColor.content = '#000000'
  render("login", true)
  if (run > 1) play.focus({preventScroll:true})
}
function setThemeColor() {
  themeColor.content = phone.classList.contains('dark') ? '#1c2632' : '#d3dfea'
}
function finish(id) {
  if (id !== run || !opening) return
  opening = false
  cancelAnimationFrame(frameId)
  clearTimeout(deadline)
  // The unanimated state is always an unclipped, full-size destination.
  intro.hidden = true
  $('#wake').hidden = true
  app.removeAttribute('inert')
  app.removeAttribute('aria-hidden')
  animations.splice(0).forEach(animation => animation.cancel())
  setThemeColor()
  main.focus({preventScroll:true})
}
function expand(id) {
  if (reduced.matches || !viewport.animate) return finish(id)
  const bounds = viewport.getBoundingClientRect()
  const d = disc.getBoundingClientRect()
  const x = d.left - bounds.left + d.width/2, y = d.top - bounds.top + d.height/2
  const end = Math.hypot(Math.max(x,bounds.width-x), Math.max(y,bounds.height-y)) + 2
  const circle = r => `circle(${r}px at ${x}px ${y}px)`
  const offset = `translate3d(${x-bounds.width*.5}px,${y-bounds.height*.45}px,0) scale(.34)`
  const options = {duration:880, easing:openingCurve, fill:'both'}
  if (CSS.supports('clip-path',circle(d.width/2))) {
    animations.push(viewport.animate([{clipPath:circle(d.width/2)},{clipPath:circle(end)}],options))
    const wake = $('#wake')
    wake.style.left = (x-d.width/2)+'px'
    wake.style.top = (y-d.height/2)+'px'
    wake.hidden = false
    animations.push(wake.animate([{transform:'scale(1)'},{transform:'scale('+end*2/d.width+')'}],options))
    animations.push(wake.animate([{opacity:0},{opacity:.20,offset:.16},{opacity:0,offset:.72},{opacity:0}],
      {duration:880,fill:'both'}))
  }
  const zoom = app.animate([{transform:offset},{transform:'translate3d(0,0,0) scale(1)'}], {...options,easing:zoomCurve})
  animations.push(zoom)
  intro.classList.add('opening')
  animations.push(intro.animate([{opacity:1},{opacity:0}],{...options,duration:155,delay:18}))
  zoom.onfinish = zoom.oncancel = () => finish(id)
}
play.onclick = () => {
  if (opening) return
  opening = play.disabled = true
  const id = ++run
  if (reduced.matches) return finish(id)
  let startTime
  // A suspended tab or an unsupported animation must never strand the user at 100%.
  deadline = setTimeout(() => finish(id), 2400)
  function frame(now) {
    if (!opening || id !== run) return
    if (reduced.matches) return finish(id)
    if (startTime === undefined) startTime = now
    const fraction = Math.min(1, (now-startTime)/920)
    ring.style.strokeDashoffset = 490.09*(1-fraction)
    const label = Math.floor(100*fraction)+'%'
    if (disc.textContent !== label) disc.textContent = label
    if (fraction < 1) frameId = requestAnimationFrame(frame)
    else {
      try { expand(id) } catch { finish(id) }
    }
  }
  frameId = requestAnimationFrame(frame)
}
document.addEventListener('visibilitychange', () => {
  if (document.hidden && opening) finish(run)
})
reduced.addEventListener?.('change', () => {
  if (!reduced.matches) return
  if (opening) finish(run)
  finishPhoto?.()
  stopCoast()
  main.getAnimations?.({subtree:true}).forEach(a => a.finish())
})
function home() {
  const next = schedule[vehicle]
  return `<div class="home">
    <div><div class="names">${vehicles.map((name,i)=>`<h1 class="${vehicle===i?'selected':''}" aria-hidden="${vehicle!==i}">${name}</h1>`).join('')}</div><div class="label">${icons.gauge} 0 km · Jarak tercatat</div></div>
    <div><div class="stage">${photos.map((src,i) =>
      `<img src="${src}" class="${vehicle===i?'selected':''}" aria-hidden="${vehicle!==i}" alt="${vehicles[i]}" draggable="false">`).join('')}</div>
      <div class="pager"><button data-action="previous" aria-label="Kendaraan sebelumnya">${icons.caret_left}</button>
      <i class="${vehicle?'':'selected'}"></i><i class="${vehicle?'selected':''}"></i>
      <button data-action="swap" aria-label="Kendaraan berikutnya">${icons.caret_right}</button></div></div>
    <div class="row stats">
      <button data-action="service"><span>${icons.wrench} Servis berikutnya ${icons.caret_right}</span><b>${next?km(next):'Atur jadwal'}</b><small>${next?'Target jarak':'Jadwal belum diatur'}</small></button>
      <button data-action="2"><span>${icons.path} Terakhir ${icons.caret_right}</span><b>Belum ada</b><small>Riwayat</small></button>
    </div>
    <button class="primary" data-action="trip">${icons.play_fill} Mulai perjalanan</button>
    <div class="row actions"><button class="glass" data-action="service">${icons.wrench} Bengkel</button>
      <button class="glass" data-action="stats">${icons.timer} Statistik</button></div>
  </div>`
}
function panel(action,icon,label) {
  return `<button class="panel" data-action="${action}">${icons[icon]}${label}${icons.caret_right}</button>`
}
function content(targetPage=page) {
  const name = vehicles[vehicle], next = schedule[vehicle]
  switch (targetPage) {
    case 'login': return loginView()
    case 0: return home()
    case 1: return '<h2>Garasi</h2>' + vehicles.map((v,i)=>
      `<button class="panel garage" data-action="vehicle${i}"><img src="${photos[i]}" alt=""><span>${v}<small>${i?'Motor':'Mobil'} · 0 km tercatat</small></span>${icons.caret_right}</button>`).join('')
    case 'vehicle': return `<div class="detail"><div class="row"><button class="back" data-action="1">${icons.caret_left} Garasi</button></div>
        <h1>${name}</h1><p>${vehicle?'Motor':'Mobil'} · Kendaraan aktif</p>
        <div class="stage"><img class="selected" src="${photos[vehicle]}" alt="${name}"></div>
        <div class="panel"><small>Jarak tercatat</small><strong>0 km</strong>
        <div class="pair">Servis berikutnya<b>${next?km(next):'Belum diatur'}</b></div></div>
        <button class="primary" data-action="service">${icons.wrench} ${next?'Ubah jadwal servis':'Atur jadwal servis'}</button></div>`
    case 2: return `<h2>Riwayat</h2><p>${name}</p><div class="panel">${icons.path}<h2>Belum ada perjalanan</h2><p>Pratinjau Safari tidak merekam perjalanan. Gunakan Strive di Android untuk mengukur jarak dengan GPS.</p></div>`
    case 'profile': return profileView()
    case 3: return '<h2>Pengaturan</h2>' +
      `<button class="panel profile" data-action="profile"><span class="avatar">${initials(currentUser)}</span><span>Profil saya<small>${safe(currentUser.email)}</small></span>${icons.caret_right}</button>`
      + panel('reset','arrow_counter_clockwise','Putar ulang pembuka')
      + panel('theme','gear_six',phone.classList.contains('dark')?'Gunakan tema terang':'Gunakan tema gelap')
      + '<p>Pratinjau Strive untuk Safari. Jadwal contoh hilang saat halaman dimuat ulang. Login hanya simulasi. Tidak ada akses GPS atau unggahan.</p>'
      + ['Vehicles','Phosphor-MIT','inter-OFL','manrope-OFL'].map((f,i)=>`<a href="assets/${f}.txt" target="_blank" rel="noopener">${['Foto','Ikon','Inter','Manrope'][i]}</a>`).join('')
    case 'alerts': return `<div class="row"><h2>Notifikasi</h2><button class="glass close" data-action="back" aria-label="Tutup notifikasi">${icons.x}</button></div>
      <div class="panel notice"><span class="avatar">${icons.bell}</span><h2>Pengingat servis</h2>
      <p>${name}</p><b>${next?'Servis pada '+km(next):'Belum ada jadwal servis'}</b></div>`+
      panel('service','calendar_blank',next?'Ubah jadwal servis':'Atur pengingat servis')
    case 'service': return `<button class="back" data-action="back">${icons.caret_left} Kembali</button><h2>Bengkel</h2><p>${name}</p><div class="panel"><p>Servis berikutnya</p><strong>${next?km(next):'Belum diatur'}</strong></div><h2>Pilih jarak servis</h2><p>Jadwal contoh selama pratinjau.</p>` +
      [1000,5000,10000].map(n=>panel('km'+n,next===n?'check_circle':'wrench',km(n))).join('')
    case 'stats': return `<button class="back" data-action="back">${icons.caret_left} Kembali</button><h2>Statistik</h2><p>${name}</p><div class="panel"><p>Jarak tercatat</p><strong>0 km</strong><p>0 perjalanan</p></div><div class="panel"><p>Kecepatan rata-rata</p><strong>— km/jam</strong><p>Belum ada rekaman GPS.</p></div>`
    case 'trip': return `<div class="trip">${name}<h2>Pratinjau perjalanan</h2><strong>—</strong>km/jam<div class="panel">Jarak &nbsp; — km<p>Durasi &nbsp; —</p></div><p>GPS tidak aktif di pratinjau Safari. Tidak ada perjalanan yang direkam.</p><button class="primary" data-action="0">Kembali ke beranda</button></div>`
  }
}
nav.innerHTML = '<span class="lens" aria-hidden="true"></span>' + tabs.map((name,i) =>
  `<button data-action="${i}">${icons[glyphs[i]]}${name}</button>`).join('')
const accounts=previewAccounts()
let currentUser=null, authMode='login', googleFrom='login', draftMail='', feedback=''
function safe(text) {
  const node=document.createElement('span')
  node.textContent=text
  return node.innerHTML
}
function initials(user) {
  return safe(user.name.split(/\s+/).slice(0,2).map(s=>Array.from(s)[0]).join('').toUpperCase())
}
function profileView() {
  return `<section class="identity">
    <button class="back" data-action="3">${icons.caret_left} Pengaturan</button>
    <h2>Profil saya</h2>
    <div class="panel identity-card">
      <div class="avatar">${initials(currentUser)}</div>
      <h1>${safe(currentUser.name)}</h1>
      <p>${safe(currentUser.email)}</p>
      <div class="pair">Masuk melalui<b>${currentUser.method}</b></div>
      <div class="pair">Garasi<b>${vehicles.length} kendaraan</b></div>
      <div class="pair">Kendaraan aktif<b>${vehicles[vehicle]}</b></div>
    </div>
    <button class="glass leave" data-action="logout">Keluar dari akun demo</button>
    <p class="fine">Profil dan jadwal contoh akan dihapus saat halaman dimuat ulang.</p>
  </section>`
}
function loginView() {
  const signup=authMode==='signup'
  const google=authMode==='google'
  const copy=google?'Pilih akun Google':signup?'Buat akun Strive':'Masuk ke Strive'
  const help=google?'Simulasi pemilihan akun. Tidak ada koneksi ke Google.':
    signup?'Daftarkan email contoh, lalu masuk ke garasi Anda.':'Buka garasi dan jadwal servis Anda.'
  return `<section class="login">
    <h1>${copy}</h1><p>${help}</p>
    ${google ? `
      <div class="google-picker">${accounts.googleUsers.map((user,i)=>`
        <button class="panel profile" data-action="google${i}">
          <span class="avatar">${initials(user)}</span>
          <span>${safe(user.name)}<small>${safe(user.email)}</small>
          <small>${accounts.google(i)?'Sudah terdaftar':'Belum terdaftar'}</small></span>${icons.caret_right}
        </button>`).join('')}</div>
      <p role="alert"></p>
      <button class="primary" data-action="enrollGoogle" hidden>Daftar dengan akun ini</button>
      <button class="back" data-action="cancelGoogle">${icons.caret_left} Kembali</button>
    ` : `
      <button class="google glass" data-action="google"><b aria-hidden="true">G</b> ${signup?'Daftar':'Masuk'} dengan Google</button>
      <div class="separator">atau dengan email</div>
      <form autocomplete="off">
        ${signup?'<label>Nama tampilan<input id="displayName" required maxlength="48" placeholder="Nama contoh" autocomplete="off"></label>':''}
        <label>Email<input type="email" id="address" autocomplete="off" autocapitalize="none" placeholder="nama@example.invalid" required maxlength="254"></label>
        <label>Kata sandi<input id="pass" type="password" autocomplete="new-password" placeholder="${signup?'Minimal 8 karakter':'Kata sandi contoh'}" required maxlength="128"></label>
        ${signup?'<label>Konfirmasi kata sandi<input id="again" type="password" autocomplete="new-password" placeholder="Ulangi kata sandi" required maxlength="128"></label>':''}
        <p role="alert"></p><p role="status">${safe(feedback)}</p>
        <button class="primary" type="submit">${signup?'Daftar':'Masuk'} ${icons.caret_right}</button>
      </form>
      <div class="switch">${signup?'Sudah punya akun?':'Belum punya akun?'} <button data-action="${signup?'login':'signup'}">${signup?'Masuk':'Daftar'}</button></div>
    `}
    <aside>Hanya simulasi. Gunakan data fiktif.</aside>
    ${!google?'<button data-action="fill" class="fill">'+icons.play_fill+' Isi akun contoh</button>':''}
  </section>`
}
function showAuth(mode, message='') {
  authMode=mode
  feedback=message
  render('login')
  const input=main.lastElementChild.querySelector('#address')
  if(input) input.value=draftMail
}
function enterDemo(user) {
  if(!user) return
  currentUser=user
  vehicle=user.vehicle
  schedule=user.schedule
  serviceFrom=previousTab=0
  feedback=draftMail=''
  render(0)
}
function leaveDemo() {
  if(currentUser) currentUser.vehicle=vehicle
  currentUser=null
  vehicle=0
  schedule=[null,null]
  authMode=googleFrom='login'
  draftMail=feedback=''
}
let pendingGoogle=null
function previewAction(act) {
  const view=main.lastElementChild
  const email=view.querySelector('#address')
  if(email) draftMail=email.value.trim()
  if(act==='signup' || act==='login') return showAuth(act)
  if(act==='google') {
    googleFrom=authMode
    pendingGoogle=null
    return showAuth('google')
  }
  if(act==='cancelGoogle') return showAuth(googleFrom)
  if(authMode==='google') {
    if(act==='enrollGoogle' && pendingGoogle!==null) return enterDemo(accounts.google(pendingGoogle,true))
    if(!/^google[01]$/.test(act)) return
    pendingGoogle=Number(act.slice(-1))
    const user=accounts.google(pendingGoogle)
    if(user) return enterDemo(user)
    view.querySelector('[role=alert]').textContent='Akun ini belum terdaftar di Strive. Daftarkan akun contoh ini terlebih dahulu.'
    view.querySelector('[data-action=enrollGoogle]').hidden=false
  } else if(act==='fill') {
    const signup=authMode==='signup'
    if(signup) {
      view.querySelector('#displayName').value='Rani Putri'
      view.querySelector('#again').value='Contoh123'
    }
    email.value=signup?'rani@example.invalid':'aditya@example.invalid'
    view.querySelector('#pass').value=signup?'Contoh123':'Strive123'
    view.querySelector('[role=alert]').textContent=''
    view.querySelector('[role=status]').textContent=signup?'Setelah mendaftar, masuk dengan kata sandi contoh Contoh123.':''
    view.querySelector('form button').focus({preventScroll:true})
  }
}
let previousTab = 0, serviceFrom = 0
let drag = null, coast = null, ignoreClickUntil = 0
const glide = 'cubic-bezier(.29,.04,.23,1)'
const clamp = n => Math.max(0, Math.min(1,n))
const depth = d => d*d*(3-2*d)
function updateNav() {
  const login = page === 'login'
  nav.hidden = login
  $('header button').hidden = login
  $('header span').textContent = login ? 'Demo lokal' : 'Pratinjau'
  if (typeof page==='number') previousTab = page
  nav.querySelectorAll('button').forEach((button,i) => {
    if (i === previousTab) button.setAttribute('aria-current','page')
    else button.removeAttribute('aria-current')
  })
  nav.style.setProperty('--position', (100*previousTab)+'%')
}
function makePage(id) {
  const view = document.createElement('div')
  view.className = 'page'
  view.innerHTML = content(id)
  return view
}
let finishPhoto = null
function movePhoto(source, target, duration) {
  if(!source || !target || !source.naturalWidth) return
  const ratio=source.naturalWidth/source.naturalHeight
  // Move one fitted silhouette, not two transparent copies of the same vehicle.
  const bounds=main.getBoundingClientRect()
  function fitted(image) {
    const r=image.getBoundingClientRect()
    const width=Math.min(r.width,r.height*ratio)
    return {x:r.left+r.width/2-bounds.left,y:r.top+r.height/2-bounds.top,width}
  }
  const a=fitted(source), b=fitted(target)
  if(!a.width || !b.width) return
  const ghost=source.cloneNode()
  ghost.setAttribute('aria-hidden','true')
  ghost.className='flight'
  ghost.style.width=b.width+'px'
  ghost.style.height=(b.width/ratio)+'px'
  ghost.style.left=(b.x-b.width/2)+'px'
  ghost.style.top=(b.y-b.width/ratio/2)+'px'
  main.before(ghost)
  // Position relative to the app container, independent of each page's transform.
  const parent=app.getBoundingClientRect()
  ghost.style.marginLeft=(bounds.left-parent.left)+'px'
  ghost.style.marginTop=(bounds.top-parent.top)+'px'
  target.style.visibility=source.style.visibility='hidden'
  const track=ghost.animate([
    {transform:'translate3d('+(a.x-b.x)+'px,'+(a.y-b.y)+'px,0) scale('+a.width/b.width+')'},
    {transform:'translate3d(0,0,0) scale(1)'}
  ],{duration,easing:glide})
  finishPhoto=()=>{
    track.onfinish=track.oncancel=null
    track.cancel()
    ghost.remove()
    source.style.visibility=target.style.visibility=''
    finishPhoto=null
  }
  track.onfinish=track.oncancel=finishPhoto
}
function render(next, initial=false, origin=null) {
  if(next!=='login' && !currentUser) return
  finishPhoto?.()
  if(drag) release(true)
  stopCoast()
  const previous = page
  const old = main.lastElementChild
  const rect = origin?.getBoundingClientRect()
  page = next
  const view = makePage(next)
  if(previous==='login' && next!=='login' && old) old.style.height=old.clientHeight+'px'
  updateNav()
  if (!old || initial || reduced.matches || !view.animate || app.hasAttribute('inert')) {
    main.replaceChildren(view)
    return
  }
  for(const el of Array.from(main.children)) if(el!==old) el.remove()
  old.setAttribute('inert','')
  old.setAttribute('aria-hidden','true')
  main.append(view)
  const tabsOnly = typeof previous === 'number' && typeof next === 'number'
  const forward = tabsOnly ? next > previous : typeof next === 'string'
  const dir = forward ? 1 : -1
  const from = {opacity:getComputedStyle(old).opacity,transform:getComputedStyle(old).transform}
  old.getAnimations().forEach(a => a.cancel())
  let duration = tabsOnly ? 470 : 420
  const rest = {opacity:1,transform:'translate3d(0,0,0) scale(1)'}
  let enter = {opacity:0,transform:'translateY(20px) scale(.965)'}
  let leave = {opacity:0,transform:'translateY(-12px) scale(.96)'}
  if (tabsOnly) {
    enter = {opacity:0,transform:'translate3d('+dir*36+'%,12px,0) scale(.92)'}
    leave = {opacity:0,transform:'translate3d('+(-dir*29)+'%,8px,0) scale(.94)'}
  }
  // Zoom the destination from the actual control rather than the centre of the screen.
  const reverse = previous==='vehicle' && next===1 || previous==='alerts' && next===previousTab
  const target = reverse ? (previous==='alerts' ? $('header button') :
    view.querySelector('[data-action="vehicle'+vehicle+'"]')).getBoundingClientRect() : rect
  if (target && (reverse || next==='alerts' || next==='vehicle')) {
    const box = main.getBoundingClientRect()
    const x = target.left + target.width/2 - box.left - box.width/2
    const y = target.top + target.height/2 - box.top - box.height/2
    const scale = Math.max(.10,Math.min(.66,target.width/box.width))
    const small = {opacity:0,transform:'translate3d('+x+'px,'+y+'px,0) scale('+scale+')'}
    if (reverse) { leave = small; enter = {opacity:0,transform:'scale(.975)'} }
    else enter = small
    duration = reverse ? 360 : 490
  }
  if (next==='vehicle' && previous===1 || previous==='vehicle' && next===1) {
    const selector='[data-action="vehicle'+vehicle+'"] img'
    const large='.detail img'
    movePhoto(old.querySelector(reverse?large:selector),view.querySelector(reverse?selector:large),duration)
  }
  // Profile slides up in one piece. No zoom, shared photo or elastic return.
  const profileIn=next==='profile'
  const profileOut=previous==='profile' && next===3
  const authSwitch=next==='login' && previous==='login'
  if(profileIn || profileOut || authSwitch) {
    const shift=authSwitch?12:Math.min(92,main.clientHeight*.16)
    const sign=profileOut?-1:1
    duration=authSwitch?300:profileOut?370:460
    enter={opacity:0,transform:'translate3d(0,'+(profileOut?-16:shift)+'px,0)'}
    leave={opacity:0,transform:'translate3d(0,'+(-sign*(profileOut?shift:16))+'px,0)'}
  }
  const exit = old.animate([from,leave],{duration:reverse?duration:duration*.70,easing:glide,fill:'both'})
  exit.onfinish = exit.oncancel = () => old.remove()
  view.animate([enter,rest],{duration,easing:glide})
  if(profileIn) {
    view.querySelector('.identity-card').animate([
      {transform:'translateY(16px)',opacity:0},{transform:'translateY(0)',opacity:1}
    ],{duration:390,delay:65,easing:glide,fill:'backwards'})
  }
  main.focus({preventScroll:true})
}
main.addEventListener('submit',event=>{
  event.preventDefault()
  if(page!=='login' || app.hasAttribute('inert') || event.target.closest('[inert]')) return
  const form=event.target
  const email=form.querySelector('#address').value.trim()
  const pass=form.querySelector('#pass')
  const warning=form.querySelector('[role=alert]')
  form.querySelector('[role=status]').textContent=''
  if(authMode==='signup') {
    const again=form.querySelector('#again')
    const error=accounts.register(form.querySelector('#displayName').value,email,pass.value,again.value)
    if(error) { warning.textContent=error; return }
    draftMail=email
    pass.value=again.value=''
    return showAuth('login','Pendaftaran demo berhasil. Silakan masuk dengan kata sandi tadi.')
  }
  const user=accounts.login(email,pass.value)
  pass.value=''
  if(!user) {
    warning.textContent='Email atau kata sandi tidak cocok. Jika belum punya akun, pilih Daftar.'
    pass.focus()
    return
  }
  enterDemo(user)
})
app.onclick = event => {
  if(event.target.closest('[inert]')) return
  const button = event.target.closest('button')
  const act = button?.dataset.action
  if(!drag?.active && act!=='swap' && act!=='previous') stopCoast()
  if(!act || app.hasAttribute('inert') || String(page)===act) return
  if(page==='login') return previewAction(act)
  if(act==='reset') return reset()
  if(act==='logout') {
    leaveDemo()
    return render('login',true)
  }
  if(act==='theme') {
    phone.classList.toggle('dark')
    setThemeColor()
    button.innerHTML = icons.gear_six + (phone.classList.contains('dark')?'Gunakan tema terang':'Gunakan tema gelap') + icons.caret_right
    return
  }
  if(act==='swap' || act==='previous') return switchVehicle(act==='swap' ? 1 : -1)
  if(act.startsWith('vehicle')) {
    vehicle=Number(act.slice(-1))
    return render('vehicle',false,button)
  }
  if(act==='service') serviceFrom=page
  if(act==='back') return render(page==='service' ? serviceFrom : previousTab,false,$('header button'))
  if(act.startsWith('km')) {
    schedule[vehicle]=Number(act.slice(2))
    return render(serviceFrom,false,serviceFrom==='alerts' ? $('header button') : null)
  }
  render(/^\d$/.test(act) ? Number(act) : act,false,button)
}
window.addEventListener('keydown',event=>{
  if(event.key==='Escape' && page==='login' && authMode!=='login') {
    return showAuth(authMode==='google'?googleFrom:'login')
  }
  if(event.key==='Escape' && typeof page==='string' && page!=='login') {
    render(page==='service' ? serviceFrom : previousTab)
  }
})
// One normalized position drives both names, both images and the page indicator.
function place(el, offset, photo) {
  const d = depth(Math.abs(offset))
  el.style.transform = 'translate3d('+offset*(photo?95:96)+'%,'+d*(photo?3.5:1.8)+'%,0) scale('+(1-d*(photo ? .18 : .08))+')'
  el.style.opacity = 1-d*(photo ? .70 : .56)
}
function clearPose(el) {
  el.style.removeProperty('transform')
  el.style.removeProperty('opacity')
}
function paint(g) {
  const t = g.progress
  place(g.outgoing,-g.dir*t,g.photo)
  if(g.incoming) place(g.incoming,g.dir*(1-t),g.photo)
  if(!g.photo) {
    nav.style.setProperty('--position',100*(page+g.dir*t)+'%')
    return
  }
  g.names.forEach((name,i)=>{
    const offset = g.dir*((i===vehicle ? 0 : 1)-depth(t))
    name.style.transform='translate3d(0,'+offset*100+'%,0)'
    name.style.opacity=1-.65*Math.abs(offset)
    const weight = i===vehicle ? 1-t : t
    g.dots[i].style.width=(7+17*weight)+'px'
    g.dots[i].style.opacity=.45+.55*weight
  })
}
function finishChange(g,accept) {
  if(g.photo) {
    if(accept) vehicle=1-vehicle
    for(const group of [g.images,g.names,g.dots]) group.forEach((el,i)=>{
      el.classList.toggle('selected',i===vehicle)
      el.setAttribute('aria-hidden',String(i!==vehicle))
      clearPose(el)
      el.style.removeProperty('width')
    })
    g.view.classList.remove('moving')
    const next = schedule[vehicle]
    g.view.querySelector('.stats b').textContent = next ? km(next) : 'Atur jadwal'
    g.view.querySelector('.stats small').textContent = next ? 'Target jarak' : 'Jadwal belum diatur'
  } else {
    if(accept) {
      page=g.next
      g.incoming.removeAttribute('inert')
      g.incoming.removeAttribute('aria-hidden')
      main.replaceChildren(g.incoming)
      clearPose(g.incoming)
    } else {
      g.incoming?.remove()
      clearPose(g.outgoing)
    }
    updateNav()
    nav.classList.remove('tracking')
  }
}
function stopCoast() {
  if(!coast) return
  const {g,accept,id} = coast
  cancelAnimationFrame(id)
  coast=null
  finishChange(g,accept)
}
function settle(g,accept,speed=0,tap=false) {
  if(reduced.matches || !g.incoming) return finishChange(g,accept)
  const start=g.progress, end=accept?1:0
  const distance=Math.abs(end-start)
  if(distance<.001) return finishChange(g,accept)
  const ms=tap ? 560 : (g.photo?470:420)*(.42+.58*distance)
  // Hermite curve with a bounded initial slope preserves release velocity without overshooting.
  const slope=tap?0:Math.min(2.6,Math.max(0,speed*Math.sign(end-start)*ms/(distance*1000)))
  let first
  coast={g,accept}
  function tick(now) {
    first ??= now
    const u=clamp((now-first)/ms)
    const curve=depth(u)+slope*u*(1-u)*(1-u)
    g.progress=start+(end-start)*curve
    paint(g)
    if(u<1 && !reduced.matches) coast.id=requestAnimationFrame(tick)
    else stopCoast()
  }
  coast.id=requestAnimationFrame(tick)
}
function prepare(g) {
  if(g.photo) {
    g.images=g.stage.querySelectorAll('img')
    g.outgoing=g.images[vehicle]
    g.incoming=g.images[1-vehicle]
    g.names=g.view.querySelectorAll('.names h1')
    g.dots=g.view.querySelectorAll('.pager i')
    g.view.classList.add('moving')
  } else {
    nav.classList.add('tracking')
    for (const el of Array.from(main.children)) {
      if(el!==g.view) el.remove()
      else for (const animation of el.getAnimations()) animation.cancel()
    }
  }
}
function switchVehicle(dir) {
  if(drag?.active || page!==0) return
  if(coast?.g.photo) {
    const g=coast.g
    cancelAnimationFrame(coast.id)
    const accept=!coast.accept
    coast=null
    return settle(g,accept)
  }
  stopCoast()
  const view=main.lastElementChild
  const g={dir,photo:true,progress:0,view,stage:view.querySelector('.stage')}
  prepare(g)
  settle(g,true,0,true)
}
function preview(g, dir) {
  if(g.dir===dir) return
  g.dir=dir
  if(g.photo) return
  g.incoming?.remove()
  g.next = page + dir
  g.incoming = null
  if (g.next < 0 || g.next >= tabs.length) return
  const view = makePage(g.next)
  view.setAttribute('inert','')
  view.setAttribute('aria-hidden','true')
  main.insertBefore(view,g.outgoing)
  g.incoming=view
}
function release(cancel) {
  const g=drag
  drag=null
  if(!g?.active) return
  ignoreClickUntil=performance.now()+150
  const speed=performance.now()-g.lastTime>100 ? 0 : g.speed*g.dir
  const accept=!cancel && !!g.incoming && (g.progress>=.29 || (g.progress>=.075 && speed>.85))
  settle(g,accept,speed)
}
main.addEventListener('pointerdown',event=>{
  if (!event.isPrimary || event.button !== 0 || app.hasAttribute('inert') ||
      typeof page !== 'number' || event.target.closest('a,input,select,textarea,[inert]')) return
  const view=main.lastElementChild
  const stage=event.target.closest('.stage')
  drag={id:event.pointerId,view,stage,photo:!!stage,outgoing:view,
    width:(stage||main).clientWidth,x:event.clientX,y:event.clientY,
    lastTime:performance.now(),lastX:event.clientX,progress:0,speed:0}
})
main.addEventListener('pointermove',event=>{
  const g=drag
  if (!g || event.pointerId!==g.id || !g.width) return
  if (!g.active) {
    const dx=g.x-event.clientX
    if(Math.abs(dx)<7) return
    if(Math.abs(dx)<Math.abs(event.clientY-g.y)) { drag=null; return }
    g.active=true
    finishPhoto?.()
    main.setPointerCapture(g.id)
    if(coast && coast.g.photo===g.photo) {
      const old=coast.g
      cancelAnimationFrame(coast.id)
      coast=null
      g.x+=old.dir*old.progress*g.width
      g.incoming=old.incoming
      g.dir=old.dir
      g.next=old.next
      if(!g.photo) g.outgoing=old.outgoing
      else prepare(g)
    } else {
      stopCoast()
      g.outgoing=g.view=main.lastElementChild
      if(g.photo) g.stage=g.view.querySelector('.stage')
      if(g.photo && !g.stage) {drag=null;return}
      prepare(g)
    }
  }
  const dx=g.x-event.clientX
  preview(g,dx>=0?1:-1)
  const now=performance.now()
  const dt=now-g.lastTime
  if(dt>5) {
    g.speed=(g.lastX-event.clientX)*1000/(g.width*dt)
    g.lastTime=now
    g.lastX=event.clientX
  }
  g.progress=g.incoming ? clamp(Math.abs(dx)/g.width) : 0
  if(reduced.matches) {
    if(g.incoming && !g.photo) g.incoming.style.opacity=0
  } else paint(g)
})
for(const type of ['pointerup','pointercancel','lostpointercapture']) {
  window.addEventListener(type,event=>{
    if(drag?.id===event.pointerId) release(type!=='pointerup')
  })
}
window.addEventListener('blur',()=>release(true))
main.addEventListener('click',event=>{
  if(event.detail && performance.now()<ignoreClickUntil) {
    event.preventDefault()
    event.stopPropagation()
  }
},true)
reset()
