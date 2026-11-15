package com.example.sunmoonbustimetable;

public enum PostCategory {
    NOTICE(0),
    LOST_FOUND(1);

    private final int order;

    PostCategory(int order) {
        this.order = order;
    }

    public int order() {
        return order;
    }
}
