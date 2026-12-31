// Integration tests in a real debug WebView. Forward its DevTools socket to
// localhost:9224 first, then run with Node.js 22+. Only use a disposable test page.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const assets = path.resolve(__dirname, '../../main/assets');
const finder = fs.readFileSync(path.join(assets, 'find-map.js'), 'utf8');
const catalog = JSON.parse(fs.readFileSync(path.join(assets, 'map-strategies-v2.json'), 'utf8'));
const renderer = fs.readFileSync(path.join(assets, 'render-map.js'), 'utf8');
const exporter = fs.readFileSync(path.join(assets, 'export-map.js'), 'utf8');
const prepare = fs.readFileSync(path.join(assets, 'prepare-map-capture.js'), 'utf8');
const vendor = fs.readFileSync(path.join(assets, 'vendor/html2canvas-1.4.1.min.js'), 'utf8');

(async () => {
    const pages = await (await fetch(process.env.METRO_CDP_URL || 'http://127.0.0.1:9224/json')).json();
    assert(pages.length, 'Open a disposable debug WebView before running browser tests');
    const socket = new WebSocket(pages[0].webSocketDebuggerUrl);
    await new Promise(resolve => { socket.onopen = resolve; });
    let id = 0;
    const pending = new Map();
    socket.onmessage = event => {
        const message = JSON.parse(event.data);
        const handler = pending.get(message.id);
        if (handler) { pending.delete(message.id); handler(message); }
    };
    function command(method, params = {}) {
        return new Promise((resolve, reject) => {
            const request = ++id;
            pending.set(request, result => result.error ? reject(Error(result.error.message)) : resolve(result.result));
            socket.send(JSON.stringify({id: request, method, params}));
        });
    }
    async function evaluate(expression) {
        const result = await command('Runtime.evaluate', {expression, returnByValue: true, awaitPromise: true});
        if (result.exceptionDetails) throw Error(JSON.stringify(result.exceptionDetails));
        return result.result.value;
    }
    async function render(mode, selector, budget = 12000000, extra = {}) {
        await evaluate(mode === 'export' ? exporter.replace('__SELECTOR__', () => JSON.stringify(selector)) :
            renderer.replace('__PIXEL_BUDGET__', String(budget))
                .replace('__CONFIG__', () => JSON.stringify({renderer:mode, selector, ...extra})));
        for (let i = 0; i < 200; i++) {
            const state = await evaluate('({status:__metroRender.status,error:__metroRender.error})');
            assert.notEqual(state.status, 'error', state.error);
            if (state.status === 'ready') return;
            await new Promise(resolve => setTimeout(resolve, 100));
        }
        throw Error('Render timed out');
    }
    try {
        await command('Page.stopLoading');
        // A site's global text styles, scripts and viewport must not change the fixtures.
        const frame = (await command('Page.getFrameTree')).frameTree.frame;
        await command('Page.setDocumentContent', {
            frameId: frame.id,
            html: '<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><body></body>'
        });
        // A detached document exercises the actual CSS selector without loading any images.
        const changchun = catalog.cities.find(city => city.id === 'changchun');
        const findChangchun = finder.replace('__CONFIG__', () => JSON.stringify(changchun));
        const locate = await evaluate(`(function(document) {
            document.head.innerHTML = '<base href="http://www.ccqg.com/">';
            document.body.innerHTML = '<img alt="运营线网突破200公里" src="news.png">' +
                '<div class="n-route"><div class="nr-pic"><img class="img" src="uploads/map.png">' +
                '<img class="zoomImg" alt="运营线路" src="zoom.png"></div></div>';
            function find() { return ${findChangchun} }
            var original = document.querySelector('img.img');
            var initial = find();
            original.removeAttribute('class');
            original.alt = '运营线路';
            original.src = '/uploads/replacement.jpg';
            var updated = find();
            original.remove();
            return [initial, updated, find()];
        })(document.implementation.createHTMLDocument(''))`);
        assert.deepEqual(locate, [
            {type:'download', url:'http://www.ccqg.com/uploads/map.png'},
            {type:'download', url:'http://www.ccqg.com/uploads/replacement.jpg'},
            null
        ]);
        console.log('PASS Changchun selects the original image and ignores news and zoom copies');

        await evaluate(vendor);
        await evaluate(`document.body.innerHTML = '<svg class="subway-content" xmlns="http://www.w3.org/2000/svg" width="1200" height="900" style="font:12px sans-serif"><rect width="1200" height="900" fill="white"/><path d="M40 180H1100V800" stroke="red" stroke-width="6" fill="none"/><g transform="translate(900 180)"><rect width="42" height="20" fill="blue"/><text x="21" y="10" dy="4" text-anchor="middle" fill="white">N线</text></g></svg>';
            window.originalMap = document.querySelector('svg');
            window.baseline = originalMap.cloneNode(true);
            // WebView applies its text zoom only to in-page SVGs, never standalone SVG images.
            baseline.style.fontSize=getComputedStyle(originalMap.querySelector('text')).fontSize;
            baseline.setAttribute('viewBox','-20 -20 1240 940');
            baseline.setAttribute('width','1240'); baseline.setAttribute('height','940');`);
        await render('svg', 'svg.subway-content', 1240 * 940);
        const svgCheck = await evaluate(`(async function(){
            function image(src){return new Promise((resolve,reject)=>{var i=new Image();i.onload=()=>resolve(i);i.onerror=reject;i.src=src;});}
            var actual=await image('data:image/png;base64,'+__metroRender.data);
            var expected=await image('data:image/svg+xml;charset=utf-8,'+encodeURIComponent(new XMLSerializer().serializeToString(baseline)));
            var c=document.createElement('canvas');c.width=actual.width;c.height=actual.height;var x=c.getContext('2d');
            x.drawImage(actual,0,0);var a=x.getImageData(0,0,c.width,c.height).data;
            x.fillStyle='white';x.fillRect(0,0,c.width,c.height);x.drawImage(expected,0,0,c.width,c.height);var b=x.getImageData(0,0,c.width,c.height).data;
            var different=0;for(var i=0;i<a.length;i+=4){if(Math.abs(a[i]-b[i])+Math.abs(a[i+1]-b[i+1])+Math.abs(a[i+2]-b[i+2])>90)different++;}
            return {different:different, width:c.width,height:c.height,preserved:document.querySelector('svg')===originalMap};
        }())`);
        assert.equal(svgCheck.width, 1240);
        assert.equal(svgCheck.height, 940);
        assert(svgCheck.preserved, 'SVG export must preserve the live document');
        assert(svgCheck.different < 80, `SVG badge coordinates changed: ${svgCheck.different} mismatched pixels`);
        console.log('PASS SVG line badge matches browser rasterization and preserves live DOM');

        // Use generated pixels as the external asset. The live document must keep its own URLs.
        await evaluate(`document.body.innerHTML='<svg id="zoomable" width="440" height="320" xmlns="http://www.w3.org/2000/svg"><rect width="440" height="320" fill="white"/><image href="https://example.invalid/legend.png" x="10" y="10" width="40" height="40"/><image href="https://example.invalid/legend.png" x="380" y="270" width="40" height="40"/></svg>';
            window.savedFetch=window.fetch; window.requests=0;
            window.fetch=function() {
                requests++;
                var canvas=document.createElement('canvas');canvas.width=canvas.height=40;
                var ctx=canvas.getContext('2d');ctx.fillStyle='blue';ctx.fillRect(0,0,40,40);
                return new Promise(resolve=>canvas.toBlob(blob=>resolve(new Response(blob))));
            };true`);
        await render('svg', 'svg#zoomable', 480 * 360);
        const legend = await evaluate(`(async function(){
            window.fetch=savedFetch;
            var img=new Image();img.src='data:image/png;base64,'+__metroRender.data;await img.decode();
            var c=document.createElement('canvas'); c.width=img.width;c.height=img.height;
            var x=c.getContext('2d');x.drawImage(img,0,0);
            return {first:Array.from(x.getImageData(50,50,1,1).data),last:Array.from(x.getImageData(420,310,1,1).data),
                requests,original:document.querySelector('#zoomable image').getAttribute('href')};
        }())`);
        assert.deepEqual(legend, {first:[0,0,255,255],last:[0,0,255,255],requests:1,
            original:'https://example.invalid/legend.png'});
        console.log('PASS Dalian SVG includes both external symbols, fetching the image once');

        await evaluate(`document.body.innerHTML='<canvas class="network"></canvas>';
            window.surface=document.querySelector('.network');
            window.drawing=surface.getContext('2d');
            window.redrawTrip=function(){
                surface.width=300;surface.height=250;
                drawing.fillStyle='white';drawing.fillRect(0,0,300,250);
                drawing.translate(50,20);
                drawing.strokeStyle='red';drawing.lineWidth=10;drawing.beginPath();
                drawing.moveTo(-350,-220);drawing.lineTo(620,610);drawing.stroke();
                drawing.font='20px sans-serif';drawing.fillStyle='blue';drawing.textAlign='center';
                drawing.fillText('起点站',-350,-220);drawing.fillText('终点站',620,610);
            };
            window.addEventListener('resize',redrawTrip);redrawTrip();
            window.savedFill=drawing.fillRect;window.savedText=drawing.fillText;true`);
        await render('canvas', '.network', 2200000);
        const fitted = await evaluate(`(async function(){
            window.removeEventListener('resize',redrawTrip);
            var img=new Image();img.src='data:image/png;base64,'+__metroRender.data;await img.decode();
            var c=document.createElement('canvas'); c.width=img.width;c.height=img.height;
            var x=c.getContext('2d');x.drawImage(img,0,0);
            var pixels=x.getImageData(0,0,c.width,c.height).data, corners=[0,0], red=0;
            for(var i=0;i<pixels.length;i+=4){
                if(pixels[i]>200&&pixels[i+1]<60&&pixels[i+2]<60)red++;
                if(pixels[i]<60&&pixels[i+2]>200)corners[+(i>pixels.length/2)]++;
            }
            return {corners,red,width:c.width,height:c.height,
                restored:surface.width===300&&surface.height===250&&savedFill===drawing.fillRect&&savedText===drawing.fillText};
        }())`);
        assert(fitted.restored && fitted.width * fitted.height <= 2200000);
        assert(fitted.red > 1000 && fitted.corners.every(n => n > 50), 'Both label groups and the connecting line must be visible');
        console.log('PASS Shenyang canvas redraw includes terminals outside the viewport and restores the live page');

        await evaluate(`(function(){
            var bg=document.createElement('canvas');bg.width=560;bg.height=350;
            var x=bg.getContext('2d');x.fillStyle='white';x.fillRect(0,0,560,350);
            x.fillStyle='red';x.fillRect(30,150,500,10);
            document.body.innerHTML='<style>.mid-2{width:560px;height:350px;background-size:100% 100%;background-image:url('+bg.toDataURL()+')} .label-text{color:blue;position:absolute;font:20px/24px sans-serif}</style><div style="display:none"><div class="mid-2"><span class="label-text" style="left:-10px;top:20px">一<br>二</span><span class="label-text" style="left:520px;top:338px;white-space:nowrap">飞机场站</span></div></div>';
            document.head.appendChild(document.body.querySelector('style'));
        }())`);
        await render('labels', '.mid-2', 1100000, {labels:'.label-text'});
        const labels = await evaluate(`(async function(){
            var img=new Image();img.src='data:image/png;base64,'+__metroRender.data;await img.decode();
            var c=document.createElement('canvas'); c.width=img.width;c.height=img.height;
            var x=c.getContext('2d');x.drawImage(img,0,0);
            var pixels=x.getImageData(0,0,c.width,c.height).data, red=0, stations=[0,0,0];
            for(var i=0;i<pixels.length;i+=4){
                if(pixels[i]>200&&pixels[i+1]<60&&pixels[i+2]<60)red++;
                if(pixels[i]<80&&pixels[i+2]>180) {
                    var y=(i/4/c.width)/c.height;
                    if(y<.13)stations[0]++;else if(y<.24)stations[1]++;else if(y>.88)stations[2]++;
                }
            }
            return {red,stations,pixels:c.width*c.height,preserved:document.querySelectorAll('.mid-2').length===1&&
                document.querySelector('.mid-2').offsetWidth===0};
        }())`);
        assert(labels.preserved && labels.pixels <= 1100000);
        assert(labels.red > 5000 && labels.stations.every(n => n > 20), JSON.stringify(labels));
        console.log('PASS Fuzhou hidden desktop layout preserves the background, multiline and overflowing labels');

        await evaluate(`document.body.innerHTML='<div id="station-ele" style="position:absolute;left:0;top:0;width:320px;height:450px"><i style="position:absolute;width:10px;height:10px;background:blue;border-radius:50%"></i><i style="position:absolute;width:10px;height:10px;background:blue;border-radius:50%"></i><div class="line-num" style="position:absolute;left:800px;top:200px;font:12px/16px sans-serif;background:#00ff00">N号线</div></div>';
            window.m={scale:1.3,left:-640,top:-1000,line_width:6,stations:[{},{}],data:[{color:'red',stations:[{position:['-300','-150']},{position:['800','-150']},{position:['800','1400']}]}],
            update:function(){var e=document.querySelectorAll('#station-ele i');var p=[[-300,-150],[800,1400]];for(var i=0;i<2;i++){e[i].style.left=(p[i][0]*this.scale+this.left-5)+'px';e[i].style.top=(p[i][1]*this.scale+this.top-5)+'px';}}};m.update();`);
        await render('routes', 'div#station-ele', 1128 * 1638 * 4);
        const routeCheck = await evaluate(`(async function(){var image=await new Promise(r=>{var i=new Image();i.onload=()=>r(i);i.src='data:image/png;base64,'+__metroRender.data;});
            var canvas=document.createElement('canvas');canvas.width=image.width;canvas.height=image.height;var ctx=canvas.getContext('2d');ctx.drawImage(image,0,0);
            var data=ctx.getImageData(0,0,canvas.width,canvas.height).data;
            var blue=[],red=[],green=[];for(var y=0;y<canvas.height;y++){for(var x=0;x<canvas.width;x++){var p=(y*canvas.width+x)*4;
                if(data[p+2]>200&&data[p]<30&&data[p+1]<30)blue.push([x,y]);
                if(data[p+1]>200&&data[p]<30&&data[p+2]<30)green.push([x,y]);
                if(data[p]>200&&data[p+1]<30&&data[p+2]<30)red.push([x,y]);}}
            // Reduce before min/max so a full line does not exceed the argument limit.
            function box(points){return points.reduce((b,p)=>[Math.min(b[0],p[0]),Math.min(b[1],p[1]),Math.max(b[2],p[0]),Math.max(b[3],p[1])],[Infinity,Infinity,-Infinity,-Infinity]);}
            return {width:canvas.width,height:canvas.height,blue:box(blue),red:box(red),green:box(green),restored:m.scale===1.3&&m.left===-640&&m.top===-1000&&document.querySelector('#station-ele').style.width==='320px'};}())`);
        assert(routeCheck.restored, 'Live map pan and zoom must be restored');
        assert(routeCheck.width * routeCheck.height <= 1128 * 1638 * 4);
        const b = routeCheck.blue, r = routeCheck.red;
        assert(Number.isFinite(b[0]) && Number.isFinite(r[0]), 'Station markers and routes must both be present');
        assert(Math.abs((b[0] + 10) - r[0]) < 15, 'Negative-coordinate first station must align with route start');
        assert(Math.abs((b[3] - 10) - r[3]) < 15, 'Off-screen terminal must align with route end');
        assert(r[0] > 5 && r[1] > 5 && r[2] < routeCheck.width - 5 && r[3] < routeCheck.height - 5, 'Full route must fit inside export');
        const g = routeCheck.green;
        assert(g[2] - g[0] > (g[3] - g[1]) * 1.5, 'Off-screen line badge must remain horizontal');
        console.log('PASS complete Zhengzhou routes and station markers align, including negative/off-screen coordinates');

        await render('routes', 'div#station-ele', 3000000);
        const limited = await evaluate(`new Promise(resolve=>{var i=new Image();i.onload=()=>resolve({width:i.width,height:i.height});i.src='data:image/png;base64,'+__metroRender.data;})`);
        assert(limited.width * limited.height <= 3000000);
        assert(Math.max(limited.width, limited.height) <= 8192);
        await evaluate('__metroRender.dispose()');
        assert(await evaluate('!window.__metroRender && document.querySelectorAll("#station-ele").length===1'));
        console.log('PASS low-memory pixel limit and export cleanup');

        await evaluate(`document.body.innerHTML = '<div class="map-download"><button title="下载完整线网图 PNG">下载</button></div>';
            document.querySelector('button').onclick = function () {
                var canvas = document.createElement('canvas');
                canvas.width = 930; canvas.height = 660;
                canvas.getContext('2d').fillRect(0, 0, 930, 660);
                canvas.toBlob(function(blob) {
                    var link = document.createElement('a');
                    window.fixtureUrl = link.href = URL.createObjectURL(blob);
                    link.download = 'network.png';
                    document.body.appendChild(link);
                    link.click();
                    link.remove();
                });
            };true`);
        await render('export', '.map-download button');
        const exported = await evaluate(`new Promise(resolve=>{var img = new Image();
            img.onload=()=>resolve([img.width, img.height]);img.onerror=()=>resolve([]);
            img.src='data:image/png;base64,'+__metroRender.data;})`);
        assert.deepEqual(exported, [930, 660]);
        await evaluate('URL.revokeObjectURL(fixtureUrl);__metroRender.dispose()');
        console.log('PASS embedded Wuhan page exports a complete PNG through its download button');

        await evaluate(`document.body.innerHTML = '<div style="width:1200px;height:850px;background:rgb(12, 34, 56)"><div class="mian por" style="width:720px;height:480px"><span>换乘站</span></div></div>'`);
        const bounds = await evaluate(prepare.replace('__INCLUDE_PARENT__', 'true')
            .replace('__SELECTOR__', JSON.stringify('div.mian.por')));
        assert.deepEqual(bounds, {width:1200, height:850});
        assert.equal(await evaluate("getComputedStyle(document.getElementById('metro-capture-root')).backgroundColor"),
            'rgb(12, 34, 56)');
        assert.equal(await evaluate("document.querySelector('#metro-capture-root .mian.por').textContent"), '换乘站');
        console.log('PASS Ningbo capture preserves the parent dimensions, background and station labels');
    } finally { socket.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
