(function (config) {
    // Only declarative data comes from the catalog. Keep ES5 syntax for older WebViews.
    function download(url) {
        if (!url || typeof url !== 'string' || /^(data:|about:|javascript:|blob:)/i.test(url)) return null;
        var a = document.createElement('a'); a.href = url;
        return {type: 'download', url: a.href};
    }
    function source(n) {
        return n.getAttribute('data-original') || n.getAttribute('data-src') || n.currentSrc || n.src;
    }
    function networkImage(nodes) {
        // Some homepages use opaque upload filenames and an unlabelled map thumbnail.
        // Prefer explicit network-map labels. Never select a masthead or ad by position.
        var best = null, score = 0, pending = false, unnamed = null, candidates = 0;
        for (var i = 0; i < nodes.length; i++) {
            var n = nodes[i], p = n.parentNode || {}, url = source(n);
            if (!url) continue;
            var caption = [n.alt, n.title, n.id, n.className, p.title, p.id, p.className, url].join(' ');
            if (p.textContent && p.textContent.trim().length < 36) caption += ' ' + p.textContent.trim();
            if (/logo|广告|海报|二维码|qrcode|站口|周边|位置图|时刻表/i.test(caption)) continue;
            var named = /线[路网]图|线网|线路示意|地铁图|轨道交通地图|xianlu|xianwang|ditu|(?:^|[^\w])x[wl]t|(?:metro|route|line|rail|subway|big)[-_]?map/i.test(caption);
            if (!named && /banner|swiper|slide|轮播|新闻|news|photo|活动|宣传/i.test(caption)) continue;
            var w = n.naturalWidth, h = n.naturalHeight;
            if (!named && n.complete === false) { pending = true; continue; }
            var result = download(url);
            if (!result) continue;
            if (named) {
                var rank = w * h || 1;
                if (rank > score) { best = result; score = rank; }
            } else if (w >= 1600 && h >= 1000 && w <= h * 2.1 && h <= w * 2.5) {
                if (!unnamed || unnamed.url !== result.url) candidates++;
                unnamed = result;
            }
        }
        // If several large images have no map label, let the user decide.
        return best || (!pending && candidates === 1 ? unnamed : null);
    }
    function image(root) {
        if (config.link) {
            var link = root.querySelector(config.link);
            if (link && link.href) return download(link.href);
        }
        if (!config.selector) return null;
        var nodes = root.querySelectorAll(config.selector);
        if (config.imageSource === 'network') return networkImage(nodes);
        // Do not follow an enclosing link or skip to a later timetable image.
        if (config.imageSource === 'first' || config.mode === 'direct') {
            return nodes.length ? download(source(nodes[0])) : null;
        }
        for (var i = 0; i < nodes.length; i++) {
            var n = nodes[i], parent = n.parentNode;
            if (parent && parent.tagName === 'A' && /\.(png|jpe?g|webp)(\?|$)/i.test(parent.href)) return download(parent.href);
            var result = download(source(n));
            if (result) return result;
        }
        return null;
    }
    function frame() {
        var embedded = config.frame && document.querySelector(config.frame);
        return embedded && embedded.src ? {type: 'navigate', url: embedded.src} : null;
    }
    function openMenu() {
        if (!config.menuSelector || document.__metroMenuOpened) return;
        var links = document.querySelectorAll(config.menuSelector);
        for (var j = 0; j < links.length; j++) {
            var link = links[j];
            if (link.tagName !== 'A' || link.textContent.trim() !== config.menuText) continue;
            // Invoke only the site's own inert navigation anchor, once per document.
            if (!/^(?:#|javascript:void\(0\);?)?$/i.test(link.getAttribute('href') || '')) continue;
            document.__metroMenuOpened = true;
            link.click();
            return;
        }
    }
    function vueDownload(vm, depth) {
        if (!vm || depth > 8) return null;
        var found = download(vm[config.property]);
        if (found) return found;
        var children = vm.$children || [];
        for (var c = 0; c < children.length; c++) {
            found = vueDownload(children[c], depth + 1);
            if (found) return found;
        }
        return null;
    }
    function matches(section) {
        if (!config.heading) return true;
        var heading = section.querySelector(config.heading);
        if (!heading) return false;
        var words = config.keywords.split(',');
        for (var n = 0; n < words.length; n++) {
            var start = heading.textContent.indexOf(words[n].trim());
            if (start >= 0 && heading.textContent.indexOf('图', start) !== -1) return true;
        }
        return false;
    }

    var i, result;
    if (config.mode === 'render') {
        var root = document.querySelector(config.selector);
        if (!root) {
            var child = frame();
            if (!child) openMenu();
            return child;
        }
        if (config.readySelector && !root.querySelector(config.readySelector)) return null;
        // Desktop and mobile versions can coexist. The full desktop layout may be hidden.
        if (config.renderer === 'labels') {
            return root.querySelector(config.labels) ? {type: 'capture', selector: config.selector} : null;
        }
        if (root.getBoundingClientRect().width > 100 && (root.children.length || root.tagName === 'CANVAS')) {
            var imgs = root.querySelectorAll('img');
            for (i = 0; i < imgs.length; i++) if (!imgs[i].complete) return null;
            return {type: 'capture', selector: config.selector};
        }
        return null;
    }
    if (config.mode === 'article') {
        var articles = document.querySelectorAll(config.articles);
        var latest = null, latestDate = 0;
        for (i = 0; i < articles.length; i++) {
            var article = articles[i];
            if (config.keywords && !config.keywords.split(',').some(function (word) {
                return article.textContent.indexOf(word.trim()) >= 0;
            })) continue;
            var parent = article.parentNode, match = null;
            for (var depth = 0; parent && depth < 3 && !match; depth++, parent = parent.parentNode) {
                match = (parent.textContent || '').match(/(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})/);
            }
            var date = match ? (+match[1] * 10000 + +match[2] * 100 + +match[3]) : 0;
            if (!latest || date > latestDate) { latest = articles[i]; latestDate = date; }
        }
        if (latest && latest.href !== location.href) return {type: 'navigate', url: latest.href};
        return image(document);
    }
    if (config.mode === 'embedded') {
        if (config.property) {
            var roots = document.querySelectorAll('[id]');
            for (i = 0; i < roots.length; i++) {
                result = vueDownload(roots[i].__vue__, 0);
                if (result) return result;
            }
        }
        result = image(document) || frame();
        if (result) return result;
        if (config.readySelector && !document.querySelector(config.readySelector)) return null;
        var button = config.exportButton && document.querySelector(config.exportButton);
        if (button && !button.disabled && (button.tagName === 'BUTTON' || button.getAttribute('role') === 'button')
                && /下载|导出|download/i.test([button.title, button.getAttribute('aria-label'), button.textContent].join(' '))) {
            return {type: 'export', selector: config.exportButton};
        }
        return null;
    }
    if (config.mode === 'page' || config.mode === 'api' || (config.mode === 'direct' && config.selector)) {
        if (!config.section) return image(document);
        var sections = document.querySelectorAll(config.section);
        for (i = 0; i < sections.length; i++) {
            if (!matches(sections[i])) continue;
            result = image(sections[i]);
            if (result) return result;
        }
    }
    return null;
}(__CONFIG__));
