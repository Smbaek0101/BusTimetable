package com.example.sunmoonbustimetable;

import java.util.regex.PatternSyntaxException;

public class Post {
    private String id;
    private PostCategory postCategory;
    private String title;
    private String author;
    private String body;
    private Long createdAt;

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
}
