// Sisipkan "Pengaturan aplikasi" ke daftar menu Settings milik n8n.
(() => {
  if (window.__lunaMenu) return;
  window.__lunaMenu = true;
  const NAMA = 'Pengaturan aplikasi';
  const IKON = '<rect x="5" y="2" width="14" height="20" rx="2" ry="2"/><path d="M12 18h.01"/>';
  const teks = (el) => el.textContent.trim();
  const KUNCI = '__TOKEN__';
  const AKSI = ['Muat ulang', 'Buka di Chrome', 'Jalan di latar belakang', 'Lihat log',
    'Alamat publik (tunnel)', 'Mode layar  \u203a', 'Pantau HP'];
  const LAYAR = ['Otomatis (ikut putaran HP)', 'Lanskap kiri', 'Lanskap kanan', 'Potrait',
    'Potrait terbalik'];
  let panel = [];

  const tutup = (dari = 0) => { panel.splice(dari).forEach((el) => el.remove()); };

  // Panel di samping baris yang diketuk, seperti submenu klik kanan.
  function buka(level, jangkar, pilihan, pilih) {
    tutup(level);
    const gaya = getComputedStyle(jangkar);
    let latar = 'rgb(38,38,38)';
    for (let el = jangkar; el; el = el.parentElement) {
      const warna = getComputedStyle(el).backgroundColor;
      if (warna !== 'rgba(0, 0, 0, 0)' && warna !== 'transparent') { latar = warna; break; }
    }
    const kotak = document.createElement('div');
    kotak.setAttribute('data-luna-panel', '');
    kotak.style.cssText = 'position:fixed;z-index:2147483647;pointer-events:auto;'
      + 'overflow-y:auto;padding:6px;border-radius:8px;border:1px solid rgba(128,128,128,.35);'
      + 'box-shadow:0 8px 24px rgba(0,0,0,.4);box-sizing:border-box;';
    kotak.style.background = latar;
    kotak.style.color = gaya.color;
    kotak.style.fontFamily = gaya.fontFamily;
    kotak.style.fontSize = gaya.fontSize;
    pilihan.forEach((label, i) => {
      const b = document.createElement('div');
      b.textContent = label;
      b.style.cssText = 'padding:11px 14px;cursor:pointer;white-space:nowrap;border-radius:4px;';
      b.onmouseenter = () => { b.style.background = 'rgba(128,128,128,.2)'; };
      b.onmouseleave = () => { b.style.background = ''; };
      b.onclick = () => pilih(i, b);
      kotak.appendChild(b);
    });
    // Supaya menu n8n tidak menganggap ketukan di sini sebagai "di luar menu".
    ['pointerdown', 'mousedown', 'touchstart', 'click', 'focusin'].forEach((jenis) =>
      kotak.addEventListener(jenis, (e) => e.stopPropagation()));
    document.body.appendChild(kotak);
    const r = jangkar.getBoundingClientRect();
    kotak.style.maxHeight = (innerHeight - 16) + 'px';
    const lebar = kotak.offsetWidth;
    const kiri = r.right + 4 + lebar <= innerWidth ? r.right + 4 : Math.max(8, r.left - lebar - 4);
    kotak.style.left = Math.min(kiri, innerWidth - lebar - 8) + 'px';
    kotak.style.top = Math.max(8, Math.min(r.top, innerHeight - kotak.offsetHeight - 8)) + 'px';
    panel[level] = kotak;
  }

  function submenu(item) {
    buka(0, item, AKSI, (i, baris) => {
      if (i === 5) {
        const aktif = window.N8nLuna.displayMode(KUNCI);
        buka(1, baris, LAYAR.map((t, n) => (n === aktif ? '\u2713 ' : '\u2003 ') + t), (mode) => {
          tutup();
          window.N8nLuna.setDisplay(KUNCI, mode);
        });
        return;
      }
      if (i === 6) { pantau(); return; }
      tutup();
      window.N8nLuna.action(KUNCI, i);
    });
  }

  document.addEventListener('pointerdown', (e) => {
    if (!e.target.closest('[data-luna],[data-luna-panel]')) tutup();
  }, true);
  addEventListener('resize', () => tutup());

  // Daftar menu yang lebih tinggi dari layar harus bisa digeser.
  function bisaGeser(daftar) {
    const atas = Math.max(0, daftar.getBoundingClientRect().top);
    daftar.style.maxHeight = (innerHeight - atas - 8) + 'px';
    daftar.style.overflowY = 'auto';
    daftar.style.overscrollBehavior = 'contain';
    daftar.style.touchAction = 'pan-y';
  }

  // Elemen terluar yang isinya hanya label itu, yaitu satu baris menu.
  const baris = (label) => [...document.querySelectorAll('span,div,a,li')]
    .filter((el) => teks(el) === label && !(el.parentElement && teks(el.parentElement) === label));

  // ---------------------------------------------------------------- pantau HP
  const IKON_PANTAU = '<path d="M22 12h-4l-3 9L9 3l-3 9H2"/>';
  let gpu = null;
  function namaGpu() {
    if (gpu !== null) return gpu;
    gpu = 'tidak diketahui';
    try {
      const gl = document.createElement('canvas').getContext('webgl');
      const info = gl.getExtension('WEBGL_debug_renderer_info');
      gpu = gl.getParameter(info ? info.UNMASKED_RENDERER_WEBGL : gl.RENDERER);
    } catch (e) { /* WebGL tidak tersedia. */ }
    return gpu;
  }

  function pantau() {
    tutup();
    if (document.querySelector('[data-luna-monitor]')) return;
    const layar = document.createElement('div');
    layar.setAttribute('data-luna-monitor', '');
    layar.style.cssText = 'position:fixed;inset:0;z-index:2147483646;pointer-events:auto;'
      + 'overflow-y:auto;background:#171717;color:#eee;padding:16px;box-sizing:border-box;'
      + 'font-family:sans-serif;font-size:14px;';
    const kepala = document.createElement('div');
    kepala.style.cssText = 'display:flex;justify-content:space-between;align-items:center;';
    const judul = document.createElement('h2');
    judul.textContent = 'Pantau HP';
    judul.style.cssText = 'margin:0;font-size:20px;';
    const x = document.createElement('button');
    x.textContent = 'Tutup';
    x.style.cssText = 'padding:8px 16px;border:0;border-radius:6px;background:#333;color:#eee;';
    kepala.append(judul, x);
    const isi = document.createElement('div');
    isi.style.cssText = 'display:grid;gap:10px;margin-top:14px;'
      + 'grid-template-columns:repeat(auto-fill,minmax(260px,1fr));';
    layar.append(kepala, isi);
    ['pointerdown', 'mousedown', 'touchstart', 'click', 'focusin'].forEach((jenis) =>
      layar.addEventListener(jenis, (e) => e.stopPropagation()));
    document.body.appendChild(layar);

    function perbarui() {
      const kartu = JSON.parse(window.N8nLuna.stats(KUNCI));
      kartu.forEach((k) => { if (k.judul === 'GPU') k.baris.unshift(['Nama', namaGpu()]); });
      isi.replaceChildren(...kartu.map((k) => {
        const el = document.createElement('div');
        el.style.cssText = 'background:#262626;border-radius:10px;padding:12px;';
        const h = document.createElement('div');
        h.textContent = k.judul;
        h.style.cssText = 'font-weight:bold;margin-bottom:6px;';
        el.appendChild(h);
        if (k.persen >= 0) {
          const bar = document.createElement('div');
          bar.style.cssText = 'height:6px;background:#444;border-radius:3px;margin-bottom:6px;';
          const penuh = document.createElement('div');
          penuh.style.cssText = 'height:6px;background:#ff6d00;border-radius:3px;width:'
            + Math.min(100, k.persen) + '%;';
          bar.appendChild(penuh);
          el.appendChild(bar);
        }
        k.baris.forEach(([nama, nilai]) => {
          const b = document.createElement('div');
          b.style.cssText = 'display:flex;justify-content:space-between;gap:12px;padding:2px 0;';
          const a = document.createElement('span');
          a.textContent = nama;
          a.style.opacity = '.7';
          const c = document.createElement('span');
          c.textContent = nilai;
          c.style.textAlign = 'right';
          b.append(a, c);
          el.appendChild(b);
        });
        return el;
      }));
    }
    perbarui();
    const jam = setInterval(perbarui, 2000);
    x.onclick = () => { clearInterval(jam); layar.remove(); };
  }

  // Tombol di sidebar, tepat di atas ikon kardus (Templates).
  function tombolPantau() {
    const kardus = document.querySelector(
      '[data-test-id="main-sidebar-templates"],[data-testid="main-sidebar-templates"]');
    if (!kardus || kardus.parentElement.querySelector('[data-luna-pantau]')) return;
    const item = kardus.cloneNode(true);
    ['id', 'href', 'data-test-id', 'data-testid'].forEach((a) => item.removeAttribute(a));
    item.querySelectorAll('[href],[data-test-id],[data-testid]').forEach((el) =>
      ['href', 'data-test-id', 'data-testid'].forEach((a) => el.removeAttribute(a)));
    item.setAttribute('data-luna-pantau', '');
    item.setAttribute('title', 'Pantau HP');
    item.setAttribute('aria-label', 'Pantau HP');
    const jalan = document.createTreeWalker(item, NodeFilter.SHOW_TEXT);
    for (let n = jalan.nextNode(); n; n = jalan.nextNode()) {
      if (n.nodeValue.trim() === 'Templates') n.nodeValue = 'Pantau HP';
    }
    const svg = item.querySelector('svg');
    if (svg) {
      svg.setAttribute('viewBox', '0 0 24 24');
      svg.setAttribute('fill', 'none');
      svg.setAttribute('stroke', 'currentColor');
      svg.setAttribute('stroke-width', '2');
      svg.innerHTML = IKON_PANTAU;
    }
    item.style.cursor = 'pointer';
    item.addEventListener('click', (e) => {
      e.preventDefault();
      e.stopPropagation();
      pantau();
    }, true);
    kardus.parentElement.insertBefore(item, kardus);
  }

  function sisipkan() {
    tombolPantau();
    for (const contoh of baris('Personal')) {
      const daftar = contoh.parentElement;
      // Pastikan ini menu Settings, bukan tulisan "Personal" di tempat lain.
      const menu = ['Usage and plan', 'Users', 'Community nodes', 'Instance-level MCP', 'n8n API'];
      if (!daftar || [...daftar.children].filter((el) => menu.includes(teks(el))).length < 2) continue;
      bisaGeser(daftar);
      if (daftar.querySelector('[data-luna]')) continue;
      const item = contoh.cloneNode(true);
      item.setAttribute('data-luna', '');
      item.removeAttribute('id');
      item.removeAttribute('href');
      item.querySelectorAll('[href]').forEach((el) => el.removeAttribute('href'));
      item.querySelectorAll('[class*="active" i]').forEach((el) => {
        [...el.classList].filter((c) => /active/i.test(c)).forEach((c) => el.classList.remove(c));
      });
      const jalan = document.createTreeWalker(item, NodeFilter.SHOW_TEXT);
      for (let n = jalan.nextNode(); n; n = jalan.nextNode()) {
        if (n.nodeValue.trim() === 'Personal') n.nodeValue = NAMA;
      }
      const svg = item.querySelector('svg');
      if (svg) {
        svg.setAttribute('viewBox', '0 0 24 24');
        svg.setAttribute('fill', 'none');
        svg.setAttribute('stroke', 'currentColor');
        svg.setAttribute('stroke-width', '2');
        svg.innerHTML = IKON;
      }
      item.style.cursor = 'pointer';
      item.addEventListener('click', (e) => {
        e.preventDefault();
        e.stopPropagation();
        submenu(item);
      }, true);
      daftar.insertBefore(item, contoh);
    }
  }

  let antre = false;
  new MutationObserver(() => {
    if (antre) return;
    antre = true;
    requestAnimationFrame(() => { antre = false; sisipkan(); });
  }).observe(document.documentElement, { childList: true, subtree: true });
  sisipkan();
})();
