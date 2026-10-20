(function (config) {
    // ES5 syntax: the app also runs on Android 5.0 system WebViews.
    function absolute(url) {
        if (!url) return '';
        var a = document.createElement('a'); a.href = url; return a.href;
    }
    function download(url) { return url ? {type: 'download', url: absolute(url)} : null; }
    function image(selector) {
        var nodes = document.querySelectorAll(selector);
        for (var i = 0; i < nodes.length; i++) {
            var n = nodes[i];
            var source = n.getAttribute('data-original') || n.getAttribute('data-src') || n.currentSrc || n.src;
            if (!source || /^(data:|about:)/i.test(source)) continue;
            var parent = n.parentNode;
            if (parent && parent.tagName === 'A' && /\.(png|jpe?g|webp)(\?|$)/i.test(parent.href)) return download(parent.href);
            return download(source);
        }
        return null;
    }
    var id = config.id, result = null, i;
    if (config.selector) {
        var root = document.querySelector(config.selector);
        if (!root) {
            // Hangzhou's SVG lives inside an official embedded map page.
            var embedded = document.querySelector('iframe[src*="subway"], iframe[src*="map"], iframe[src*="line"]');
            if (embedded) return {type: 'navigate', url: embedded.src};
        }
        if (root && root.getBoundingClientRect().width > 100 && root.children.length > 0) {
            var imgs = root.querySelectorAll('img');
            for (i = 0; i < imgs.length; i++) if (!imgs[i].complete) return null;
            return {type: 'capture', selector: config.selector};
        }
        return null;
    }
    if (id === 'guangzhou') {
        var sections = document.querySelectorAll('.section');
        for (i = 0; i < sections.length; i++) {
            var heading = sections[i].querySelector('.section_title');
            if (!heading || !/线网.*图|线路.*图/.test(heading.textContent)) continue;
            var link = sections[i].querySelector('a.lnk_dl[href]');
            if (link) return download(link.href);
            var img = sections[i].querySelector('img');
            if (img && img.parentNode.tagName === 'A') return download(img.parentNode.href);
        }
    } else if (id === 'shenzhen') result = image('.tablenews img, .viewer_R img');
    else if (id === 'beijing') result = image('#xlthtml img, .docs-pictures img');
    else if (id === 'chengdu') result = image('.lineMap img');
    // The hero/banner is a poster and appears earlier in DOM order than the map.
    else if (id === 'chongqing') result = image('img.line-main-image');
    else if (id === 'xian') result = image('#bigImg');
    else if (id === 'tianjin') {
        result = image('.document-content img');
        if (!result && /\/channels\//.test(location.pathname)) {
            var articles = document.querySelectorAll('.rcyj li a[href*="/contents/19/"]');
            var latest = null, latestDate = '';
            for (i = 0; i < articles.length; i++) {
                var match = articles[i].parentNode.textContent.match(/\d{4}[-/]\d{2}[-/]\d{2}/);
                var date = match ? match[0].replace(/\//g, '-') : '';
                if (!latest || date > latestDate) { latest = articles[i]; latestDate = date; }
            }
            if (latest) return {type: 'navigate', url: latest.href};
        }
    } else if (id === 'wuhan') {
        function vueDownload(vm, depth) {
            if (!vm || depth > 8) return null;
            if (vm.metroLineDownloadUrl) return download(vm.metroLineDownloadUrl);
            var children = vm.$children || [];
            for (var c = 0; c < children.length; c++) { var found = vueDownload(children[c], depth + 1); if (found) return found; }
            return null;
        }
        var roots = document.querySelectorAll('[id]');
        for (i = 0; i < roots.length; i++) { result = vueDownload(roots[i].__vue__, 0); if (result) return result; }
        var frame = document.querySelector('iframe[src*="index-subway-line"]');
        if (frame) return {type: 'navigate', url: frame.src};
    }
    return result;
}(__CONFIG__));
