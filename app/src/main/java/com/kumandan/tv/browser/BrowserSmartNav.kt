package com.kumandan.tv.browser

import org.json.JSONObject

/**
 * Spatial D-Pad navigation + inner-scroll helpers injected into WebView pages for
 * classic TV remote controls (Android 9 / API 28 ES5 compatible, no optional chaining).
 */
object BrowserSmartNav {

    enum class MoveStatus {
        MOVED,
        SCROLLED_DOWN,
        SCROLLED_UP,
        TOP_EDGE,
        NONE
    }

    data class SmartMoveResult(
        val status: MoveStatus,
        val tag: String = "",
        val xRatio: Float = 0.5f,
        val yRatio: Float = 0.45f
    )

    data class SmartActivateResult(
        val action: String, // "input" | "tap" | "clicked" | "none"
        val value: String = "",
        val hint: String = "",
        val inputType: String = "text",
        val xRatio: Float = 0.5f,
        val yRatio: Float = 0.45f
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
                yRatio = obj.optDouble("yRatio", 0.45).toFloat().coerceIn(0.02f, 0.98f)
            )
        } catch (_: Throwable) {
            SmartMoveResult(MoveStatus.NONE)
        }
    }

    fun parseActivateResult(rawJson: String?): SmartActivateResult {
        val clean = unwrapJsString(rawJson) ?: return SmartActivateResult("none")
        return try {
            val obj = JSONObject(clean)
            SmartActivateResult(
                action = obj.optString("action", "none"),
                value = obj.optString("value", ""),
                hint = obj.optString("hint", ""),
                inputType = obj.optString("inputType", "text"),
                xRatio = obj.optDouble("xRatio", 0.5).toFloat().coerceIn(0.02f, 0.98f),
                yRatio = obj.optDouble("yRatio", 0.45).toFloat().coerceIn(0.02f, 0.98f)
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

    /**
     * Pure ES5 smart spatial focus engine + magnetic hit-tester + inner-container scroller.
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
                        'box-shadow: 0 0 0 4px rgba(11,15,23,0.92), 0 0 18px rgba(56,189,248,0.85) !important; ' +
                        'border-radius: 4px !important; ' +
                        'transition: outline 0.08s ease !important; ' +
                        '}';
                    (document.head || document.documentElement).appendChild(st);
                }

                var FOCUS_CLS = '__kumandan-tv-focus';
                var INTERACTIVE_SEL = 'a[href], button, input:not([type="hidden"]), select, textarea, video, iframe, [role="button"], [role="link"], [role="tab"], [onclick], [tabindex]:not([tabindex="-1"]), .play-btn, .episode, .server, .part';

                function vw() { return window.innerWidth || document.documentElement.clientWidth || 1280; }
                function vh() { return window.innerHeight || document.documentElement.clientHeight || 720; }

                function isElementVisible(el) {
                    if (!el || !el.getBoundingClientRect) return false;
                    var r = el.getBoundingClientRect();
                    if (r.width < 12 || r.height < 12) return false;
                    if (r.right < 0 || r.left > vw()) return false;
                    var cs = window.getComputedStyle(el);
                    if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity || '1') < 0.05) {
                        return false;
                    }
                    if (cs.pointerEvents === 'none') return false;
                    return true;
                }

                function collectCandidates() {
                    var raw = document.querySelectorAll(INTERACTIVE_SEL);
                    var list = [];
                    var maxH = vh();
                    for (var i = 0; i < raw.length && list.length < 450; i++) {
                        var el = raw[i];
                        if (!isElementVisible(el)) continue;
                        var r = el.getBoundingClientRect();
                        if (r.bottom < -maxH * 0.45 || r.top > maxH * 1.45) continue;
                        list.push({ el: el, rect: r, cx: (r.left + r.right) / 2, cy: (r.top + r.bottom) / 2 });
                    }
                    return list;
                }

                function setFocused(el) {
                    var prev = window.__kumandanFocusedEl;
                    if (prev && prev !== el && prev.classList) {
                        prev.classList.remove(FOCUS_CLS);
                    }
                    window.__kumandanFocusedEl = el;
                    if (el && el.classList) {
                        el.classList.add(FOCUS_CLS);
                    }
                }

                function scrollElementComfortably(el) {
                    if (!el || !el.getBoundingClientRect) return;
                    var r = el.getBoundingClientRect();
                    var H = vh();
                    if (r.top < 72 || r.bottom > H - 72) {
                        var delta = (r.top + r.bottom) / 2 - H * 0.44;
                        window.__kumandanScrollBy(Math.round(delta));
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

                function findScrollableContainer(dy) {
                    var rootScroll = document.scrollingElement || document.documentElement || document.body;
                    if (rootScroll) {
                        var maxRoot = rootScroll.scrollHeight - rootScroll.clientHeight;
                        if (maxRoot > 20) {
                            if ((dy > 0 && rootScroll.scrollTop < maxRoot - 2) || (dy < 0 && rootScroll.scrollTop > 2)) {
                                return rootScroll;
                            }
                        }
                    }
                    var divs = document.querySelectorAll('div, main, section');
                    var best = null;
                    var bestArea = 0;
                    for (var i = 0; i < Math.min(divs.length, 250); i++) {
                        var d = divs[i];
                        var cs = window.getComputedStyle(d);
                        if (!cs) continue;
                        var ov = cs.overflowY;
                        if (ov !== 'auto' && ov !== 'scroll') continue;
                        if (d.scrollHeight <= d.clientHeight + 24) continue;
                        if ((dy > 0 && d.scrollTop >= d.scrollHeight - d.clientHeight - 2) || (dy < 0 && d.scrollTop <= 2)) continue;
                        var area = d.clientWidth * d.clientHeight;
                        if (area > bestArea) {
                            bestArea = area;
                            best = d;
                        }
                    }
                    return best;
                }

                window.__kumandanScrollBy = function(dyPx) {
                    var beforeY = window.pageYOffset || document.documentElement.scrollTop || 0;
                    window.scrollBy(0, dyPx);
                    var afterY = window.pageYOffset || document.documentElement.scrollTop || 0;
                    if (Math.abs(afterY - beforeY) >= 2) return 'window';
                    var c = findScrollableContainer(dyPx);
                    if (c) {
                        c.scrollTop = c.scrollTop + dyPx;
                        return 'container';
                    }
                    return 'edge';
                };

                window.__kumandanSmartClear = function() {
                    var prev = window.__kumandanFocusedEl;
                    if (prev && prev.classList) {
                        prev.classList.remove(FOCUS_CLS);
                    }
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
                        var dx = c.cx - tx;
                        var dy = c.cy - ty;
                        var d2 = dx * dx + dy * dy;
                        if (d2 < bestDist) {
                            bestDist = d2;
                            best = c;
                        }
                    }
                    setFocused(best.el);
                    scrollElementComfortably(best.el);
                    var rt = ratiosFor(best.el);
                    return JSON.stringify({ status: 'moved', tag: best.el.tagName || '', xRatio: rt.xRatio, yRatio: rt.yRatio });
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

                window.__kumandanSmartMove = function(dir) {
                    var cands = collectCandidates();
                    var curEl = window.__kumandanFocusedEl;
                    if (curEl && (!document.contains(curEl) || !isElementVisible(curEl))) {
                        curEl = null;
                        window.__kumandanFocusedEl = null;
                    }

                    if (!curEl) {
                        var first = pickFirstVisible(cands);
                        if (!first) {
                            if (dir === 'up') {
                                var topY = window.pageYOffset || document.documentElement.scrollTop || 0;
                                if (topY <= 8 && !findScrollableContainer(-100)) {
                                    return JSON.stringify({ status: 'top_edge' });
                                }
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
                        return JSON.stringify({ status: 'moved', tag: first.el.tagName || '', xRatio: rt0.xRatio, yRatio: rt0.yRatio });
                    }

                    var curR = curEl.getBoundingClientRect();
                    var curCx = (curR.left + curR.right) / 2;
                    var curCy = (curR.top + curR.bottom) / 2;

                    var best = null;
                    var bestScore = 1e12;

                    for (var i = 0; i < cands.length; i++) {
                        var c = cands[i];
                        if (c.el === curEl) continue;
                        var primary = 0;
                        var ortho = 0;
                        var hasOverlap = false;

                        if (dir === 'left') {
                            if (c.cx >= curCx - 4) continue;
                            primary = curCx - c.cx;
                            ortho = Math.abs(c.cy - curCy);
                            hasOverlap = overlap1D(curR.top, curR.bottom, c.rect.top, c.rect.bottom) > 4;
                        } else if (dir === 'right') {
                            if (c.cx <= curCx + 4) continue;
                            primary = c.cx - curCx;
                            ortho = Math.abs(c.cy - curCy);
                            hasOverlap = overlap1D(curR.top, curR.bottom, c.rect.top, c.rect.bottom) > 4;
                        } else if (dir === 'up') {
                            if (c.cy >= curCy - 4) continue;
                            primary = curCy - c.cy;
                            ortho = Math.abs(c.cx - curCx);
                            hasOverlap = overlap1D(curR.left, curR.right, c.rect.left, c.rect.right) > 4;
                        } else if (dir === 'down') {
                            if (c.cy <= curCy + 4) continue;
                            primary = c.cy - curCy;
                            ortho = Math.abs(c.cx - curCx);
                            hasOverlap = overlap1D(curR.left, curR.right, c.rect.left, c.rect.right) > 4;
                        }

                        var penalty = hasOverlap ? ortho * 0.75 : ortho * 2.6 + 80;
                        var score = primary + penalty;
                        if (score < bestScore) {
                            bestScore = score;
                            best = c;
                        }
                    }

                    if (best) {
                        setFocused(best.el);
                        scrollElementComfortably(best.el);
                        var rt = ratiosFor(best.el);
                        return JSON.stringify({ status: 'moved', tag: best.el.tagName || '', xRatio: rt.xRatio, yRatio: rt.yRatio });
                    }

                    if (dir === 'down') {
                        window.__kumandanScrollBy(Math.round(vh() * 0.55));
                        var afterDown = collectCandidates();
                        var nextEl = null;
                        var minTop = 1e9;
                        for (var dIdx = 0; dIdx < afterDown.length; dIdx++) {
                            var cd = afterDown[dIdx];
                            if (cd.el === curEl) continue;
                            if (cd.rect.top >= 40 && cd.rect.top < vh() - 20 && cd.rect.top < minTop) {
                                minTop = cd.rect.top;
                                nextEl = cd;
                            }
                        }
                        if (nextEl) {
                            setFocused(nextEl.el);
                            var rtD = ratiosFor(nextEl.el);
                            return JSON.stringify({ status: 'moved', tag: nextEl.el.tagName || '', xRatio: rtD.xRatio, yRatio: rtD.yRatio });
                        }
                        return JSON.stringify({ status: 'scrolled_down' });
                    }

                    if (dir === 'up') {
                        var pageY = window.pageYOffset || document.documentElement.scrollTop || 0;
                        if (pageY <= 10 && !findScrollableContainer(-100)) {
                            return JSON.stringify({ status: 'top_edge' });
                        }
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
                            yRatio: rt.yRatio
                        });
                    }

                    var tag = (el.tagName || '').toUpperCase();
                    if (tag === 'IFRAME' || tag === 'VIDEO') {
                        return JSON.stringify({ action: 'tap', xRatio: rt.xRatio, yRatio: rt.yRatio });
                    }

                    try { el.focus(); } catch (e) {}
                    try {
                        el.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, view: window }));
                        el.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true, view: window }));
                    } catch (e) {}
                    try { el.click(); } catch (e) {}
                    return JSON.stringify({ action: 'clicked', xRatio: rt.xRatio, yRatio: rt.yRatio });
                };

                window.__kumandanHitTestAt = function(xRatio, yRatio) {
                    var x = Math.round((xRatio || 0.5) * vw());
                    var y = Math.round((yRatio || 0.5) * vh());
                    var el = document.elementFromPoint(x, y);
                    if (!el) return 'none';
                    if (el.closest && el.closest(INTERACTIVE_SEL)) return 'clickable';
                    var tag = (el.tagName || '').toUpperCase();
                    if (tag === 'A' || tag === 'BUTTON' || tag === 'INPUT' || tag === 'VIDEO' || tag === 'IFRAME') return 'clickable';
                    return 'none';
                };
            } catch (e) {}
        })();
    """
}
