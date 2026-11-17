package com.example.sunmoonbustimetable;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;
import android.util.Log;
import java.util.List;
import android.view.LayoutInflater;
import android.widget.LinearLayout;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class NoticeEvent {
    private PostCategory currentCategory = PostCategory.NOTICE;
    private View noticeCategoryTab;
    private View lostFoundCategoryTab;
    private TextView[] categoryLabels;
    private View[] categoryIndicators;
    private PostRepository repository;
    private LinearLayout postListContainer;
    private int requestVersion = 0;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA);


    public void setupNotice(View screen){
        if (repository == null) {
            repository = new PostRepository();
            repository.setupPostRepo(screen.getContext());
        }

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

        postListContainer = screen.findViewById(R.id.notice_list_container);

        changeCategoryColor(currentCategory);
        loadPosts(true);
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
        loadPosts(false);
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

    private void loadPosts(boolean refresh) {
        final int requestId = ++requestVersion;

        repository.loadPost(
                currentCategory,
                refresh,
                new DataCallback<List<Post>>() {
                    @Override
                    public void onSuccess(List<Post> posts) {
                        if (!canDisplayResult(requestId)) return;

                        displayPosts(posts);
                    }

                    @Override
                    public void onError(Exception error) {
                        if (!canDisplayResult(requestId)) return;

                        Log.e("NoticeEvent", "게시글 조회 실패", error);
                    }
                }
        );
    }

    private boolean canDisplayResult(int requestId) {
        return requestId == requestVersion
                && postListContainer != null
                && postListContainer.isAttachedToWindow();
    }

    private View createPostItem(Post post) {
        View card = LayoutInflater
                .from(postListContainer.getContext())
                .inflate(R.layout.item_post, postListContainer, false);

        TextView title = card.findViewById(R.id.post_title);
        TextView author = card.findViewById(R.id.post_author);
        TextView createdAt = card.findViewById(R.id.post_created_at);

        title.setText(post.getTitle());
        author.setText(post.getAuthor());
        createdAt.setText(
                dateFormat.format(new Date(post.getCreatedAt()))
        );

        card.setOnClickListener(view -> showDetail(post));

        return card;
    }

    private void showDetail(Post post) {
        Context context = postListContainer.getContext();

        Intent intent = new Intent(context, PostDetailActivity.class);
        intent.putExtra("title", post.getTitle());
        intent.putExtra("author", post.getAuthor());
        intent.putExtra("body", post.getBody());
        intent.putExtra("createdAt", post.getCreatedAt());

        context.startActivity(intent);
    }

    private void displayPosts(List<Post> posts) {
        postListContainer.removeAllViews();

        for (Post post : posts) {
            View card = createPostItem(post);
            postListContainer.addView(card);
        }
    }

    public void close() {
        requestVersion++;
        postListContainer = null;

        if (repository != null) {
            repository.close();
        }
    }
}
