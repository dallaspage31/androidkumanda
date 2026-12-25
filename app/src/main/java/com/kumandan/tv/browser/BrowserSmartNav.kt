package com.kumandan.tv.browser

import org.json.JSONObject

/**
 * Lightweight ES5 spatial D-Pad focus engine tuned for Android 9 WebView on MediaTek MT5891.
 * Includes exact selectors for HDFilmCehennemi, DiziBox, DiziMag, FilmMakinesi, HDFilmizle,
 * native <select> dialog bridge, and zero-lag bounding-box filtering without mass getComputedStyle thrash.
 */
object BrowserSmartNav {

    enum class MoveStatus {
        MOVED,
        SCROLLED_DOWN,
        SCROLLED_UP,
        TOP_EDGE,
        NONE
    }

    data class SelectOption(
        val label: String,
        val value: String,
        val selected: Boolean
    )

    data class SmartMoveResult(
        val status: MoveStatus,
        val tag: String = "",
        val xRatio: Float = 0.5f,
        val yRatio: Float = 0.45f,
        val isPlayer: Boolean = false
    )

    data class SmartActivateResult(
        val action: String, // "input" | "select" | "tap" | "clicked" | "none"
        val value: String = "",
        val hint: String = "",
        val inputType: String = "text",
        val xRatio: Float = 0.5f,
        val yRatio: Float = 0.45f,
        val isPlayer: Boolean = false,
        val selectTitle: String = "",
        val selectOptions: List<SelectOption> = emptyList()
    )

    fun parseMoveResult(rawJson: String?): SmartMoveResult {
        val clean = unwrapJsString(rawJson) ?: return SmartMoveResult(MoveStatus.NONE)
        return try {
            val obj = JSONObject(clean)
            val status = when (obj.optString("status")) {
                "moved" -> MoveStatus.MOVED
                "scrolled_down" -> MoveStatus.SCROLLED_DOWN
                "scrolled_up" -> MoveStatus.SCROLLED_UP
                "top_edge" -> MoveStatus.TOP_EDGE
                else -> MoveStatus.NONE
            }
            SmartMoveResult(
                status = status,
                tag = obj.optString("tag", ""),
                xRatio = obj.optDouble("xRatio", 0.5).toFloat().coerceIn(0.02f, 0.98f),
                yRatio = obj.optDouble("yRatio", 0.45).toFloat().coerceIn(0.02f, 0.98f),
                isPlayer = obj.optBoolean("isPlayer", false)
            )
        } catch (_: Throwable) {
            SmartMoveResult(MoveStatus.NONE)
        }
    }

