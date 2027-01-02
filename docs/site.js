// The demo in the first screen. Nothing typed here leaves the page.
{
  const $ = (id) => document.getElementById(id), log = $('log'), notes = $('notes'), input = $('reply');
  const calm = matchMedia('(prefers-reduced-motion: reduce)').matches, text = JSON.parse($('words').textContent);
  const wait = (ms) => new Promise((done) => setTimeout(done, calm ? Math.min(ms, 200) : ms));
  const el = (tag, cls, content) => Object.assign(document.createElement(tag), { className: cls, textContent: content ?? '' });
  const clock = () => new Date().toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
  const tick = () => { $('clock').textContent = clock(); };
  tick(); setInterval(tick, 5000);

  const note = (mine, body) => {
    const box = el('div', mine ? 'nt me' : 'nt'), words = el('span');
    words.append(el('b', '', mine ? text.fromReceiver : text.name), body);
    box.append(el('div', 'av', mine ? text.you : text.initials), words);
    notes.append(box);
    while (notes.children.length > 3 || notes.scrollHeight > notes.clientHeight + 1 && notes.children.length > 1) notes.firstChild.remove();
    return box;
  };
  const bubble = (mine, body, state) => {
    const b = el('div', mine ? 'bb me' : 'bb', body), t = el('div', mine ? 'tm me' : 'tm', clock() + (state ? ' · ' + state : ''));
    log.append(b, t); log.scrollTop = log.scrollHeight;
    return [b, t];
  };
  const fly = async (from, to) => {
    if (calm || !from.animate) return;
    const a = from.getBoundingClientRect(), b = to.getBoundingClientRect(), copy = from.cloneNode(true);
    copy.classList.add('fly'); Object.assign(copy.style, { left: a.left + 'px', top: a.top + 'px', width: a.width + 'px', maxWidth: 'none' });
    document.body.append(copy); to.style.visibility = 'hidden';
    const x = b.left - a.left, y = b.top - a.top;
    await copy.animate([{ transform: 'none' }, { transform: `translate(${x / 2}px,${y / 2 - 46}px) scale(1.08)` }, { transform: `translate(${x}px,${y}px)` }], { duration: 800, easing: 'cubic-bezier(.6,0,.2,1)' }).finished;
    copy.remove(); to.style.visibility = '';
  };

  let turn = 0, queue = Promise.resolve();
  const send = async (words) => {
    const [b, t] = bubble(true, words, text.sending);
    await wait(250);
    await fly(b, note(true, words));
    await wait(350);
    t.textContent = clock() + ' · ' + text.sent;
    await wait(1300);
    const answer = text.answers[turn++ % text.answers.length], arrived = note(false, answer);
    await wait(500);
    await fly(arrived, bubble(false, answer)[0]);
  };
  const submit = (words) => { words = words.trim(); if (words) queue = queue.then(() => send(words)); };
  $('form').addEventListener('submit', (e) => { e.preventDefault(); submit(input.value); input.value = ''; });
  $('say').addEventListener('click', (e) => { const b = e.target.closest('button'); if (b) { submit(b.textContent); b.remove(); } });

  const film = $('film');
  $('marks').addEventListener('click', (e) => {
    const b = e.target.closest('button'); if (!b) return;
    film.currentTime = +b.dataset.t; film.play();
    if (innerWidth <= 640) film.scrollIntoView({ block: 'center' });
  });

  // Point the buttons straight at the newest APK; without an answer they still open the release page.
  fetch('https://api.github.com/repos/longhangoc/NextPult/releases/latest').then((r) => r.ok ? r.json() : Promise.reject()).then((release) => {
    const apk = release.assets.find((a) => a.name.endsWith('.apk')); if (!apk) return;
    document.querySelectorAll('.apk').forEach((a) => { a.href = apk.browser_download_url; });
    document.querySelectorAll('.ver').forEach((v) => { v.textContent = `${text.version} ${release.tag_name.slice(1)}, ${(apk.size / 1e6).toLocaleString(document.documentElement.lang, { maximumFractionDigits: 1 })} MB. `; });
  }).catch(() => {});
}
