/* Rasterize the map in JavaScript without changing the page viewport. */
(function (config, pixelBudget) {
    var selector = config.selector, renderer = config.renderer;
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
    // When rasterizing an SVG as an image, Chromium omits external <image> resources.
    // Load the official background/legend through normal browser CORS first.
    function embedImages(svg) {
        var xlink = 'http://www.w3.org/1999/xlink', requests = [], byUrl = Object.create(null), bytes = 0;
        function load(url) {
            if (byUrl[url]) return byUrl[url];
            byUrl[url] = fetch(url, {credentials: 'omit', cache: 'no-store'}).then(function (response) {
                if (!response.ok) throw Error('Missing SVG image');
                return response.blob();
            }).then(function (blob) {
                if (!/^image\/(png|jpeg|webp|gif)$/i.test(blob.type) || blob.size > 8388608) throw Error('Bad SVG image');
                return new Promise(function (resolve, reject) {
                    var reader = new FileReader();
                    reader.onload = function () { resolve(reader.result); };
                    reader.onerror = reject;
                    reader.readAsDataURL(blob);
                });
            });
            return byUrl[url];
        }
        Array.prototype.forEach.call(svg.querySelectorAll('image'), function (node) {
            var url = node.getAttribute('href') || node.getAttributeNS(xlink, 'href');
            if (!url || /^data:image\//i.test(url)) return;
            var link = document.createElement('a'); link.href = url;
            if (!/^https?:$/.test(link.protocol)) throw Error('Unsupported image URL');
            requests.push(load(link.href).then(function (data) {
                bytes += data.length;
                if (bytes > 12 * 1024 * 1024) throw Error('Oversized SVG images');
                node.setAttributeNS(xlink, 'xlink:href', data);
                node.setAttribute('href', data);
            }));
        });
        return Promise.all(requests);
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
        return embedImages(clone).then(function () { return rasterizeSvg(clone, output); });
    }
    function rasterizeSvg(clone, output) {
        if (window.__metroRender !== state) return;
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
    // A responsive page may hide the desktop diagram and crop the mobile copy in
    // a pinch-zoom container. Lay out an independent copy, including multiline labels.
    function labelMap(source) {
        var style = getComputedStyle(source), background = style.backgroundImage.match(/^url\(["']?(.*?)["']?\)$/);
        if (!background || !window.html2canvas) throw Error('Missing line map background');
        var clone = source.cloneNode(true);
        container = document.createElement('div');
        container.style.cssText = 'position:absolute;left:0;top:0;z-index:-2147483647;pointer-events:none;background:white';
        clone.style.cssText = 'position:relative;display:block;margin:0;overflow:visible;transform:none;max-width:none';
        container.appendChild(clone);
        document.body.appendChild(container);
        var width = clone.offsetWidth, height = clone.offsetHeight;
        if (!width || !height) throw Error('Empty label map');
        var labels = clone.querySelectorAll(config.labels);
        var origin = clone.getBoundingClientRect(), left = 0, top = 0, right = width, bottom = height;
        var visible = 0;
        for (var i = 0; i < labels.length; i++) {
            var r = labels[i].getBoundingClientRect();
            if (!r.width || !r.height || !labels[i].textContent.trim()) continue;
            visible++;
            left = Math.min(left, r.left - origin.left); top = Math.min(top, r.top - origin.top);
            right = Math.max(right, r.right - origin.left); bottom = Math.max(bottom, r.bottom - origin.top);
        }
        if (!visible) throw Error('Missing station names');
        var w = Math.ceil(right - left) + 8, h = Math.ceil(bottom - top) + 8, output = size(w, h);
        container.style.width = w + 'px'; container.style.height = h + 'px';
        clone.style.left = (4 - left) + 'px'; clone.style.top = (4 - top) + 'px';
        return new Promise(function (resolve, reject) {
            var image = new Image();
            image.onload = resolve;
            image.onerror = function () { reject(Error('Line map unavailable')); };
            image.src = background[1];
        }).then(function () {
            return html2canvas(container, {backgroundColor: '#fff', scale: output.width / w,
                width: w, height: h, logging: false, useCORS: true, removeContainer: true,
                // Keep the stylesheets and the map, not the second mobile layout or site chrome.
                ignoreElements: function (node) {
                    return node !== document.documentElement && node !== document.body &&
                        !document.head.contains(node) && !container.contains(node);
                }});
        }).then(finish);
    }
    // The journey planner redraws the entire network on resize, even beyond its
    // clipping rectangle. Measure that drawing, then replay it on a fitted canvas.
    function canvasMap(source) {
        var ctx = source.getContext('2d');
        if (!ctx || !ctx.getTransform) throw Error('Canvas unavailable');
        var minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity, names = 0;
        function include(x, y) {
            var m = ctx.getTransform(), px = m.a * x + m.c * y + m.e, py = m.b * x + m.d * y + m.f;
            minX = Math.min(minX, px); minY = Math.min(minY, py);
            maxX = Math.max(maxX, px); maxY = Math.max(maxY, py);
        }
        function resize() { window.dispatchEvent(new Event('resize')); }
        var methods = ['moveTo', 'lineTo', 'fillText', 'drawImage'], old = {};
        try {
            methods.forEach(function (key) {
                old[key] = ctx[key];
                ctx[key] = function (a, b, c, d, e) {
                    if (key === 'fillText') {
                        var width = ctx.measureText(a).width;
                        var x = b - (ctx.textAlign === 'center' ? width / 2 : /right|end/.test(ctx.textAlign) ? width : 0);
                        include(x, c); include(x + width, c); names++;
                    } else if (key === 'drawImage') {
                        if (arguments.length === 9) { b = arguments[5]; c = arguments[6]; d = arguments[7]; e = arguments[8]; }
                        include(b, c); include(b + (d || a.width), c + (e || a.height));
                    } else include(a, b);
                    return old[key].apply(ctx, arguments);
                };
            });
            resize();
        } finally {
            methods.forEach(function (key) { ctx[key] = old[key]; });
        }
        if (!names) throw Error('No station names drawn');
        var margin = Math.max(24, Math.max(maxX - minX, maxY - minY) * .015);
        var w = maxX - minX + margin * 2, h = maxY - minY + margin * 2;
        var output = size(w, h), sx = output.width / w, sy = output.height / h;
        var fill = ctx.fillRect, fitted = false;
        try {
            ctx.fillRect = function (x, y, width, height) {
                if (!fitted && !x && !y && width === source.width && height === source.height) {
                    var color = ctx.fillStyle;
                    source.width = output.width; source.height = output.height;
                    ctx.fillStyle = color;
                    fill.call(ctx, 0, 0, output.width, output.height);
                    ctx.setTransform(sx, 0, 0, sy, (margin - minX) * sx, (margin - minY) * sy);
                    fitted = true;
                } else fill.apply(ctx, arguments);
            };
            resize();
            if (!fitted) throw Error('Canvas did not redraw');
            finish(source);
        } finally {
            ctx.fillRect = fill;
            resize();
        }
    }
    function start() {
        if (window.__metroRender !== state) return;
        var source = document.querySelector(selector);
        if (!source) throw Error('Map element not found');
        if (renderer === 'routes') return zhengzhou(source);
        if (renderer === 'labels') return labelMap(source);
        if (renderer === 'canvas') return canvasMap(source);
        return svgMap(source);
    }
    // Flush layout before waiting: some WebViews leave fonts.ready pending until
    // the newly inserted map has been measured, even with status === 'loaded'.
    try {
        var element = document.querySelector(selector);
        if (element) element.getBoundingClientRect();
        Promise.resolve(document.fonts && document.fonts.status !== 'loaded' ? document.fonts.ready : null).then(start).catch(fail);
    } catch (error) { fail(error); }
    return true;
}(__CONFIG__, __PIXEL_BUDGET__));
