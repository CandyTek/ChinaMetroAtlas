/* Rasterize the map in JavaScript without changing the page viewport. */
(function (selector, pixelBudget, renderer) {
    var previous = window.__metroRender;
    if (previous && previous.dispose) previous.dispose();
    var state = window.__metroRender = {status: 'pending', data: ''};
    var container = null, objectUrl = null;
    state.dispose = function () {
        if (container && container.parentNode) container.parentNode.removeChild(container);
        if (objectUrl) URL.revokeObjectURL(objectUrl);
        state.data = '';
        if (window.__metroRender === state) delete window.__metroRender;
    };
    function fail(error) {
        state.status = 'error';
        state.error = String(error);
        if (container && container.parentNode) container.parentNode.removeChild(container);
        if (objectUrl) { URL.revokeObjectURL(objectUrl); objectUrl = null; }
    }
    function size(width, height) {
        if (!(width > 100 && height > 100 && isFinite(width * height))) throw Error('Map not ready');
        var scale = Math.min(4, Math.sqrt(pixelBudget / (width * height)), 8192 / Math.max(width, height));
        return {width: Math.max(1, Math.floor(width * scale)), height: Math.max(1, Math.floor(height * scale))};
    }
    function finish(canvas) {
        if (window.__metroRender !== state) return;
        state.data = canvas.toDataURL('image/png').split(',')[1];
        canvas.width = canvas.height = 1;
        if (!state.data || state.data.length > 64 * 1024 * 1024 * 4 / 3) throw Error('Map too large');
        state.status = 'ready';
        if (container && container.parentNode) container.parentNode.removeChild(container);
        if (objectUrl) { URL.revokeObjectURL(objectUrl); objectUrl = null; }
    }
    function copyStyles(from, to) {
        var css = getComputedStyle(from);
        for (var i = 0; i < css.length; i++) to.style.setProperty(css[i], css.getPropertyValue(css[i]));
        for (var j = 0; j < from.children.length; j++) copyStyles(from.children[j], to.children[j]);
    }
    function zhengzhou(source) {
        var map = window.m;
        if (!map || !map.data || !map.data.length || !map.stations || !window.html2canvas) throw Error('Route data unavailable');
        // The official station div excludes the route canvas. Redraw the complete route
        // data, including negative coordinates and arc control points, at export resolution.
        var old = {scale: map.scale, left: map.left, top: map.top};
        var originalStyle = source.getAttribute('style');
        var clone, minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
        function include(x, y) { minX = Math.min(minX, x); minY = Math.min(minY, y); maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); }
        map.data.forEach(function (line) {
            line.stations.forEach(function (station) {
                var p = station.position;
                include(p[0], p[1]);
                if (p.length === 5) include(p[2], p[3]);
            });
        });
        try {
            map.scale = 1; map.left = map.top = 0;
            // Absolutely positioned auto-width badges beyond a phone-sized parent
            // shrink to one character. Measure them against the full diagram first.
            source.style.width = Math.max(320, maxX + 1000) + 'px';
            source.style.height = Math.max(450, maxY + 1000) + 'px';
            map.update();
            clone = source.cloneNode(true);
            copyStyles(source, clone);
            var origin = source.getBoundingClientRect();
            var nodes = source.querySelectorAll('i, i span, .line-num');
            for (var i = 0; i < nodes.length; i++) {
                var r = nodes[i].getBoundingClientRect();
                if (r.width && r.height && getComputedStyle(nodes[i]).display !== 'none') {
                    include(r.left - origin.left, r.top - origin.top);
                    include(r.right - origin.left, r.bottom - origin.top);
                }
            }
        } finally {
            if (originalStyle === null) source.removeAttribute('style');
            else source.setAttribute('style', originalStyle);
            map.scale = old.scale; map.left = old.left; map.top = old.top;
            map.update();
        }
        minX = Math.floor(minX - 40); minY = Math.floor(minY - 40);
        var width = Math.ceil(maxX - minX + 40), height = Math.ceil(maxY - minY + 40);
        var output = size(width, height), scale = output.width / width;
        container = document.createElement('div');
        container.style.cssText = 'position:absolute;left:0;top:0;pointer-events:none;background:transparent;z-index:-2147483647;width:' + width + 'px;height:' + height + 'px';
        clone.style.cssText += ';position:absolute!important;left:' + (-minX) + 'px!important;top:' + (-minY) + 'px!important;transform:none!important;overflow:visible!important;background:transparent!important;width:' + width + 'px!important;height:' + height + 'px!important';
        // Popovers and controls do not belong in the exported network diagram.
        Array.prototype.forEach.call(clone.querySelectorAll('.station-panel, .controls'), function (node) { node.parentNode.removeChild(node); });
        container.appendChild(clone);
        document.body.appendChild(container);
        return html2canvas(container, {backgroundColor: null, scale: scale, width: width, height: height,
            logging: false, imageTimeout: 15000, removeContainer: true}).then(function (canvas) {
            var ctx = canvas.getContext('2d');
            // html2canvas leaves its device-scale transform on the context.
            ctx.setTransform(1, 0, 0, 1, 0, 0);
            ctx.save();
            ctx.scale(canvas.width / width, canvas.height / height);
            ctx.translate(-minX, -minY);
            // Labels are already on the canvas; draw routes behind them in reverse order.
            ctx.globalCompositeOperation = 'destination-over';
            for (var i = map.data.length - 1; i >= 0; i--) {
                var line = map.data[i], stations = line.stations;
                ctx.globalAlpha = line.disabled ? 0.4 : 1;
                ctx.strokeStyle = line.color || '#999';
                ctx.lineWidth = map.line_width || 6;
                ctx.beginPath(); ctx.moveTo(stations[0].position[0], stations[0].position[1]);
                stations.forEach(function (station) {
                    var p = station.position;
                    if (p.length === 5) ctx.arcTo(p[0], p[1], p[2], p[3], p[4]);
                    else ctx.lineTo(p[0], p[1]);
                });
                ctx.stroke();
            }
            ctx.restore();
            ctx.globalCompositeOperation = 'destination-over'; ctx.fillStyle = 'white';
            ctx.fillRect(0, 0, canvas.width, canvas.height);
            finish(canvas);
        });
    }
    function svgMap(source) {
        var bounds = source.getBBox(), width = bounds.width + 40, height = bounds.height + 40;
        var output = size(width, height), clone = source.cloneNode(true);
        var visual = ['fill', 'fill-opacity', 'fill-rule', 'stroke', 'stroke-width', 'stroke-opacity',
            'stroke-linecap', 'stroke-linejoin', 'stroke-dasharray', 'stroke-dashoffset', 'opacity',
            'font-family', 'font-size', 'font-weight', 'font-style', 'text-anchor', 'dominant-baseline',
            'alignment-baseline', 'letter-spacing', 'visibility', 'display', 'paint-order'];
        function freeze(from, to, root) {
            var css = getComputedStyle(from);
            visual.forEach(function (key) { to.style.setProperty(key, css.getPropertyValue(key)); });
            // Computed CSS transforms contain pixel-based origins. Re-evaluating them
            // after changing viewBox moves markers and line-number badges.
            // Freeze each local transform in SVG coordinates before changing its bounds.
            if (!root && from.getCTM && from.parentNode.getCTM) {
                var parent = from.parentNode.getCTM(), matrix = from.getCTM();
                if (parent && matrix) {
                    var local = parent.inverse().multiply(matrix);
                    to.setAttribute('transform', 'matrix(' + [local.a, local.b, local.c, local.d, local.e, local.f].join(' ') + ')');
                }
            }
            to.style.removeProperty('transform');
            to.style.removeProperty('transform-origin');
            to.style.removeProperty('transform-box');
            if (root) to.removeAttribute('transform');
            for (var i = 0; i < from.children.length; i++) freeze(from.children[i], to.children[i], false);
        }
        freeze(source, clone, true);
        clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
        clone.setAttribute('width', output.width); clone.setAttribute('height', output.height);
        clone.setAttribute('viewBox', [bounds.x - 20, bounds.y - 20, width, height].join(' '));
        clone.style.width = output.width + 'px'; clone.style.height = output.height + 'px';
        clone.style.maxWidth = 'none'; clone.style.maxHeight = 'none';
        objectUrl = URL.createObjectURL(new Blob([new XMLSerializer().serializeToString(clone)], {type: 'image/svg+xml;charset=utf-8'}));
        return new Promise(function (resolve, reject) {
            var image = new Image();
            image.onload = function () {
                try {
                    var canvas = document.createElement('canvas'); canvas.width = output.width; canvas.height = output.height;
                    var ctx = canvas.getContext('2d'); ctx.fillStyle = 'white'; ctx.fillRect(0, 0, canvas.width, canvas.height);
                    ctx.drawImage(image, 0, 0, canvas.width, canvas.height); finish(canvas); resolve();
                } catch (error) { reject(error); }
            };
            image.onerror = function () { reject(Error('Cannot rasterize SVG')); };
            image.src = objectUrl;
        });
    }
    function start() {
        if (window.__metroRender !== state) return;
        var source = document.querySelector(selector);
        if (!source) throw Error('Map element not found');
        return renderer === 'routes' ? zhengzhou(source) : svgMap(source);
    }
    // Flush layout before waiting: some WebViews leave fonts.ready pending until
    // the newly inserted map has been measured, even with status === 'loaded'.
    try {
        var element = document.querySelector(selector);
        if (element) element.getBoundingClientRect();
        Promise.resolve(document.fonts && document.fonts.status !== 'loaded' ? document.fonts.ready : null).then(start).catch(fail);
    } catch (error) { fail(error); }
    return true;
}(__SELECTOR__, __PIXEL_BUDGET__, __RENDERER__));
