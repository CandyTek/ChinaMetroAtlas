// Some official embedded maps build the PNG in the page and download it using a blob anchor.
(function (selector) {
    if (window.__metroRender) window.__metroRender.dispose();
    var state = window.__metroRender = {status: 'pending', data: ''};
    function fail() { state.status = 'error'; }
    function exported(event) {
        var a = event.target;
        if (a.tagName !== 'A' || !a.download || !/^blob:/.test(a.href)) return;
        event.preventDefault();
        document.removeEventListener('click', exported, true);
        var request = new XMLHttpRequest();
        request.open('GET', a.href);
        request.responseType = 'blob';
        request.onerror = fail;
        request.onload = function () {
            var blob = request.response;
            if (!blob || blob.type !== 'image/png' || !blob.size || blob.size > 64 * 1024 * 1024) return fail();
            var reader = new FileReader();
            reader.onload = function () {
                state.data = reader.result.split(',')[1];
                state.status = 'ready';
            };
            reader.onerror = fail;
            reader.readAsDataURL(blob);
        };
        request.send();
    }
    state.dispose = function () {
        document.removeEventListener('click', exported, true);
        state.data = '';
        if (window.__metroRender === state) delete window.__metroRender;
    };
    var button = document.querySelector(selector);
    if (!button || button.disabled || (button.tagName !== 'BUTTON' && button.getAttribute('role') !== 'button')
            || !/下载|导出|download/i.test([button.title, button.getAttribute('aria-label'), button.textContent].join(' '))) return fail();
    document.addEventListener('click', exported, true);
    button.click();
    return true;
}(__SELECTOR__));
