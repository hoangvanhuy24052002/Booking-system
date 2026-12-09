'use strict';

/* ============================================================
   Marquee web app: plain JavaScript, no build step.
   Routes: #/  ·  #/showtime/:id  ·  #/tickets  ·  #/admin/:tab
   ============================================================ */

const $ = (sel, el = document) => el.querySelector(sel);
const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];
const view = $('#view');

const MAX_SEATS = 10;
const POLL_MS = 4000;
const DEMO_AUDIENCE = 'guests@marquee.local';

const state = {
  token: localStorage.getItem('marquee.token'),
  user: JSON.parse(localStorage.getItem('marquee.user') || 'null'),
  dayIndex: 0,
  pollTimer: null,
  renderSeq: 0,
};

/* ---------- helpers ---------- */

function esc(value) {
  return String(value ?? '').replace(/[&<>"']/g, c =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}
const money = cents => '$' + (cents / 100).toFixed(2);
const fmtTime = iso => new Date(iso).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
const fmtDate = iso => new Date(iso).toLocaleDateString([], { weekday: 'short', month: 'short', day: 'numeric' });
const fmtDateTime = iso => `${fmtDate(iso)} · ${fmtTime(iso)}`;
const fmtDuration = min => `${Math.floor(min / 60)}h ${String(min % 60).padStart(2, '0')}m`;
const sameDay = (a, b) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
const initials = u => (u.fullName || u.email).split(/[\s@.]+/).filter(Boolean).slice(0, 2).map(s => s[0].toUpperCase()).join('');
const bookingCode = id => 'MQ-' + String(id).padStart(6, '0');

function dayLabel(date) {
  const today = new Date();
  const tomorrow = new Date(); tomorrow.setDate(today.getDate() + 1);
  if (sameDay(date, today)) return 'Today';
  if (sameDay(date, tomorrow)) return 'Tomorrow';
  return date.toLocaleDateString([], { weekday: 'long' });
}

function nextDays(count) {
  const days = [];
  const start = new Date(); start.setHours(0, 0, 0, 0);
  for (let i = 0; i < count; i++) {
    const d = new Date(start); d.setDate(start.getDate() + i);
    const end = new Date(d); end.setDate(d.getDate() + 1);
    days.push({ date: d, start: d, end });
  }
  return days;
}

function posterHtml(movie, cls = '') {
  return `<div class="poster ${cls}" style="--h:${Number(movie.posterHue ?? 220)}">
      ${movie.rating ? `<span class="poster-rating">${esc(movie.rating)}</span>` : ''}
      <div class="poster-title">${esc(movie.title ?? movie.movieTitle)}</div>
    </div>`;
}

function spinnerOn(btn, label) {
  btn.dataset.label = btn.innerHTML;
  btn.disabled = true;
  btn.innerHTML = `<span class="spinner"></span>${label ? esc(label) : ''}`;
}
function spinnerOff(btn) {
  btn.disabled = false;
  if (btn.dataset.label) btn.innerHTML = btn.dataset.label;
}

/* ---------- API ---------- */

class ApiError extends Error {
  constructor(status, body) {
    let message = body?.detail || body?.title || `Request failed (${status})`;
    if (body?.errors) {
      const [field, msg] = Object.entries(body.errors)[0];
      message = `${field}: ${msg}`;
    }
    super(message);
    this.status = status;
    this.body = body;
  }
}

async function api(path, { method = 'GET', body } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (state.token) headers.Authorization = 'Bearer ' + state.token;
  let res;
  try {
    res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new ApiError(0, { detail: "Can't reach the server. Is it running?" });
  }
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  if (!res.ok) {
    if (res.status === 401 && state.token) {
      setSession(null);
      toast('Your session ended. Please sign in again.', 'error');
    }
    if (res.status === 403) throw new ApiError(403, { detail: 'Only admins can do that.' });
    throw new ApiError(res.status, data);
  }
  return data;
}

/* ---------- session ---------- */

function setSession(auth) {
  if (auth) {
    state.token = auth.accessToken;
    state.user = auth.user;
    localStorage.setItem('marquee.token', auth.accessToken);
    localStorage.setItem('marquee.user', JSON.stringify(auth.user));
  } else {
    state.token = null;
    state.user = null;
    localStorage.removeItem('marquee.token');
    localStorage.removeItem('marquee.user');
  }
  renderAccount();
}

function renderAccount() {
  const box = $('#account');
  const u = state.user;
  $('[data-nav="admin"]').hidden = !(u && u.role === 'ADMIN');
  if (!u) {
    box.innerHTML = `<button class="btn primary small" id="signin-btn">Sign in</button>`;
    $('#signin-btn').onclick = () => openAuth('signin');
    return;
  }
  box.innerHTML = `
    <div class="avatar" aria-hidden="true">${esc(initials(u))}</div>
    <div class="account-text">
      <div class="account-name">${esc(u.fullName || u.email.split('@')[0])}</div>
      ${u.role === 'ADMIN' ? '<div class="account-role">Admin</div>' : ''}
    </div>
    <button class="btn ghost small" id="signout-btn">Sign out</button>`;
  $('#signout-btn').onclick = () => {
    setSession(null);
    toast('Signed out. See you at the movies!');
    route();
  };
}

/* ---------- auth dialog ---------- */

const authDialog = $('#auth-dialog');
let authMode = 'signin';
let afterAuth = null;

function openAuth(mode = 'signin', then = null, subtitle = null) {
  afterAuth = then;
  setAuthMode(mode);
  $('#auth-sub').textContent = subtitle || (mode === 'signin' ? 'Sign in to reserve your seats.' : 'It takes ten seconds.');
  $('#auth-error').hidden = true;
  authDialog.showModal();
  setTimeout(() => $('#auth-form [name=email]').focus(), 50);
}

function setAuthMode(mode) {
  authMode = mode;
  $$('.segmented button', authDialog).forEach(b => b.classList.toggle('active', b.dataset.mode === mode));
  $$('[data-only="register"]', authDialog).forEach(el => { el.hidden = mode !== 'register'; });
  $('#auth-title').textContent = mode === 'signin' ? 'Welcome back' : 'Join Marquee';
  $('#auth-submit').textContent = mode === 'signin' ? 'Sign in' : 'Create account';
  $('#auth-form [name=password]').autocomplete = mode === 'signin' ? 'current-password' : 'new-password';
  $('#auth-error').hidden = true;
}

$$('.segmented button', authDialog).forEach(b => { b.onclick = () => setAuthMode(b.dataset.mode); });

$('#auth-form').addEventListener('submit', async e => {
  e.preventDefault();
  const form = e.currentTarget;
  const err = $('#auth-error');
  const email = form.email.value.trim();
  const password = form.password.value;
  if (!email || !password) { err.textContent = 'Enter your email and password.'; err.hidden = false; return; }
  if (authMode === 'register' && password.length < 8) { err.textContent = 'Use at least 8 characters for your password.'; err.hidden = false; return; }
  const btn = $('#auth-submit');
  spinnerOn(btn);
  try {
    const auth = authMode === 'signin'
      ? await api('/api/auth/login', { method: 'POST', body: { email, password } })
      : await api('/api/auth/register', { method: 'POST', body: { email, password, fullName: form.fullName.value.trim() || null } });
    setSession(auth);
    authDialog.close();
    form.reset();
    toast(authMode === 'signin' ? `Welcome back${auth.user.fullName ? ', ' + auth.user.fullName.split(' ')[0] : ''}!` : 'Account created. Enjoy the show!', 'success');
    const next = afterAuth;
    afterAuth = null;
    if (next) next(); else route();
  } catch (ex) {
    err.textContent = ex.message;
    err.hidden = false;
  } finally {
    spinnerOff(btn);
  }
});

/* ---------- confirm dialog ---------- */

function confirmBox(title, text, yesLabel = 'Yes, cancel') {
  const dlg = $('#confirm-dialog');
  $('#confirm-title').textContent = title;
  $('#confirm-text').textContent = text;
  $('#confirm-yes').textContent = yesLabel;
  dlg.showModal();
  return new Promise(resolve => {
    const done = answer => { dlg.close(); resolve(answer); };
    $('#confirm-yes').onclick = () => done(true);
    $('#confirm-no').onclick = () => done(false);
    dlg.oncancel = () => resolve(false);
  });
}

/* ---------- toasts ---------- */

function toast(message, kind = 'info') {
  const el = document.createElement('div');
  el.className = `toast ${kind}`;
  const icon = kind === 'success' ? '✓' : kind === 'error' ? '!' : '•';
  el.innerHTML = `<span class="ic">${icon}</span><span>${esc(message)}</span>`;
  $('#toasts').append(el);
  setTimeout(() => { el.classList.add('leaving'); setTimeout(() => el.remove(), 220); }, kind === 'error' ? 5200 : 3400);
}

/* ---------- router ---------- */

const routes = [
  [/^#\/?$/, renderMovies, 'movies'],
  [/^#\/showtime\/(\d+)$/, renderShowtime, 'movies'],
  [/^#\/tickets$/, renderTickets, 'tickets'],
  [/^#\/admin(?:\/(\w+))?$/, renderAdmin, 'admin'],
];

async function route() {
  stopPolling();
  const hash = location.hash || '#/';
  for (const [pattern, render, nav] of routes) {
    const match = hash.match(pattern);
    if (!match) continue;
    $$('.nav a').forEach(a => a.classList.toggle('active', a.dataset.nav === nav));
    const seq = ++state.renderSeq;
    try {
      await render(seq, ...match.slice(1));
    } catch (e) {
      if (seq === state.renderSeq) renderError(e);
    }
    return;
  }
  location.hash = '#/';
}

const stale = seq => seq !== state.renderSeq;

function renderError(e) {
  view.innerHTML = `<div class="empty-state">
      <div class="big">🎞️</div>
      <h2>${e.status === 404 ? "We couldn't find that" : 'Something went wrong'}</h2>
      <p>${esc(e.message)}</p>
      <a class="btn ghost" href="#/">Back to showtimes</a>
    </div>`;
}

function stopPolling() {
  if (state.pollTimer) clearInterval(state.pollTimer);
  state.pollTimer = null;
}

/* ============================================================
   Now showing
   ============================================================ */

async function renderMovies(seq) {
  view.innerHTML = `<div class="skeleton" style="height:340px;margin-bottom:28px"></div>
    <div class="skeleton" style="height:76px;margin-bottom:18px"></div>
    <div class="skeleton" style="height:200px"></div>`;
  const days = nextDays(7);
  const [movies, showtimes] = await Promise.all([
    api('/api/movies'),
    api(`/api/showtimes?from=${days[0].start.toISOString()}&to=${days[6].end.toISOString()}`),
  ]);
  if (stale(seq)) return;

  const now = new Date();
  const movieById = new Map(movies.map(m => [m.id, m]));
  const upcoming = showtimes.filter(s => new Date(s.startsAt) > now && s.seatsLeft > 0);

  if (!movies.length) {
    view.innerHTML = `<div class="empty-state"><div class="big">🍿</div><h2>Nothing showing yet</h2>
      <p>An admin can add movies and showtimes from the Admin page.</p></div>`;
    return;
  }

  // First visit: open on the first day that still has something to book (late at night, that's tomorrow)
  if (!state.dayChosen && upcoming.length) {
    const first = new Date(upcoming[0].startsAt);
    state.dayIndex = Math.max(0, days.findIndex(d => sameDay(d.date, first)));
    state.dayChosen = true;
  }

  const featured = upcoming[0];
  const fm = featured ? movieById.get(featured.movieId) : movies[0];
  const heroHtml = `
    <section class="hero" style="--h:${fm.posterHue}">
      <div>
        <span class="eyebrow">${featured ? `Next up · ${esc(dayLabel(new Date(featured.startsAt)))} at ${fmtTime(featured.startsAt)}` : 'Now showing'}</span>
        <h1>${esc(fm.title)}</h1>
        <p>${esc(fm.description || '')}</p>
        <div class="meta-line">
          ${fm.rating ? `<span class="rating-badge">${esc(fm.rating)}</span>` : ''}
          ${fm.genre ? `<span>${esc(fm.genre)}</span><span class="dot"></span>` : ''}
          <span>${fmtDuration(fm.durationMinutes)}</span>
          ${featured ? `<span class="dot"></span><span>${esc(featured.auditoriumName)}</span>` : ''}
        </div>
        <div class="hero-actions">
          ${featured ? `<a class="btn primary lg" href="#/showtime/${featured.id}">Choose seats</a>` : ''}
          <a class="btn ghost lg" href="#lineup" id="see-all">All showtimes</a>
        </div>
      </div>
      ${posterHtml(fm)}
    </section>`;

  const stripHtml = days.map((d, i) => {
    const count = showtimes.filter(s => sameDay(new Date(s.startsAt), d.date)).length;
    return `<button class="day ${i === state.dayIndex ? 'active' : ''}" data-day="${i}" ${count ? '' : 'style="opacity:.5"'}>
        <span class="dow">${i === 0 ? 'Today' : d.date.toLocaleDateString([], { weekday: 'short' })}</span>
        <span class="num">${d.date.getDate()}</span>
        <span class="mon">${d.date.toLocaleDateString([], { month: 'short' })}</span>
      </button>`;
  }).join('');

  view.innerHTML = `${heroHtml}
    <div class="page-head" id="lineup" style="margin-bottom:12px">
      <div><span class="eyebrow">Showtimes</span><h1 id="day-title"></h1></div>
    </div>
    <div class="day-strip" role="tablist">${stripHtml}</div>
    <div class="lineup" id="lineup-list"></div>`;

  $('#see-all').onclick = e => { e.preventDefault(); $('#lineup').scrollIntoView({ behavior: 'smooth' }); };
  $$('.day', view).forEach(btn => btn.onclick = () => {
    state.dayIndex = Number(btn.dataset.day);
    $$('.day', view).forEach(b => b.classList.toggle('active', b === btn));
    drawLineup(days, showtimes, movieById);
  });
  drawLineup(days, showtimes, movieById);
}

function drawLineup(days, showtimes, movieById) {
  const day = days[state.dayIndex];
  $('#day-title').textContent = dayLabel(day.date) + (state.dayIndex > 1 ? ' ' + day.date.toLocaleDateString([], { month: 'short', day: 'numeric' }) : '');
  const now = new Date();
  const todays = showtimes.filter(s => sameDay(new Date(s.startsAt), day.date));
  const byMovie = new Map();
  for (const s of todays) {
    if (!byMovie.has(s.movieId)) byMovie.set(s.movieId, []);
    byMovie.get(s.movieId).push(s);
  }
  const list = $('#lineup-list');
  if (!byMovie.size) {
    list.innerHTML = `<div class="empty-state"><div class="big">🌙</div><h2>No showtimes this day</h2><p>Try another date.</p></div>`;
    return;
  }
  list.innerHTML = [...byMovie.entries()].map(([movieId, shows], i) => {
    const m = movieById.get(movieId);
    const chips = shows.map(s => {
      const started = new Date(s.startsAt) <= now;
      const pct = Math.round((s.seatsLeft / s.capacity) * 100);
      const soldOut = s.seatsLeft === 0;
      const low = !soldOut && pct <= 25;
      const sub = started ? 'Started' : soldOut ? 'Sold out' : `<b>${s.seatsLeft}</b> left · ${esc(s.auditoriumName)}`;
      return `<a class="time-chip ${started || soldOut ? 'disabled' : ''} ${low ? 'low' : ''}" href="#/showtime/${s.id}"
                 aria-label="${esc(m.title)} at ${fmtTime(s.startsAt)}, ${s.seatsLeft} seats left">
          <span class="t">${fmtTime(s.startsAt)}</span>
          <span class="sub">${sub}</span>
          <span class="bar"><i style="width:${100 - pct}%"></i></span>
        </a>`;
    }).join('');
    return `<article class="movie-row" style="--i:${i}">
        ${posterHtml(m)}
        <div>
          <h2>${esc(m.title)}</h2>
          <div class="meta-line" style="margin-bottom:10px">
            ${m.rating ? `<span class="rating-badge">${esc(m.rating)}</span>` : ''}
            ${m.genre ? `<span>${esc(m.genre)}</span><span class="dot"></span>` : ''}
            <span>${fmtDuration(m.durationMinutes)}</span>
          </div>
          <p class="desc">${esc(m.description || '')}</p>
          <div class="times">${chips}</div>
        </div>
      </article>`;
  }).join('');
}

/* ============================================================
   Seat picker
   ============================================================ */

const picker = { showtimeId: null, detail: null, selected: new Set() };

async function renderShowtime(seq, id) {
  view.innerHTML = `<div class="skeleton" style="height:560px"></div>`;
  const detail = await api(`/api/showtimes/${id}`);
  if (stale(seq)) return;
  picker.showtimeId = Number(id);
  picker.detail = detail;
  picker.selected = new Set();

  const s = detail.showtime;
  const m = detail.movie;
  view.innerHTML = `
    <a class="back-link" href="#/">← All showtimes</a>
    <div class="booking-layout">
      <section class="stage-panel">
        <header class="show-head">
          ${posterHtml(m, 'small')}
          <div>
            <h1>${esc(m.title)}</h1>
            <div class="facts">
              <span class="fact">${esc(dayLabel(new Date(s.startsAt)))}, ${new Date(s.startsAt).toLocaleDateString([], { month: 'short', day: 'numeric' })}</span>
              <span class="fact">${fmtTime(s.startsAt)}</span>
              <span class="fact">${esc(s.auditoriumName)}</span>
              <span class="fact">${fmtDuration(m.durationMinutes)}</span>
              ${m.rating ? `<span class="fact">${esc(m.rating)}</span>` : ''}
            </div>
          </div>
          <span class="live" title="Seats update every few seconds"><i></i>Live</span>
        </header>
        <div class="screen-wrap"><div class="screen">Screen</div></div>
        <div class="seat-map-scroll"><div class="seat-map" id="seat-map"></div></div>
        <div class="legend">
          <span><button class="seat available" tabindex="-1" aria-hidden="true"></button>Available</span>
          <span><button class="seat selected" tabindex="-1" aria-hidden="true"></button>Your pick</span>
          <span><button class="seat mine" tabindex="-1" aria-hidden="true"></button>Already yours</span>
          <span><button class="seat taken" tabindex="-1" aria-hidden="true"></button>Taken</span>
        </div>
      </section>
      <aside class="panel summary" id="summary"></aside>
    </div>`;

  drawSeats();
  drawSummary();
  if (detail.bookable) state.pollTimer = setInterval(() => refreshSeats(seq), POLL_MS);
}

function aislesFor(perRow) {
  if (perRow < 8) return new Set();
  const side = Math.floor(perRow / 4);
  return new Set([side, perRow - side]); // a gap after these seat numbers
}

function drawSeats() {
  const d = picker.detail;
  const rows = new Map();
  for (const seat of d.seats) {
    if (!rows.has(seat.row)) rows.set(seat.row, []);
    rows.get(seat.row).push(seat);
  }
  const aisles = aislesFor(d.seatsPerRow);
  const html = [...rows.entries()].map(([row, seats]) => {
    const cells = seats.sort((a, b) => a.number - b.number).map(seat => {
      const status = picker.selected.has(seat.id) ? 'selected' : seat.status.toLowerCase();
      const label = `${row}${seat.number}`;
      const words = { available: 'available', selected: 'selected', mine: 'already yours', taken: 'taken' }[status];
      const disabled = status === 'taken' || status === 'mine' || !d.bookable;
      return `<button class="seat ${status}" data-id="${seat.id}" data-label="${label}" title="${label}"
                aria-label="Seat ${label}, ${words}" aria-pressed="${status === 'selected'}" ${disabled ? 'disabled' : ''}>${seat.number}</button>`
        + (aisles.has(seat.number) ? '<span class="aisle"></span>' : '');
    }).join('');
    return `<div class="seat-row"><span class="row-label">${row}</span>${cells}<span class="row-label">${row}</span></div>`;
  }).join('');
  const map = $('#seat-map');
  map.innerHTML = html;
  map.onclick = e => {
    const btn = e.target.closest('.seat');
    if (!btn || btn.disabled) return;
    const id = Number(btn.dataset.id);
    if (picker.selected.has(id)) {
      picker.selected.delete(id);
    } else {
      if (picker.selected.size >= MAX_SEATS) { toast(`You can book up to ${MAX_SEATS} seats at a time.`, 'error'); return; }
      picker.selected.add(id);
    }
    btn.classList.toggle('selected', picker.selected.has(id));
    btn.classList.toggle('available', !picker.selected.has(id));
    btn.setAttribute('aria-pressed', picker.selected.has(id));
    drawSummary();
  };
}

function seatLabel(id) {
  const seat = picker.detail.seats.find(s => s.id === id);
  return seat ? seat.row + seat.number : '?';
}

function drawSummary() {
  const d = picker.detail;
  const s = d.showtime;
  const picked = [...picker.selected].map(id => ({ id, label: seatLabel(id) }))
    .sort((a, b) => a.label.localeCompare(b.label, undefined, { numeric: true }));
  const mine = d.seats.filter(x => x.status === 'MINE').length;
  const total = picked.length * s.priceCents;
  const box = $('#summary');
  box.innerHTML = `
    <h2>Your seats</h2>
    <p class="hint">${d.bookable ? `Tap seats on the map. ${s.seatsLeft} of ${s.capacity} still free.` : 'This showtime has started, so booking is closed.'}</p>
    <div class="picked">${picked.length ? picked.map(p => `<span class="tag">${esc(p.label)}</span>`).join('') : '<span class="empty">No seats picked yet</span>'}</div>
    <div class="lines">
      <div><span>Ticket price</span><span>${money(s.priceCents)}</span></div>
      <div><span>Tickets</span><span>× ${picked.length}</span></div>
      <div class="total"><span>Total</span><span>${money(total)}</span></div>
    </div>
    <button class="btn primary block lg" id="reserve-btn" ${picked.length && d.bookable ? '' : 'disabled'}>
      ${picked.length ? `Reserve ${picked.length} seat${picked.length > 1 ? 's' : ''}` : 'Pick your seats'}
    </button>
    ${!state.user && d.bookable ? '<div class="notice">You\'ll sign in before we book. Seats aren\'t held until you reserve.</div>' : ''}
    ${mine ? `<div class="notice">You already hold ${mine} seat${mine > 1 ? 's' : ''} here (shown in teal). <a href="#/tickets">My tickets</a></div>` : ''}`;
  $('#reserve-btn').onclick = reserve;
}

async function refreshSeats(seq) {
  if (stale(seq) || document.hidden) return;
  try {
    const fresh = await api(`/api/showtimes/${picker.showtimeId}`);
    if (stale(seq)) return;
    const lost = [...picker.selected].filter(id => fresh.seats.find(s => s.id === id)?.status !== 'AVAILABLE');
    picker.detail = fresh;
    lost.forEach(id => picker.selected.delete(id));
    drawSeats();
    drawSummary();
    if (lost.length) {
      flashSeats(lost);
      toast(`${lost.map(seatLabel).join(', ')} ${lost.length > 1 ? 'were' : 'was'} just taken by someone else.`, 'error');
    }
  } catch { /* keep the current map; next poll will try again */ }
}

function flashSeats(ids) {
  ids.forEach(id => $(`.seat[data-id="${id}"]`)?.classList.add('just-taken'));
}

async function reserve() {
  if (!state.user) {
    openAuth('signin', async () => { await refreshSeats(state.renderSeq); reserve(); }, 'Sign in to reserve your seats.');
    return;
  }
  const seatIds = [...picker.selected];
  if (!seatIds.length) return;
  const btn = $('#reserve-btn');
  spinnerOn(btn, 'Reserving…');
  try {
    const booking = await api('/api/bookings', { method: 'POST', body: { showtimeId: picker.showtimeId, seatIds } });
    picker.selected.clear();
    showBooked(booking);
    await refreshSeats(state.renderSeq);
  } catch (e) {
    if (e.status === 409 && e.body?.seatIds) {
      e.body.seatIds.forEach(id => picker.selected.delete(id));
      await refreshSeats(state.renderSeq);
      flashSeats(e.body.seatIds);
      toast(e.message + '. Pick other seats.', 'error');
    } else {
      toast(e.message, 'error');
      if (btn.isConnected) spinnerOff(btn);
    }
  }
}

function showBooked(b) {
  const dlg = $('#success-dialog');
  $('#success-body').innerHTML = `
    <div class="check">✓</div>
    <h2>You're booked!</h2>
    <p class="muted" style="margin:0">${esc(b.movieTitle)} · ${fmtDateTime(b.startsAt)} · ${esc(b.auditoriumName)}</p>
    <div class="seats-big">${b.seats.map(esc).join(' · ')}</div>
    <p class="muted" style="margin:0">Booking ${bookingCode(b.id)} · ${money(b.totalCents)}</p>
    <div class="modal-actions">
      <button class="btn ghost" id="success-close">Done</button>
      <a class="btn primary" href="#/tickets" id="success-tickets">See my tickets</a>
    </div>`;
  dlg.showModal();
  $('#success-close').onclick = () => dlg.close();
  $('#success-tickets').onclick = () => dlg.close();
}

/* ============================================================
   My tickets
   ============================================================ */

let ticketsTab = 'upcoming';

async function renderTickets(seq) {
  if (!state.user) {
    view.innerHTML = `<div class="empty-state"><div class="big">🎟️</div><h2>Your tickets live here</h2>
      <p>Sign in to see and manage your bookings.</p><button class="btn primary" id="tickets-signin">Sign in</button></div>`;
    $('#tickets-signin').onclick = () => openAuth('signin', () => route(), 'Sign in to see your tickets.');
    return;
  }
  view.innerHTML = `<div class="skeleton" style="height:420px"></div>`;
  const bookings = await api('/api/bookings/mine');
  if (stale(seq)) return;

  const now = new Date();
  const upcoming = bookings.filter(b => b.status === 'CONFIRMED' && new Date(b.startsAt) > now);
  const history = bookings.filter(b => !upcoming.includes(b)).reverse();

  view.innerHTML = `
    <div class="page-head">
      <div><span class="eyebrow">Your bookings</span><h1>My tickets</h1></div>
      <div class="tabs" role="tablist">
        <button data-tab="upcoming" class="${ticketsTab === 'upcoming' ? 'active' : ''}">Upcoming<span class="count">${upcoming.length}</span></button>
        <button data-tab="history" class="${ticketsTab === 'history' ? 'active' : ''}">Past &amp; cancelled<span class="count">${history.length}</span></button>
      </div>
    </div>
    <div id="ticket-area"></div>`;
  $$('.tabs button', view).forEach(b => b.onclick = () => {
    ticketsTab = b.dataset.tab;
    $$('.tabs button', view).forEach(x => x.classList.toggle('active', x === b));
    draw();
  });

  function draw() {
    const list = ticketsTab === 'upcoming' ? upcoming : history;
    const area = $('#ticket-area');
    if (!list.length) {
      area.innerHTML = ticketsTab === 'upcoming'
        ? `<div class="empty-state"><div class="big">🍿</div><h2>No upcoming tickets</h2><p>Find something good to watch.</p><a class="btn primary" href="#/">Browse showtimes</a></div>`
        : `<div class="empty-state"><div class="big">🗂️</div><h2>Nothing here yet</h2><p>Past and cancelled bookings will show up here.</p></div>`;
      return;
    }
    area.innerHTML = `<div class="ticket-list">${list.map((b, i) => ticketHtml(b, i, now)).join('')}</div>`;
    $$('[data-cancel]', area).forEach(btn => btn.onclick = () => cancelBooking(Number(btn.dataset.cancel), btn, false));
  }
  draw();
}

function ticketHtml(b, i, now) {
  const start = new Date(b.startsAt);
  const cancelled = b.status === 'CANCELLED';
  const past = start <= now;
  const pill = cancelled ? '<span class="pill off">Cancelled</span>' : past ? '<span class="pill past">Watched</span>' : '<span class="pill ok">Confirmed</span>';
  return `<article class="ticket ${cancelled ? 'is-cancelled' : ''}" style="--h:${b.posterHue};--i:${i}">
      <div class="ticket-stub">
        <span class="d1">${start.toLocaleDateString([], { weekday: 'short' }).toUpperCase()}</span>
        <span class="d2">${start.getDate()}</span>
        <span class="d3">${start.toLocaleDateString([], { month: 'short' }).toUpperCase()}</span>
      </div>
      <div class="ticket-body">
        <div class="ticket-top"><h3>${esc(b.movieTitle)}</h3>${pill}</div>
        <dl class="facts-grid">
          <div><dt>Time</dt><dd>${fmtTime(b.startsAt)}</dd></div>
          <div><dt>Hall</dt><dd>${esc(b.auditoriumName)}</dd></div>
          <div><dt>Seats</dt><dd>${b.seats.map(esc).join(', ')}</dd></div>
          <div><dt>Total</dt><dd>${money(b.totalCents)}</dd></div>
        </dl>
        <div class="ticket-foot">
          <span class="code">${bookingCode(b.id)}</span>
          ${!cancelled && !past ? `<a href="#/showtime/${b.showtimeId}">View seats</a>
             <button class="btn danger small" data-cancel="${b.id}">Cancel</button>` : ''}
        </div>
      </div>
    </article>`;
}

async function cancelBooking(id, btn, asAdmin) {
  const ok = await confirmBox('Cancel this booking?', 'Your seats go back on sale straight away. This can’t be undone.');
  if (!ok) return;
  spinnerOn(btn);
  try {
    await api(asAdmin ? `/api/admin/bookings/${id}/cancel` : `/api/bookings/${id}/cancel`, { method: 'POST' });
    toast('Booking cancelled. The seats are free again.', 'success');
    route();
  } catch (e) {
    toast(e.message, 'error');
    spinnerOff(btn);
  }
}

/* ============================================================
   Admin
   ============================================================ */

const ADMIN_TABS = [
  ['schedule', 'Schedule'],
  ['movies', 'Movies'],
  ['bookings', 'Bookings'],
  ['race', 'Race test'],
];

async function renderAdmin(seq, tab = 'schedule') {
  if (!state.user || state.user.role !== 'ADMIN') {
    view.innerHTML = `<div class="empty-state"><div class="big">🔒</div><h2>Admins only</h2>
      <p>Sign in with the admin account to manage movies and showtimes.</p>
      ${state.user ? '<a class="btn ghost" href="#/">Back to showtimes</a>' : '<button class="btn primary" id="admin-signin">Sign in</button>'}</div>`;
    $('#admin-signin')?.addEventListener('click', () => openAuth('signin', () => route(), 'Sign in as admin.'));
    return;
  }
  if (!ADMIN_TABS.some(([key]) => key === tab)) tab = 'schedule';
  view.innerHTML = `
    <div class="page-head">
      <div><span class="eyebrow">Back office</span><h1>Admin</h1></div>
      <div class="tabs admin-tabs" role="tablist">
        ${ADMIN_TABS.map(([key, label]) => `<button data-tab="${key}" class="${key === tab ? 'active' : ''}">${label}</button>`).join('')}
      </div>
    </div>
    <div id="admin-area"><div class="skeleton" style="height:420px"></div></div>`;
  $$('.admin-tabs button', view).forEach(b => b.onclick = () => { location.hash = '#/admin/' + b.dataset.tab; });
  const area = $('#admin-area');
  const renderers = { schedule: adminSchedule, movies: adminMovies, bookings: adminBookings, race: adminRace };
  await renderers[tab](seq, area);
}

/* ----- Schedule ----- */

async function adminSchedule(seq, area) {
  const from = new Date(); from.setHours(0, 0, 0, 0);
  const to = new Date(from); to.setDate(from.getDate() + 14);
  const [movies, halls, showtimes] = await Promise.all([
    api('/api/movies'), api('/api/auditoriums'),
    api(`/api/showtimes?from=${from.toISOString()}&to=${to.toISOString()}`),
  ]);
  if (stale(seq)) return;

  const defaultStart = new Date(); defaultStart.setDate(defaultStart.getDate() + 1); defaultStart.setHours(19, 0, 0, 0);
  const localValue = d => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);

  let lastDay = '';
  const rows = showtimes.map(s => {
    const dayKey = new Date(s.startsAt).toDateString();
    const heading = dayKey !== lastDay ? `<tr><td colspan="5" class="day-heading">${esc(dayLabel(new Date(s.startsAt)))} · ${fmtDate(s.startsAt)}</td></tr>` : '';
    lastDay = dayKey;
    const sold = s.capacity - s.seatsLeft;
    const started = new Date(s.startsAt) <= new Date();
    return heading + `<tr>
        <td><div class="cell-movie"><span class="swatch" style="--h:${s.posterHue}"></span>${esc(s.movieTitle)}</div></td>
        <td style="white-space:nowrap">${fmtTime(s.startsAt)} – ${fmtTime(new Date(new Date(s.startsAt).getTime() + s.durationMinutes * 60000))}</td>
        <td style="white-space:nowrap">${esc(s.auditoriumName)}</td>
        <td><div class="occupancy"><span>${sold} / ${s.capacity} sold</span><span class="bar"><i style="width:${(sold / s.capacity) * 100}%"></i></span></div></td>
        <td style="text-align:right;white-space:nowrap">
          <a class="btn ghost small" href="#/showtime/${s.id}">Seats</a>
          ${started ? '' : `<button class="btn danger small" data-del="${s.id}" data-sold="${sold}">Delete</button>`}
        </td>
      </tr>`;
  }).join('');

  area.innerHTML = `
    <div class="admin-grid">
      <section class="panel">
        <h2>Schedule a showtime</h2>
        <p class="muted">The hall is blocked for the running time plus a 15-minute clean-up. Overlaps are refused.</p>
        <form class="form" id="showtime-form">
          <label class="field"><span>Movie</span>
            <select name="movieId" required>${movies.map(m => `<option value="${m.id}">${esc(m.title)} (${fmtDuration(m.durationMinutes)})</option>`).join('')}</select>
          </label>
          <label class="field"><span>Hall</span>
            <select name="auditoriumId" required>${halls.map(h => `<option value="${h.id}">${esc(h.name)} · ${h.capacity} seats</option>`).join('')}</select>
          </label>
          <label class="field"><span>Starts</span><input type="datetime-local" name="startsAt" required value="${localValue(defaultStart)}"></label>
          <label class="field"><span>Ticket price ($)</span><input type="number" name="price" min="0" step="0.25" value="13.50" required></label>
          <p class="form-error" hidden></p>
          <button class="btn primary block" type="submit" ${movies.length ? '' : 'disabled'}>Add showtime</button>
        </form>
      </section>
      <section class="panel">
        <h2>Next 14 days</h2>
        <p class="muted">${showtimes.length} showtimes scheduled.</p>
        ${showtimes.length ? `<div class="table-wrap"><table class="data">
          <thead><tr><th>Movie</th><th>Time</th><th>Hall</th><th>Sold</th><th></th></tr></thead>
          <tbody>${rows}</tbody></table></div>` : '<div class="empty-state">Nothing scheduled yet.</div>'}
      </section>
    </div>`;

  const form = $('#showtime-form');
  form.onsubmit = async e => {
    e.preventDefault();
    const err = $('.form-error', form);
    err.hidden = true;
    const btn = $('button[type=submit]', form);
    spinnerOn(btn);
    try {
      const created = await api('/api/admin/showtimes', {
        method: 'POST', body: {
          movieId: Number(form.movieId.value),
          auditoriumId: Number(form.auditoriumId.value),
          startsAt: new Date(form.startsAt.value).toISOString(),
          priceCents: Math.round(Number(form.price.value) * 100),
        },
      });
      toast(`Scheduled ${created.movieTitle} on ${fmtDateTime(created.startsAt)} in ${created.auditoriumName}.`, 'success');
      route();
    } catch (ex) {
      err.textContent = ex.message;
      err.hidden = false;
      spinnerOff(btn);
    }
  };
  $$('[data-del]', area).forEach(btn => btn.onclick = async () => {
    const sold = Number(btn.dataset.sold);
    const ok = await confirmBox('Delete this showtime?',
      sold ? `${sold} seats are sold. You'll need to cancel those bookings first.` : 'Nobody has booked it yet.', 'Delete');
    if (!ok) return;
    spinnerOn(btn);
    try {
      await api(`/api/admin/showtimes/${btn.dataset.del}`, { method: 'DELETE' });
      toast('Showtime deleted.', 'success');
      route();
    } catch (ex) {
      toast(ex.message, 'error');
      spinnerOff(btn);
    }
  });
}

/* ----- Movies ----- */

async function adminMovies(seq, area) {
  const movies = await api('/api/movies');
  if (stale(seq)) return;
  let editing = null;

  area.innerHTML = `
    <div class="admin-grid">
      <section class="panel">
        <h2 id="movie-form-title">Add a movie</h2>
        <p class="muted">Posters are drawn from the colour you pick.</p>
        <form class="form" id="movie-form">
          <div class="hue-preview"><div id="poster-preview"></div>
            <label class="field"><span>Poster colour</span><input type="range" name="posterHue" min="0" max="359" value="220"></label>
          </div>
          <label class="field"><span>Title</span><input name="title" required maxlength="150" placeholder="The Long Goodnight"></label>
          <div class="field-row">
            <label class="field"><span>Running time (min)</span><input type="number" name="durationMinutes" min="1" max="600" value="110" required></label>
            <label class="field"><span>Rating</span><input name="rating" maxlength="10" placeholder="PG-13"></label>
          </div>
          <label class="field"><span>Genre</span><input name="genre" maxlength="60" placeholder="Drama"></label>
          <label class="field"><span>Description</span><textarea name="description" maxlength="2000" placeholder="One or two lines to tempt people in."></textarea></label>
          <p class="form-error" hidden></p>
          <div class="modal-actions" style="margin-top:0">
            <button class="btn ghost" type="button" id="movie-reset" hidden>Stop editing</button>
            <button class="btn primary" type="submit" id="movie-submit">Add movie</button>
          </div>
        </form>
      </section>
      <section class="panel">
        <h2>Movies</h2>
        <p class="muted">${movies.length} in the catalogue.</p>
        <div class="movie-admin-grid">
          ${movies.map(m => `<div class="movie-card">
              ${posterHtml(m)}
              <div><strong>${esc(m.title)}</strong><div class="meta">${esc(m.genre || '')} · ${fmtDuration(m.durationMinutes)}</div></div>
              <div class="actions">
                <button class="btn ghost small" data-edit="${m.id}">Edit</button>
                <button class="btn danger small" data-del="${m.id}">Delete</button>
              </div>
            </div>`).join('')}
        </div>
      </section>
    </div>`;

  const form = $('#movie-form');
  const preview = () => {
    $('#poster-preview').innerHTML = posterHtml({
      title: form.title.value || 'Your title', rating: form.rating.value, posterHue: form.posterHue.value,
    }, 'small');
  };
  form.oninput = preview;
  preview();

  const fill = m => {
    editing = m;
    form.title.value = m?.title || '';
    form.durationMinutes.value = m?.durationMinutes || 110;
    form.rating.value = m?.rating || '';
    form.genre.value = m?.genre || '';
    form.description.value = m?.description || '';
    form.posterHue.value = m?.posterHue ?? 220;
    $('#movie-form-title').textContent = m ? 'Edit movie' : 'Add a movie';
    $('#movie-submit').textContent = m ? 'Save changes' : 'Add movie';
    $('#movie-reset').hidden = !m;
    preview();
  };
  $('#movie-reset').onclick = () => fill(null);

  form.onsubmit = async e => {
    e.preventDefault();
    const err = $('.form-error', form);
    err.hidden = true;
    const body = {
      title: form.title.value.trim(),
      durationMinutes: Number(form.durationMinutes.value),
      rating: form.rating.value.trim() || null,
      genre: form.genre.value.trim() || null,
      description: form.description.value.trim() || null,
      posterHue: Number(form.posterHue.value),
    };
    const btn = $('#movie-submit');
    spinnerOn(btn);
    try {
      await api(editing ? `/api/admin/movies/${editing.id}` : '/api/admin/movies', { method: editing ? 'PUT' : 'POST', body });
      toast(editing ? 'Movie updated.' : 'Movie added. Now give it a showtime.', 'success');
      route();
    } catch (ex) {
      err.textContent = ex.message;
      err.hidden = false;
      spinnerOff(btn);
    }
  };
  $$('[data-edit]', area).forEach(b => b.onclick = () => {
    fill(movies.find(m => m.id === Number(b.dataset.edit)));
    form.scrollIntoView({ behavior: 'smooth', block: 'start' });
  });
  $$('[data-del]', area).forEach(b => b.onclick = async () => {
    const ok = await confirmBox('Delete this movie?', 'Only movies without showtimes can be deleted.', 'Delete');
    if (!ok) return;
    try {
      await api(`/api/admin/movies/${b.dataset.del}`, { method: 'DELETE' });
      toast('Movie deleted.', 'success');
      route();
    } catch (ex) {
      toast(ex.message, 'error');
    }
  });
}

/* ----- Bookings ----- */

async function adminBookings(seq, area) {
  const all = await api('/api/admin/bookings');
  if (stale(seq)) return;
  const filters = { status: '', q: '', hideDemo: true, limit: 50 };

  area.innerHTML = `
    <section class="panel">
      <div class="toolbar">
        <label class="field"><span>Search</span><input id="bk-q" placeholder="Email, movie or booking #"></label>
        <label class="field"><span>Status</span>
          <select id="bk-status"><option value="">All</option><option value="CONFIRMED">Confirmed</option><option value="CANCELLED">Cancelled</option></select>
        </label>
        <label class="check" style="margin-top:20px"><input type="checkbox" id="bk-demo" checked> Hide demo audience</label>
      </div>
      <div id="bk-table"></div>
    </section>`;

  const draw = () => {
    const q = filters.q.toLowerCase();
    const rows = all.filter(b =>
      (!filters.status || b.status === filters.status) &&
      (!filters.hideDemo || b.userEmail !== DEMO_AUDIENCE) &&
      (!q || [b.userEmail, b.userName, b.movieTitle, bookingCode(b.id)].some(v => (v || '').toLowerCase().includes(q))));
    const shown = rows.slice(0, filters.limit);
    $('#bk-table').innerHTML = rows.length ? `
      <div class="table-wrap"><table class="data">
        <thead><tr><th>Booking</th><th>Guest</th><th>Movie</th><th>Showtime</th><th>Seats</th><th>Total</th><th>Status</th><th></th></tr></thead>
        <tbody>${shown.map(b => `<tr>
          <td><span style="font-family:ui-monospace,Consolas,monospace;font-size:12px;color:var(--muted)">${bookingCode(b.id)}</span></td>
          <td><div style="font-weight:600">${esc(b.userName || b.userEmail.split('@')[0])}</div><div class="muted" style="font-size:12px">${esc(b.userEmail)}</div></td>
          <td><div class="cell-movie"><span class="swatch" style="--h:${b.posterHue}"></span>${esc(b.movieTitle)}</div></td>
          <td style="white-space:nowrap">${fmtDateTime(b.startsAt)}<div class="muted" style="font-size:12px">${esc(b.auditoriumName)}</div></td>
          <td>${b.seats.map(esc).join(', ')}</td>
          <td>${money(b.totalCents)}</td>
          <td>${b.status === 'CONFIRMED' ? '<span class="pill ok">Confirmed</span>' : '<span class="pill off">Cancelled</span>'}</td>
          <td style="text-align:right">${b.status === 'CONFIRMED' ? `<button class="btn danger small" data-cancel="${b.id}">Cancel</button>` : ''}</td>
        </tr>`).join('')}</tbody>
      </table></div>
      <p class="muted" style="font-size:13px;margin:14px 0 0">Showing ${shown.length} of ${rows.length}
        ${rows.length > shown.length ? '<button class="btn ghost small" id="bk-more" style="margin-left:8px">Show more</button>' : ''}</p>`
      : `<div class="empty-state"><h2>No bookings match</h2><p>${filters.hideDemo ? 'Real guests\' bookings appear here. Untick "Hide demo audience" to see the demo ones.' : 'Try another search.'}</p></div>`;
    $$('[data-cancel]', area).forEach(btn => btn.onclick = () => cancelBooking(Number(btn.dataset.cancel), btn, true));
    $('#bk-more')?.addEventListener('click', () => { filters.limit += 100; draw(); });
  };
  $('#bk-q').oninput = e => { filters.q = e.target.value; filters.limit = 50; draw(); };
  $('#bk-status').onchange = e => { filters.status = e.target.value; draw(); };
  $('#bk-demo').onchange = e => { filters.hideDemo = e.target.checked; draw(); };
  draw();
}

/* ----- Race test: many people click the same seat at once ----- */

const race = { winners: [] };

async function adminRace(seq, area) {
  const from = new Date();
  const to = new Date(); to.setDate(to.getDate() + 7);
  const showtimes = (await api(`/api/showtimes?from=${from.toISOString()}&to=${to.toISOString()}`)).filter(s => s.seatsLeft > 0);
  if (stale(seq)) return;

  area.innerHTML = `
    <div class="race-hero">
      <section class="panel race-explain">
        <h2>What happens when everyone clicks at once?</h2>
        <p class="muted">This fires many booking requests for the <strong>same seat</strong> at the same moment, straight at the real API. Exactly one should win.</p>
        <ol>
          <li>Each request opens a transaction and runs <code>SELECT … FOR UPDATE</code> on the seat's row.</li>
          <li>The first one gets the lock. The others wait in line inside PostgreSQL.</li>
          <li>The winner assigns the seat and commits. Each waiting request then re-reads the row, sees it's taken, and gets <code>409 Conflict</code>.</li>
        </ol>
      </section>
      <section class="panel">
        <form class="form" id="race-form">
          <label class="field"><span>Showtime</span>
            <select name="showtime">${showtimes.map(s => `<option value="${s.id}">${esc(s.movieTitle)} · ${fmtDateTime(s.startsAt)} · ${esc(s.auditoriumName)}</option>`).join('')}</select>
          </label>
          <label class="field"><span>Simultaneous requests: <b id="race-n">20</b></span>
            <input type="range" name="count" min="2" max="40" value="20">
          </label>
          <button class="btn primary block lg" type="submit" ${showtimes.length ? '' : 'disabled'}>⚡ Start the race</button>
          <button class="btn ghost block" type="button" id="race-release" hidden>Release the winning seat</button>
        </form>
      </section>
    </div>
    <section class="panel race-results" id="race-results" hidden></section>`;

  const form = $('#race-form');
  form.count.oninput = () => { $('#race-n').textContent = form.count.value; };
  form.onsubmit = e => { e.preventDefault(); runRace(Number(form.showtime.value), Number(form.count.value), $('button[type=submit]', form)); };
  $('#race-release').onclick = releaseRaceWinners;
}

async function runRace(showtimeId, count, btn) {
  spinnerOn(btn, 'Racing…');
  const out = $('#race-results');
  try {
    const detail = await api(`/api/showtimes/${showtimeId}`);
    const free = detail.seats.filter(s => s.status === 'AVAILABLE');
    if (!free.length) { toast('No free seats left in this showtime.', 'error'); return; }
    const seat = free[Math.floor(free.length / 2)];
    const label = seat.row + seat.number;

    out.hidden = false;
    out.innerHTML = `
      <h2>Racing for seat ${esc(label)}</h2>
      <p class="muted" style="margin:0 0 16px">${count} requests sent together. (Browsers open up to 6 connections at once, so the rest queue up right behind.)</p>
      <div class="race-summary">
        <div class="stat win"><div class="n" id="r-win">0</div><div class="l">Got the seat</div></div>
        <div class="stat lose"><div class="n" id="r-lose">0</div><div class="l">Refused (409)</div></div>
        <div class="stat"><div class="n" id="r-ms">–</div><div class="l">Total time</div></div>
      </div>
      <div class="race-grid">${Array.from({ length: count }, (_, i) =>
        `<div class="race-tile pending" id="rt-${i}"><span class="rq">Request #${i + 1}</span><span class="st">Waiting…</span><span class="muted">&nbsp;</span></div>`).join('')}</div>
      <div id="race-verdict"></div>`;

    const headers = { 'Content-Type': 'application/json', Authorization: 'Bearer ' + state.token };
    const body = JSON.stringify({ showtimeId, seatIds: [seat.id] });
    let wins = 0, losses = 0;
    const t0 = performance.now();
    const results = await Promise.all(Array.from({ length: count }, (_, i) => {
      const start = performance.now();
      return fetch('/api/bookings', { method: 'POST', headers, body })
        .then(async r => ({ i, status: r.status, ms: performance.now() - start, data: await r.json().catch(() => null) }))
        .catch(() => ({ i, status: 0, ms: performance.now() - start, data: null }))
        .then(res => {
          const tile = $(`#rt-${i}`);
          const won = res.status === 201;
          if (won) wins++; else losses++;
          if (tile) {
            tile.className = `race-tile ${won ? 'win' : 'lose'}`;
            tile.innerHTML = `<span class="rq">Request #${i + 1}</span>
              <span class="st">${won ? '201 Booked' : res.status === 409 ? '409 Taken' : res.status || 'Failed'}</span>
              <span class="muted">${Math.round(res.ms)} ms</span>`;
          }
          $('#r-win').textContent = wins;
          $('#r-lose').textContent = losses;
          return res;
        });
    }));
    $('#r-ms').textContent = Math.round(performance.now() - t0) + 'ms';

    race.winners = results.filter(r => r.status === 201).map(r => r.data.id);
    const after = await api(`/api/showtimes/${showtimeId}`);
    const seatNow = after.seats.find(s => s.id === seat.id);
    const good = race.winners.length === 1 && seatNow?.status !== 'AVAILABLE';
    $('#race-verdict').innerHTML = `<div class="verdict ${good ? 'good' : 'bad'}">${good
      ? `✓ One booking (${bookingCode(race.winners[0])}) holds seat ${esc(label)}. The other ${count - 1} requests were turned away. No double booking.`
      : `✕ ${race.winners.length} requests got seat ${esc(label)}. That should never happen.`}</div>`;
    $('#race-release').hidden = race.winners.length === 0;
  } catch (e) {
    toast(e.message, 'error');
  } finally {
    spinnerOff(btn);
  }
}

async function releaseRaceWinners() {
  const btn = $('#race-release');
  spinnerOn(btn);
  try {
    for (const id of race.winners) await api(`/api/admin/bookings/${id}/cancel`, { method: 'POST' });
    toast('Seat released.', 'success');
    race.winners = [];
    btn.hidden = true;
  } catch (e) {
    toast(e.message, 'error');
  } finally {
    spinnerOff(btn);
  }
}

/* ---------- start ---------- */

async function start() {
  renderAccount();
  window.addEventListener('hashchange', route);
  if (state.token) {
    try {
      const me = await api('/api/me');
      state.user = me;
      localStorage.setItem('marquee.user', JSON.stringify(me));
      renderAccount();
    } catch { /* api() already signed us out on 401 */ }
  }
  route();
}

start();