    fun parseActivateResult(rawJson: String?): SmartActivateResult {
        val clean = unwrapJsString(rawJson) ?: return SmartActivateResult("none")
        return try {
            val obj = JSONObject(clean)
            val opts = mutableListOf<SelectOption>()
            val arr = obj.optJSONArray("options")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    opts.add(
                        SelectOption(
                            label = o.optString("label", ""),
                            value = o.optString("value", ""),
                            selected = o.optBoolean("selected", false)
                        )
                    )
                }
            }
            SmartActivateResult(
                action = obj.optString("action", "none"),
                value = obj.optString("value", ""),
                hint = obj.optString("hint", ""),
                inputType = obj.optString("inputType", "text"),
                xRatio = obj.optDouble("xRatio", 0.5).toFloat().coerceIn(0.02f, 0.98f),
                yRatio = obj.optDouble("yRatio", 0.45).toFloat().coerceIn(0.02f, 0.98f),
                isPlayer = obj.optBoolean("isPlayer", false),
                selectTitle = obj.optString("selectTitle", "Seçenek Seç"),
                selectOptions = opts
            )
        } catch (_: Throwable) {
            SmartActivateResult("none")
        }
    }

    fun unwrapJsString(raw: String?): String? {
        if (raw == null || raw == "null" || raw == "undefined") return null
        val trimmed = raw.trim()
        if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return try {
                JSONObject("{\"v\":$trimmed}").getString("v")
            } catch (_: Throwable) {
                trimmed
            }
        }
        return trimmed
    }

    data class EpisodeLinksResult(
        val nextUrl: String? = null,
        val prevUrl: String? = null
    )

    fun parseEpisodeLinksResult(rawJson: String?): EpisodeLinksResult {
        val clean = unwrapJsString(rawJson) ?: return EpisodeLinksResult()
        return try {
            val obj = JSONObject(clean)
            val next = obj.optString("nextUrl", "").trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val prev = obj.optString("prevUrl", "").trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
            EpisodeLinksResult(nextUrl = next, prevUrl = prev)
        } catch (_: Throwable) {
            EpisodeLinksResult()
        }
    }

    fun buildFindEpisodeLinksJs(): String {
        return """
            (function() {
                try {
                    var curHref = (window.location.href || '').split('#')[0];
                    var curHost = (window.location.hostname || '').toLowerCase();
                    var nextUrl = '';
                    var prevUrl = '';
                    function usable(a) {
                        if (!a || !a.href) return '';
                        var h = (a.href || '').split('#')[0];
                        if (!h || h === curHref) return '';
                        if (h.indexOf('http://') !== 0 && h.indexOf('https://') !== 0) return '';
                        try {
                            if (a.hostname && curHost && a.hostname.toLowerCase() !== curHost) return '';
                        } catch (e) {}
                        return h;
                    }
                    var rn = document.querySelector('a[rel="next"], .next-episode a, .sonraki-bolum a, a.next-post');
                    if (rn) nextUrl = usable(rn);
                    var rp = document.querySelector('a[rel="prev"], .prev-episode a, .onceki-bolum a, a.prev-post');
                    if (rp) prevUrl = usable(rp);
                    if (!nextUrl || !prevUrl) {
                        var links = document.querySelectorAll('a[href]');
                        var limit = Math.min(links.length, 320);
                        for (var i = 0; i < limit; i++) {
                            var a = links[i];
                            var txt = (a.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
                            if (!txt || txt.length > 36) continue;
                            var u = usable(a);
                            if (!u) continue;
                            if (!nextUrl && (txt.indexOf('sonraki bölüm') >= 0 || txt.indexOf('sonraki bolum') >= 0 || txt === 'sonraki' || txt === 'next episode')) {
                                nextUrl = u;
                            }
                            if (!prevUrl && (txt.indexOf('önceki bölüm') >= 0 || txt.indexOf('onceki bolum') >= 0 || txt === 'önceki' || txt === 'onceki' || txt === 'previous episode')) {
                                prevUrl = u;
                            }
                            if (nextUrl && prevUrl) break;
                        }
                    }
                    return JSON.stringify({ nextUrl: nextUrl, prevUrl: prevUrl });
                } catch (e) {
                    return JSON.stringify({ nextUrl: '', prevUrl: '' });
                }
            })();
        """.trimIndent()
    }

    fun buildApplySelectOptionJs(index: Int): String {
        return """
            (function() {
                try {
                    var sel = window.__kumandanLastSelect;
                    if (!sel || !sel.options || $index < 0 || $index >= sel.options.length) return 'none';
                    sel.selectedIndex = $index;
                    sel.value = sel.options[$index].value;
                    sel.dispatchEvent(new Event('change', { bubbles: true }));
                    return 'ok';
                } catch (e) { return 'err'; }
            })();
        """.trimIndent()
    }

    fun buildPauseAllMediaJs(): String {
        return """
            (function() {
                try {
                    var vids = document.querySelectorAll('video, audio');
                    for (var i = 0; i < vids.length; i++) {
                        try { vids[i].pause(); vids[i].muted = true; } catch (e) {}
                    }
                    for (var f = 0; f < (window.frames ? window.frames.length : 0); f++) {
                        try {
                            var fv = window.frames[f].document.querySelectorAll('video, audio');
                            for (var k = 0; k < fv.length; k++) {
                                fv[k].pause();
                                fv[k].muted = true;
                            }
                        } catch (cross) {}
                    }
                    var iframes = document.querySelectorAll('iframe');
                    for (var j = 0; j < iframes.length; j++) {
                        try {
                            var cw = iframes[j].contentWindow;
                            if (cw) {
                                cw.postMessage(JSON.stringify({ context: 'player.js', method: 'pause' }), '*');
                                cw.postMessage({ event: 'command', func: 'pauseVideo' }, '*');
                            }
                        } catch (e2) {}
                    }
                } catch (e) {}
            })();
        """.trimIndent()
    }

    fun buildHybridPlayerCommandJs(cmd: String): String {
        val safeCmd = when (cmd) {
            "toggle", "play", "pause", "fwd", "rwd", "fs" -> cmd
            else -> "toggle"
        }
        return """
            (function() {
                try {
                    var c = '$safeCmd';
                    function applyVideo(v) {
                        if (!v) return false;
                        if (c === 'toggle') {
                            if (v.paused) { v.play(); } else { v.pause(); }
                            return true;
                        }
                        if (c === 'play') { v.play(); return true; }
                        if (c === 'pause') { v.pause(); return true; }
                        if (c === 'fwd') {
                            v.currentTime = Math.min(v.duration || 1e9, (v.currentTime || 0) + 10);
                            return true;
                        }
                        if (c === 'rwd') {
                            v.currentTime = Math.max(0, (v.currentTime || 0) - 10);
                            return true;
                        }
                        if (c === 'fs') {
                            if (v.requestFullscreen) { v.requestFullscreen(); return true; }
                            if (v.webkitRequestFullscreen) { v.webkitRequestFullscreen(); return true; }
                        }
                        return false;
                    }
                    var localVideos = document.querySelectorAll('video');
                    for (var i = 0; i < localVideos.length; i++) {
                        if (applyVideo(localVideos[i])) return 'direct';
                    }
                    for (var f = 0; f < (window.frames ? window.frames.length : 0); f++) {
                        try {
                            var fv = window.frames[f].document.querySelector('video');
                            if (applyVideo(fv)) return 'direct';
                        } catch (crossOrigin) {}
                    }
                    var iframes = document.querySelectorAll('iframe');
                    for (var j = 0; j < iframes.length; j++) {
                        var r = iframes[j].getBoundingClientRect();
                        if (r.width >= 180 && r.height >= 110) {
                            return 'iframe';
                        }
                    }
                    return 'none';
                } catch (e) {
                    return 'none';
                }
            })();
        """.trimIndent()
    }

    /**
     * Pure ES5 lightweight smart spatial focus engine.
     * Deliberately excludes generic [data-id] containers and skips costly 500-node getComputedStyle sweeps.
     */
    const val SMART_NAV_BOOTSTRAP_JS: String = """
        (function() {
            try {
                if (!document.getElementById('__kumandan_tv_focus_style')) {
                    var st = document.createElement('style');
                    st.id = '__kumandan_tv_focus_style';
                    st.textContent =
                        '.__kumandan-tv-focus { ' +
                        'outline: 3px solid #38BDF8 !important; ' +
                        'outline-offset: 2px !important; ' +
                        'border-radius: 4px !important; ' +
                        '} ' +
                        '.__kumandan-tv-player-focus { ' +
                        'outline: 4px solid #22C55E !important; ' +
                        'outline-offset: 2px !important; ' +
                        'border-radius: 4px !important; ' +
                        '}';
                    (document.head || document.documentElement).appendChild(st);
                }

                var FOCUS_CLS = '__kumandan-tv-focus';
                var PLAYER_CLS = '__kumandan-tv-player-focus';
                var INTERACTIVE_SEL =
                    'a[href], button, input:not([type="hidden"]), select, textarea, video, ' +
                    'div#video-area iframe, div#tv-spoox2 iframe, .after-player iframe, #playex iframe, iframe[allowfullscreen], iframe[src*="player"], iframe[src*="embed"], iframe[src*="fastplay"], iframe[src*="moly"], iframe[src*="japier"], ' +
                    '[role="button"], [role="tab"], [onclick], ' +
                    'button.alternative-link, .alternative-links button, [data-player-name], .nav-link, ' +
                    '.video-parts a, .video-toolbar a, .video-toolbar select, div#seasons-list a, ' +
                    'div.poster a, article.grid-box a, div.poster-long a, div.series-profile-episode-list li a, ' +
                    '.play-btn, .play-button, .player-poster, .video-play, [data-video], [data-video_url], [data-frame], [data-embed]';

                function vw() { return window.innerWidth || document.documentElement.clientWidth || 1280; }
                function vh() { return window.innerHeight || document.documentElement.clientHeight || 720; }

                function isElementRectVisible(el, W, H) {
                    if (!el || !el.getBoundingClientRect) return null;
                    var r = el.getBoundingClientRect();
                    if (r.width < 16 || r.height < 16) return null;
                    if (r.right < 2 || r.left > W - 2) return null;
                    if (r.bottom < -H * 0.35 || r.top > H * 1.35) return null;
                    return r;
                }

                function isStyleVisible(el) {
                    var cs = window.getComputedStyle(el);
                    if (!cs) return false;
                    if (cs.display === 'none' || cs.visibility === 'hidden' || cs.pointerEvents === 'none') return false;
                    if (parseFloat(cs.opacity || '1') < 0.08) return false;
                    return true;
                }

                function isPlayerElement(el) {
                    if (!el) return false;
                    var tag = (el.tagName || '').toUpperCase();
                    if (tag === 'VIDEO' || tag === 'IFRAME') return true;
                    var r = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                    if (r && r.width >= 180 && r.height >= 100) {
                        var cls = (el.className && typeof el.className === 'string') ? el.className.toLowerCase() : '';
                        if (cls.indexOf('player-poster') >= 0 || cls.indexOf('play-btn') >= 0 || cls.indexOf('play-button') >= 0 || cls.indexOf('video-play') >= 0) {
                            return true;
                        }
                    }
                    return false;
                }

                function preparePlayerIframes() {
                    var frames = document.querySelectorAll('iframe');
                    for (var i = 0; i < frames.length; i++) {
                        var fr = frames[i];
                        var src = (fr.getAttribute('src') || '').toLowerCase();
                        if (src.indexOf('cloudflare') >= 0 || src.indexOf('turnstile') >= 0 || src.indexOf('hcaptcha') >= 0 || src.indexOf('recaptcha') >= 0) {
                            continue;
                        }
                        var r = fr.getBoundingClientRect();
                        if (r.width >= 180 && r.height >= 110) {
                            if (!fr.getAttribute('allowfullscreen')) fr.setAttribute('allowfullscreen', 'true');
                            if (!fr.getAttribute('allow')) fr.setAttribute('allow', 'autoplay; fullscreen; encrypted-media');
                        }
                    }
                }

                function collectCandidates() {
                    preparePlayerIframes();
                    var raw = document.querySelectorAll(INTERACTIVE_SEL);
                    var W = vw();
                    var H = vh();
                    var list = [];
                    var maxItems = 260;

                    for (var i = 0; i < raw.length && list.length < maxItems; i++) {
                        var el = raw[i];
                        if (!el || el.tagName === 'IMG') continue;
                        var r = isElementRectVisible(el, W, H);
                        if (!r) continue;
                        // Skip huge page-wrapper anchors/containers that swallow navigation
                        if (!isPlayerElement(el) && r.width > W * 0.85 && r.height > H * 0.55) continue;
                        if (!isStyleVisible(el)) continue;

                        list.push({
                            el: el,
                            rect: r,
                            cx: (r.left + r.right) / 2,
                            cy: (r.top + r.bottom) / 2,
                            isPlayer: isPlayerElement(el)
                        });
                    }

                    // Also ensure any large visible iframe player is always reachable even without known attributes
                    var frames = document.querySelectorAll('iframe');
                    for (var f = 0; f < frames.length; f++) {
                        var fr = frames[f];
                        var frRect = isElementRectVisible(fr, W, H);
                        if (!frRect || frRect.width < 180 || frRect.height < 110) continue;
                        var dup = false;
                        for (var k = 0; k < list.length; k++) {
                            if (list[k].el === fr) { dup = true; break; }
                        }
                        if (!dup && isStyleVisible(fr)) {
                            list.push({
                                el: fr,
                                rect: frRect,
                                cx: (frRect.left + frRect.right) / 2,
                                cy: (frRect.top + frRect.bottom) / 2,
                                isPlayer: true
                            });
                        }
                    }
                    return list;
                }

                function clearFocusClasses(el) {
                    if (el && el.classList) {
                        el.classList.remove(FOCUS_CLS);
                        el.classList.remove(PLAYER_CLS);
                    }
                }

                function setFocused(el) {
                    var prev = window.__kumandanFocusedEl;
                    if (prev && prev !== el) {
                        clearFocusClasses(prev);
                    }
                    window.__kumandanFocusedEl = el;
                    if (el && el.classList) {
                        el.classList.add(isPlayerElement(el) ? PLAYER_CLS : FOCUS_CLS);
                    }
                }

                function scrollElementComfortably(el) {
                    if (!el || !el.getBoundingClientRect) return;
                    var r = el.getBoundingClientRect();
                    var H = vh();
                    if (r.top < 24 || r.bottom > H - 24) {
                        var targetDelta = Math.round((r.top + r.bottom) / 2 - H * 0.42);
                        window.__kumandanScrollBy(targetDelta);
                    }
                }

                function ratiosFor(el) {
                    var r = el.getBoundingClientRect();
                    var W = vw();
                    var H = vh();
                    return {
                        xRatio: Math.max(0.03, Math.min(0.97, ((r.left + r.right) / 2) / (W || 1))),
                        yRatio: Math.max(0.03, Math.min(0.97, ((r.top + r.bottom) / 2) / (H || 1)))
                    };
                }

                window.__kumandanScrollBy = function(dyPx) {
                    window.scrollBy(0, dyPx);
                    return 'ok';
                };

                window.__kumandanSmartClear = function() {
                    clearFocusClasses(window.__kumandanFocusedEl);
                    window.__kumandanFocusedEl = null;
                    return 'ok';
                };

                window.__kumandanSmartFocusNear = function(xRatio, yRatio) {
                    var cands = collectCandidates();
                    if (!cands.length) return JSON.stringify({ status: 'none' });
                    var tx = (xRatio || 0.5) * vw();
                    var ty = (yRatio || 0.45) * vh();
                    var best = cands[0];
                    var bestDist = 1e12;
                    for (var i = 0; i < cands.length; i++) {
                        var c = cands[i];
                        if (c.rect.bottom < 0 || c.rect.top > vh()) continue;
                        var dx = Math.max(c.rect.left - tx, Math.max(0, tx - c.rect.right));
                        var dy = Math.max(c.rect.top - ty, Math.max(0, ty - c.rect.bottom));
                        var d2 = dx * dx + dy * dy;
                        if (d2 < bestDist) {
                            bestDist = d2;
                            best = c;
                        }
                    }
                    setFocused(best.el);
                    scrollElementComfortably(best.el);
                    var rt = ratiosFor(best.el);
                    return JSON.stringify({
                        status: 'moved',
                        tag: best.el.tagName || '',
                        xRatio: rt.xRatio,
                        yRatio: rt.yRatio,
                        isPlayer: !!best.isPlayer
                    });
                };

                function pickFirstVisible(cands) {
                    var H = vh();
                    var best = null;
                    var bestScore = 1e12;
                    for (var i = 0; i < cands.length; i++) {
                        var c = cands[i];
                        if (c.rect.top < 0 || c.rect.top > H - 20) continue;
                        var score = c.cy * 2 + c.cx * 0.4;
                        if (score < bestScore) {
                            bestScore = score;
                            best = c;
                        }
                    }
                    return best || cands[0] || null;
                }

                function overlap1D(a1, a2, b1, b2) {
                    return Math.min(a2, b2) - Math.max(a1, b1);
                }

                function gap1D(a1, a2, b1, b2) {
                    if (a2 < b1) return b1 - a2;
                    if (b2 < a1) return a1 - b2;
                    return 0;
                }

                window.__kumandanSmartMove = function(dir) {
                    var cands = collectCandidates();
                    var curEl = window.__kumandanFocusedEl;
                    if (curEl && (!document.contains(curEl) || !isElementRectVisible(curEl, vw(), vh()))) {
                        curEl = null;
                        window.__kumandanFocusedEl = null;
                    }

                    if (!curEl) {
                        var first = pickFirstVisible(cands);
                        if (!first) {
                            if (dir === 'up') {
                                var topY = window.pageYOffset || document.documentElement.scrollTop || 0;
                                if (topY <= 8) return JSON.stringify({ status: 'top_edge' });
                                window.__kumandanScrollBy(-Math.round(vh() * 0.55));
                                return JSON.stringify({ status: 'scrolled_up' });
                            }
                            if (dir === 'down') {
                                window.__kumandanScrollBy(Math.round(vh() * 0.55));
                                return JSON.stringify({ status: 'scrolled_down' });
                            }
                            return JSON.stringify({ status: 'none' });
                        }
                        setFocused(first.el);
                        scrollElementComfortably(first.el);
                        var rt0 = ratiosFor(first.el);
                        return JSON.stringify({
                            status: 'moved',
                            tag: first.el.tagName || '',
                            xRatio: rt0.xRatio,
                            yRatio: rt0.yRatio,
                            isPlayer: !!first.isPlayer
                        });
                    }

                    var curR = curEl.getBoundingClientRect();
                    var curCx = (curR.left + curR.right) / 2;
                    var curCy = (curR.top + curR.bottom) / 2;

                    var best = null;
                    var bestScore = 1e12;

                    for (var i = 0; i < cands.length; i++) {
                        var c = cands[i];
                        if (c.el === curEl) continue;
                        if (curEl.contains && curEl.contains(c.el) && !c.isPlayer) continue;
                        if (c.el.contains && c.el.contains(curEl) && !c.isPlayer) continue;

                        var primary = 0;
                        var ortho = 0;
                        var hasOverlap = false;

                        if (dir === 'left') {
                            if (c.cx >= curCx - 4 || c.rect.left >= curR.left - 4) continue;
                            primary = Math.max(0, curR.left - c.rect.right);
                            hasOverlap = overlap1D(curR.top, curR.bottom, c.rect.top, c.rect.bottom) > 2;
                            ortho = hasOverlap
                                ? Math.abs(c.cy - curCy) * 0.08
                                : gap1D(curR.top, curR.bottom, c.rect.top, c.rect.bottom) * 2.5 + 45;
                        } else if (dir === 'right') {
                            if (c.cx <= curCx + 4 || c.rect.right <= curR.right + 4) continue;
                            primary = Math.max(0, c.rect.left - curR.right);
                            hasOverlap = overlap1D(curR.top, curR.bottom, c.rect.top, c.rect.bottom) > 2;
                            ortho = hasOverlap
                                ? Math.abs(c.cy - curCy) * 0.08
                                : gap1D(curR.top, curR.bottom, c.rect.top, c.rect.bottom) * 2.5 + 45;
                        } else if (dir === 'up') {
                            if (c.cy >= curCy - 4 || c.rect.top >= curR.top - 4) continue;
                            primary = Math.max(0, curR.top - c.rect.bottom);
                            hasOverlap = overlap1D(curR.left, curR.right, c.rect.left, c.rect.right) > 2;
                            ortho = hasOverlap
                                ? Math.abs(c.cx - curCx) * 0.06
                                : gap1D(curR.left, curR.right, c.rect.left, c.rect.right) * 2.3 + 50;
                        } else if (dir === 'down') {
                            if (c.cy <= curCy + 4 || c.rect.bottom <= curR.bottom + 4) continue;
                            primary = Math.max(0, c.rect.top - curR.bottom);
                            hasOverlap = overlap1D(curR.left, curR.right, c.rect.left, c.rect.right) > 2;
                            ortho = hasOverlap
                                ? Math.abs(c.cx - curCx) * 0.06
                                : gap1D(curR.left, curR.right, c.rect.left, c.rect.right) * 2.3 + 50;
                        }

                        var score = primary + ortho;
                        if (c.isPlayer && hasOverlap) score -= 18;
                        if (score < bestScore) {
                            bestScore = score;
                            best = c;
                        }
                    }

                    if (best) {
                        setFocused(best.el);
                        scrollElementComfortably(best.el);
                        var rt = ratiosFor(best.el);
                        return JSON.stringify({
                            status: 'moved',
                            tag: best.el.tagName || '',
                            xRatio: rt.xRatio,
                            yRatio: rt.yRatio,
                            isPlayer: !!best.isPlayer
                        });
                    }

                    if (dir === 'down') {
                        window.__kumandanScrollBy(Math.round(vh() * 0.55));
                        return JSON.stringify({ status: 'scrolled_down' });
                    }
                    if (dir === 'up') {
                        var pageY = window.pageYOffset || document.documentElement.scrollTop || 0;
                        if (pageY <= 10) return JSON.stringify({ status: 'top_edge' });
                        window.__kumandanScrollBy(-Math.round(vh() * 0.55));
                        return JSON.stringify({ status: 'scrolled_up' });
                    }

                    return JSON.stringify({ status: 'none' });
                };

                function isEditableInput(el) {
                    if (!el) return false;
                    var tag = (el.tagName || '').toUpperCase();
                    if (tag === 'TEXTAREA') return !el.readOnly && !el.disabled;
                    if (tag === 'INPUT') {
                        var t = (el.type || 'text').toLowerCase();
                        var ignored = {hidden:1, checkbox:1, radio:1, submit:1, button:1, reset:1, range:1, file:1, image:1, color:1};
                        return !ignored[t] && !el.readOnly && !el.disabled;
                    }
                    return el.isContentEditable === true;
                }

                window.__kumandanSmartActivate = function() {
                    var el = window.__kumandanFocusedEl;
                    if (!el || !document.contains(el)) {
                        var first = pickFirstVisible(collectCandidates());
                        if (first) {
                            setFocused(first.el);
                            el = first.el;
                        }
                    }
                    if (!el) return JSON.stringify({ action: 'none' });
                    scrollElementComfortably(el);
                    var rt = ratiosFor(el);

                    if (isEditableInput(el)) {
                        window.__kumandanLastInput = el;
                        try { el.focus(); } catch (e) {}
                        var val = el.isContentEditable ? (el.textContent || '') : (el.value || '');
                        var hint = el.getAttribute('placeholder') || el.getAttribute('aria-label') || el.name || '';
                        var tp = el.type || el.tagName || 'text';
                        return JSON.stringify({
                            action: 'input',
                            value: val,
                            hint: hint,
                            inputType: tp,
                            xRatio: rt.xRatio,
                            yRatio: rt.yRatio,
                            isPlayer: false
                        });
                    }

                    if ((el.tagName || '').toUpperCase() === 'SELECT' && el.options && el.options.length > 0) {
                        window.__kumandanLastSelect = el;
                        var opts = [];
                        for (var o = 0; o < el.options.length; o++) {
                            opts.push({
                                label: el.options[o].text || el.options[o].label || el.options[o].value || '',
                                value: el.options[o].value || '',
                                selected: !!el.options[o].selected
                            });
                        }
                        return JSON.stringify({
                            action: 'select',
                            selectTitle: el.getAttribute('aria-label') || el.name || 'Kaynak / Bölüm Seç',
                            options: opts,
                            xRatio: rt.xRatio,
                            yRatio: rt.yRatio,
                            isPlayer: false
                        });
                    }

                    var playerFlag = isPlayerElement(el);
                    if (playerFlag) {
                        var ds = el.getAttribute && el.getAttribute('data-src');
                        if (ds && (!el.getAttribute('src') || el.getAttribute('src') === 'about:blank')) {
                            el.setAttribute('src', ds);
                        }
                        try { el.focus(); } catch (e) {}
                        return JSON.stringify({
                            action: 'tap',
                            xRatio: rt.xRatio,
                            yRatio: rt.yRatio,
                            isPlayer: true
                        });
                    }

                    try { el.focus(); } catch (e) {}
                    try { el.click(); } catch (e) {}
                    return JSON.stringify({
                        action: 'clicked',
                        xRatio: rt.xRatio,
                        yRatio: rt.yRatio,
                        isPlayer: false
                    });
                };

                window.__kumandanFocusAndActivatePlayer = function() {
                    preparePlayerIframes();
                    var targets = document.querySelectorAll('video, div#video-area iframe, div#tv-spoox2 iframe, .after-player iframe, #playex iframe, iframe, .player-poster, .play-btn, .play-button');
                    var best = null;
                    var bestArea = 0;
                    for (var i = 0; i < targets.length; i++) {
                        var t = targets[i];
                        var r = t.getBoundingClientRect();
                        var area = r.width * r.height;
                        if (r.width >= 160 && r.height >= 90 && area > bestArea && isStyleVisible(t)) {
                            bestArea = area;
                            best = t;
                        }
                    }
                    if (!best) return JSON.stringify({ action: 'none', isPlayer: false });
                    var ds = best.getAttribute && best.getAttribute('data-src');
                    if (ds && (!best.getAttribute('src') || best.getAttribute('src') === 'about:blank')) {
                        best.setAttribute('src', ds);
                    }
                    setFocused(best);
                    scrollElementComfortably(best);
                    var rt = ratiosFor(best);
                    try { best.focus(); } catch (e) {}
                    return JSON.stringify({
                        action: 'tap',
                        xRatio: rt.xRatio,
                        yRatio: rt.yRatio,
                        isPlayer: true
                    });
                };

                window.__kumandanHitTestAt = function(xRatio, yRatio) {
                    var x = Math.round((xRatio || 0.5) * vw());
                    var y = Math.round((yRatio || 0.5) * vh());
                    var el = document.elementFromPoint(x, y);
                    if (!el) return 'none';
                    var tag = (el.tagName || '').toUpperCase();
                    if (tag === 'A' || tag === 'BUTTON' || tag === 'INPUT' || tag === 'SELECT' || tag === 'VIDEO' || tag === 'IFRAME') return 'clickable';
                    if (el.closest && el.closest('a[href], button, input, select, [role="button"], .alternative-link, .video-parts a')) return 'clickable';
                    return 'none';
                };
            } catch (e) {}
        })();
    """
}
