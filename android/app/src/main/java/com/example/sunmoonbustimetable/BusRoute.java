package com.example.sunmoonbustimetable;

enum BusRoute {
    CHEONAN("cheonan", R.id.bus_route_cheonan, R.string.bus_route_cheonan),
    CHEONAN_ASAN("cheonan_asan", R.id.bus_route_cheonan_asan, R.string.bus_route_cheonan_asan),
    CHEONAN_TERMINAL("cheonan_terminal", R.id.bus_route_cheonan_terminal, R.string.bus_route_cheonan_terminal),
    ONYANG("onyang", R.id.bus_route_onyang, R.string.bus_route_onyang);

    final String key;
    final int menuId;
    final int labelId;

    BusRoute(String key, int menuId, int labelId) {
        this.key = key;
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
