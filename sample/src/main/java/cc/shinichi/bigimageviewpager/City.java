package cc.shinichi.bigimageviewpager;

import java.net.URI;

enum City {
    GUANGZHOU("guangzhou", "广州", "https://cs.gzmtr.com/ckfw/", Mode.PAGE, ""),
    SHENZHEN("shenzhen", "深圳", "https://www.szmc.net/shentieyunying/yunyingfuwu/szsgdjtyyxlwlt/", Mode.PAGE, ""),
    BEIJING("beijing", "北京", "https://www.bjmoa.cn/viewPhoto_343.html", Mode.PAGE, ""),
    CHENGDU("chengdu", "成都", "https://www.chengdurail.com/ckfw/xlt.htm", Mode.PAGE, ""),
    CHONGQING("chongqing", "重庆", "https://www.cqmetro.cn/yyt/", Mode.PAGE, ""),
    WUHAN("wuhan", "武汉", "https://www.wuhanrt.com/metro-operation.html", Mode.PAGE, ""),
    HANGZHOU("hangzhou", "杭州", "https://www.hzmetro.com/map.aspx#/operation/networkMap", Mode.RENDER, "svg.subway-content"),
    XIAN("xian", "西安", "https://www.xianrail.com/#/planConstruction", Mode.API, ""),
    ZHENGZHOU("zhengzhou", "郑州", "https://api.zzmetro.com/lines/map", Mode.RENDER, "div#station-ele"),
    TIANJIN("tianjin", "天津", "https://www.tjgdjt.com/channels/19.html", Mode.ARTICLE, ""),
    NINGBO("ningbo", "宁波", "http://www.nbmetro.com/fast-track.php", Mode.RENDER, "div.mian.por"),
    HEFEI("hefei", "合肥", "https://www.hfgdjt.com/", Mode.MANUAL, ""),
    SHANGHAI("shanghai", "上海", "https://service.shmetro.com/skin/map/shmetro-map.jpg", Mode.DIRECT, ""),
    NANJING("nanjing", "南京", "https://www.njmetro.com.cn/njdtweb/dtweb/images/map_new.jpg", Mode.DIRECT, ""),
    SUZHOU("suzhou", "苏州", "https://www.sz-mtr.com/images/%E8%8B%8F%E5%B7%9E%E8%BD%A8%E9%81%93%E4%BA%A4%E9%80%9A%E8%B7%AF%E7%BA%BF%E5%9B%BE.jpg", Mode.DIRECT, ""),
    CHANGSHA("changsha", "长沙", "https://www.hncsmtr.com/webapp/dt/images/yxxlt.jpg", Mode.DIRECT, "");

    enum Mode { PAGE, DIRECT, API, RENDER, ARTICLE, MANUAL }

    final String id;
    final String label;
    final String sourceUrl;
    final Mode mode;
    final String selector;

    City(String id, String label, String sourceUrl, Mode mode, String selector) {
        this.id = id;
        this.label = label;
        this.sourceUrl = sourceUrl;
        this.mode = mode;
        this.selector = selector;
    }

    String mapFileName() { return id + ".img"; }

    String homeUrl() {
        URI uri = URI.create(sourceUrl);
        return uri.getScheme() + "://" + uri.getHost() + "/";
    }

    static City fromId(String id) {
        for (City city : values()) if (city.id.equals(id)) return city;
        return GUANGZHOU;
    }
}
