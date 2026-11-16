package com.example.sunmoonbustimetable;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import android.os.Handler;
import android.os.Looper;

public class PostRepository {
    private File file;
    private ExecutorService ioExecutor;
    private List<Post> cache;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public void setupPostRepo(Context context){
        file = new File(context.getFilesDir(), "posts.json");

        Context appContext = context.getApplicationContext();
        ioExecutor = Executors.newSingleThreadExecutor();

        ioExecutor.execute(() -> {
            try {
                dummyData(appContext);
            } catch (IOException e) {
                Log.e("PostRepository", "더미데이터 준비 실패", e);
            }
        });
    }

    public void loadPost(PostCategory category, boolean refresh, DataCallback<List<Post>> callback) {
        ioExecutor.execute(() -> {
            try {
                if (cache == null || refresh) {
                    cache = readPost();
                }

                List<Post> result = new ArrayList<>();

                for (Post post : cache) {
                    if (post.getPostCategory() == category) {
                        result.add(post);
                    }
                }

                mainHandler.post(() -> {
                    callback.onSuccess(result);
                });

            } catch (IOException | JSONException | IllegalArgumentException e) {
                Log.e("PostRepository", "게시글 읽기 실패", e);
                    mainHandler.post(() -> {
                    callback.onError(e);
                });
            }
        });
    }

    public void savePost(){

    }

    public void close() {
        if (ioExecutor != null) {
            ioExecutor.shutdown();
        }
    }

    private void dummyData(Context context)  throws IOException {
        if(file.exists()) {
            return;
        }

        try(InputStream input = context.getAssets().open("posts_dummy.json");
            FileOutputStream output = new FileOutputStream(file)) {
            byte[] buffer = new byte[4096];
            int count;

            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
        }
    }

    private List<Post> readPost() throws IOException, JSONException {
        StringBuilder jsonText = new StringBuilder();

        try(BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file),StandardCharsets.UTF_8))){
            String line;

            while ((line = reader.readLine()) != null){
                jsonText.append(line).append('\n');
            }
        }
        JSONArray jsonArray = new JSONArray(jsonText.toString());

        List<Post> posts = new ArrayList<>();

        for (int i = 0; i < jsonArray.length(); i++) {
            JSONObject item = jsonArray.getJSONObject(i);

            Post post = new Post(
                    item.getString("id"),
                    PostCategory.valueOf(item.getString("postCategory")),
                    item.getString("title"),
                    item.getString("author"),
                    item.getString("body"),
                    item.getLong("createdAt")
            );

            posts.add(post);
        }

        posts.sort((a,b)-> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        return posts;
    }

    private void writePost(){

    }
}
