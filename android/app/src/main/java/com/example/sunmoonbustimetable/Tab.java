package com.example.sunmoonbustimetable;

public enum Tab {
    HOME(0),
    NOTICE(1),
    SUGGESTION(2),
    CHATBOT(3);

    private final int order;

    Tab(int order) {
        this.order = order;
    }

    public int order() {
        return order;
    }
}
