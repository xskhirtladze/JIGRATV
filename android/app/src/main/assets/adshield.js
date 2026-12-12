/* JIGRA-TV ad shield. Injected at document start into every frame (including the
   player's cross-origin frames) where the WebView supports it. ES5 only. */
(function () {
  if (window.__jigraShield) return;
  window.__jigraShield = true;
  if (location.hostname === 'appassets.androidplatform.net') return; // our own page

  // 1. No pop-ups / pop-unders.
  try { window.open = function () { return null; }; } catch (e) {}

  // 2. Swallow clicks on links that would leave the player (ads, app/store links).
  document.addEventListener('click', function (e) {
    var el = e.target;
    while (el && el.nodeType === 1 && el.tagName !== 'A') el = el.parentNode;
    if (!el || el.tagName !== 'A') return;
    var href = el.getAttribute('href') || '';
    if (el.target === '_blank' || el.target === '_top' || /^(intent|market|tg|whatsapp):/i.test(href) || /\.apk(\?|$)/i.test(href)) {
      e.preventDefault(); e.stopPropagation();
    }
  }, true);

  // 3. Common ad containers.
  var css = [
    '[id^="ad-"]', '[id^="ads-"]', '[id*="_ad_"]', '[class^="ad-"]', '[class*=" ad-"]',
    '[class*="adsbygoogle"]', '[id*="google_ads"]', '[class*="popunder"]', '[class*="pop-under"]',
    '[class*="banner-ad"]', '[class*="ad-banner"]', '[id*="banner_ad"]',
    'iframe[src*="/ads/"]', 'iframe[src*="adserver"]', 'iframe[src*="popunder"]',
    'a[href*="/ads/"]', 'a[href$=".apk"]', 'a[href*="vpn"]', 'a[href*="install"]'
  ].join(',') + '{display:none!important;visibility:hidden!important}';
  function addCss() {
    var s = document.createElement('style'); s.textContent = css;
    (document.head || document.documentElement).appendChild(s);
  }
  if (document.documentElement) addCss(); else document.addEventListener('DOMContentLoaded', addCss);

  // 4. Remove floating overlays that advertise VPNs, apps or installs, and invisible
  //    link overlays laid over the video. Leaves anything that contains the video.
  var AD_TEXT = /\b(vpn|apks?|install|download|update now|android|google play|play store|get the app|click here|allow notifications|you (have )?won|casino|bet now|18\+)\b/i;
  function sweep() {
    if (!document.body) return;
    var all = document.body.querySelectorAll('div,section,aside,a,iframe');
    var vw = window.innerWidth, vh = window.innerHeight;
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.querySelector && el.querySelector('video')) continue;
      if (el.tagName === 'VIDEO') continue;
      var st = window.getComputedStyle(el);
      if (st.position !== 'fixed' && st.position !== 'absolute') continue;
      var z = parseInt(st.zIndex, 10) || 0;
      var r = el.getBoundingClientRect();
      var big = r.width * r.height > vw * vh * 0.5;
      var text = (el.innerText || '').slice(0, 400);
      // never touch the player's own controls / menus (many buttons, or player wording)
      var controls = el.querySelectorAll('button,[role="button"],svg').length > 2 ||
        /\b(settings|quality|speed|subtitles?|captions?|server|audio|fullscreen|full screen)\b/i.test(text);
      var isAdText = text && text.length < 400 && AD_TEXT.test(text) && !controls;
      // full-screen transparent link laid over the video (pop-ups are already
      // neutered by the window.open override, so only plain links need removing)
      var trap = big && z >= 100 && el.tagName === 'A' && !text.trim() && !el.querySelector('button,input,svg,img,canvas');
      // full-screen ad layer: big, on top, and its only way out is an outside link
      var cover = big && z >= 1000 && el.tagName !== 'IFRAME' && !el.querySelector('iframe,button,input,[role="button"]') && !!el.querySelector('a[href^="http"]');
      if ((isAdText && z >= 10) || trap || cover) {
        el.style.setProperty('display', 'none', 'important');
      }
    }
  }
  setInterval(sweep, 1500);
  document.addEventListener('DOMContentLoaded', sweep);
})();
