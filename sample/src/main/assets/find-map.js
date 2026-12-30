(function (config) {
    // Only declarative data comes from the catalog. Keep ES5 syntax for older WebViews.
    function download(url) {
        if (!url || typeof url !== 'string' || /^(data:|about:|javascript:|blob:)/i.test(url)) return null;
        var a = document.createElement('a'); a.href = url;
        return {type: 'download', url: a.href};
    }
    function image(root) {
        if (config.link) {
            var link = root.querySelector(config.link);
            if (link && link.href) return download(link.href);
        }
        if (!config.selector) return null;
        var nodes = root.querySelectorAll(config.selector);
        for (var i = 0; i < nodes.length; i++) {
            var n = nodes[i], parent = n.parentNode;
            if (parent && parent.tagName === 'A' && /\.(png|jpe?g|webp)(\?|$)/i.test(parent.href)) return download(parent.href);
            var result = download(n.getAttribute('data-original') || n.getAttribute('data-src') || n.currentSrc || n.src);
            if (result) return result;
        }
        return null;
    }
    function frame() {
        var embedded = config.frame && document.querySelector(config.frame);
        return embedded && embedded.src ? {type: 'navigate', url: embedded.src} : null;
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
        if (!root) return frame();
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
            var match = articles[i].parentNode.textContent.match(/(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})/);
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
        var button = config.exportButton && document.querySelector(config.exportButton);
        if (button && !button.disabled && button.tagName === 'BUTTON'
                && /下载|导出|download/i.test([button.title, button.getAttribute('aria-label'), button.textContent].join(' '))) {
            return {type: 'export', selector: config.exportButton};
        }
        return null;
    }
    if (config.mode === 'page' || config.mode === 'api') {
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
