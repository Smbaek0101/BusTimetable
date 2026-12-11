package com.example.sunmoonbustimetable;

import java.util.regex.PatternSyntaxException;

public class Post {
    private String id;
    private PostCategory postCategory;
    private String title;
    private String author;
    private String body;
    private Long createdAt;
    private boolean pinned;   // 관리자가 상단 고정한 중요 공지

    public Post(String _id, PostCategory _postCategory,
                String _title, String _author, String _body,Long _createdAt){
        this.id = _id;
        this.postCategory = _postCategory;
        this.title = _title;
        this.author = _author;
        this.body = _body;
        this.createdAt = _createdAt;
    }

    public String getId() {
        return id;
    }

    public PostCategory getPostCategory() {
        return postCategory;
    }

    public String getTitle() {
        return title;
    }

    public String getAuthor() {
        return author;
    }

    public String getBody() {
        return body;
    }

    public long getCreatedAt(){
        return createdAt;
    }

    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }

    /** 서버 게시글 번호 (id 가 "post-12" 이면 12). 공지 등 게시판 글이 아니면 -1 */
    public int getServerPostId() {
        if (id == null || !id.startsWith("post-")) return -1;
        try {
            return Integer.parseInt(id.substring(5));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
