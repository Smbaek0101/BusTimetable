package com.example.sunmoonbustimetable;

import android.view.View;
import android.widget.TextView;

public class NoticeEvent {
    private PostCategory currentCategory = PostCategory.NOTICE;
    private View noticeCategoryTab;
    private View lostFoundCategoryTab;
    private TextView[] categoryLabels;
    private View[] categoryIndicators;

    public void setupNotice(View screen){
        categoryLabels = new TextView[] {
                screen.findViewById(R.id.notice_category_notice_label),
                screen.findViewById(R.id.notice_category_lost_found_label)
        };

        categoryIndicators = new View[] {
                screen.findViewById(R.id.notice_category_notice_indicator),
                screen.findViewById(R.id.notice_category_lost_found_indicator)
        };

        noticeCategoryTab = screen.findViewById(R.id.notice_category_notice);
        lostFoundCategoryTab = screen.findViewById(R.id.notice_category_lost_found);

        noticeCategoryTab.setOnClickListener(this::onTabClick);
        lostFoundCategoryTab.setOnClickListener(this::onTabClick);

        changeCategoryColor(currentCategory);
    }

    private void onTabClick(View view) {
        int id = view.getId();

        if (id == R.id.notice_category_notice) {
            selectCategory(PostCategory.NOTICE);
        } else if (id == R.id.notice_category_lost_found) {
            selectCategory(PostCategory.LOST_FOUND);
        }
    }

    private void selectCategory(PostCategory category) {
        if (category == currentCategory) return;

        currentCategory = category;
        changeCategoryColor(category);
    }

    private void changeCategoryColor(PostCategory category){
        int selectedTab = category.order();
        int blue = noticeCategoryTab.getContext().getColor(R.color.tab_selected);
        int gray = noticeCategoryTab.getContext().getColor(R.color.tab_unselected);

        for(int i=0; i<categoryLabels.length; i++) {
            if(i == selectedTab){
                categoryLabels[i].setTextColor(blue);
                categoryIndicators[i].setBackgroundColor(blue);
                categoryIndicators[i].setAlpha(1.0f);
            } else {
                categoryLabels[i].setTextColor(gray);
                categoryIndicators[i].setBackgroundColor(gray);
                categoryIndicators[i].setAlpha(0.25f);
            }
        }

    }


}
