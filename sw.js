/* Service Worker — مجلس رواية صحيح البخاري
 * أوفلاين للقراءة فقط: يخزّن هيكل الموقع (App Shell) ولا يخزّن أي طلب
 * إلى Google Apps Script، ولا أي طلب غير GET.
 */
'use strict';

const CACHE_NAME = 'bukhari-shell-v1';
const CACHE_PREFIX = 'bukhari-shell-';
const OFFLINE_URL = './index.html';
const NETWORK_TIMEOUT = 6000;

const APP_SHELL = [
  './',
  './index.html',
  './logo.jpg',
  './manifest.webmanifest',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './vendor/fonts/fonts.css',
  './vendor/fonts/Iura6YBj_oCad4k1nzGBCw.woff2',
  './vendor/fonts/Iura6YBj_oCad4k1nzSBC45I.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l4qkHrFpiQ.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l4qkHrRpiYlJ.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l5anHrFpiQ.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l5anHrRpiYlJ.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l7KmHrFpiQ.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l7KmHrRpiYlJ.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l8KiHrFpiQ.woff2',
  './vendor/fonts/Iurf6YBj_oCad4k1l8KiHrRpiYlJ.woff2',
  './vendor/fonts/J7acnpd8CGxBHp2VkaY6zp5yGw.woff2',
  './vendor/fonts/J7acnpd8CGxBHp2VkaYxzp5yGw.woff2',
  './vendor/fonts/J7acnpd8CGxBHp2VkaY_zp4.woff2',
  './vendor/fonts/J7afnpd8CGxBHpUrhL8Y66NL.woff2',
  './vendor/fonts/J7afnpd8CGxBHpUrhLEY6w.woff2',
  './vendor/fonts/J7afnpd8CGxBHpUrhLQY66NL.woff2',
  './vendor/fonts/J7aRnpd8CGxBHpUgtLMA7w.woff2',
  './vendor/fonts/J7aRnpd8CGxBHpUrtLMA7w.woff2',
  './vendor/fonts/J7aRnpd8CGxBHpUutLM.woff2',
  './vendor/fontawesome/css/all.min.css',
  './vendor/fontawesome/webfonts/fa-brands-400.ttf',
  './vendor/fontawesome/webfonts/fa-brands-400.woff2',
  './vendor/fontawesome/webfonts/fa-regular-400.ttf',
  './vendor/fontawesome/webfonts/fa-regular-400.woff2',
  './vendor/fontawesome/webfonts/fa-solid-900.ttf',
  './vendor/fontawesome/webfonts/fa-solid-900.woff2',
  './vendor/fontawesome/webfonts/fa-v4compatibility.ttf',
  './vendor/fontawesome/webfonts/fa-v4compatibility.woff2',
  './vendor/qrcode.min.js',
  './vendor/jsQR.js',
  './vendor/xlsx.full.min.js'
];

self.addEventListener('install', function (event) {
  event.waitUntil(
    caches.open(CACHE_NAME).then(function (cache) {
      // addAll يفشل كلياً إن سقط أي ملف؛ نضيف كل ملف على حدة حتى لا يتعطّل التثبيت.
      return Promise.all(APP_SHELL.map(function (url) {
        return cache.add(new Request(url, { cache: 'reload' })).catch(function () {});
      }));
    }).then(function () {
      return self.skipWaiting();
    })
  );
});

self.addEventListener('activate', function (event) {
  event.waitUntil(
    caches.keys().then(function (keys) {
      return Promise.all(keys.map(function (key) {
        if (key.indexOf(CACHE_PREFIX) === 0 && key !== CACHE_NAME) {
          return caches.delete(key);
        }
        return null;
      }));
    }).then(function () {
      return self.clients.claim();
    })
  );
});

function isCacheable(request) {
  if (request.method !== 'GET') return false;
  let url;
  try { url = new URL(request.url); } catch (e) { return false; }
  if (url.origin !== self.location.origin) return false;      // لا نلمس script.google.com
  if (url.pathname.indexOf('/macros/') !== -1) return false;  // احتياط
  if (request.headers.get('range')) return false;
  return true;
}

function withTimeout(promise, ms) {
  return new Promise(function (resolve, reject) {
    const timer = setTimeout(function () { reject(new Error('timeout')); }, ms);
    promise.then(function (value) {
      clearTimeout(timer);
      resolve(value);
    }, function (err) {
      clearTimeout(timer);
      reject(err);
    });
  });
}

async function networkFirst(request) {
  const cache = await caches.open(CACHE_NAME);
  try {
    const response = await withTimeout(fetch(request), NETWORK_TIMEOUT);
    if (response && response.ok) {
      cache.put(request, response.clone()).catch(function () {});
    }
    return response;
  } catch (e) {
    const cached = (await cache.match(request, { ignoreSearch: true })) ||
      (await cache.match(OFFLINE_URL));
    if (cached) return cached;
    return new Response('أنت غير متصل والنسخة المحفوظة غير متاحة بعد.', {
      status: 503,
      headers: { 'Content-Type': 'text/plain; charset=utf-8' }
    });
  }
}

async function cacheFirst(request) {
  const cache = await caches.open(CACHE_NAME);
  const cached = await cache.match(request, { ignoreSearch: true });
  if (cached) {
    fetch(request).then(function (response) {
      if (response && response.ok) cache.put(request, response.clone()).catch(function () {});
    }).catch(function () {});
    return cached;
  }
  try {
    const response = await fetch(request);
    if (response && response.ok) {
      cache.put(request, response.clone()).catch(function () {});
    }
    return response;
  } catch (e) {
    return new Response('', { status: 504, statusText: 'Offline' });
  }
}

self.addEventListener('fetch', function (event) {
  const request = event.request;
  if (!isCacheable(request)) return; // POST وطلبات Apps Script تمر كما هي

  if (request.mode === 'navigate') {
    event.respondWith(networkFirst(request));
    return;
  }
  event.respondWith(cacheFirst(request));
});
