package com.example.sunmoonbustimetable;

import android.view.View;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.view.LayoutInflater;

public class TabEvent {
    private Tab currentTab = Tab.HOME;
    private View homeTab;
    private View noticeTab;
    private View suggestionTab;
    private View chatbotTab;
    private ImageView[] tabIcons;
    private View[] tabIndicators;
    private FrameLayout screenContainer;
    private NoticeEvent noticeEvent;
    private HomeEvent homeEvent;
    private boolean resumed;

    public void setupTabEvents(View root) {

        screenContainer = root.findViewById(R.id.screen_container);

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

        changeTabColor(currentTab);
        connectHome(root.findViewById(R.id.home));
    }

    private void onTabClick(View view) {
        int id = view.getId();

        if (id == R.id.bus_home_tab_home) {
            selectTab(Tab.HOME);
        } else if (id == R.id.bus_home_tab_notice) {
            selectTab(Tab.NOTICE);
        } else if (id == R.id.bus_home_tab_suggestion) {
            selectTab(Tab.SUGGESTION);
        } else if(id == R.id.bus_home_tab_chatbot){
            selectTab(Tab.CHATBOT);
        }
    }

    private void selectTab(Tab tab) {
        if(tab == currentTab) return;
        if (!changeScreen(tab)) return;

        currentTab = tab;
        changeTabColor(tab);
    }

    private void changeTabColor(Tab tab) {
        int selectedTab = tab.order();
        int blue = homeTab.getContext().getColor(R.color.tab_selected);
        int gray = homeTab.getContext().getColor(R.color.tab_unselected);
        int white = homeTab.getContext().getColor(R.color.white);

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

    private boolean changeScreen(Tab tab){
        View screen;

        switch (tab) {
            case HOME:
                screen = createScreen(R.layout.home);
                break;

            case NOTICE:
                screen = createScreen(R.layout.notice);

                if (noticeEvent == null) {
                    noticeEvent = new NoticeEvent();
                }

                noticeEvent.setupNotice(screen);
                break;

            case SUGGESTION:
                screen = createScreen(R.layout.suggestion);
                new SuggestionEvent().setup(screen);   // [건의 보내기] → 서버에 건의 등록
                break;

            default:
                return false;
        }

        disconnectHome();
        screenContainer.removeAllViews();
        screenContainer.addView(screen);
        if (tab == Tab.HOME) connectHome(screen);
        return true;
    }

    private View createScreen(int layoutId) {
        return LayoutInflater.from(screenContainer.getContext())
                .inflate(layoutId, screenContainer, false);
    }

    private void connectHome(View screen) {
        homeEvent = new HomeEvent();
        homeEvent.setup(screen);
        if (resumed) homeEvent.resume();
    }

    private void disconnectHome() {
        if (homeEvent == null) return;
        homeEvent.close();
        homeEvent = null;
    }

    /** 기사 로그인 상태가 바뀌었을 때(강제 로그아웃 등) 홈 화면 버튼 문구 갱신 */
    public void refreshDriverButton() {
        if (homeEvent != null) homeEvent.updateDriverButton();
    }

    public void resume() {
        resumed = true;
        if (homeEvent != null) homeEvent.resume();
    }

    public void pause() {
        resumed = false;
        if (homeEvent != null) homeEvent.pause();
    }

    public void close() {
        disconnectHome();
        if (noticeEvent != null) {
            noticeEvent.close();
        }
    }
}
