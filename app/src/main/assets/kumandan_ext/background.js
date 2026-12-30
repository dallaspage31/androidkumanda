'use strict';

(function () {
  var state = {
    adBlockEnabled: true,
    adDomainSet: new Set([
      'doubleclick.net',
      'googlesyndication.com',
      'googleadservices.com',
      'popads.net',
      'popcash.net',
      'propellerads.com',
      'exoclick.com',
      'adsterra.com',
      'monetag.com',
      'clickadu.com',
      'hilltopads.net',
      'admaven.com'
    ]),
    bettingTokens: [
      '1xbet', 'mostbet', 'melbet', 'betwinner', 'bets10', 'mobilbahis',
      'grandpasha', 'holiganbet', 'casibom', 'vaycasino', 'meritking',
      'marsbahis', 'matadorbet', 'sweetbonanza', 'tempobet', 'betboo',
      'superbetin', 'rexbet', 'sahabet', 'dinamobet', 'tipobet',
      'jojobet', 'onwin', 'popunder', 'clickadu', 'adsterra',
      'propellerads', 'exoclick', 'popcash', 'popads', 'monetag',
      'bahis', 'casino', 'rulet', 'bonanza'
    ],
    adPathHints: [
      '/pagead/', '/doubleclick/', '/adserver/', '/adservice/', '/popunder',
      '/popads', '/vast.xml', '/vast/', '/vpaid', '/preroll', '/outstream',
      '/imasdk', '/ads/js/', '/ad_banner', '/ad-banner', '/reklam/', '/banner-ad'
    ]
  };

  var VERIFICATION_HOSTS = [
    'challenges.cloudflare.com',
    'static.cloudflareinsights.com',
    'hcaptcha.com',
    'recaptcha.net'
  ];

  var bgPort = null;

  function connectNativePort() {
    try {
      bgPort = browser.runtime.connectNative('kumandanBg');
      bgPort.onMessage.addListener(function (msg) {
        if (!msg || typeof msg !== 'object') return;
        if (msg.type === 'config') {
          if (typeof msg.adBlockEnabled === 'boolean') {
            state.adBlockEnabled = msg.adBlockEnabled;
          }
          if (Array.isArray(msg.adDomains) && msg.adDomains.length > 0) {
            state.adDomainSet = new Set(msg.adDomains);
          }
          if (Array.isArray(msg.bettingTokens) && msg.bettingTokens.length > 0) {
            state.bettingTokens = msg.bettingTokens;
          }
          if (Array.isArray(msg.adPathHints) && msg.adPathHints.length > 0) {
            state.adPathHints = msg.adPathHints;
          }
        }
      });
      bgPort.onDisconnect.addListener(function () {
        bgPort = null;
        setTimeout(connectNativePort, 1500);
      });
      bgPort.postMessage({ type: 'bg_ready' });
    } catch (e) {
      bgPort = null;
    }
  }

  function postBg(payload) {
    if (!bgPort) return;
    try {
      bgPort.postMessage(payload);
    } catch (e) {}
  }

  function extractHost(urlLower) {
    var after = urlLower.indexOf('://');
    if (after < 0) return '';
    var rest = urlLower.slice(after + 3);
    var end = rest.search(/[/?#]/);
    var hostPort = end >= 0 ? rest.slice(0, end) : rest;
    var at = hostPort.lastIndexOf('@');
    if (at >= 0) hostPort = hostPort.slice(at + 1);
    var colon = hostPort.indexOf(':');
    var host = colon >= 0 ? hostPort.slice(0, colon) : hostPort;
    return host.replace(/\.+$/, '');
  }

  function isVerificationUrl(urlLower, host) {
    if (!urlLower) return false;
    if (urlLower.indexOf('/cdn-cgi/') >= 0) return true;
    for (var i = 0; i < VERIFICATION_HOSTS.length; i++) {
      var h = VERIFICATION_HOSTS[i];
      if (host === h || host.endsWith('.' + h)) return true;
    }
    if ((host === 'www.gstatic.com' || host === 'gstatic.com') && urlLower.indexOf('/recaptcha/') >= 0) {
      return true;
    }
    return false;
  }

  function isAdDomain(host) {
    if (!host) return false;
    var candidate = host;
    while (candidate.length > 0) {
      if (state.adDomainSet.has(candidate)) return true;
      var dot = candidate.indexOf('.');
      if (dot < 0) break;
      candidate = candidate.slice(dot + 1);
    }
    return false;
  }

  function isSuspiciousAdOrBettingHost(host) {
    if (!host) return false;
    if (host.startsWith('ad.') || host.startsWith('ads.') || host.startsWith('adserver.') ||
        host.startsWith('pop.') || host.startsWith('pops.') || host.startsWith('track.') ||
        host.startsWith('tracker.') || host.startsWith('banners.')) {
      return true;
    }
    var labels = host.split('.');
    for (var i = 0; i < labels.length; i++) {
      var lbl = labels[i];
      if (!lbl) continue;
      for (var t = 0; t < state.bettingTokens.length; t++) {
        var tok = state.bettingTokens[t];
        if (lbl === tok || lbl.startsWith(tok) || ((tok.length >= 6 || tok === 'bahis' || tok === 'rulet') && lbl.indexOf(tok) >= 0)) {
          return true;
        }
      }
    }
    return false;
  }

  function isMediaSegmentOrPlaylist(urlLower) {
    var clean = urlLower.split('?')[0].split('#')[0];
    return clean.endsWith('.m3u8') || clean.endsWith('.mpd') || clean.endsWith('.mp4') ||
      clean.endsWith('.m4v') || clean.endsWith('.m4s') || clean.endsWith('.ts') ||
      clean.endsWith('.vtt') || clean.endsWith('.srt') || clean.endsWith('.aac') ||
      urlLower.indexOf('/hls/') >= 0 || urlLower.indexOf('.m3u8?') >= 0 ||
      urlLower.indexOf('.mpd?') >= 0 || urlLower.indexOf('.mp4?') >= 0 ||
      urlLower.indexOf('.m4s?') >= 0 || urlLower.indexOf('.ts?') >= 0 ||
      urlLower.indexOf('/embed/sheila/') >= 0;
  }

  function isStreamOrSubtitleCandidate(urlLower) {
    if (!urlLower || (!urlLower.startsWith('http://') && !urlLower.startsWith('https://'))) return false;
    var clean = urlLower.split('?')[0].split('#')[0];
    if (clean.endsWith('.m3u8') || clean.endsWith('.mpd') || clean.endsWith('.mp4') ||
        clean.endsWith('.m4v') || clean.endsWith('.vtt') || clean.endsWith('.srt') ||
        clean.endsWith('/master.txt') || clean.endsWith('/playlist.txt')) {
      return true;
    }
    if (urlLower.indexOf('.m3u8') >= 0 || urlLower.indexOf('.mpd') >= 0 ||
        urlLower.indexOf('/embed/sheila/') >= 0 || urlLower.indexOf('/hls/master') >= 0 ||
        urlLower.indexOf('/hls/index') >= 0 || urlLower.indexOf('mime=video') >= 0 ||
        urlLower.indexOf('videoplayback') >= 0 || urlLower.indexOf('/playlist/') >= 0) {
      return true;
    }
    return false;
  }

  function shouldBlockRequest(urlLower, type) {
    if (!state.adBlockEnabled) return false;
    if (!urlLower || (!urlLower.startsWith('http://') && !urlLower.startsWith('https://'))) return false;
    var host = extractHost(urlLower);
    if (!host) return false;
    if (isVerificationUrl(urlLower, host)) return false;

    if (isMediaSegmentOrPlaylist(urlLower)) {
      return isAdDomain(host);
    }
    if (isAdDomain(host) || isSuspiciousAdOrBettingHost(host)) {
      return true;
    }
    if (type !== 'main_frame') {
      for (var i = 0; i < state.adPathHints.length; i++) {
        if (urlLower.indexOf(state.adPathHints[i]) >= 0) return true;
      }
    }
    return false;
  }

  connectNativePort();

  try {
    browser.webRequest.onBeforeRequest.addListener(
      function (details) {
        var url = details && details.url ? details.url : '';
        var lower = url.toLowerCase();
        if (shouldBlockRequest(lower, details.type)) {
          postBg({ type: 'blocked' });
          return { cancel: true };
        }
        return {};
      },
      { urls: ['<all_urls>'] },
      ['blocking']
    );
  } catch (e) {}

  try {
    browser.webRequest.onSendHeaders.addListener(
      function (details) {
        if (!details || !details.url) return;
        var lower = details.url.toLowerCase();
        if (!isStreamOrSubtitleCandidate(lower)) return;
        var host = extractHost(lower);
        if (isVerificationUrl(lower, host) || isAdDomain(host)) return;

        var hdrs = {};
        if (Array.isArray(details.requestHeaders)) {
          for (var i = 0; i < details.requestHeaders.length; i++) {
            var h = details.requestHeaders[i];
            if (h && h.name && typeof h.value === 'string') {
              hdrs[h.name] = h.value;
            }
          }
        }
        postBg({
          type: 'stream_req',
          url: details.url,
          documentUrl: details.documentUrl || details.originUrl || '',
          headers: hdrs
        });
      },
      { urls: ['<all_urls>'] },
      ['requestHeaders']
    );
  } catch (e) {}
})();
