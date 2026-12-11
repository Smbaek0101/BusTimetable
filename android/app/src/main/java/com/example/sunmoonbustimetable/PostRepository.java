package com.example.sunmoonbustimetable;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 공지·분실물·건의 게시글을 서버(관리자 프로그램)에서 읽고 쓴다. (소켓 통신 명세서 7장)
 *  - 공지사항(NOTICE)   ← GET_NOTICES (notice 테이블)
 *  - 분실물(LOST_FOUND) ← GET_POSTS category=LOST_ITEM (board_post 테이블), 본문은 GET_POST
 *  - 글쓰기              → CREATE_POST (건의 INQUIRY / 분실물 LOST_ITEM)
 * 콜백은 모두 메인 스레드에서 호출된다.
 */
public class PostRepository {

    /** 서버 분류 값 */
    static final String SERVER_INQUIRY = "INQUIRY";
    static final String SERVER_LOST_ITEM = "LOST_ITEM";

    private boolean closed = false;

    public void setupPostRepo(Context context) {
        // 서버에서 바로 읽으므로 준비할 로컬 파일 없음 (예전 posts_dummy.json 사용 안 함)
    }

    /** 분류별 목록 (최신순). refresh 값과 상관없이 항상 서버에서 새로 읽음 */
    public void loadPost(PostCategory category, boolean refresh, DataCallback<List<Post>> callback) {
        JSONObject data = new JSONObject();
        String cmd;
        if (category == PostCategory.NOTICE) {
            cmd = "GET_NOTICES";
        } else {
            cmd = "GET_POSTS";
            try {
                data.put("category", SERVER_LOST_ITEM);
            } catch (JSONException ignored) {
            }
        }

        ShuttleClient.getInstance().request(cmd, data, new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                if (closed) return;
                try {
                    callback.onSuccess(category == PostCategory.NOTICE ? readNotices(res) : readPosts(res));
                } catch (JSONException | ParseException e) {
                    callback.onError(e);
                }
            }

            @Override
            public void onError(String code, String message, String field) {
                if (!closed) callback.onError(new IOException(message));
            }
        });
    }

    /** 분실물 게시글 1건의 본문까지 읽음 (목록에는 본문이 없음) */
    public static void loadPostDetail(int postId, DataCallback<Post> callback) {
        JSONObject data = new JSONObject();
        try {
            data.put("postId", postId);
        } catch (JSONException ignored) {
        }
        ShuttleClient.getInstance().request("GET_POST", data, new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                try {
                    callback.onSuccess(readPost(res, PostCategory.LOST_FOUND));
                } catch (JSONException | ParseException e) {
                    callback.onError(e);
                }
            }

            @Override
            public void onError(String code, String message, String field) {
                callback.onError(new IOException(message));
            }
        });
    }

    /**
     * 게시글 등록. 학생은 건의(INQUIRY), 기사는 분실물(LOST_ITEM)도 가능 (권한은 서버가 확인).
     * 성공하면 새 게시글 번호를 돌려줌
     */
    public static void createPost(String serverCategory, String title, String content, DataCallback<Integer> callback) {
        JSONObject data = new JSONObject();
        try {
            data.put("category", serverCategory);
            data.put("title", title);
            data.put("content", content);
        } catch (JSONException ignored) {
        }
        ShuttleClient.getInstance().request("CREATE_POST", data, new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                callback.onSuccess(res.optInt("postId"));
            }

            @Override
            public void onError(String code, String message, String field) {
                callback.onError(new IOException(message));
            }
        });
    }

    public void close() {
        closed = true;
    }

    // ------------------------------------------------------------------
    // 서버 응답 → Post
    // ------------------------------------------------------------------

    private static List<Post> readNotices(JSONObject res) throws JSONException, ParseException {
        List<Post> posts = new ArrayList<>();
        JSONArray arr = res.optJSONArray("notices");
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Post post = new Post("notice-" + o.getInt("noticeId"), PostCategory.NOTICE,
                    o.getString("title"), "관리자", o.optString("content", ""), parseTime(o.getString("createdAt")));
            post.setPinned(o.optBoolean("pinned", false));   // 서버가 고정 공지를 맨 앞에 보내 줌
            posts.add(post);
        }
        return posts;
    }

    private static List<Post> readPosts(JSONObject res) throws JSONException, ParseException {
        List<Post> posts = new ArrayList<>();
        JSONArray arr = res.optJSONArray("posts");
        for (int i = 0; arr != null && i < arr.length(); i++) {
            posts.add(readPost(arr.getJSONObject(i), PostCategory.LOST_FOUND));
        }
        return posts;
    }

    private static Post readPost(JSONObject o, PostCategory category) throws JSONException, ParseException {
        String body = o.has("content") ? o.getString("content") : null;   // 목록에는 본문이 없음 → 상세 화면에서 GET_POST
        return new Post("post-" + o.getInt("postId"), category, o.getString("title"),
                o.optString("authorName", ""), body, parseTime(o.getString("createdAt")));
    }

    /** 서버 시각 "yyyy-MM-dd HH:mm" (한국 시간) → epoch millis */
    private static long parseTime(String text) throws ParseException {
        SimpleDateFormat format = BusRepository.dateFormat("yyyy-MM-dd HH:mm");
        Date date = format.parse(text);
        return date == null ? 0L : date.getTime();
    }
}
