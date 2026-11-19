package com.example.sunmoonbustimetable;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import java.text.SimpleDateFormat;
import java.util.Date;

public class PostDetailActivity extends AppCompatActivity {

    /** 서버 게시글 번호. 본문이 함께 넘어오지 않았으면 이 번호로 GET_POST 요청 */
    public static final String EXTRA_POST_ID = "postId";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_post_detail);

        Intent intent = getIntent();

        TextView title = findViewById(R.id.post_detail_title);
        TextView author = findViewById(R.id.post_detail_author);
        TextView body = findViewById(R.id.post_detail_body);
        TextView createdAt = findViewById(R.id.post_detail_created_at);

        title.setText(intent.getStringExtra("title"));
        author.setText(intent.getStringExtra("author"));
        String bodyText = intent.getStringExtra("body");
        int postId = intent.getIntExtra(EXTRA_POST_ID, -1);
        if (bodyText != null || postId <= 0) {
            body.setText(bodyText);
        } else {
            // 분실물 목록에는 본문이 없으므로 서버에서 읽어 옴
            body.setText(R.string.post_detail_loading);
            PostRepository.loadPostDetail(postId, new DataCallback<Post>() {
                @Override
                public void onSuccess(Post post) {
                    if (isFinishing() || isDestroyed()) return;
                    body.setText(post.getBody());
                }

                @Override
                public void onError(Exception error) {
                    if (isFinishing() || isDestroyed()) return;
                    body.setText(getString(R.string.post_detail_failed, String.valueOf(error.getMessage())));
                }
            });
        }
        long time = intent.getLongExtra("createdAt", 0L);
        SimpleDateFormat format = BusRepository.dateFormat("yyyy-MM-dd HH:mm");   // 한국 시간으로 표시
        createdAt.setText(format.format(new Date(time)));

        findViewById(R.id.post_detail_back)
                .setOnClickListener(view -> finish());

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.post_detail_root), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }
}