package com.example.sunmoonbustimetable;

enum BusRoute {
    CHEONAN("cheonan", "천안역", R.id.bus_route_cheonan, R.string.bus_route_cheonan),
    CHEONAN_ASAN("cheonan_asan", "천안아산역", R.id.bus_route_cheonan_asan, R.string.bus_route_cheonan_asan),
    CHEONAN_TERMINAL("cheonan_terminal", "천안터미널", R.id.bus_route_cheonan_terminal, R.string.bus_route_cheonan_terminal),
    ONYANG("onyang", "온양온천역", R.id.bus_route_onyang, R.string.bus_route_onyang);

    final String key;
    /** 서버 노선 구분 이름 (GET_ROUTES 의 line, 예: 천안역 → 천안역_평일 / 천안역_토요일) */
    final String line;
    final int menuId;
    final int labelId;

    BusRoute(String key, String line, int menuId, int labelId) {
        this.key = key;
        this.line = line;
        this.menuId = menuId;
        this.labelId = labelId;
    }

    static BusRoute fromKey(String key) {
        for (BusRoute route : values()) {
            if (route.key.equals(key)) return route;
        }
        return CHEONAN;
    }

    static BusRoute fromMenuId(int menuId) {
        for (BusRoute route : values()) {
            if (route.menuId == menuId) return route;
        }
        return null;
    }
}
