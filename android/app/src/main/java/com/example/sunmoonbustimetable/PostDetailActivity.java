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
import java.util.Locale;
import java.util.Date;

public class PostDetailActivity extends AppCompatActivity {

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
        body.setText(intent.getStringExtra("body"));
        long time = intent.getLongExtra("createdAt", 0L);
        SimpleDateFormat format =
                new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA);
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