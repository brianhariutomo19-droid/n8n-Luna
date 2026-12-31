// Sisipkan "Pengaturan aplikasi" ke daftar menu Settings milik n8n.
(() => {
  if (window.__lunaMenu) return;
  window.__lunaMenu = true;
  const NAMA = 'Pengaturan aplikasi';
  const IKON = '<rect x="5" y="2" width="14" height="20" rx="2" ry="2"/><path d="M12 18h.01"/>';
  const teks = (el) => el.textContent.trim();

  // Elemen terluar yang isinya hanya label itu, yaitu satu baris menu.
  const baris = (label) => [...document.querySelectorAll('span,div,a,li')]
    .filter((el) => teks(el) === label && !(el.parentElement && teks(el.parentElement) === label));

  function sisipkan() {
    for (const contoh of baris('Personal')) {
      const daftar = contoh.parentElement;
      // Pastikan ini menu Settings, bukan tulisan "Personal" di tempat lain.
      const menu = ['Usage and plan', 'Users', 'Community nodes', 'Instance-level MCP', 'n8n API'];
      if (!daftar || [...daftar.children].filter((el) => menu.includes(teks(el))).length < 2) continue;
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
        document.activeElement && document.activeElement.dispatchEvent(
          new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        window.N8nLuna.openSettings();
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
