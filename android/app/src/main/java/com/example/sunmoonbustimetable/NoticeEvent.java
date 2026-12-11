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

public class NoticeEvent {
    private PostCategory currentCategory = PostCategory.NOTICE;
    private View noticeCategoryTab;
    private View lostFoundCategoryTab;
    private TextView[] categoryLabels;
    private View[] categoryIndicators;
    private PostRepository repository;
    private LinearLayout postListContainer;
    private int requestVersion = 0;
    // 기기 시간대와 상관없이 한국 시간으로 표시 (서버 시각이 한국 시간)
    private final SimpleDateFormat dateFormat = BusRepository.dateFormat("yyyy-MM-dd HH:mm");


    // 새 공지(NOTICE_PUSH)가 오면 공지 목록을 보고 있을 때 바로 다시 불러옴
    private final NoticeNotifier.Listener noticeListener = notice -> {
        if (currentCategory == PostCategory.NOTICE && postListContainer != null
                && postListContainer.isAttachedToWindow()) {
            loadPosts(true);
        }
    };

    public void setupNotice(View screen){
        NoticeNotifier.removeListener(noticeListener);
        NoticeNotifier.addListener(noticeListener);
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
                        // 서버 미실행·권한 거부 등: 목록 자리에 원인 안내
                        showMessage(postListContainer.getContext().getString(
                                R.string.notice_load_failed, String.valueOf(error.getMessage())));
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
        if (post.isPinned()) {
            // 관리자가 상단 고정한 중요 공지: 주황 배지 + 연한 노란 카드
            author.setText(postListContainer.getContext().getString(R.string.notice_pinned_badge, post.getAuthor()));
            author.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFFFE7B0));
            author.setTextColor(0xFF8A5300);
            card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFFFFBEF));
        }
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
        // 분실물 목록에는 본문이 없으므로 상세 화면에서 게시글 번호로 서버에 본문 요청
        intent.putExtra(PostDetailActivity.EXTRA_POST_ID, post.getServerPostId());

        context.startActivity(intent);
    }

    private void displayPosts(List<Post> posts) {
        postListContainer.removeAllViews();

        if (posts.isEmpty()) {
            showMessage(postListContainer.getContext().getString(R.string.notice_empty));
            return;
        }
        for (Post post : posts) {
            View card = createPostItem(post);
            postListContainer.addView(card);
        }
    }

    /** 목록 자리에 안내 문구 1줄 (빈 목록, 불러오기 실패) */
    private void showMessage(String message) {
        postListContainer.removeAllViews();
        TextView text = new TextView(postListContainer.getContext());
        text.setText(message);
        text.setTextColor(0xFF596579);
        text.setTextSize(14);
        int pad = Math.round(24 * postListContainer.getResources().getDisplayMetrics().density);
        text.setPadding(pad / 2, pad, pad / 2, pad);
        text.setGravity(android.view.Gravity.CENTER);
        postListContainer.addView(text);
    }

    public void close() {
        requestVersion++;
        postListContainer = null;

        if (repository != null) {
            repository.close();
        }
    }
}
