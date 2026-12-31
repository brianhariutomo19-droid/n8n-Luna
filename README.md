# Luna Agents

Aplikasi Android (arm64) tidak resmi untuk menjalankan [n8n](https://github.com/n8n-io/n8n)
langsung di HP. Proyek ini tidak berafiliasi dengan n8n GmbH.

## Cara kerja

Saat pertama dibuka, aplikasi mengunduh Ubuntu, Node.js 22, dan n8n 2 (lewat npm),
menjalankannya dengan proot di `127.0.0.1:5678`, lalu menampilkannya di WebView.
APK ini tidak berisi n8n. n8n tunduk pada lisensinya sendiri (Sustainable Use License).

## Perlu diketahui

- Pemasangan pertama butuh internet, ruang kosong beberapa GB, dan waktu lama.
- Webhook dari internet tidak bisa langsung masuk ke HP (perlu tunnel).
- Python di Code node mungkin tidak berfungsi.
- Ekspor workflow dulu sebelum menghapus aplikasi, karena datanya ikut terhapus.

## Komponen pihak ketiga

- proot (GPL-2.0): https://github.com/termux/proot
- talloc (LGPL-3.0): https://talloc.samba.org
- libandroid-shmem (BSD-3-Clause): https://github.com/termux/libandroid-shmem
- Node.js (MIT): https://nodejs.org
- Ubuntu Base: https://ubuntu.com

Kode aplikasi ini berlisensi MIT.
