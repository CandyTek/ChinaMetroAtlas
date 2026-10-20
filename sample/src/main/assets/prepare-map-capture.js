(function (selector) {
    var source = selector ? document.querySelector(selector) : document.querySelector('svg, canvas');
    if (!source) source = document.querySelector('svg, canvas') || document.body;
    if (!source) return {error: 'Map element not found'};
    // Ningbo draws its background on the parent and stations in div.mian.por.
    if (selector === 'div.mian.por' && source.parentNode) source = source.parentNode;
    var rect = source.getBoundingClientRect();
    var width = Math.max(source.scrollWidth || 0, source.offsetWidth || 0, rect.width);
    var height = Math.max(source.scrollHeight || 0, source.offsetHeight || 0, rect.height);
    if (source.tagName.toLowerCase() === 'svg' && source.viewBox && source.viewBox.baseVal.width) {
        width = source.viewBox.baseVal.width; height = source.viewBox.baseVal.height;
    }
    if (source.tagName.toLowerCase() === 'img' && source.naturalWidth) {
        width = source.naturalWidth; height = source.naturalHeight;
    }
    if (!(width > 100 && height > 100)) return {error: 'Map is not ready'};
    var clone = source.cloneNode(true);
    if (source.tagName.toLowerCase() === 'svg' && source.getBBox) {
        var box = source.getBBox();
        if (box.width > 100 && box.height > 100) {
            width = box.width + 40; height = box.height + 40;
            clone.setAttribute('viewBox', [box.x - 20, box.y - 20, width, height].join(' '));
        }
    }
    function copyStyle(from, to) {
        if (from.nodeType !== 1 || to.nodeType !== 1) return;
        var computed = window.getComputedStyle(from);
        for (var p = 0; p < computed.length; p++) {
            var key = computed[p]; to.style.setProperty(key, computed.getPropertyValue(key));
        }
        if (from.tagName.toLowerCase() === 'img') to.src = from.currentSrc || from.src;
        if (from.tagName.toLowerCase() === 'canvas') {
            to.width = from.width; to.height = from.height; to.getContext('2d').drawImage(from, 0, 0);
        }
        for (var i = 0; i < from.children.length; i++) copyStyle(from.children[i], to.children[i]);
    }
    copyStyle(source, clone);
    clone.style.setProperty('transform', 'none', 'important');
    clone.style.setProperty('position', 'relative', 'important');
    clone.style.setProperty('left', '0', 'important'); clone.style.setProperty('top', '0', 'important');
    clone.style.setProperty('margin', '0', 'important'); clone.style.setProperty('max-width', 'none', 'important');
    clone.style.setProperty('max-height', 'none', 'important'); clone.style.setProperty('overflow', 'visible', 'important');
    clone.style.setProperty('width', width + 'px', 'important'); clone.style.setProperty('height', height + 'px', 'important');
    clone.id = 'metro-capture-root';
    document.body.innerHTML = '';
    document.body.style.cssText = 'margin:0!important;padding:0!important;background:white!important;overflow:visible!important;width:' + width + 'px!important;height:' + height + 'px!important';
    document.documentElement.style.cssText = 'margin:0!important;padding:0!important;overflow:visible!important';
    document.body.appendChild(clone);
    var viewport = document.querySelector('meta[name="viewport"]');
    if (!viewport) { viewport = document.createElement('meta'); viewport.name = 'viewport'; document.head.appendChild(viewport); }
    viewport.content = 'width=' + Math.ceil(width) + ',initial-scale=1';
    window.scrollTo(0, 0);
    return {width: Math.ceil(width), height: Math.ceil(height)};
}(__SELECTOR__));
