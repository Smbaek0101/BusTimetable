package com.example.sunmoonbustimetable;

import android.view.View;
import android.widget.ImageView;
import android.graphics.Color;
public class TabEvent {

    private final View root;
    private Tab currentTab = Tab.HOME;
    private View homeTab;
    private View noticeTab;
    private View suggestionTab;
    private View chatbotTab;
    private ImageView[] tabIcons;
    private View[] tabIndicators;

    public TabEvent(View root) {
        this.root = root;
    }

    public void setupTabEvents() {
        tabIcons = new ImageView[] {
                root.findViewById(R.id.bus_home_icon_home),
                root.findViewById(R.id.bus_home_icon_notice),
                root.findViewById(R.id.bus_home_icon_suggestion),
                root.findViewById(R.id.bus_home_icon_chatbot)
        };

        tabIndicators = new View[] {
                root.findViewById(R.id.bus_home_indicator_home),
                root.findViewById(R.id.bus_home_indicator_notice),
                root.findViewById(R.id.bus_home_indicator_suggestion),
                root.findViewById(R.id.bus_home_indicator_chatbot)
        };

        homeTab = root.findViewById(R.id.bus_home_tab_home);
        noticeTab = root.findViewById(R.id.bus_home_tab_notice);
        suggestionTab = root.findViewById(R.id.bus_home_tab_suggestion);
        chatbotTab = root.findViewById(R.id.bus_home_tab_chatbot);

        homeTab.setOnClickListener(this::onTabClick);
        noticeTab.setOnClickListener(this::onTabClick);
        suggestionTab.setOnClickListener(this::onTabClick);
        chatbotTab.setOnClickListener(this::onTabClick);
    }

    private void onTabClick(View view) {
        int id = view.getId();

        if (id == R.id.bus_home_tab_home) {
            selectTab(Tab.HOME);
        } else if (id == R.id.bus_home_tab_notice) {
            selectTab(Tab.NOTICE);
        } else if (id == R.id.bus_home_tab_suggestion) {
            selectTab(Tab.SUGGESTION);
        } else {
            selectTab(Tab.CHATBOT);
        }
    }

    private void selectTab(Tab tab) {
        if(tab == currentTab) return;
        currentTab = tab;
        changeTabColor(tab);
    }

    public void changeTabColor(Tab tab) {
        int selectedTab = tab.order();
        int blue = root.getContext().getColor(R.color.tab_selected);
        int gray = root.getContext().getColor(R.color.tab_unselected);
        int white = root.getContext().getColor(R.color.white);

        for(int i=0; i<tabIcons.length; i++) {
            if(i == selectedTab){
                tabIcons[i].setColorFilter(blue);
                tabIndicators[i].setBackgroundColor(blue);
            } else {
                tabIcons[i].setColorFilter(gray);
                tabIndicators[i].setBackgroundColor(white);
            }
        }
    }
}
